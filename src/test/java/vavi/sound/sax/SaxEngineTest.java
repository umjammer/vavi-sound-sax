/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * SaxEngineTest. what a player would complain about.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
class SaxEngineTest {

    private static final int RATE = SaxTuner.RATE;

    private static double cents(float[] x, double from, double seconds, int note) {
        double f = SaxTuner.frequency(note);
        double heard = SaxTuner.pitch(x, (int) (from * RATE), (int) (seconds * RATE), RATE, f * 0.4, f * 2.8);
        return heard == 0 ? 9999 : 1200 * Math.log(heard / f) / Math.log(2);
    }

    private static double db(float[] x, double from, double to) {
        double sum = 0;
        for (int i = (int) (from * RATE); i < to * RATE; i++) {
            sum += x[i] * x[i];
        }
        return 10 * Math.log10(sum / ((to - from) * RATE) + 1e-15);
    }

    /** nothing random, but a player with ears */
    private static SaxEngine engine(SaxBody body) {
        SaxEngine engine = SaxTuner.engine(body);
        engine.intonation = true;
        return engine;
    }

    /** ratio of slope to size, a measure of brightness in Hz */
    private static double brightness(float[] x, double from) {
        double slope = 0, size = 1e-20;
        for (int i = (int) (from * RATE) + 1; i < x.length; i++) {
            slope += Math.pow(x[i] - x[i - 1], 2);
            size += x[i] * x[i];
        }
        return Math.sqrt(slope / size) * RATE / 2 / Math.PI;
    }

    @ParameterizedTest
    @EnumSource(SaxType.class)
    void everyNoteIsInTuneAtAnyLoudness(SaxType type) {
        SaxBody body = SaxBody.of(type);
        List<String> wrong = IntStream.range(0, 40).parallel().boxed().flatMap(i -> Stream.of(0.15f, 0.4f, 0.7f, 1f).map(breath -> {
            int note = type.lowest + i;
            float[] x = SaxTuner.play(engine(body), note, breath, 1);
            // the big horns take half a second to settle on their lowest notes
            double early = cents(x, 0.3, 0.24, note), settled = cents(x, 0.75, 0.24, note);
            return Math.abs(early) > 30 || Math.abs(settled) > 12
                    ? "%d at %.2f: %.0f, %.0f".formatted(note, breath, early, settled) : null;
        })).filter(s -> s != null).toList();
        assertTrue(wrong.isEmpty(), type + " " + wrong);
    }

    @ParameterizedTest
    @EnumSource(SaxType.class)
    void slursArrive(SaxType type) {
        SaxBody body = SaxBody.of(type);
        List<String> wrong = IntStream.range(0, 34).parallel().boxed().flatMap(i -> Stream.of(-12, -7, -4, -2, -1, 1, 2, 4, 7, 12)
                .filter(d -> i + d >= 0 && i + d < 34).map(d -> {
            int a = type.lowest + i, b = a + d;
            SaxEngine engine = engine(body);
            SaxTuner.play(engine, a, 0.5f, 0.3);
            float[] l = new float[(int) (0.35 * RATE)], r = new float[l.length];
            engine.noteOn(b, 100);
            engine.noteOff(a);
            engine.render(l, r, 0, l.length);
            double cents = cents(l, 0.15, 0.19, b);
            return Math.abs(cents) > 40 ? "%d > %d: %.0f".formatted(a, b, cents) : null;
        })).filter(s -> s != null).toList();
        assertTrue(wrong.isEmpty(), type + " " + wrong);
    }

    @Test
    void presetsStayInTheirRegister() {
        List<String> wrong = SaxPreset.ALL.parallelStream().flatMap(preset -> IntStream.range(0, 33).boxed()
                .flatMap(i -> Stream.of(0.3f, 0.9f).map(breath -> {
            SaxEngine engine = new SaxEngine(RATE, SaxBody.of(preset.type()));
            preset.apply(engine);
            for (SaxParameter p : new SaxParameter[] {SaxParameter.VIBRATO_DEPTH, SaxParameter.GROWL, SaxParameter.AUTO_GROWL, SaxParameter.REVERB}) {
                engine.setParameter(p, 0);
            }
            int note = preset.type().lowest + i;
            double cents = cents(SaxTuner.play(engine, note, breath, 0.7), 0.45, 0.24, note);
            return Math.abs(cents) > 75 ? "%s %d at %.1f: %.0f".formatted(preset, note, breath, cents) : null;
        }))).filter(s -> s != null).toList();
        assertTrue(wrong.isEmpty(), wrong.toString());
    }

    @Test
    void breathMakesItLouderAndBrighter() {
        SaxBody body = SaxBody.of(SaxType.ALTO);
        for (int note : new int[] {53, 60, 67, 74}) {
            float[] soft = SaxTuner.play(engine(body), note, 0.15f, 0.8);
            float[] loud = SaxTuner.play(engine(body), note, 1, 0.8);
            assertTrue(db(loud, 0.4, 0.8) - db(soft, 0.4, 0.8) > 15, "dynamics of " + note);
            assertTrue(brightness(loud, 0.4) > brightness(soft, 0.4) * 1.2, "brightness of " + note);
        }
    }

