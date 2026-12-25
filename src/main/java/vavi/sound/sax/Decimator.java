/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;


/**
 * Decimator. half band filter from twice the rate down to the rate.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
final class Decimator {

    private static final int TAPS = 47;
    private static final float[] h = new float[TAPS];

    static {
        double sum = 0;
        double[] d = new double[TAPS];
        for (int i = 0; i < TAPS; i++) {
            double x = i - (TAPS - 1) / 2d;
            double sinc = x == 0 ? 0.5 : Math.sin(Math.PI * x * 0.5) / (Math.PI * x);
            double t = 2 * Math.PI * (i + 1) / (TAPS + 1);
            d[i] = sinc * (0.42 - 0.5 * Math.cos(t) + 0.08 * Math.cos(2 * t));
            sum += d[i];
        }
        for (int i = 0; i < TAPS; i++) {
            h[i] = (float) (d[i] / sum);
        }
    }

    /** written twice, so that a window never wraps */
    private final float[] line = new float[TAPS * 2];
    private int at;

    /** @return the filtered sample if wanted, or 0 */
    float push(float x, boolean wanted) {
        line[at] = x;
        line[at + TAPS] = x;
        at = at + 1 == TAPS ? 0 : at + 1;
        if (!wanted) {
            return 0;
        }
        float sum = 0;
        for (int i = 0; i < TAPS; i++) {
            sum += h[i] * line[at + i];
        }
        return sum;
    }
}
