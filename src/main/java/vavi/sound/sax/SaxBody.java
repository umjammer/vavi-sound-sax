/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;


/**
 * SaxBody. one saxophone out of the workshop: the resonances of every fingering, and how far
 * each note has to be lipped to be in tune.
 * <p>
 * the resources are written by {@link SaxTuner}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
public final class SaxBody {

    /** resonances per fingering */
    static final int MODES = 96;
    /** fingerings: every key without and with the octave key */
    static final int FINGERINGS = SaxMaker.KEYS * 2;
    /** notes above the lowest one that have a tuning of their own */
    static final int NOTES = 46;
    /** breath levels the tuning is known at, evenly over 0 .. 1 */
    static final int LEVELS = 6;

    private static final int MAGIC = 0x53415835; // SAX5

    private static final Map<SaxType, SaxBody> cache = new EnumMap<>(SaxType.class);

    /**
     * the resonances of a fingering as the engine wants them.
     *
     * @param sigma decay [1/s], positive
     * @param omega frequency [rad/s]
     * @param cr input residue
     * @param ci input residue
     * @param lr left microphone residue, real
     * @param li left microphone residue, imaginary
     * @param rr right microphone residue, real
     * @param ri right microphone residue, imaginary
     */
    record Fingering(float[] sigma, float[] omega, float[] cr, float[] ci,
                     float[] lr, float[] li, float[] rr, float[] ri) {

        Fingering() {
            this(new float[MODES], new float[MODES], new float[MODES], new float[MODES],
                    new float[MODES], new float[MODES], new float[MODES], new float[MODES]);
        }

        private float[][] arrays() {
            return new float[][] {sigma, omega, cr, ci, lr, li, rr, ri};
        }
    }

    /** which keys are pressed for a note, and which resonance is to sound */
    record Position(int fingering, int mode, float transpose) {}

    final SaxType type;
    final Fingering[] fingerings = new Fingering[FINGERINGS];
    /** factor on the pitch of the body by note and breath */
    final float[][] tuning = new float[NOTES][LEVELS];

    /** mouth pressure a note speaks at */
    final float[] threshold = new float[NOTES];
    /** how much the throat has to help a note, 0 .. 1 */
    final float[] voicing = new float[NOTES];
    /** what makes a note as loud as its neighbours */
    final float[] gain = new float[NOTES];

    /** straight from the workshop, not tuned yet */
    SaxBody(SaxMaker maker, SaxType type) {
        this.type = type;
        IntStream.range(0, FINGERINGS).parallel().forEach(i ->
                fingerings[i] = convert(maker.modes(i % SaxMaker.KEYS, i >= SaxMaker.KEYS)));
        Arrays.fill(threshold, (float) SaxEngine.START);
        Arrays.fill(gain, 1);
        Arrays.fill(voicing, 0.5f);
        for (int note = 0; note < NOTES; note++) {
            Position position = position(type.lowest + note);
            double f = fingerings[position.fingering].omega[position.mode] / (2 * Math.PI);
            double wanted = SaxTuner.frequency(type.lowest + note);
            Arrays.fill(tuning[note], (float) (wanted / f / position.transpose));
        }
    }

    private SaxBody(SaxType type, DataInputStream in) throws IOException {
        this.type = type;
        if (in.readInt() != MAGIC) {
            throw new IOException("not a saxophone: " + type.resource());
        }
        for (int i = 0; i < FINGERINGS; i++) {
            fingerings[i] = new Fingering();
            for (float[] array : fingerings[i].arrays()) {
                read(in, array);
            }
        }
        for (float[] note : tuning) {
            read(in, note);
        }
        read(in, threshold);
        read(in, gain);
        read(in, voicing);
    }

    private static void read(DataInputStream in, float[] array) throws IOException {
        for (int i = 0; i < array.length; i++) {
            array[i] = in.readFloat();
        }
    }

    void write(OutputStream os) throws IOException {
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(os));
        out.writeInt(MAGIC);
        for (Fingering fingering : fingerings) {
            for (float[] array : fingering.arrays()) {
                for (float v : array) {
                    out.writeFloat(v);
                }
            }
        }
        for (float[] note : tuning) {
            for (float v : note) {
                out.writeFloat(v);
            }
        }
        for (float v : threshold) {
            out.writeFloat(v);
        }
        for (float v : gain) {
            out.writeFloat(v);
        }
        for (float v : voicing) {
            out.writeFloat(v);
        }
        out.flush();
    }

    /** the instrument, read once */
    public static synchronized SaxBody of(SaxType type) {
        return cache.computeIfAbsent(type, t -> {
            try (InputStream is = SaxBody.class.getResourceAsStream(t.resource())) {
                if (is == null) {
                    throw new IllegalStateException("no such saxophone: " + t.resource());
                }
                return new SaxBody(t, new DataInputStream(new BufferedInputStream(is)));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private static Fingering convert(List<Bore.Mode> modes) {
        Fingering f = new Fingering();
        double limit = modes.getLast().pole().im();
        for (int i = 0; i < MODES; i++) {
            if (i >= modes.size()) {
                // nothing up here, but a place to glide to and from
                f.sigma[i] = 6000;
                f.omega[i] = (float) limit;
                continue;
            }
            Bore.Mode m = modes.get(i);
            // the series ends somewhere, let it end softly
            double x = Math.clamp((m.pole().im() / limit - 0.75) / 0.25, 0, 1);
            double taper = 0.5 + 0.5 * Math.cos(Math.PI * x * 0.9);
            Complex left = m.left().mul(taper);
            Complex right = m.right().mul(taper);
            f.sigma[i] = (float) -m.pole().re();
            f.omega[i] = (float) m.pole().im();
            f.cr[i] = (float) m.input().re();
            f.ci[i] = (float) m.input().im();
            f.lr[i] = (float) left.re();
            f.li[i] = (float) left.im();
            f.rr[i] = (float) right.re();
            f.ri[i] = (float) right.im();
        }
        return f;
    }

    /**
     * The fingering of a note.
     * <p>
     * low B flat to C sharp are the first register, D to the palm F sharp the second one with
     * the octave key, and above that is the altissimo, where the player's throat picks the third
     * resonance of longer fingerings.
     */
    Position position(int note) {
        int i = note - type.lowest;
        int top = SaxMaker.KEYS - 1;
        int flat = type == SaxType.BARITONE ? 1 : 0; // the low A key
        if (i < 0) {
            return new Position(0, 0, (float) Math.pow(2, i / 12d));
        } else if (i <= 15 + flat) {
            return new Position(i, 0, 1);
        } else if (i <= top + 12) {
            return position(SaxMaker.KEYS + i - 12, 1, note, 1);
        } else if (i <= top + 19) {
            return position(SaxMaker.KEYS + i - 19, 2, note, 1);
        } else {
            return position(SaxMaker.KEYS + top, 2, note, (float) Math.pow(2, (i - top - 19) / 12d));
        }
    }

    /**
     * The strongest resonance around the note. now and then one that belongs to the open holes
     * further down sits between those of the sounding tube.
     */
    private Position position(int fingering, int mode, int note, float transpose) {
        Fingering f = fingerings[fingering];
        double wanted = 2 * Math.PI * SaxTuner.frequency(note) / transpose;
        double top = 0;
        int best = mode;
        for (int i = 1; i < 8; i++) {
            double strength = Math.hypot(f.cr[i], f.ci[i]) / f.sigma[i];
            if (f.omega[i] > wanted * 0.85 && f.omega[i] < wanted * 1.25 && strength > top) {
                top = strength;
                best = i;
            }
        }
        return new Position(fingering, best, transpose);
    }

    /** factor on the pitch of the body that brings a note in tune */
    float tuning(int note, float breath) {
        float[] levels = tuning[index(note)];
        float x = Math.clamp(breath, 0, 1) * (LEVELS - 1);
        int i = Math.min((int) x, LEVELS - 2);
        return levels[i] + (levels[i + 1] - levels[i]) * (x - i);
    }

    private int index(int note) {
        return Math.clamp(note - type.lowest, 0, NOTES - 1);
    }

    float threshold(int note) {
        return threshold[index(note)];
    }

    float voicing(int note) {
        return voicing[index(note)];
    }

    float gain(int note) {
        return gain[index(note)];
    }
}
