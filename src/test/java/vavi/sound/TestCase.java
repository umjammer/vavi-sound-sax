/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiDevice;
import javax.sound.midi.MidiDevice.Info;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Synthesizer;
import javax.sound.midi.SysexMessage;
import javax.sound.midi.Transmitter;

import vavi.sound.midi.MidiUtil.MidiMatcher;
import vavi.util.Debug;
import vavi.util.StringUtil;
import vavi.util.properties.annotation.Property;
import vavi.util.properties.annotation.PropsEntity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static vavi.sound.midi.MidiUtil.getMidiDevice;


/**
 * TestCase.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
@PropsEntity(url = "file:local.properties")
class TestCase {

    static boolean localPropertiesExists() {
        return Files.exists(Paths.get("local.properties"));
    }

    static {
        System.setProperty("javax.sound.midi.Synthesizer", "#Sax MIDI Synthesizer");
//System.setProperty("javax.sound.sampled.SourceDataLine", "#WaveOut Mixer");
//System.setProperty("vavi.sound.sampled.misc.waveout", Path.of("tmp", "waveout.wav").toString());
    }

    @Property(name = "in.name")
    String inName;

    @Property(name = "in.vendor")
    String inVendor;

    @Property(name = "in.description")
    String inDescription;

    @BeforeEach
    void setup() throws Exception {
        if (localPropertiesExists()) {
            PropsEntity.Util.bind(this);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "vavi.test", matches = "ide")
    void test1() throws Exception {
        Info info = getMidiDevice(new MidiMatcher(inName, inVendor, inDescription, null), true);
        MidiDevice device =  MidiSystem.getMidiDevice(info);
Debug.println("---- " + info +" (" + device.getClass().getName() + ")" + " ----");
Debug.println("name      : " + info.getName());
Debug.println("vendor    : " + info.getVendor());
Debug.println("descriptor: " + info.getDescription());
Debug.println("version   : " + info.getVersion());
        device.open();

        Synthesizer synthesizer = MidiSystem.getSynthesizer();
Debug.println("synthesizer: " + synthesizer);
        synthesizer.open();

        Transmitter transmitter = device.getTransmitter();
//        transmitter.setReceiver(new SimpleReceiver(synthesizer.getReceiver()));
        transmitter.setReceiver(synthesizer.getReceiver());

        CountDownLatch cdl = new CountDownLatch(1);
Debug.println("waiting...");
        cdl.await();
Debug.println("done");

        synthesizer.close();
        device.close();
    }

    /** print received message */
    static class SimpleReceiver implements Receiver {
        Receiver receiver;
        SimpleReceiver(Receiver receiver) {
            this.receiver = receiver;
        }
        @Override
        public void send(MidiMessage message, long timeStamp) {
            if (message instanceof ShortMessage shortMessage) {
                int channel = shortMessage.getChannel();
                int command = shortMessage.getCommand();
                int data1 = shortMessage.getData1();
                int data2 = shortMessage.getData2();
Debug.printf("short: command: %02x, channel: %d, data1: %d, data2: %d", command, channel, data1, data2);
                switch (command) {
                    case ShortMessage.NOTE_OFF:
                        break;
                    case ShortMessage.NOTE_ON:
                        break;
                    case ShortMessage.POLY_PRESSURE:
                        break;
                    case ShortMessage.CONTROL_CHANGE:
                        break;
                    case ShortMessage.PROGRAM_CHANGE:
                        break;
                    case ShortMessage.CHANNEL_PRESSURE:
                        break;
                    case ShortMessage.PITCH_BEND:
                        break;
                }
            } else if (message instanceof SysexMessage sysexMessage) {
                byte[] data = sysexMessage.getData();
Debug.println("sysex: %02X\n%s".formatted(sysexMessage.getStatus(), StringUtil.getDump(data, 32)));
            } else if (message instanceof MetaMessage metaMessage) {
Debug.println("meta: %02x".formatted(metaMessage.getType()));
            } else {
                assert false;
            }

            receiver.send(message, timeStamp);
        }

        @Override
        public void close() {
        }
    }
}
