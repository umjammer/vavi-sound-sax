/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sax;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static vavi.sound.sax.SaxParameter.AIR;
import static vavi.sound.sax.SaxParameter.AUTO_GROWL;
import static vavi.sound.sax.SaxParameter.AUTO_SUBTONE;
import static vavi.sound.sax.SaxParameter.EMBOUCHURE;
import static vavi.sound.sax.SaxParameter.GROWL;
import static vavi.sound.sax.SaxParameter.HUMAN;
import static vavi.sound.sax.SaxParameter.REED;
import static vavi.sound.sax.SaxParameter.REVERB;
import static vavi.sound.sax.SaxParameter.SCOOP;
import static vavi.sound.sax.SaxParameter.SLAP;
import static vavi.sound.sax.SaxParameter.SUBTONE;
import static vavi.sound.sax.SaxParameter.THROAT;
import static vavi.sound.sax.SaxParameter.THROAT_DEPTH;
import static vavi.sound.sax.SaxParameter.TONE;
import static vavi.sound.sax.SaxParameter.TONGUE;
import static vavi.sound.sax.SaxParameter.VIBRATO_DEPTH;


/**
 * SaxPreset. a saxophone, a mouthpiece and a way of playing.
 *
 * @param name what the panel and the soundbank call it
 * @param type the instrument
 * @param values what differs from {@link SaxParameter#initial}
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
public record SaxPreset(String name, SaxType type, Map<SaxParameter, Float> values) {

    public SaxPreset {
        values = Map.copyOf(values);
    }

    /** the presets in the order of their program numbers */
    public static final List<SaxPreset> ALL = List.of(
            of("Alto Jazz", SaxType.ALTO, TONE, .72, EMBOUCHURE, .62, REED, .4, THROAT_DEPTH, .45),
            of("Alto Classical", SaxType.ALTO, EMBOUCHURE, .5, REED, .45, AIR, .25, AUTO_SUBTONE, .1),
            of("Alto Funk", SaxType.ALTO, TONE, .85, EMBOUCHURE, .7, REED, .55, TONGUE, .8, THROAT, .65, THROAT_DEPTH, .6, AUTO_GROWL, .25),
            of("Alto Ballad", SaxType.ALTO, TONE, .6, EMBOUCHURE, .55, AIR, .65, AUTO_SUBTONE, .7, TONGUE, .25, SCOOP, .12, VIBRATO_DEPTH, .25, REVERB, .4),
            of("Tenor Jazz", SaxType.TENOR, TONE, .7, EMBOUCHURE, .62, REED, .4, AIR, .5, THROAT_DEPTH, .45),
            of("Tenor Subtone", SaxType.TENOR, TONE, .55, EMBOUCHURE, .6, AIR, .8, SUBTONE, .35, AUTO_SUBTONE, 1, TONGUE, .15, SCOOP, .15, VIBRATO_DEPTH, .3, REVERB, .4),
            of("Tenor Rock", SaxType.TENOR, TONE, .85, EMBOUCHURE, .75, REED, .55, GROWL, .3, AUTO_GROWL, .6, TONGUE, .8, THROAT, .6, THROAT_DEPTH, .6),
            of("Tenor Classical", SaxType.TENOR, AIR, .25, AUTO_SUBTONE, .1),
            of("Soprano Jazz", SaxType.SOPRANO, TONE, .62, EMBOUCHURE, .55, REVERB, .4),
            of("Soprano Classical", SaxType.SOPRANO, AIR, .25, AUTO_SUBTONE, 0),
            of("Baritone Jazz", SaxType.BARITONE, TONE, .8, EMBOUCHURE, .6, AIR, .5, THROAT_DEPTH, .5),
            of("Baritone Slap", SaxType.BARITONE, TONE, .85, EMBOUCHURE, .65, SLAP, .8, TONGUE, 1, HUMAN, .3));

    private static SaxPreset of(String name, SaxType type, Object... pairs) {
        Map<SaxParameter, Float> values = new EnumMap<>(SaxParameter.class);
        for (int i = 0; i < pairs.length; i += 2) {
            values.put((SaxParameter) pairs[i], ((Number) pairs[i + 1]).floatValue());
        }
        return new SaxPreset(name, type, values);
    }

    /**
     * Program numbers, and those of General MIDI for the four saxophones as well.
     *
     * @param program 0 .. 127, 0 when there is nothing
     */
    public static SaxPreset of(int program) {
        return switch (program) {
            case 64 -> ALL.get(8);
            case 65 -> ALL.get(0);
            case 66 -> ALL.get(4);
            case 67 -> ALL.get(10);
            default -> ALL.get(program >= 0 && program < ALL.size() ? program : 0);
        };
    }

    public float value(SaxParameter parameter) {
        return values.getOrDefault(parameter, parameter.initial);
    }

    /** Hands the instrument to a player. */
    public void apply(SaxEngine engine) {
        engine.setBody(SaxBody.of(type));
        for (SaxParameter parameter : SaxParameter.values()) {
            engine.setParameter(parameter, value(parameter));
        }
    }

    @Override
    public String toString() {
        return name;
    }
}