    @Test
    void attackIsQuick() {
        SaxBody body = SaxBody.of(SaxType.ALTO);
        for (int note = 58; note < 80; note++) {
            float[] x = SaxTuner.play(engine(body), note, 0.8f, 0.6);
            assertTrue(db(x, 0.05, 0.08) > db(x, 0.4, 0.6) - 9, "attack of " + note);
        }
    }

    @Test
    void silentWithoutBreathAndAfterTheNote() {
        SaxEngine engine = new SaxEngine(RATE, SaxBody.of(SaxType.ALTO));
        engine.setParameter(SaxParameter.KEY_NOISE, 0);
        engine.setParameter(SaxParameter.REVERB, 0);
        assertTrue(db(SaxTuner.play(engine, 60, 0, 0.5), 0.2, 0.5) < -90);
        SaxTuner.play(engine, 60, 0.8f, 0.5);
        engine.noteOff(60);
        float[] l = new float[RATE], r = new float[RATE];
        engine.render(l, r, 0, RATE);
        assertTrue(db(l, 0.5, 1) < -80, "rings on: " + db(l, 0.5, 1));
        assertEquals(-1, engine.getNote());
    }

    @Test
    void bendAndBite() {
        SaxBody body = SaxBody.of(SaxType.ALTO);
        SaxEngine engine = engine(body);
        engine.setPitchBend(-2);
        assertEquals(-200, cents(SaxTuner.play(engine, 67, 0.6f, 0.7), 0.4, 0.25, 67), 15);
        engine = engine(body);
        engine.setParameter(SaxParameter.BITE, 1);
        assertEquals(40, cents(SaxTuner.play(engine, 67, 0.6f, 0.7), 0.4, 0.25, 67), 20);
    }

    @Test
    void overtones() {
        for (int over = 1; over <= 3; over++) {
            SaxEngine engine = engine(SaxBody.of(SaxType.ALTO));
            engine.setParameter(SaxParameter.OVERTONE, over / 3f);
            float[] x = SaxTuner.play(engine, 51, 0.6f, 0.8);
            double heard = SaxTuner.pitch(x, 20000, 15000, RATE, 100, 1200);
            assertEquals(over + 1, heard / SaxTuner.frequency(51), 0.15);
        }
    }

    /** whatever anybody does to the knobs, there is no way to blow it up */
    @Test
    void survivesAnything() {
        IntStream.range(0, 64).parallel().forEach(seed -> {
            java.util.Random random = new java.util.Random(seed);
            SaxEngine engine = new SaxEngine(RATE, SaxBody.of(SaxType.values()[seed % 4]));
            float[] l = new float[480], r = new float[480];
            for (int i = 0; i < 300; i++) {
                java.util.Arrays.fill(l, 0);
                java.util.Arrays.fill(r, 0);
                switch (random.nextInt(6)) {
                    case 0 -> engine.noteOn(random.nextInt(128), 1 + random.nextInt(127));
                    case 1 -> engine.noteOff(engine.getNote() < 0 ? 0 : engine.getNote());
                    case 2 -> engine.setPitchBend(random.nextFloat() * 24 - 12);
                    case 3 -> engine.setBody(SaxBody.of(SaxType.values()[random.nextInt(4)]));
                    default -> engine.setParameter(SaxParameter.values()[random.nextInt(SaxParameter.values().length)], random.nextFloat());
                }
                engine.setBreath(random.nextFloat());
                engine.render(l, r, 0, l.length);
                for (float v : l) {
                    assertTrue(Math.abs(v) < 32, "seed " + seed + " step " + i + ": " + v);
                }
            }
            // and afterwards it is the same instrument again
            engine.allNotesOff();
            engine.setPitchBend(0);
            SaxPreset.of(1).apply(engine);
            engine.setParameter(SaxParameter.HUMAN, 0);
            engine.render(new float[RATE], new float[RATE], 0, RATE);
            float[] x = SaxTuner.play(engine, 65, 0.6f, 0.8);
            assertEquals(0, cents(x, 0.5, 0.25, 65), 10, "seed " + seed);
            assertEquals(-17, db(x, 0.5, 0.8), 5, "seed " + seed);
        });
    }

    @Test
    void fasterThanRealTime() {
        SaxEngine engine = engine(SaxBody.of(SaxType.BARITONE));
        SaxTuner.play(engine, 50, 0.7f, 4);
        long start = System.nanoTime();
        engine.render(new float[RATE], new float[RATE], 0, RATE);
        double load = (System.nanoTime() - start) / 1e9;
System.err.printf("one voice takes %.1f%% of a core%n", load * 100);
        assertTrue(load < 0.5, "load " + load);
    }
}
