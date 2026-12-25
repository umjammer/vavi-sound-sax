/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;


/**
 * Bore. the air column of a saxophone with one fingering on it, as a transmission line.
 * <p>
 * mouthpiece, a chain of conical frusta with viscothermal losses, tone holes as shunt
 * impedances, and a flaring bell that radiates. everything is an analytic function of the
 * complex frequency {@code s}, so the resonances are found exactly, as the zeros of the
 * input flow, rather than fitted to a curve. each resonance comes with its residue towards
 * the reed (what the reed feels) and towards two microphones (what the audience hears).
 * <p>
 * offline only, see {@link SaxMaker}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
final class Bore {

    /** speed of sound in the warm and humid air of a played instrument [m/s] */
    static final double C = 347;
    /** density [kg/m3] */
    static final double RHO = 1.18;
    /** viscothermal loss: the wave number is s/c + K sqrt(s)/r, 3e-5 sqrt(f)/r Np/m */
    private static final double K = 3e-5 / Math.sqrt(Math.PI);

    /** a frustum of the bore. x is counted from the reed, metres. */
    record Cone(double x1, double r1, double x2, double r2) {

        double radius(double x) {
            return r1 + (r2 - r1) * (x - x1) / (x2 - x1);
        }
    }

    /** a hole in the wall. a closed one still adds the volume of its chimney. */
    record Hole(double x, double radius, double chimney, boolean open) {}

    /** a resonance: pole, residue of the input impedance, residues to the microphones */
    record Mode(Complex pole, Complex input, Complex left, Complex right) {

        double frequency() {
            return pole.im() / (2 * Math.PI);
        }

        /** height of the impedance peak */
        double strength() {
            return input.abs() / -pole.re();
        }
    }

    private final List<Cone> cones;
    private final List<Hole> holes;
    /** characteristic impedance at the reed, impedances are given relative to it */
    private final double zc;

    /** holes may come in any order */
    Bore(List<Cone> cones, List<Hole> holes) {
        this.holes = new ArrayList<>(holes);
        this.holes.sort(Comparator.comparingDouble(Hole::x));
        // cut the cones at the holes
        List<Cone> cut = new ArrayList<>();
        for (Cone cone : cones) {
            Cone rest = cone;
            for (Hole hole : this.holes) {
                if (hole.x > rest.x1 && hole.x < rest.x2) {
                    double r = rest.radius(hole.x);
                    cut.add(new Cone(rest.x1, rest.r1, hole.x, r));
                    rest = new Cone(hole.x, r, rest.x2, rest.r2);
                }
            }
            cut.add(rest);
        }
        this.cones = cut;
        this.zc = RHO * C / area(cones.getFirst().r1);
    }

    private static double area(double r) {
        return Math.PI * r * r;
    }

    private static Complex gamma(Complex s, double r) {
        return s.mul(1 / C).add(s.sqrt().mul(K / r));
    }

    /** a radiating opening, inertance and resistance in parallel: causal and passive at any s */
    private static Complex radiation(Complex s, double r) {
        Complex l = s.mul(0.6133 * r / C);
        return l.mul(1.504).div(l.add(1.504)).mul(RHO * C / area(r));
    }

    private static Complex shunt(Complex s, Hole hole) {
        double z = RHO * C / area(hole.radius);
        Complex t = gamma(s, hole.radius).mul(hole.chimney).tanh();
        if (!hole.open) {
            return t.inv().mul(z);
        }
        // the pad hangs over the hole and there is a correction on the inside as well
        Complex load = radiation(s, hole.radius).mul(1.3).add(s.mul(0.75 * hole.radius / C * z));
        Complex zl = load.mul(1 / z);
        return zl.add(t).div(Complex.ONE.add(zl.mul(t))).mul(z);
    }

    /** pressure and flow at the reed, and what arrives at the microphones, for one unit of flow out of the bell */
    private record State(Complex p, Complex u, Complex left, Complex right) {}

    private State solve(Complex s, boolean microphones) {
        Cone last = cones.getLast();
        Complex p = radiation(s, last.r2);
        Complex u = Complex.ONE;
        Complex left = Complex.ZERO, right = Complex.ZERO;
        double end = last.x2;
        if (microphones) {
            left = arrival(s, end, end, u, -1);
            right = arrival(s, end, end, u, 1);
        }
        int h = holes.size() - 1;
        for (int i = cones.size() - 1; i >= 0; i--) {
            Cone cone = cones.get(i);
            while (h >= 0 && holes.get(h).x >= cone.x2) {
                Hole hole = holes.get(h--);
                Complex out = p.div(shunt(s, hole));
                u = u.add(out);
                if (microphones && hole.open) {
                    left = left.add(arrival(s, hole.x, end, out, -1));
                    right = right.add(arrival(s, hole.x, end, out, 1));
                }
            }
            // frustum, from the wide end back to the narrow one
            double l = cone.x2 - cone.x1;
            Complex g = gamma(s, (cone.r1 + cone.r2) / 2);
            Complex gl = g.mul(l);
            Complex sh = gl.sinh(), ch = gl.cosh();
            double z = RHO * C / area(cone.r1);
            Complex a, b, c, d;
            if (Math.abs(cone.r2 - cone.r1) < 1e-9) {
                a = ch;
                b = sh.mul(z);
                c = sh.mul(1 / z);
                d = ch;
            } else {
                double x1 = cone.r1 * l / (cone.r2 - cone.r1);
                double q = cone.r2 / cone.r1;
                Complex gx = g.mul(x1).inv();
                Complex gx2 = gx.mul(gx);
                a = ch.mul(q).sub(sh.mul(gx));
                b = sh.mul(z / q);
                c = sh.mul(Complex.ZERO.sub(gx2).add(q)).add(gl.mul(gx2).mul(ch)).mul(1 / z);
                d = ch.add(sh.mul(gx)).mul(1 / q);
            }
            Complex p1 = a.mul(p).add(b.mul(u));
            u = c.mul(p).add(d.mul(u));
            p = p1;
        }
        return new State(p, u, left, right);
    }

    /**
     * What a source of flow on the instrument gives at a microphone: a monopole, so its
     * derivative, later and weaker the farther it is. the bell points up at the
     * microphones, half a metre away and a hand's breadth to either side.
     */
    private static Complex arrival(Complex s, double x, double end, Complex flow, int side) {
        double along = end - x;
        // the body runs away from the bell, and the holes lie on alternating sides of it
        double dx = 0.12 * side + 0.25 * along;
        double dy = 0.55 + 0.25 * along;
        double distance = Math.hypot(dx, dy);
        double delay = (distance - 0.55) / C;
        return flow.mul(s).mul(s.mul(-delay).exp()).mul(0.55 / distance);
    }

    /** input impedance relative to the characteristic one */
    Complex impedance(double frequency) {
        State state = solve(new Complex(0, 2 * Math.PI * frequency), false);
        return state.p.div(state.u).mul(1 / zc);
    }

    /** One zero of the input flow, by Newton's method, or null. */
    private Complex polish(Complex s) {
        double h = 1e-3;
        for (int i = 0; i < 40; i++) {
            Complex f = solve(s, false).u;
            Complex df = solve(s.add(h), false).u.sub(solve(s.add(-h), false).u).mul(0.5 / h);
            Complex step = f.div(df);
            double size = step.abs();
            if (!(size < 1e9)) {
                return null;
            }
            // a long step means a wrong direction as often as not
            s = s.sub(size > 400 ? step.mul(400 / size) : step);
            if (s.im() < 0 || s.re() > 0 || s.re() < -9000) {
                return null;
            }
            if (size < 1e-6 * s.abs()) {
                return s;
            }
        }
        return null;
    }

    /** the lowest {@code count} resonances, in order of frequency */
    List<Mode> modes(int count, double limit) {
        List<Complex> poles = new ArrayList<>();
        double length = cones.getLast().x2;
        double step = Math.PI * C / length / 5;
        for (double w = 2 * Math.PI * 40; w < 2 * Math.PI * limit; w += step) {
            for (double sigma : new double[] {60, 400, 1100, 2400}) {
                Complex s = polish(new Complex(-sigma, w));
                if (s != null && s.im() > 2 * Math.PI * 40
                        && poles.stream().noneMatch(o -> o.sub(s).abs() < 1)) {
                    poles.add(s);
                }
            }
        }
        poles.sort(Comparator.comparingDouble(Complex::im));
        List<Mode> modes = new ArrayList<>();
        for (Complex s : poles) {
            double h = 1e-3;
            Complex du = solve(s.add(h), false).u.sub(solve(s.add(-h), false).u).mul(0.5 / h);
            State state = solve(s, true);
            modes.add(new Mode(s, state.p.div(du).mul(1 / zc), state.left.div(du), state.right.div(du)));
        }
        // the lattice below the first open holes has resonances of its own, the reed hears nothing of those
        double strongest = modes.stream().mapToDouble(Mode::strength).max().orElseThrow();
        modes.removeIf(m -> m.strength() < strongest * 0.003);
        return modes.subList(0, Math.min(count, modes.size()));
    }

    /** the frequency of the highest impedance peak around a frequency */
    double peak(double frequency) {
        double best = frequency, top = 0;
        double width = 1.012;
        for (double f = frequency * 0.72; f < frequency * 1.36; f *= width) {
            double z = impedance(f).abs();
            if (z > top) {
                top = z;
                best = f;
            }
        }
        double lo = best / width, hi = best * width;
        for (int i = 0; i < 24; i++) {
            double a = lo + (hi - lo) * 0.382, b = lo + (hi - lo) * 0.618;
            if (impedance(a).abs() > impedance(b).abs()) {
                hi = b;
            } else {
                lo = a;
            }
        }
        return (lo + hi) / 2;
    }
}
