/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;

import java.util.List;

import org.junit.jupiter.api.Test;
import vavi.sound.sax.Bore.Cone;
import vavi.sound.sax.Bore.Mode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * BoreTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
class BoreTest {

    /** a cylinder closed at one end has the odd harmonics of c / 4L */
    @Test
    void cylinder() {
        double length = 0.5, radius = 0.008;
        Bore bore = new Bore(List.of(new Cone(0, radius, length, radius)), List.of());
        double f = Bore.C / 4 / (length + 0.6133 * radius);
        List<Mode> modes = bore.modes(4, 2000);
        for (int i = 0; i < 4; i++) {
            assertEquals(f * (2 * i + 1), modes.get(i).frequency(), f * (2 * i + 1) * 0.02);
        }
    }

    /** the resonances add up to the impedance they were taken from */
    @Test
    void sumOfModesIsTheImpedance() {
        Bore bore = new SaxMaker(SaxType.ALTO).bore(5, false);
        List<Mode> modes = bore.modes(SaxBody.MODES, 16000);
        double error = 0, all = 0;
        for (double f = 80; f < 4000; f += 9) {
            Complex s = new Complex(0, 2 * Math.PI * f);
            Complex sum = Complex.ZERO;
            for (Mode m : modes) {
                sum = sum.add(m.input().div(s.sub(m.pole())))
                        .add(new Complex(m.input().re(), -m.input().im())
                                .div(s.sub(new Complex(m.pole().re(), -m.pole().im()))));
            }
            Complex z = bore.impedance(f);
            error += Math.pow(z.sub(sum).abs(), 2);
            all += Math.pow(z.abs(), 2);
        }
        assertTrue(Math.sqrt(error / all) < 0.12, "error " + Math.sqrt(error / all));
    }

    /** every hole shortens the tube by a semitone */
    @Test
    void holesAreInTune() {
        SaxMaker maker = new SaxMaker(SaxType.TENOR);
        for (int key = 0; key < 12; key++) {
            double f = maker.bore(key, false).modes(SaxBody.MODES, 3000).getFirst().frequency();
            assertEquals(maker.frequency(key), f, maker.frequency(key) * 0.04, "key " + key);
        }
    }
}
