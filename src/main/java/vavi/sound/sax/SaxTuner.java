/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.IntStream;


/**
 * SaxTuner. builds the saxophones, plays every note at every loudness, and writes down how far
 * each has to be lipped to be in tune, which is what a player learns in the first years.
 * <pre>
 * $ java -cp target/classes vavi.sound.sax.SaxTuner src/main/resources/vavi/sound/sax
 * </pre>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
public final class SaxTuner {

    static final int RATE = 48000;

    private SaxTuner() {}

    /**
     * McLeod's pitch method.
     *
     * @return Hz, 0 when there is no pitch
     */
    static double pitch(float[] x, int from, int length, double rate, double lowest, double highest) {
        int max = (int) Math.min(rate / lowest, length / 2d), min = Math.max(2, (int) (rate / highest));
        double[] n = new double[max + 2];
        int window = length - max - 1;
        double best = 0;
        for (int lag = min - 1; lag < n.length; lag++) {
            double ac = 0, m = 1e-20;
            for (int i = from; i < from + window; i++) {
                ac += x[i] * x[i + lag];
                m += x[i] * x[i] + x[i + lag] * x[i + lag];
            }
            n[lag] = 2 * ac / m;
        }
        for (int lag = min; lag <= max; lag++) {
            if (n[lag] > n[lag - 1] && n[lag] >= n[lag + 1]) {
                best = Math.max(best, n[lag]);
            }
        }
        if (best < 0.5) {
            return 0;
        }
        for (int lag = min; lag <= max; lag++) {
            if (n[lag] > n[lag - 1] && n[lag] >= n[lag + 1] && n[lag] > best * 0.94) {
                double a = n[lag - 1], b = n[lag], c = n[lag + 1];
                return rate / (lag + 0.5 * (a - c) / (a - 2 * b + c));
            }
        }
        return 0;
    }

    /** an engine without anything random in it */
    static SaxEngine engine(SaxBody body) {
        SaxEngine engine = new SaxEngine(RATE, body);
        engine.intonation = false;
        for (SaxParameter p : new SaxParameter[] {SaxParameter.HUMAN, SaxParameter.AIR, SaxParameter.REVERB, SaxParameter.KEY_NOISE}) {
            engine.setParameter(p, 0);
        }
        return engine;
    }

    /** a note held for a while, left channel */
    static float[] play(SaxEngine engine, int note, float breath, double seconds) {
        float[] l = new float[(int) (seconds * RATE)], r = new float[l.length];
        engine.setBreath(breath);
        engine.noteOn(note, 100);
        engine.render(l, r, 0, l.length);
        return l;
    }

    static double frequency(int note) {
        return 440 * Math.pow(2, (note - 69) / 12d);
    }

    /** breath of a tuning level. the lowest is where the reed only just speaks */
    static float breath(int level) {
        return Math.max(0.06f, level / (SaxBody.LEVELS - 1f));
    }

    private static double rms(float[] x, double from) {
        double sum = 0;
        int start = (int) (from * RATE);
        for (int i = start; i < x.length; i++) {
            sum += x[i] * x[i];
        }
        return Math.sqrt(sum / (x.length - start));
    }

    /**
     * Finds the pressure each note speaks at. high notes need more, and on a controller that
     * would be a dead zone at the bottom of the sensor.
     */
    static void findThresholds(SaxBody body) {
        IntStream.range(0, SaxBody.NOTES).parallel().forEach(n -> {
            // upwards, and not by bisection: with far too much air the reed is blown shut and silent again
            float pressure = 0.32f;
            for (; pressure < 1.1f; pressure += 0.02f) {
                body.threshold[n] = pressure;
                SaxEngine engine = engine(body);
                play(engine, body.type.lowest + n, 0.05f, 0.6);
                // the swing of the reed over some periods
                double min = 9, max = -9;
                float[] one = new float[1], other = new float[1];
                for (int k = 0; k < RATE / 50; k++) {
                    engine.render(one, other, 0, 1);
                    min = Math.min(min, engine.opening());
                    max = Math.max(max, engine.opening());
                }
                if (max - min > 0.12) {
                    break;
                }
            }
            body.threshold[n] = pressure;
        });
        // neighbours should feel alike
        float[] raw = body.threshold.clone();
        for (int n = 1; n < SaxBody.NOTES - 1; n++) {
            body.threshold[n] = Math.max(raw[n], (raw[n - 1] + raw[n + 1]) / 2);
        }
    }

    private static final float[] TRIALS = {0.12f, 0.2f, 0.3f, 0.45f, 0.6f, 0.75f, 0.9f, 1};

    /** whether a note stays in its register, soft and loud, and starts in time */
    private static boolean speaks(SaxBody body, int note) {
        double f = frequency(note);
        for (float breath : TRIALS) {
            float[] x = play(engine(body), note, breath, 0.55);
            double heard = pitch(x, (int) (0.3 * RATE), (int) (0.24 * RATE), RATE, f * 0.4, f * 2.8);
            if (heard < f * 0.95 || heard > f * 1.055) {
                return false;
            }
            if (breath > 0.5) {
                double early = 0;
                for (int i = (int) (0.10 * RATE); i < 0.14 * RATE; i++) {
                    early += x[i] * x[i];
                }
                if (Math.sqrt(early / (0.04 * RATE)) < rms(x, 0.35) * 0.4) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Finds the least help from the throat each note can do with. */
    static void findVoicing(SaxBody body) {
        IntStream.range(0, SaxBody.NOTES).parallel().forEach(n -> {
            int steps = 12;
            int run = 0, found = -1, longest = 0;
            // the first place with some room to both sides
            for (int i = 0; i <= steps && run < 3; i++) {
                body.voicing[n] = (float) i / steps;
                run = speaks(body, body.type.lowest + n) ? run + 1 : 0;
                if (run > longest) {
                    longest = run;
                    found = i - run / 2;
                }
            }
            // and a bit more, for embouchures other than this one
            body.voicing[n] = found < 0 ? 1 : Math.min(1, (float) found / steps + 0.12f);
        });
    }

    /** Evens out most of the loudness between the notes, some of it belongs to the instrument. */
    static void balance(SaxBody body) {
        double[] db = new double[SaxBody.NOTES];
        Arrays.fill(body.gain, 1);
        IntStream.range(0, SaxBody.NOTES).parallel().forEach(n -> {
            db[n] = 0;
            for (float breath : new float[] {0.7f, 0.9f}) {
                db[n] += 10 * Math.log10(rms(play(engine(body), body.type.lowest + n, breath, 0.6), 0.35) + 1e-9);
            }
        });
        for (int n = 0; n < SaxBody.NOTES; n++) {
            double lift = (-13 - db[n]) * 0.85;
            body.gain[n] = (float) Math.pow(10, Math.clamp(lift, -16, 16) / 20);
        }
    }

    /** @return the worst deviation left, in cents */
    static double tune(SaxBody body, int rounds) {
        double[] worst = new double[SaxBody.NOTES];
        IntStream.range(0, SaxBody.NOTES).parallel().forEach(n -> {
            int note = body.type.lowest + n;
            double f = frequency(note);
            for (int round = 0; round < rounds; round++) {
                double[] ratio = new double[SaxBody.LEVELS];
                for (int level = 0; level < SaxBody.LEVELS; level++) {
                    float[] x = play(engine(body), note, breath(level), 0.6);
                    double heard = pitch(x, (int) (0.35 * RATE), (int) (0.25 * RATE), RATE, f * 0.4, f * 2.8);
                    // another resonance spoke, there is nothing to learn from that
                    ratio[level] = heard > f * 0.8 && heard < f * 1.25 ? f / heard : 0;
                }
                worst[n] = 0;
                double known = Arrays.stream(ratio).filter(v -> v != 0).findFirst().orElse(1);
                for (int level = 0; level < SaxBody.LEVELS; level++) {
                    known = ratio[level] != 0 ? ratio[level] : known;
                    worst[n] = Math.max(worst[n], Math.abs(1200 * Math.log(known) / Math.log(2)));
                    body.tuning[n][level] *= (float) known;
                }
            }
        });
        return Arrays.stream(worst).max().orElseThrow();
    }

    /** all of it. @return the worst deviation left, in cents */
    static double learn(SaxBody body) {
        findThresholds(body);
        tune(body, 2);
        // each depends on the other
        for (int i = 0; i < 2; i++) {
            findVoicing(body);
            findThresholds(body);
            tune(body, 2);
        }
        double worst = tune(body, 4);
        balance(body);
        return worst;
    }

    public static void main(String[] args) throws IOException {
        Path directory = Path.of(args[0]);
        Files.createDirectories(directory);
        for (SaxType type : args.length > 1 ? new SaxType[] {SaxType.valueOf(args[1])} : SaxType.values()) {
            SaxMaker maker = new SaxMaker(type);
            System.out.println(maker);
            SaxBody body = new SaxBody(maker, type);
            double worst = learn(body);
            System.out.printf("%s: last correction %.1f cents, voicing %s%n", type, worst, Arrays.toString(body.voicing));
            try (OutputStream os = Files.newOutputStream(directory.resolve(type.resource()))) {
                body.write(os);
            }
        }
    }
}
