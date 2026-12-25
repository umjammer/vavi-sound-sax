/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.midi.sax;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;
import javax.sound.midi.MidiDevice;
import javax.sound.midi.spi.MidiDeviceProvider;


/**
 * SaxMidiDeviceProvider.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
public class SaxMidiDeviceProvider extends MidiDeviceProvider {

    /** */
    static final String version;

    static {
        try (InputStream is = SaxMidiDeviceProvider.class.getResourceAsStream("/META-INF/maven/vavi/vavi-sound-sax/pom.properties")) {
            if (is != null) {
                Properties props = new Properties();
                props.load(is);
                version = props.getProperty("version", "undefined in pom.properties");
            } else {
                version = System.getProperty("vavi.test.version", "undefined");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public MidiDevice.Info[] getDeviceInfo() {
        return new MidiDevice.Info[] {SaxSynthesizer.info};
    }

    @Override
    public MidiDevice getDevice(MidiDevice.Info info) throws IllegalArgumentException {
        if (info == SaxSynthesizer.info) {
            return new SaxSynthesizer();
        }
        throw new IllegalArgumentException(String.valueOf(info));
    }
}
