/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;

import java.util.Arrays;


/**
 * Room. a small hall around the player, an eight line feedback delay network.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
final class Room {

    private static final double[] LENGTHS = {0.0297, 0.0371, 0.0411, 0.0437, 0.0533, 0.0617, 0.0683, 0.0797};
    private static final double DECAY = 1.5;

    private final float[][] lines = new float[LENGTHS.length][];
    private final int[] at = new int[LENGTHS.length];
    private final float[] feedback = new float[LENGTHS.length];
    private final float[] damp = new float[LENGTHS.length];
    private final float[] tap = new float[LENGTHS.length];
    private final float[] early;
    private int earlyAt;
    private final int earlyL, earlyR, before;
    private final float smooth;
    private float lowCut;
    private float level;

    /** the last output */
    float left, right;

    Room(float sampleRate) {
        for (int i = 0; i < LENGTHS.length; i++) {
            lines[i] = new float[(int) (LENGTHS[i] * sampleRate) | 1];
            feedback[i] = (float) Math.pow(10, -3 * LENGTHS[i] / DECAY);
        }
        early = new float[(int) (0.05 * sampleRate)];
        earlyL = (int) (0.0113 * sampleRate);
        earlyR = (int) (0.0171 * sampleRate);
        before = (int) (0.021 * sampleRate);
        smooth = (float) (1 - Math.exp(-2 * Math.PI * 5200 / sampleRate));
    }

    void setLevel(float level) {
        this.level = level;
    }

    void clear() {
        for (float[] line : lines) {
            Arrays.fill(line, 0);
        }
        Arrays.fill(early, 0);
        Arrays.fill(damp, 0);
        lowCut = 0;
    }

    private float delayed(int samples) {
        int i = earlyAt - samples;
        return early[i < 0 ? i + early.length : i];
    }

    void process(float l, float r) {
        float mono = (l + r) * 0.5f;
        lowCut += (mono - lowCut) * 0.012f;
        early[earlyAt] = mono - lowCut;
        float in = delayed(before) * 0.35f;
        float sum = 0;
        for (int i = 0; i < lines.length; i++) {
            damp[i] += (lines[i][at[i]] - damp[i]) * smooth;
            tap[i] = damp[i] * feedback[i];
            sum += tap[i];
        }
        sum *= 2f / lines.length; // Householder
        for (int i = 0; i < lines.length; i++) {
            lines[i][at[i]] = in + tap[i] - sum + 1e-18f;
            at[i] = at[i] + 1 == lines[i].length ? 0 : at[i] + 1;
        }
        float wetL = delayed(earlyL) * 0.35f + tap[0] - tap[2] + tap[4] - tap[6];
        float wetR = delayed(earlyR) * 0.35f + tap[1] - tap[3] + tap[5] - tap[7];
        earlyAt = earlyAt + 1 == early.length ? 0 : earlyAt + 1;
        left = l + wetL * level;
        right = r + wetR * level;
    }
}
