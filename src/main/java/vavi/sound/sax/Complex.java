/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;


/**
 * Complex. just enough complex arithmetic for {@link Bore}, never used while sounding.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
record Complex(double re, double im) {

    static final Complex ZERO = new Complex(0, 0);
    static final Complex ONE = new Complex(1, 0);

    Complex add(Complex o) {
        return new Complex(re + o.re, im + o.im);
    }

    Complex add(double o) {
        return new Complex(re + o, im);
    }

    Complex sub(Complex o) {
        return new Complex(re - o.re, im - o.im);
    }

    Complex mul(Complex o) {
        return new Complex(re * o.re - im * o.im, re * o.im + im * o.re);
    }

    Complex mul(double o) {
        return new Complex(re * o, im * o);
    }

    Complex div(Complex o) {
        double d = o.re * o.re + o.im * o.im;
        return new Complex((re * o.re + im * o.im) / d, (im * o.re - re * o.im) / d);
    }

    Complex inv() {
        return ONE.div(this);
    }

    double abs() {
        return Math.hypot(re, im);
    }

    Complex sqrt() {
        double r = abs();
        double a = Math.sqrt((r + Math.abs(re)) / 2);
        if (a == 0) {
            return ZERO;
        }
        return re >= 0 ? new Complex(a, im / (2 * a)) : new Complex(Math.abs(im) / (2 * a), Math.copySign(a, im));
    }

    Complex exp() {
        double e = Math.exp(re);
        return new Complex(e * Math.cos(im), e * Math.sin(im));
    }

    Complex sinh() {
        return exp().sub(mul(-1).exp()).mul(0.5);
    }

    Complex cosh() {
        return exp().add(mul(-1).exp()).mul(0.5);
    }

    Complex tanh() {
        return sinh().div(cosh());
    }
}
