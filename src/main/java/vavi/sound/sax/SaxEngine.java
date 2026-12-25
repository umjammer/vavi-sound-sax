/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;

import java.util.Arrays;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import vavi.sound.sax.SaxBody.Fingering;
import vavi.sound.sax.SaxBody.Position;


/**
 * SaxEngine. one player with one saxophone.
 * <p>
 * nothing in here is an oscillator. breath pushes air through the slit between a reed and
 * a mouthpiece, the reed is a damped spring that hits the lay when it closes, and the pressure
 * that decides how far it is open is the breath against the sum of the resonances of the bore
 * ({@link SaxBody}). the note, its timbre against loudness, the slur between two notes, the
 * squeak and the growl are all what that loop does.
 * <p>
 * quantities are the usual dimensionless ones: pressure over the pressure that just closes the
 * reed, opening over the opening at rest, flow times the characteristic impedance.
 * <p>
 * {@link #render} belongs to one thread, everything else may be called from any other.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
public final class SaxEngine {

    /** the loop runs at twice the output rate: the reed beats, and that is a wide spectrum */
    private static final int OVER = 2;
    /** output samples between two looks at the controls */
    static final int BLOCK = 16;
    private static final int N = SaxBody.MODES;

    private enum Kind { BODY, NOTE_ON, NOTE_OFF, ALL_OFF, SOUND_OFF, BREATH, BEND, PARAMETER }

    /** what other threads ask for */
    private record Event(Kind kind, int index, float value, SaxBody body) {}

    private final Queue<Event> events = new ConcurrentLinkedQueue<>();

    private final double rate;
    private final double dt;
    /** seconds per control block */
    private final double tick;

    private SaxBody body;

    // -- controls, as asked for

    private final float[] parameters = new float[SaxParameter.values().length];
    private double breath;
    private double bend;
    /** held keys, the last one sounds */
    private final int[] held = new int[128];
    private int heldCount;

    // -- the player

    private volatile int note = -1;
    private boolean gate;
    /** seconds until the gate closes for good, a slur may still arrive */
    private double release;
    private double age;
    private double breath1, breath2;
    private double bite;
    private double glide;
    private double vibratoPhase;
    private double driftBreath, driftPitch;
    private double growlPhase, flutterPhase, growlDrift;
    private double scoop;
    private double tongue;
    private double tongueHold;
    private double kick;
    private double keyClick;
    private double subtone;

    // -- the fingers

    private Position position = new Position(0, 0, 1);
    private final Fingering from = new Fingering(), to = new Fingering(), now = new Fingering();
    private double slur = 1, slurStep = 1;
    private double pitch = 1, pitchDone;
    private boolean moved = true;

    // -- the air

    // every resonance rings on the bare flow. what it means for the reed (c) and for the microphones
    // (l, r) is applied on the way out, so a slur may change those without a step
    private final double[] pr = new double[N], pi = new double[N];
    private final double[] er = new double[N], ei = new double[N];
    private final double[] cr = new double[N], ci = new double[N];
    private final double[] lr = new double[N], li = new double[N], rr = new double[N], ri = new double[N];
    private double resistance;
    private double tractR, tractI, tractEr, tractEi, tractC;
    private double opening = 1, velocity;
    private double flow;
    private double gamma, zeta, rest = 1;

    // -- the noise and the microphones

    private long seed = 0x9e3779b97f4a7c15L;
    private double noise1, noise2;
    private double dcL, dcR, dcL1, dcR1;
    private double toneL, toneR;
    private double click1, click2;
    private double gain;
    private final Decimator decimatorL = new Decimator(), decimatorR = new Decimator();
    private final Room room;

    private int left;
    private volatile float level;

    public SaxEngine(float sampleRate, SaxBody body) {
        this.rate = sampleRate * OVER;
        this.dt = 1 / rate;
        this.tick = BLOCK / (double) sampleRate;
        this.body = body;
        this.room = new Room(sampleRate);
        for (SaxParameter p : SaxParameter.values()) {
            parameters[p.ordinal()] = p.initial;
        }
        finger(body.type.lowest + 12, true);
    }

    // ---- from any thread

    /** takes another saxophone out of the case */
    public void setBody(SaxBody body) {
        events.add(new Event(Kind.BODY, 0, 0, body));
    }

    /** @param velocity 1 .. 127, how hard the tongue is */
    public void noteOn(int note, int velocity) {
        events.add(new Event(Kind.NOTE_ON, note, velocity / 127f, null));
    }

    public void noteOff(int note) {
        events.add(new Event(Kind.NOTE_OFF, note, 0, null));
    }

    public void allNotesOff() {
        events.add(new Event(Kind.ALL_OFF, 0, 0, null));
    }

    public void allSoundOff() {
        events.add(new Event(Kind.SOUND_OFF, 0, 0, null));
    }

    /** @param breath 0 .. 1 */
    public void setBreath(float breath) {
        events.add(new Event(Kind.BREATH, 0, Math.clamp(breath, 0, 1), null));
    }

    /** @param semitones lipped up or down */
    public void setPitchBend(float semitones) {
        events.add(new Event(Kind.BEND, 0, semitones, null));
    }

    /** @param value 0 .. 1 */
    public void setParameter(SaxParameter parameter, float value) {
        events.add(new Event(Kind.PARAMETER, parameter.ordinal(), Math.clamp(value, 0, 1), null));
    }

    /** the note under the fingers, -1 when there is none */
    public int getNote() {
        return note;
    }

    /** peak of the last rendering, 0 .. */
    public float getLevel() {
        return level;
    }

    // ---- the rendering thread

    private double value(SaxParameter parameter) {
        return parameters[parameter.ordinal()];
    }

    private void handle(Event e) {
        switch (e.kind) {
            case BODY -> {
                body = e.body;
                silence();
                finger(note >= 0 ? note : body.type.lowest + 12, true);
            }
            case NOTE_ON -> press(e.index, e.value);
            case NOTE_OFF -> lift(e.index);
            case ALL_OFF -> {
                heldCount = 0;
                release = 0;
                gate = false;
                note = -1;
            }
            case SOUND_OFF -> {
                heldCount = 0;
                gate = false;
                note = -1;
                silence();
            }
            case BREATH -> breath = e.value;
            case BEND -> bend = e.value;
            case PARAMETER -> {
                boolean fingers = e.index == SaxParameter.OVERTONE.ordinal() && parameters[e.index] != e.value
                        || e.index == SaxParameter.MULTIPHONIC.ordinal();
                parameters[e.index] = e.value;
                if (fingers && note >= 0) {
                    finger(note, false);
                }
            }
        }
    }

    private void press(int n, float hardness) {
        remove(n);
        if (heldCount < held.length) {
            held[heldCount++] = n;
        }
        boolean slurred = gate;
        note = n;
        gate = true;
        release = -1;
        finger(n, !slurred);
        keyClick = value(SaxParameter.KEY_NOISE) * (0.5 + 0.5 * random());
        if (!slurred) {
            age = 0;
            double hard = value(SaxParameter.TONGUE) * (0.35 + 0.65 * hardness);
            // the tongue rests on the reed, the breath stands behind it, and then it lets go
            tongueHold = 0.005 + 0.004 * hard;
            strike = 0.15 + 1.2 * hard;
            tongue = hard > 0.02 && breath > 0 ? 1 : 0; // nobody tongues without breath
            kick = hard;
            scoop = value(SaxParameter.SCOOP);
            if (value(SaxParameter.SLAP) > 0) {
                velocity -= value(SaxParameter.SLAP) * 22000;
            }
        }
    }

    private void lift(int n) {
        remove(n);
        if (heldCount > 0) {
            int last = held[heldCount - 1];
            if (last != note) {
                note = last;
                finger(last, false);
                keyClick = value(SaxParameter.KEY_NOISE) * 0.6;
            }
        } else if (gate && n == note) {
            release = 0.012;
        }
    }

    private void remove(int n) {
        int j = 0;
        for (int i = 0; i < heldCount; i++) {
            if (held[i] != n) {
                held[j++] = held[i];
            }
        }
        heldCount = j;
    }

    /** Puts the fingers on a note. the resonances travel there while the pads close. */
    private void finger(int n, boolean immediately) {
        Position p = body.position(n);
        int over = Math.round((float) value(SaxParameter.OVERTONE) * 3);
        if (over > 0) {
            // the resonances are not quite harmonic, the lip makes up for it
            int mode = Math.min(p.mode() + over, 6);
            float[] omega = body.fingerings[p.fingering()].omega();
            p = new Position(p.fingering(), mode,
                    p.transpose() * omega[p.mode()] * (mode + 1) / (omega[mode] * (p.mode() + 1)));
        }
        // the lowest notes take a while to find themselves, so they are leant on from the start
        double heavy = Math.clamp((SaxTuner.frequency(LEAN) / SaxTuner.frequency(n) - 1) * 2, 0, 1);
        coax = immediately ? heavy : p.mode() != position.mode() ? 1 : Math.max(Math.abs(n - note0) <= 4 ? 0.1 : 0.35, heavy * 0.3);
        if (!immediately) {
            ring(p.mode(), 0.7 * gamma);
        }
        coaxTime = 0.030 + 0.040 * heavy;
        if (!immediately) {
            kick = p.mode() != position.mode() || Math.abs(n - note0) > 4 ? 1 : kick;
        }
        note0 = n;
        harmonic = (p.mode() + 1d) / (body.position(n).mode() + 1);
        if (n != note || immediately) {
            lipped = 0;
        }
        position = p;
        Fingering target = body.fingerings[p.fingering()];
        double split = value(SaxParameter.MULTIPHONIC);
        copy(now, from);
        copy(target, to);
        if (split > 0) {
            // a cross fingering: the lower resonances leave the harmonic series
            for (int i = 0; i < 6; i++) {
                to.omega()[i] *= (float) (1 + split * (i % 2 == 0 ? 0.055 : -0.035));
                to.sigma()[i] *= (float) (1 - 0.3 * split);
            }
        }
        voice(p.mode(), over > 0 ? 1 : body.voicing(n));
        if (immediately) {
            slur = 1;
            copy(to, now);
        } else {
            double time = 0.003 + 0.057 * value(SaxParameter.LEGATO);
            double slide = value(SaxParameter.GLIDE);
            time = Math.max(time, slide * slide);
            slur = 0;
            slurStep = tick / time;
        }
        moved = true;
    }

    /**
     * Voicing. a beginner's low notes jump up and the second register falls down. the player
     * who has practised long tones shapes mouth and throat until the wanted resonance is the
     * easy one: the ones below it are damped, it is itself stronger, and the ones above weaker.
     *
     * @param v how much of that, {@link SaxTuner} found the least that will do for each note
     */
    private void voice(int mode, float v) {
        float[] sigma = to.sigma();
        for (int i = 0; i < mode; i++) {
            sigma[i] *= mode == 1 ? 3 + 9 * v : 14;
        }
        sigma[mode] *= mode == 0 ? 0.85f - 0.45f * v : mode == 1 ? 1 - 0.5f * v : 0.6f - 0.3f * v;
        float boost = mode == 0 ? 1 + 1.4f * v : mode == 1 ? 1 + 0.5f * v : 1.5f;
        to.cr()[mode] *= boost;
        to.ci()[mode] *= boost;
        for (int i = mode + 1; i < mode + 6; i++) {
            sigma[i] *= mode == 0 ? i == 1 ? 1 + 2.6f * v : 0.8f + 1.8f * v : 1 + 0.6f * v;
        }
    }

    private static void copy(Fingering a, Fingering b) {
        System.arraycopy(a.sigma(), 0, b.sigma(), 0, N);
        System.arraycopy(a.omega(), 0, b.omega(), 0, N);
        System.arraycopy(a.cr(), 0, b.cr(), 0, N);
        System.arraycopy(a.ci(), 0, b.ci(), 0, N);
        System.arraycopy(a.lr(), 0, b.lr(), 0, N);
        System.arraycopy(a.li(), 0, b.li(), 0, N);
        System.arraycopy(a.rr(), 0, b.rr(), 0, N);
        System.arraycopy(a.ri(), 0, b.ri(), 0, N);
    }

    private static void mix(float[] a, float[] b, float[] o, float x) {
        for (int i = 0; i < N; i++) {
            o[i] = a[i] + (b[i] - a[i]) * x;
        }
    }

    private void silence() {
        Arrays.fill(pr, 0);
        Arrays.fill(pi, 0);
        tractR = tractI = 0;
        opening = rest;
        velocity = 0;
        flow = 0;
        breath1 = breath2 = 0;
        gamma = 0;
        lipped = 0;
        beat1R = beat1I = beat2R = beat2I = 0;
        Arrays.fill(energies, 0);
        dcL = dcR = dcL1 = dcR1 = toneL = toneR = 0;
        click1 = click2 = 0;
        room.clear();
    }

    /** -1 .. 1, white */
    private double random() {
        seed ^= seed << 13;
        seed ^= seed >>> 7;
        seed ^= seed << 17;
        return seed * 0x1p-63;
    }

    private static double approach(double tick, double seconds) {
        return 1 - Math.exp(-tick / seconds);
    }

    // targets the inner loop glides to over one control block
    private double gammaStep, zetaStep, restStep, gainStep;
    private double stiffness, damping;
    private double air;
    private double toneCoefficient, toneAmount;

    /** The player: from controls to pressure, lip and resonances. once per block. */
    private void control() {
        for (Event e; (e = events.poll()) != null; ) {
            handle(e);
        }
        if (!(Math.abs(flow) < 1e6 && Math.abs(opening) < 1e6)) {
            silence(); // should not happen, but if it does it must not be the end of the concert
        }
        if (release >= 0 && gate) {
            release -= tick;
            if (release < 0) {
                gate = false;
                note = -1;
            }
        }
        age += tick;

        // seven bits of breath become a movement of the diaphragm
        double wanted = gate ? breath : 0;
        double follow = approach(tick, wanted > breath1 ? 0.0025 : 0.004);
        breath1 += (wanted - breath1) * follow;
        breath2 += (breath1 - breath2) * follow;
        double b = breath2;

        double human = value(SaxParameter.HUMAN);
        driftBreath += (random() * 1.0 - driftBreath) * approach(tick, 0.05);
        driftPitch += (random() * 1.0 - driftPitch) * approach(tick, 0.12);

        bite += (value(SaxParameter.BITE) - bite) * approach(tick, 0.006);

        // vibrato of the jaw
        double onset = value(SaxParameter.VIBRATO_DELAY) * 1.5;
        double depth = value(SaxParameter.VIBRATO_DEPTH) * Math.clamp((age - onset) / 0.35, 0, 1);
        double hz = 3 + 5 * value(SaxParameter.VIBRATO_RATE);
        vibratoPhase += 2 * Math.PI * hz * (1 + 0.5 * driftPitch * human) * tick;
        if (vibratoPhase > Math.PI) {
            vibratoPhase -= 2 * Math.PI;
        }
        double wobble = depth * Math.sin(vibratoPhase);

        // mouth pressure. the reed starts to speak a bit over a third of the closing pressure
        double start = note < 0 ? START : body.threshold(note);
        double full = FULL + (start - START) * 0.8;
        double g = b < 0.03 ? b / 0.03 * start : start + (full - start) * Math.pow((b - 0.03) / 0.97, 0.85);
        double low = Math.clamp(1 - (note < 0 ? 0 : (note - body.type.lowest) / 14d), 0, 1);
        double soft = value(SaxParameter.AUTO_SUBTONE) * low * Math.clamp(1 - b / 0.45, 0, 1);
        // there is no subtone in the high register, the reed would just stop
        double deep = Math.clamp(1 - (note < 0 ? 0 : (note - body.type.lowest - 12) / 20d), 0.2, 1);
        subtone += (Math.max(value(SaxParameter.SUBTONE) * deep, soft) - subtone) * approach(tick, 0.03);

        // singing and rolling
        double auto = value(SaxParameter.AUTO_GROWL);
        double growl = Math.max(value(SaxParameter.GROWL),
                auto > 0 ? Math.clamp((b - (1 - auto * 0.6)) * 3, 0, 1) * 0.8 : 0);
        double flutter = value(SaxParameter.FLUTTER);
        growlDrift += (random() - growlDrift) * approach(tick, 0.03);
        double f0 = SaxTuner.frequency(note < 0 ? 69 : note);
        double voice = f0;
        while (voice > 210) {
            voice /= 2;
        }
        voice *= 1.06; // never quite the note itself, or it would not rub
        growlPhase += 2 * Math.PI * voice * (1 + 0.25 * growlDrift) * tick;
        flutterPhase += 2 * Math.PI * 25 * (1 + 0.5 * growlDrift) * tick;
        g *= 1 - growl * 0.34 * (0.5 + 0.5 * Math.sin(growlPhase + 0.7 * Math.sin(growlPhase)))
                - flutter * 0.6 * Math.pow(0.5 + 0.5 * Math.sin(flutterPhase), 2);
        g *= 1 + human * 0.10 * driftBreath + 0.05 * wobble;

        // attack: the pressure that stood behind the tongue
        kick *= 1 - approach(tick, 0.018);
        g *= 1 + 0.25 * kick;
        if (strike > 0 && gate && tongue < 1 && gamma > start * 0.7) {
            ring(position.mode(), strike * gamma);
            strike = 0;
        }
        if (tongue > 0) {
            tongueHold -= tick;
            if (tongueHold < 0) {
                tongue = Math.max(0, tongue - tick / 0.0015);
            }
        }

        // the lip
        double loose = value(SaxParameter.EMBOUCHURE);
        if (position.mode() > 0) {
            loose = Math.min(loose, 0.8); // looser than that and the octave is gone
        }
        double r = 1 - 0.16 * bite - 0.18 * subtone - 0.04 * wobble;
        double z = SLIT * (0.53 + 0.94 * loose) * (1 - SLIT_BREATH + SLIT_BREATH * b) * (1 - 0.25 * subtone);
        double hard = value(SaxParameter.REED);
        double w = 2 * Math.PI * REED * (0.61 + 0.87 * hard) * Math.sqrt(TENOR / (double) scale());
        stiffness = w * w;
        damping = w * (DAMPING + DAMPING_SOFT * (1 - b) * (1 - b) + 0.45 * (0.5 - loose) + 0.5 * bite + 2.2 * subtone);
        air = value(SaxParameter.AIR) * (1 + 2.0 * subtone) * 0.16;

        gammaStep = (g - gamma) / (BLOCK * OVER);
        zetaStep = (z - zeta) / (BLOCK * OVER);
        restStep = (r - rest) / (BLOCK * OVER);
        // the dynamics the lip and the lungs of a real player add to those of the reed
        double loud = Math.pow(Math.clamp(b * 1.02, 0, 1), 0.9);
        gainStep = ((note < 0 ? balance : balance()) * (0.10 + 0.90 * loud) - gain) / (BLOCK * OVER);

        // pitch: lip, bend, and what the tuner found out about this note
        scoop *= 1 - approach(tick, 0.07);
        double meant = 100 * bend + 45 * bite + 38 * wobble + human * 28 * driftPitch - 220 * scoop;
        intonate(f0 * harmonic * Math.pow(2, meant / 1200));
        double cents = meant + lipped;
        double tuned = note < 0 ? pitchDone : body.tuning(note, (float) b) * Math.pow(2, cents / 1200) * position.transpose();
        if (note >= 0) {
            glide = slur >= 1 ? 1 : approach(tick, 0.25 / slurStep * tick);
            pitch += (tuned - pitch) * glide;
        }
        if (age <= tick * 1.5 && note >= 0) {
            pitch = tuned;
        }

        // the throat
        double tractHz = position.mode() >= 2 ? f0 * 1.02 : 420 * Math.pow(4.2, value(SaxParameter.THROAT));
        double tractDepth = position.mode() >= 2 ? 0.8 : value(SaxParameter.THROAT_DEPTH);
        double bandwidth = 2 * Math.PI * (45 + 0.05 * tractHz);
        double e = Math.exp(-bandwidth * dt);
        tractEr = e * Math.cos(2 * Math.PI * tractHz * dt);
        tractEi = e * Math.sin(2 * Math.PI * tractHz * dt);
        tractC = tractDepth * bandwidth * 0.5 * dt;

        double tone = value(SaxParameter.TONE);
        toneCoefficient = 1 - Math.exp(-2 * Math.PI * 1800 * dt);
        toneAmount = Math.pow(10, ((tone - 0.5) * 24 + TILT) / 20) - 1;
        room.setLevel((float) value(SaxParameter.REVERB));

        if (slur < 1) {
            slur = Math.min(1, slur + slurStep);
            float x = (float) (slur * slur * (3 - 2 * slur));
            mix(from.sigma(), to.sigma(), now.sigma(), x);
            mix(from.omega(), to.omega(), now.omega(), x);
            mix(from.cr(), to.cr(), now.cr(), x);
            mix(from.ci(), to.ci(), now.ci(), x);
            mix(from.lr(), to.lr(), now.lr(), x);
            mix(from.li(), to.li(), now.li(), x);
            mix(from.rr(), to.rr(), now.rr(), x);
            mix(from.ri(), to.ri(), now.ri(), x);
            moved = true;
        }
        listen();
        if (moved || coax > 0 || Math.abs(pitch - pitchDone) > 1e-6) {
            tuneResonances();
        }
    }

    /** the closing reed is slower on a big mouthpiece */
    private int scale() {
        return switch (body.type) {
            case SOPRANO -> 60;
            case ALTO -> 80;
            case TENOR -> 100;
            case BARITONE -> 135;
        };
    }

    private double balance = 1;

    /** no note sticks out, gliding so that a slur has no step in it */
    private double balance() {
        balance += (body.gain(note) - balance) * approach(tick, 0.015);
        return balance;
    }

    /** resonances the throat can do something about */
    private static final int REACH = 8;
    /** how hard the player leans on the wanted resonance at the moment, 0 .. 1 */
    private double coax, coaxTime = 0.030;
    /** notes below this one are leant on from the start, the lower the more */
    private static final int LEAN = 57;
    /** the note before */
    private int note0;
    private final double[] energies = new double[REACH];
    /** how long the wrong resonance has been sounding [s] */
    private double patience;

    /**
     * The ear. after a slur over the octave break the reed likes to stay with the resonance it
     * was on, as it does on the real thing. a player leans on the note that should come, and
     * does so again on hearing that the wrong one did.
     */
    private void listen() {
        coax = coax < 0.01 ? 0 : coax * (1 - approach(tick, coaxTime));
        int mode = position.mode();
        if (!gate || breath2 < (mode < 2 ? 0.05 : 0.25) || age < 0.12 || value(SaxParameter.MULTIPHONIC) > 0) {
            Arrays.fill(energies, 0);
            patience = 0;
            return;
        }
        // over some periods, a resonance comes and goes within one
        double f0 = SaxTuner.frequency(note);
        double smooth = approach(tick, Math.max(0.012, 2 / f0));
        for (int i = 0; i < REACH; i++) {
            energies[i] += (energy(i) - energies[i]) * smooth;
        }
        patience = strangeness(mode) > (mode == 1 ? 0.6 : 1) ? patience + tick : 0;
        if (patience > Math.max(0.015, 2 / f0) && coax < 0.1) {
            coax = 1;
            patience = 0;
        }
    }

    /** off while the tuner listens for itself */
    boolean intonation = true;
    /** what the player lips up or down to be in tune [cent] */
    private double lipped;
    private double phase, reference, beat1R, beat1I, beat2R, beat2I;
    /** sounding frequency over that of the note, for the overtones */
    private double harmonic = 1;

    /**
     * Intonation. the tuning of the body is right for a well behaved reed, but not when the
     * embouchure is changed, and some low notes have two ways to sound a few cents apart.
     * the wanted resonance is driven around by the flow, so the speed of its phase is the
     * pitch that sounds, and the lip follows that within a tenth of a second.
     *
     * @param wanted Hz
     */
    private void intonate(double wanted) {
        int mode = position.mode();
        // turned back by the wanted pitch the resonance stands still when in tune, and whatever
        // belongs to the harmonics goes away in the two low passes
        reference += 2 * Math.PI * wanted * tick;
        reference -= 2 * Math.PI * Math.rint(reference / (2 * Math.PI));
        double c = Math.cos(reference), s = -Math.sin(reference);
        double smooth = approach(tick, 0.014);
        beat1R += (pr[mode] * c - pi[mode] * s - beat1R) * smooth;
        beat1I += (pr[mode] * s + pi[mode] * c - beat1I) * smooth;
        beat2R += (beat1R - beat2R) * smooth;
        beat2I += (beat1I - beat2I) * smooth;
        double now = Math.atan2(beat2I, beat2R);
        double turned = now - phase;
        phase = now;
        turned -= 2 * Math.PI * Math.rint(turned / (2 * Math.PI));
        if (!intonation || !gate || slur < 1 || coax > 0.2 || age < 0.05 || breath2 < 0.04
                || value(SaxParameter.MULTIPHONIC) > 0) {
            return;
        }
        double error = 1200 / Math.log(2) * turned / (2 * Math.PI * wanted * tick);
        lipped = Math.clamp(lipped - Math.clamp(error, -150, 150) * tick / 0.06, -70, 70);
    }

    /** how hard the bore is hit when the tongue lets go, 0 when done */
    private double strike;

    /**
     * Sets a resonance ringing, if it does not already. the pressure that was waiting behind the
     * tongue falls into the bore at once, and when slurring over the break the throat does the same.
     */
    private void ring(int mode, double pressure) {
        double wanted = pressure / 2, there = Math.sqrt(energy(mode));
        double c = cr[mode] * cr[mode] + ci[mode] * ci[mode];
        if (there >= wanted || c == 0) { // or too high to exist at this sample rate
            return;
        }
        if (there > wanted * 0.05) {
            pr[mode] *= wanted / there;
            pi[mode] *= wanted / there;
        } else {
            // at the zero crossing, so there is no click
            pr[mode] = wanted * ci[mode] / c;
            pi[mode] = wanted * cr[mode] / c;
        }
    }

    private double energy(int i) {
        return (pr[i] * pr[i] + pi[i] * pi[i]) * (cr[i] * cr[i] + ci[i] * ci[i]);
    }

    /** more than 1 when another resonance than the wanted one has the say */
    double strangeness(int mode) {
        double wanted = energies[mode] + 1e-9;
        double other = 0;
        // in the altissimo the resonances above are too close to tell anything
        int end = mode < 2 ? REACH : mode;
        for (int i = 0; i < end; i++) {
            if (i != mode) {
                other = Math.max(other, energies[i]);
            }
        }
        return other / wanted;
    }

    private void tuneResonances() {
        double nyquist = Math.PI * rate * 0.45;
        double sum = 0;
        for (int i = 0; i < N; i++) {
            double w = now.omega()[i] * pitch;
            double lean = coax > 0 && i < REACH && i != position.mode() ? 1 + 8 * coax : 1;
            double e = Math.exp(-now.sigma()[i] * lean * pitch * dt);
            boolean on = w < nyquist;
            er[i] = on ? e * Math.cos(w * dt) : 0;
            ei[i] = on ? e * Math.sin(w * dt) : 0;
            // half of the flow at each end of the step
            double scale = on ? pitch * dt * 0.5 : 0;
            cr[i] = now.cr()[i] * scale;
            ci[i] = now.ci()[i] * scale;
            sum += cr[i];
            scale *= RADIATED;
            lr[i] = now.lr()[i] * scale;
            li[i] = now.li()[i] * scale;
            rr[i] = now.rr()[i] * scale;
            ri[i] = now.ri()[i] * scale;
        }
        resistance = 2 * sum;
        pitchDone = pitch;
        moved = false;
    }

    // the reed and the player. what is not geometry was fitted, all of it together, to the
    // harmonics of an alto recorded in an anechoic chamber (University of Iowa, pp, mf and ff)

    /** pressure at which a reed starts to speak when nothing better is known, and that of the hardest breath */
    static final double START = 0.36, FULL = 0.93;
    /** the slit times the impedance of the bore, and the part of it that comes with the breath */
    private static final double SLIT = 0.60, SLIT_BREATH = 0.595;
    /** resonance of the reed on a tenor [Hz], its damping by the lip, and more of that when playing softly */
    private static final double REED = 1660, DAMPING = 0.69, DAMPING_SOFT = 0.22;
    /** the lay: the reed rolls up on it from this opening on, and how it resists */
    private static final double LAY = 0.4556, LAY_STIFFNESS = 2;
    /** a microphone off the axis of the bell, shelf above 1.8 kHz [dB] */
    private static final double TILT = -6.3;
    /** flow the moving reed itself displaces, as a length over the speed of sound [s] */
    private static final double DISPLACED = 5.5e-3 / Bore.C;
    private static final int TENOR = 100;

    /**
     * Adds sound to the buffers.
     */
    public void render(float[] outL, float[] outR, int offset, int length) {
        float peak = 0;
        for (int n = 0; n < length; n++) {
            if (left == 0) {
                control();
                left = BLOCK;
            }
            left--;
            float l = 0, r = 0;
            for (int o = 0; o < OVER; o++) {
                step();
                l = decimatorL.push((float) micL, o == OVER - 1);
                r = decimatorR.push((float) micR, o == OVER - 1);
            }
            room.process(l, r);
            outL[offset + n] += room.left;
            outR[offset + n] += room.right;
            peak = Math.max(peak, Math.max(Math.abs(room.left), Math.abs(room.right)));
        }
        level = peak;
    }

    private double micL, micR;

    /** One step of the loop. */
    private void step() {
        gamma += gammaStep;
        zeta += zetaStep;
        rest += restStep;
        gain += gainStep;

        // what the resonances ring on with
        double u = flow;
        ringOn(pr, pi, er, ei, u);
        double ring = 2 * (dot(cr, pr) - dot(ci, pi));
        double ta = tractR - tractC * u, tb = tractI;
        tractR = tractEr * ta - tractEi * tb;
        tractI = tractEr * tb + tractEi * ta;

        // turbulence, as strong as the jet
        double white = random();
        noise1 += (white - noise1) * 0.32;
        noise2 += (noise1 - noise2) * 0.05;
        double hiss = (noise1 - noise2) * air * (0.12 * Math.min(gamma, 0.5) + Math.abs(u) * 1.8);

        double mouth = gamma + 2 * tractR + hiss;

        // Bernoulli's flow through the slit against the instantaneous part of the bore
        double displaced = -DISPLACED * velocity;
        double drop = mouth - ring - resistance * displaced;
        double slit = zeta * Math.max(opening, 0);
        double k = (resistance + 2 * tractC) * slit;
        double root = (-k + Math.sqrt(k * k + 4 * Math.abs(drop))) * 0.5;
        double jet = Math.copySign(slit * root, drop);
        u = jet + displaced;
        double p = ring + resistance * u;

        // the reed
        double pushed = mouth - 2 * tractC * u - p;
        double lay = LAY - opening;
        double force = rest - opening - pushed - tongue * 1.3;
        double contact = 0;
        if (lay > 0) {
            force += LAY_STIFFNESS * lay * lay / LAY;
            contact = 1.5 * lay / LAY;
        }
        if (opening < 0) {
            force += 60 * -opening;
            contact += 3;
        }
        velocity = (velocity + stiffness * force * dt) / (1 + damping * (1 + contact) * dt);
        opening += velocity * dt;

        for (int i = 0; i < N; i++) {
            pr[i] += u;
        }
        double l = dot(lr, pr) - dot(li, pi);
        double r = dot(rr, pr) - dot(ri, pi);
        flow = u;

        // pads
        double click = 0;
        if (keyClick > 0.001) {
            click1 += (white * keyClick - click1) * 0.06;
            click2 += (click1 - click2) * 0.02;
            click = (click1 - click2) * 0.4;
            keyClick *= 0.9985;
        }

        l = l * gain + click + hiss * 0.01 * gain;
        r = r * gain + click * 0.8 + hiss * 0.01 * gain;
        // no direct current, and the tilt of the microphone
        dcL = l - dcL1 + 0.9995 * dcL;
        dcL1 = l;
        dcR = r - dcR1 + 0.9995 * dcR;
        dcR1 = r;
        toneL += (dcL - toneL) * toneCoefficient;
        toneR += (dcR - toneR) * toneCoefficient;
        micL = dcL + (dcL - toneL) * toneAmount;
        micR = dcR + (dcR - toneR) * toneAmount;
    }

    // small loops on their own, so that the compiler makes vectors of them

    /** half of the last flow, then one step of decay and rotation */
    private static void ringOn(double[] pr, double[] pi, double[] er, double[] ei, double u) {
        for (int i = 0; i < N; i++) {
            double a = pr[i] + u, b = pi[i];
            pr[i] = er[i] * a - ei[i] * b;
            pi[i] = er[i] * b + ei[i] * a;
        }
    }

    private static double dot(double[] a, double[] b) {
        double s0 = 0, s1 = 0, s2 = 0, s3 = 0, s4 = 0, s5 = 0, s6 = 0, s7 = 0;
        for (int i = 0; i < N; i += 8) {
            s0 += a[i] * b[i];
            s1 += a[i + 1] * b[i + 1];
            s2 += a[i + 2] * b[i + 2];
            s3 += a[i + 3] * b[i + 3];
            s4 += a[i + 4] * b[i + 4];
            s5 += a[i + 5] * b[i + 5];
            s6 += a[i + 6] * b[i + 6];
            s7 += a[i + 7] * b[i + 7];
        }
        return s0 + s1 + s2 + s3 + s4 + s5 + s6 + s7;
    }

    /** from the units of {@link Bore} to about full scale */
    private static final double RADIATED = 1e-4;

    // for the tests and the tuner

    double mouthpiecePressure() {
        return 2 * (dot(cr, pr) - dot(ci, pi));
    }

    double opening() {
        return opening;
    }

    double flow() {
        return flow;
    }
}
