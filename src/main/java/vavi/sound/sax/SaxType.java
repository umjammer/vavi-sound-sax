/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;


/**
 * SaxType. the measures of the four common saxophones.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
public enum SaxType {

    /** B flat */
    SOPRANO(56, 4.7, 1.75, 6.2, 46, 9),
    /** E flat */
    ALTO(49, 6.2, 1.55, 8.0, 61, 12),
    /** B flat */
    TENOR(44, 6.4, 1.40, 8.8, 76, 14),
    /** E flat, down to the low A key */
    BARITONE(36, 7.4, 1.15, 10.0, 90, 17);

    /** the MIDI note everything closed gives, at concert pitch */
    public final int lowest;
    /** radius of the open end of the neck [m] */
    final double neck;
    /** half angle of the cone [deg] */
    final double taper;
    /** radius of the mouthpiece chamber [m] */
    final double chamber;
    /** radius of the rim of the bell [m] */
    final double bell;
    /** the air the reed displaces and the lag of the player's reed, as a length of the mouthpiece [m] */
    final double reedLength;
    /** tone hole over bore radius */
    final double holes = 0.62;

    SaxType(int lowest, double neck, double taper, double chamber, double bell, double reedLength) {
        this.lowest = lowest;
        this.neck = neck / 1000;
        this.taper = taper;
        this.chamber = chamber / 1000;
        this.bell = bell / 1000;
        this.reedLength = reedLength / 1000;
    }

    /** the name of the resource {@link SaxBody} is kept in */
    String resource() {
        return name().toLowerCase() + ".sax";
    }
}
