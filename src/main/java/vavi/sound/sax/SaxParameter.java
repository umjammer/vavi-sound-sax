/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;


/**
 * SaxParameter. everything a player, or the technician before the concert, can do to the sound.
 * all of them run over 0 .. 1, and all of them may be moved while a note sounds.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
public enum SaxParameter {

    /** jaw pressure on top of the embouchure: pitch up, a smaller and darker reed opening. the bite sensor */
    BITE("Bite", 1, 0),
    /** portamento time, 0 .. 1 s: the fingers slide over the keys */
    GLIDE("Glide", 5, 0),
    /** how open the embouchure is, from pinched to loose and loud */
    EMBOUCHURE("Embouchure", 16, 0.5f),
    /** reed and mouthpiece facing: soft and buzzy .. hard and round */
    REED("Reed", 17, 0.45f),
    /** lip further over the reed: high partials vanish, air appears. low notes above all */
    SUBTONE("Subtone", 18, 0),
    /** singing into the horn while playing */
    GROWL("Growl", 19, 0),
    /** rolled r */
    FLUTTER("Flutter", 20, 0),
    /** the turbulence in the reed channel */
    AIR("Air", 21, 0.4f),
    /** resonance of mouth and throat, dark "oh" .. bright "ee" */
    THROAT("Throat", 22, 0.4f),
    /** how strongly that resonance takes part */
    THROAT_DEPTH("Throat depth", 23, 0.35f),
    /** overtones: the throat picks a higher resonance of the same fingering, 0, 1, 2, 3 above */
    OVERTONE("Overtone", 24, 0),
    /** splits the note: the octave vent opened where it does not belong */
    MULTIPHONIC("Multiphonic", 25, 0),
    /** tongue on the attack: breath attack .. hard "ta" */
    TONGUE("Tongue", 26, 0.5f),
    /** slap tongue: the reed is sucked off the mouthpiece */
    SLAP("Slap", 27, 0),
    /** notes start flat and are lipped up */
    SCOOP("Scoop", 28, 0),
    /** pads and keys heard */
    KEY_NOISE("Key noise", 29, 0.3f),
    /** time the pads take to close, 3 .. 60 ms */
    LEGATO("Legato", 30, 0.15f),
    /** small involuntary movements of breath and lip */
    HUMAN("Human", 31, 0.4f),
    /** growl by itself when blown over this hard, 0 is never */
    AUTO_GROWL("Auto growl", 85, 0),
    /** subtone by itself when blown softly in the low register */
    AUTO_SUBTONE("Auto subtone", 86, 0.3f),
    /** brightness of the microphone */
    TONE("Tone", 74, 0.5f),
    /** vibrato by the jaw, 3 .. 8 Hz */
    VIBRATO_RATE("Vibrato rate", 76, 0.45f),
    /** depth of the vibrato */
    VIBRATO_DEPTH("Vibrato depth", 77, 0),
    /** a held note starts to vibrate after this, 0 .. 1.5 s */
    VIBRATO_DELAY("Vibrato delay", 78, 0.2f),
    /** room */
    REVERB("Reverb", 91, 0.25f);

    /** name on the panel */
    public final String label;
    /** MIDI controller it listens to unless told otherwise */
    public final int controller;
    /** value before a preset or a player says otherwise */
    public final float initial;

    SaxParameter(String label, int controller, float initial) {
        this.label = label;
        this.controller = controller;
        this.initial = initial;
    }
}
