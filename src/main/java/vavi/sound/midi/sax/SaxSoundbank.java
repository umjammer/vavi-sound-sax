/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.midi.sax;

import javax.sound.midi.Instrument;
import javax.sound.midi.Patch;
import javax.sound.midi.Soundbank;
import javax.sound.midi.SoundbankResource;

import vavi.sound.sax.SaxPreset;


/**
 * SaxSoundbank. the presets, as MIDI wants to see them.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
final class SaxSoundbank implements Soundbank {

    /** */
    static final class SaxInstrument extends Instrument {

        private final SaxPreset preset;

        SaxInstrument(Soundbank soundbank, int program, SaxPreset preset) {
            super(soundbank, new Patch(0, program), preset.name(), SaxPreset.class);
            this.preset = preset;
        }

        @Override
        public Object getData() {
            return preset;
        }
    }

    private final Instrument[] instruments = new Instrument[SaxPreset.ALL.size()];

    SaxSoundbank() {
        for (int i = 0; i < instruments.length; i++) {
            instruments[i] = new SaxInstrument(this, i, SaxPreset.ALL.get(i));
        }
    }

    @Override
    public String getName() {
        return "Saxophones";
    }

    @Override
    public String getVersion() {
        return SaxMidiDeviceProvider.version;
    }

    @Override
    public String getVendor() {
        return "vavi";
    }

    @Override
    public String getDescription() {
        return "physically modelled saxophones";
    }

    @Override
    public SoundbankResource[] getResources() {
        return new SoundbankResource[0];
    }

    @Override
    public Instrument[] getInstruments() {
        return instruments.clone();
    }

    @Override
    public Instrument getInstrument(Patch patch) {
        for (Instrument instrument : instruments) {
            if (instrument.getPatch().getBank() == patch.getBank() && instrument.getPatch().getProgram() == patch.getProgram()) {
                return instrument;
            }
        }
        return null;
    }
}
