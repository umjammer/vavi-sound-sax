/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;

import java.util.ArrayList;
import java.util.List;

import vavi.sound.sax.Bore.Cone;
import vavi.sound.sax.Bore.Hole;
import vavi.sound.sax.Bore.Mode;


/**
 * SaxMaker. the workshop: turns a cone, a bell and a mouthpiece into an instrument.
 * <p>
 * it works the way a maker does. the body is cut to length until the lowest note is in tune
 * with everything closed, then the holes are drilled one by one from the bell upwards, each
 * where it makes the next semitone with all the ones below it standing open. two octave vents
 * go in near the pressure node of the second mode. so the open hole lattice, its cutoff
 * frequency and the way the timbre changes along the range come out by themselves.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
final class SaxMaker {

    /** fingerings without the octave key, low B flat up to the palm key F sharp */
    static final int KEYS = 21;

    private final SaxType type;
    /** missing tip of the cone */
    private final double apex;
    private final double taper;
    private final double mouthpiece;
    /** where the bell ends */
    private double end;
    private final List<Hole> holes = new ArrayList<>();

    SaxMaker(SaxType type) {
        this.type = type;
        this.taper = Math.tan(Math.toRadians(type.taper));
        this.apex = type.neck / taper;
        // the mouthpiece has to replace the volume of the tip that was cut off the cone, or the octaves
        // are not octaves. the give of the reed is part of that volume
        this.mouthpiece = type.neck * type.neck * apex / 3 / (type.chamber * type.chamber) - type.reedLength;
        make();
    }

    /** frequency of fingering {@code key}, in the lower register */
    double frequency(int key) {
        return SaxTuner.frequency(type.lowest + key);
    }

    private List<Cone> body(double end) {
        List<Cone> cones = new ArrayList<>();
        cones.add(new Cone(0, type.chamber, mouthpiece, type.chamber));
        double bell = mouthpiece + (end - mouthpiece) * 0.86;
        cones.add(new Cone(mouthpiece, type.neck, bell, type.neck + (bell - mouthpiece) * taper));
        int n = 7;
        double straight = type.neck + (bell - mouthpiece) * taper;
        double x = bell, r = straight;
        for (int i = 1; i <= n; i++) {
            double t = (double) i / n;
            double x2 = bell + (end - bell) * t;
            double r2 = straight + (x2 - bell) * taper;
            r2 += (type.bell - straight - (end - bell) * taper) * t * t * t;
            cones.add(new Cone(x, r, x2, r2));
            x = x2;
            r = r2;
        }
        return cones;
    }

    /** what the hole is tuned by: both registers, but the palm keys only ever play the second */
    private double tuning(Bore bore, int key) {
        double weight = Math.clamp((key - 11) / 5d, 0, 1) * 0.5 + 0.5;
        double f = frequency(key);
        double second = bore.peak(f * 2) / 2;
        return weight == 1 ? second : bore.peak(f) * (1 - weight) + second * weight;
    }

    private Hole hole(double x, boolean open) {
        double bore = type.neck + (x - mouthpiece) * taper;
        return new Hole(x, bore * type.holes, 0.0025 + bore * 0.12, open);
    }

    private void make() {
        for (int pass = 0; pass < 2; pass++) {
            List<Hole> closed = new ArrayList<>();
            holes.forEach(h -> closed.add(hole(h.x(), false)));
            double lo = Bore.C / 2 / frequency(0) * 0.6, hi = Bore.C / 2 / frequency(0);
            for (int i = 0; i < 22; i++) {
                double mid = (lo + hi) / 2;
                if (tuning(new Bore(body(mid), closed), 0) > frequency(0)) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            end = (lo + hi) / 2;
            List<Hole> drilled = new ArrayList<>();
            for (int key = 1; key < KEYS; key++) {
                double f = frequency(key);
                double below = drilled.isEmpty() ? end * 0.93 : drilled.getLast().x() - 0.001;
                lo = Math.max(mouthpiece + 0.004, below - (Bore.C / 2 / f) * 0.25);
                hi = below;
                for (int i = 0; i < 18; i++) {
                    double mid = (lo + hi) / 2;
                    List<Hole> all = new ArrayList<>(drilled);
                    all.add(hole(mid, true));
                    for (int above = key; above < closed.size(); above++) {
                        if (closed.get(above).x() < mid) {
                            all.add(closed.get(above));
                        }
                    }
                    if (tuning(new Bore(body(end), all), key) > f) {
                        lo = mid;
                    } else {
                        hi = mid;
                    }
                }
                drilled.add(hole((lo + hi) / 2, true));
            }
            holes.clear();
            holes.addAll(drilled);
        }
    }

    /** the instrument with the lowest {@code key} holes open */
    Bore bore(int key, boolean octave) {
        List<Hole> all = new ArrayList<>();
        for (int i = 0; i < holes.size(); i++) {
            all.add(hole(holes.get(i).x(), i < key));
        }
        if (octave) {
            // the lower vent up to G sharp, the one on the neck from A upwards
            double wave = Bore.C / 2 / frequency(key <= 10 ? 7 : 15);
            double x = Math.max(mouthpiece + 0.01, wave / 2 - apex + mouthpiece);
            all.add(new Hole(x, type.neck * 0.26, 0.004 + type.neck * 0.3, true));
        }
        return new Bore(body(end), all);
    }

    List<Mode> modes(int key, boolean octave) {
        return bore(key, octave).modes(SaxBody.MODES, 16000);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("%s: mouthpiece %.1f mm, apex %.1f mm, length %.1f mm, holes"
                .formatted(type, mouthpiece * 1000, apex * 1000, end * 1000));
        holes.forEach(h -> sb.append(" %.0f/%.1f".formatted(h.x() * 1000, h.radius() * 1000)));
        return sb.toString();
    }
}
