/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.midi.sax;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.sound.midi.MidiChannel;
import javax.sound.midi.MidiDevice;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * SaxSynthesizerTest. no audio device is needed.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
class SaxSynthesizerTest {

    private static float peak(SaxSynthesizer synthesizer, double seconds) {
        float[] l = new float[128], r = new float[128];
        float peak = 0;
        for (int i = 0; i < seconds * 48000 / 128; i++) {
            synthesizer.render(l, r);
            for (float v : l) {
                peak = Math.max(peak, Math.abs(v));
            }
        }
        return peak;
    }

    @Test
    void spi() throws Exception {
        MidiDevice.Info info = Arrays.stream(MidiSystem.getMidiDeviceInfo())
                .filter(i -> i.getName().equals("Sax MIDI Synthesizer")).findFirst().orElseThrow();
        assertInstanceOf(SaxSynthesizer.class, MidiSystem.getMidiDevice(info));
    }

    @Test
    void windController() throws Exception {
        SaxSynthesizer synthesizer = new SaxSynthesizer();
        Receiver receiver = synthesizer.getReceiver();
        receiver.send(new ShortMessage(ShortMessage.CONTROL_CHANGE, 0, 2, 0), -1);
        receiver.send(new ShortMessage(ShortMessage.NOTE_ON, 0, 60, 100), -1);
        assertTrue(peak(synthesizer, 0.3) < 0.02, "no breath, no sound");
        receiver.send(new ShortMessage(ShortMessage.CONTROL_CHANGE, 0, 2, 100), -1);
        assertTrue(peak(synthesizer, 0.3) > 0.1);
        assertEquals(60, synthesizer.getVoiceStatus()[0].note);
        receiver.send(new ShortMessage(ShortMessage.NOTE_OFF, 0, 60, 0), -1);
        peak(synthesizer, 3);
        assertTrue(peak(synthesizer, 0.3) < 0.01);
        receiver.close();
        assertTrue(synthesizer.getReceivers().isEmpty());
    }

    @Test
    void keyboard() {
        SaxSynthesizer synthesizer = new SaxSynthesizer();
        synthesizer.getChannels()[3].noteOn(60, 100);
        assertTrue(peak(synthesizer, 0.3) > 0.1);
    }

    /** renders a phrase with every preset for listening: target/demo-*.wav */
    @Test
    void demo() throws Exception {
        for (int program = 0; program < synthesizerPrograms(); program++) {
            SaxSynthesizer synthesizer = new SaxSynthesizer();
            MidiChannel channel = synthesizer.getChannels()[0];
            channel.programChange(program);
            int base = vavi.sound.sax.SaxPreset.of(program).type().lowest + 9;
            // a phrase: note, beats, breath at its start and its end. slurred, tongued where breath was 0
            double[][] phrase = {
                    {0, .5, .0, .5}, {3, .5, .55, .6}, {5, .5, .6, .65}, {6, .25, .7, .7}, {7, 1.25, .65, .9}, {10, .5, .8, .75},
                    {7, .5, .7, .6}, {5, .5, .6, .5}, {3, 1.5, .5, .1}, {-1, .5, 0, 0},
                    {12, .33, .0, .8}, {15, .33, .9, .9}, {17, .34, .95, .95}, {19, 2, .9, 1}, {17, .25, .8, .8}, {15, .25, .8, .7},
                    {12, .5, .7, .6}, {10, .5, .6, .5}, {7, .5, .5, .45}, {-8, 3, .4, .05}, {-1, 1, 0, 0}};
            java.io.ByteArrayOutputStream pcm = new java.io.ByteArrayOutputStream();
            float[] l = new float[128], r = new float[128];
            float peak = 0;
            int last = -1;
            for (double[] step : phrase) {
                int note = step[0] == -1 ? -1 : base + (int) step[0];
                int blocks = (int) (step[1] * 0.6 * 48000 / 128);
                channel.controlChange(2, (int) (step[2] * 127));
                if (note >= 0) {
                    channel.noteOn(note, 100);
                }
                if (last >= 0) {
                    channel.noteOff(last);
                }
                last = note;
                for (int i = 0; i < blocks; i++) {
                    double t = (double) i / blocks;
                    double start = step[2] == 0 && note >= 0 ? step[3] : step[2];
                    channel.controlChange(2, (int) (127 * (start + (step[3] - start) * t)));
                    synthesizer.render(l, r);
                    for (int k = 0; k < 128; k++) {
                        peak = Math.max(peak, Math.abs(l[k]));
                        for (float v : new float[] {l[k], r[k]}) {
                            int s = Math.round(v * 32767);
                            pcm.write(s);
                            pcm.write(s >> 8);
                        }
                    }
                }
            }
            assertTrue(peak > 0.1 && peak <= 1, "program " + program + ": " + peak);
            Path path = Path.of("target", "demo-%02d.wav".formatted(program));
            Files.createDirectories(path.getParent());
            byte[] bytes = pcm.toByteArray();
            AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(bytes),
                    new AudioFormat(48000, 16, 2, true, false), bytes.length / 4), AudioFileFormat.Type.WAVE, path.toFile());
        }
    }

    private static int synthesizerPrograms() {
        return new SaxSynthesizer().getAvailableInstruments().length;
    }
}
