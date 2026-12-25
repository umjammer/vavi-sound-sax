/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.midi.sax;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sound.midi.Instrument;
import javax.sound.midi.MidiChannel;
import javax.sound.midi.MidiDevice;
import javax.sound.midi.MidiDeviceReceiver;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiUnavailableException;
import javax.sound.midi.Patch;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Soundbank;
import javax.sound.midi.Synthesizer;
import javax.sound.midi.SysexMessage;
import javax.sound.midi.Transmitter;
import javax.sound.midi.VoiceStatus;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

import vavi.sound.sax.SaxBody;
import vavi.sound.sax.SaxEngine;
import vavi.sound.sax.SaxParameter;
import vavi.sound.sax.SaxPreset;

import static java.lang.System.getLogger;


/**
 * SaxSynthesizer. up to sixteen saxophone players, one on each MIDI channel.
 * <p>
 * made for a wind controller: breath is CC 2 (or channel pressure), and a player whose
 * controller has never sent any is blown by the velocity of the notes instead. every
 * {@link SaxParameter} listens to the controller number it names, {@link #map} moves it.
 * a player costs nothing until the first note on the channel.
 * <p>
 * system properties
 * <ul>
 * <li>{@code vavi.sound.sax.block} frames per rendering, 128</li>
 * <li>{@code vavi.sound.sax.buffer} blocks the audio device holds, 8. that is the latency, 21 ms.
 *  it grows by itself when the device turns out to need more</li>
 * <li>{@code vavi.sound.sax.program} program every channel starts with, 0</li>
 * <li>{@code vavi.sound.sax.breath} {@code low,high,curve}: where the sensor really rests and tops out,
 * 0 .. 1, and an exponent, more than 1 for finer control of soft notes. {@code 0,1,1}</li>
 * <li>{@code vavi.sound.sax.bend} range of the pitch bend in semitones, 2. RPN 0 sets it as well</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
public class SaxSynthesizer implements Synthesizer {

    private static final Logger logger = getLogger(SaxSynthesizer.class.getName());

    /** the device information */
    static final MidiDevice.Info info =
            new MidiDevice.Info("Sax MIDI Synthesizer",
                    "vavi",
                    "Physically modelled saxophones for wind controllers",
                    "Version " + SaxMidiDeviceProvider.version) {};

    private static final float SAMPLE_RATE = 48000;
    private static final int BLOCK = Integer.getInteger("vavi.sound.sax.block", 128);
    private static final int BLOCKS = Integer.getInteger("vavi.sound.sax.buffer", 8);
    /** the buffer does not grow beyond this */
    private static final int MAX_BLOCKS = 64;

    private final AudioFormat audioFormat = new AudioFormat(SAMPLE_RATE, 16, 2, true, false);
    private final SaxChannel[] channels = new SaxChannel[16];
    private final List<Receiver> receivers = new CopyOnWriteArrayList<>();
    private final Soundbank soundbank = new SaxSoundbank();
    /** what a controller number moves, null for nothing */
    private final SaxParameter[] map = new SaxParameter[128];

    private volatile boolean isOpen;
    private volatile float masterGain = 1;
    private long started;
    private volatile SourceDataLine line;
    private Thread renderer;

    /** */
    public SaxSynthesizer() {
        for (SaxParameter parameter : SaxParameter.values()) {
            map[parameter.controller] = parameter;
        }
        for (int i = 0; i < channels.length; i++) {
            channels[i] = new SaxChannel(i);
        }
    }

    /**
     * Lets a controller move a parameter, instead of the one it moved.
     *
     * @param controller 0 .. 127, not one of those with a fixed meaning (0, 2, 6, 7, 10, 11, 32, 34, 38, 98 .. 101, 120 ..)
     * @param parameter null for none
     */
    public void map(int controller, SaxParameter parameter) {
        map[controller] = parameter;
    }

    /** Moves a parameter directly, whatever controller it listens to. only the players on stage. */
    void setParameter(int channel, SaxParameter parameter, float value) {
        SaxEngine engine = channels[channel].engine;
        if (engine != null || channel == 0) {
            channels[channel].engine().setParameter(parameter, value);
        }
    }

    /** the loudest player, 0 .. */
    float getLevel() {
        float level = 0;
        for (SaxChannel channel : channels) {
            level = channel.engine == null ? level : Math.max(level, channel.engine.getLevel());
        }
        return level;
    }

    @Override
    public Info getDeviceInfo() {
        return info;
    }

    @Override
    public synchronized void open() throws MidiUnavailableException {
        if (isOpen) {
logger.log(Level.WARNING, "already open: " + hashCode());
            return;
        }
        try {
            line = openLine(BLOCK * BLOCKS);
        } catch (LineUnavailableException | IllegalArgumentException e) {
            throw (MidiUnavailableException) new MidiUnavailableException(e.getMessage()).initCause(e);
        }
        // reading an instrument from disk is not for the first note
        SaxBody.of(SaxPreset.of(channels[0].program).type());
        started = System.nanoTime();
        isOpen = true;
        renderer = new Thread(this::play, "Sax Renderer");
        renderer.setPriority(Thread.MAX_PRIORITY);
        renderer.setDaemon(true);
        renderer.start();
    }

    private SourceDataLine openLine(int frames) throws LineUnavailableException {
        SourceDataLine result = (SourceDataLine) AudioSystem.getLine(new DataLine.Info(SourceDataLine.class, audioFormat));
        result.open(audioFormat, frames * audioFormat.getFrameSize());
        result.start();
logger.log(Level.DEBUG, "latency: " + result.getBufferSize() / audioFormat.getFrameSize() * 1000 / SAMPLE_RATE + " ms");
        return result;
    }

    /**
     * Replaces the line by one with twice the buffer. a device fetches in portions of its own size
     * (e.g. 512 frames at 44.1 kHz are 557 of ours), and when the buffer is smaller than that every
     * portion has a hole in it. java does not tell, the only sign is that the line takes less than real time.
     */
    private void growBuffer() {
        int frames = line.getBufferSize() / audioFormat.getFrameSize() * 2;
        if (frames > BLOCK * MAX_BLOCKS) {
            return;
        }
logger.log(Level.WARNING, "the sound breaks up, buffer is now " + frames + " frames");
        line.stop();
        line.close();
        try {
            line = openLine(frames);
        } catch (LineUnavailableException | IllegalArgumentException e) {
logger.log(Level.ERROR, e.getMessage(), e);
            isOpen = false;
        }
    }

    private void play() {
        float[] left = new float[BLOCK], right = new float[BLOCK];
        byte[] buffer = new byte[BLOCK * audioFormat.getFrameSize()];
        // written since, and in how many looks in a row it was too little
        long since = 0, frames = 0;
        int late = 0;
        while (isOpen) {
            try {
                long now = System.nanoTime();
                if (since == 0) {
                    // not before the buffer is full
                    if (frames > 2L * line.getBufferSize() / audioFormat.getFrameSize()) {
                        since = now;
                        frames = 0;
                    }
                } else if (now - since > 1_000_000_000L) {
                    late = frames < (now - since) / 1e9 * SAMPLE_RATE * 0.98 ? late + 1 : 0;
                    since = now;
                    frames = 0;
                    if (late == 2) {
                        growBuffer();
                        since = late = 0;
                        continue;
                    }
                }
                render(left, right);
                for (int i = 0; i < BLOCK; i++) {
                    write(buffer, i * 4, left[i]);
                    write(buffer, i * 4 + 2, right[i]);
                }
                line.write(buffer, 0, buffer.length);
                frames += BLOCK;
            } catch (RuntimeException e) {
logger.log(Level.ERROR, e.getMessage(), e);
            }
        }
    }

    /** The mix of all channels, in place of what was in the buffers. */
    void render(float[] left, float[] right) {
        Arrays.fill(left, 0);
        Arrays.fill(right, 0);
        for (SaxChannel channel : channels) {
            channel.render(left, right);
        }
        float gain = masterGain;
        for (int i = 0; i < left.length; i++) {
            left[i] = limit(left[i] * gain);
            right[i] = limit(right[i] * gain);
        }
    }

    /** straight up to -3 dB, a soft knee from there to full scale */
    static float limit(float x) {
        float a = Math.abs(x);
        return a <= 0.7f ? x : Math.copySign(0.7f + 0.3f * (float) Math.tanh((a - 0.7f) / 0.3f), x);
    }

    private static void write(byte[] buffer, int offset, float value) {
        int sample = Math.round(value * Short.MAX_VALUE);
        buffer[offset] = (byte) sample;
        buffer[offset + 1] = (byte) (sample >> 8);
    }

    @Override
    public synchronized void close() {
        if (!isOpen) {
            return;
        }
        isOpen = false;
        receivers.forEach(Receiver::close);
        try {
            renderer.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        line.stop();
        line.close();
        line = null;
        for (SaxChannel channel : channels) {
            channel.allSoundOff();
        }
    }

    @Override
    public boolean isOpen() {
        return isOpen;
    }

    @Override
    public long getMicrosecondPosition() {
        return isOpen ? (System.nanoTime() - started) / 1000 : 0;
    }

    @Override
    public int getMaxReceivers() {
        return -1;
    }

    @Override
    public int getMaxTransmitters() {
        return 0;
    }

    @Override
    public Receiver getReceiver() {
        return new SaxReceiver();
    }

    @Override
    public List<Receiver> getReceivers() {
        return List.copyOf(receivers);
    }

    @Override
    public Transmitter getTransmitter() throws MidiUnavailableException {
        throw new MidiUnavailableException("no transmitter available");
    }

    @Override
    public List<Transmitter> getTransmitters() {
        return Collections.emptyList();
    }

    /** a saxophone has one voice */
    @Override
    public int getMaxPolyphony() {
        return channels.length;
    }

    @Override
    public long getLatency() {
        SourceDataLine line = this.line;
        int frames = line == null ? BLOCK * BLOCKS : line.getBufferSize() / audioFormat.getFrameSize();
        return (long) (frames / SAMPLE_RATE * 1_000_000);
    }

    @Override
    public MidiChannel[] getChannels() {
        return channels.clone();
    }

    @Override
    public VoiceStatus[] getVoiceStatus() {
        VoiceStatus[] result = new VoiceStatus[channels.length];
        for (int i = 0; i < result.length; i++) {
            result[i] = channels[i].status();
        }
        return result;
    }

    @Override
    public boolean isSoundbankSupported(Soundbank soundbank) {
        return soundbank instanceof SaxSoundbank;
    }

    @Override
    public boolean loadInstrument(Instrument instrument) {
        if (!(instrument.getData() instanceof SaxPreset)) {
            throw new IllegalArgumentException("not a saxophone: " + instrument);
        }
        return true;
    }

    @Override
    public void unloadInstrument(Instrument instrument) {
        // they are all built in
    }

    @Override
    public boolean remapInstrument(Instrument from, Instrument to) {
        return false;
    }

    @Override
    public Soundbank getDefaultSoundbank() {
        return soundbank;
    }

    @Override
    public Instrument[] getAvailableInstruments() {
        return soundbank.getInstruments();
    }

    @Override
    public Instrument[] getLoadedInstruments() {
        return soundbank.getInstruments();
    }

    @Override
    public boolean loadAllInstruments(Soundbank soundbank) {
        return isSoundbankSupported(soundbank);
    }

    @Override
    public void unloadAllInstruments(Soundbank soundbank) {
        // they are all built in
    }

    @Override
    public boolean loadInstruments(Soundbank soundbank, Patch[] patchList) {
        return isSoundbankSupported(soundbank);
    }

    @Override
    public void unloadInstruments(Soundbank soundbank, Patch[] patchList) {
        // they are all built in
    }

    /** The player's end of the breath sensor. */
    private record BreathCurve(float low, float high, float curve) {

        static BreathCurve get() {
            String property = System.getProperty("vavi.sound.sax.breath", "0,1,1");
            try {
                String[] p = property.split(",");
                BreathCurve curve = new BreathCurve(Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]));
                if (curve.high > curve.low && curve.curve > 0) {
                    return curve;
                }
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
logger.log(Level.DEBUG, e.toString());
            }
logger.log(Level.WARNING, "vavi.sound.sax.breath: low,high,curve expected: " + property);
            return new BreathCurve(0, 1, 1);
        }

        float apply(float x) {
            return (float) Math.pow(Math.clamp((x - low) / (high - low), 0, 1), curve);
        }
    }

    private final BreathCurve breathCurve = BreathCurve.get();

    /**
     * SaxChannel. one player.
     */
    private final class SaxChannel implements MidiChannel {

        private final int number;
        private volatile SaxEngine engine;
        private int program = Integer.getInteger("vavi.sound.sax.program", 0);
        private int bank;
        private final int[] control = new int[128];
        private final int[] polyPressure = new int[128];
        private int pressure;
        private int bend = 8192;
        private float bendRange = Float.parseFloat(System.getProperty("vavi.sound.sax.bend", "2"));
        private int rpn = 0x3fff;
        /** this player has a breath controller */
        private boolean blown;
        private boolean mute, solo;
        private float gain = 1, pan;
        private float[] partL = new float[0], partR = new float[0];

        SaxChannel(int number) {
            this.number = number;
            control[7] = 100;
            control[11] = 127;
            control[10] = 64;
        }

        /** the player comes on stage when there is something to play */
        private synchronized SaxEngine engine() {
            if (engine == null) {
                SaxEngine player = new SaxEngine(SAMPLE_RATE, SaxBody.of(SaxPreset.of(program).type()));
                SaxPreset.of(program).apply(player);
                engine = player;
            }
            return engine;
        }

        void render(float[] left, float[] right) {
            SaxEngine player = engine;
            if (player == null) {
                return;
            }
            if (partL.length != left.length) {
                partL = new float[left.length];
                partR = new float[left.length];
            }
            Arrays.fill(partL, 0);
            Arrays.fill(partR, 0);
            player.render(partL, partR, 0, left.length);
            boolean silent = mute;
            if (!solo) {
                for (SaxChannel channel : channels) {
                    silent |= channel.solo;
                }
            }
            float wantedGain = silent ? 0 : control[7] / 100f * control[7] / 100f * control[11] / 127f;
            float wantedPan = Math.clamp((control[10] - 64) / 63f, -1, 1);
            for (int i = 0; i < left.length; i++) {
                gain += (wantedGain - gain) * 0.005f;
                pan += (wantedPan - pan) * 0.005f;
                left[i] += partL[i] * gain * Math.min(1, 1 - pan);
                right[i] += partR[i] * gain * Math.min(1, 1 + pan);
            }
        }

        VoiceStatus status() {
            VoiceStatus status = new VoiceStatus();
            SaxEngine player = engine;
            int note = player == null ? -1 : player.getNote();
            status.active = note >= 0;
            status.channel = number;
            status.bank = bank;
            status.program = program;
            status.note = Math.max(0, note);
            status.volume = control[7];
            return status;
        }

        @Override
        public void noteOn(int note, int velocity) {
            if (velocity == 0) {
                noteOff(note);
                return;
            }
            if (!blown) {
                engine().setBreath(0.15f + 0.85f * velocity / 127f);
            }
            engine().noteOn(note, velocity);
        }

        @Override
        public void noteOff(int note, int velocity) {
            noteOff(note);
        }

        @Override
        public void noteOff(int note) {
            if (engine != null) {
                engine.noteOff(note);
            }
        }

        private void breath(float value) {
            blown = true;
            engine().setBreath(breathCurve.apply(value));
        }

        @Override
        public void controlChange(int controller, int value) {
            control[controller] = value;
            switch (controller) {
                case 0 -> bank = value << 7 | bank & 0x7f;
                case 32 -> bank = bank & 0x3f80 | value;
                case 2 -> breath((value * 128 + control[34]) / 16383f);
                case 34 -> breath((control[2] * 128 + value) / 16383f); // the fine half of the breath
                case 6 -> {
                    if (rpn == 0) {
                        bendRange = value;
                        setPitchBend(bend);
                    }
                }
                case 101 -> rpn = value << 7 | rpn & 0x7f;
                case 100 -> rpn = rpn & 0x3f80 | value;
                case 98, 99 -> rpn = 0x3fff; // a non registered parameter, not ours
                case 7, 10, 11, 38 -> {} // looked up while rendering, or too fine
                case 120 -> allSoundOff();
                case 121 -> resetAllControllers();
                case 123, 124, 125, 126, 127 -> allNotesOff();
                default -> {
                    SaxParameter parameter = map[controller];
                    if (parameter != null) {
                        engine().setParameter(parameter, value / 127f);
                    } else {
logger.log(Level.TRACE, "unhandled control change[%d] %d: %d".formatted(number, controller, value));
                    }
                }
            }
        }

        @Override
        public int getController(int controller) {
            return control[controller];
        }

        @Override
        public void programChange(int program) {
            this.program = program;
            SaxPreset preset = SaxPreset.of(program);
logger.log(Level.DEBUG, "program change[%d]: %d: %s".formatted(number, program, preset));
            if (engine != null) {
                preset.apply(engine);
            }
        }

        @Override
        public void programChange(int bank, int program) {
            this.bank = bank;
            programChange(program);
        }

        @Override
        public int getProgram() {
            return program;
        }

        @Override
        public void setPitchBend(int bend) {
            this.bend = bend;
            engine().setPitchBend((bend - 8192) / 8192f * bendRange);
        }

        @Override
        public int getPitchBend() {
            return bend;
        }

        @Override
        public void setPolyPressure(int note, int pressure) {
            polyPressure[note] = pressure;
        }

        @Override
        public int getPolyPressure(int note) {
            return polyPressure[note];
        }

        @Override
        public void setChannelPressure(int pressure) {
            this.pressure = pressure;
            breath(pressure / 127f);
        }

        @Override
        public int getChannelPressure() {
            return pressure;
        }

        @Override
        public void resetAllControllers() {
            control[11] = 127;
            control[2] = 0;
            control[34] = 0;
            blown = false;
            rpn = 0x3fff;
            if (engine != null) {
                setPitchBend(8192);
                SaxPreset preset = SaxPreset.of(program);
                for (SaxParameter parameter : SaxParameter.values()) {
                    engine.setParameter(parameter, preset.value(parameter));
                }
            }
        }

        @Override
        public void allNotesOff() {
            if (engine != null) {
                engine.allNotesOff();
            }
        }

        @Override
        public void allSoundOff() {
            if (engine != null) {
                engine.allSoundOff();
            }
        }

        @Override
        public boolean localControl(boolean on) {
            return false;
        }

        @Override
        public void setMono(boolean on) {
            // it always is
        }

        @Override
        public boolean getMono() {
            return true;
        }

        @Override
        public void setOmni(boolean on) {
            // it never is
        }

        @Override
        public boolean getOmni() {
            return false;
        }

        @Override
        public void setMute(boolean mute) {
            this.mute = mute;
        }

        @Override
        public boolean getMute() {
            return mute;
        }

        @Override
        public void setSolo(boolean solo) {
            this.solo = solo;
        }

        @Override
        public boolean getSolo() {
            return solo;
        }
    }

    /**
     * SaxReceiver.
     */
    private final class SaxReceiver implements MidiDeviceReceiver {

        private volatile boolean closed;

        SaxReceiver() {
            receivers.add(this);
        }

        @Override
        public void send(MidiMessage message, long timeStamp) {
            if (closed) {
                throw new IllegalStateException("receiver is closed");
            }
            switch (message) {
                case ShortMessage m when m.getStatus() < 0xf0 -> {
                    SaxChannel channel = channels[m.getChannel()];
                    switch (m.getCommand()) {
                        case ShortMessage.NOTE_ON -> channel.noteOn(m.getData1(), m.getData2());
                        case ShortMessage.NOTE_OFF -> channel.noteOff(m.getData1());
                        case ShortMessage.CONTROL_CHANGE -> channel.controlChange(m.getData1(), m.getData2());
                        case ShortMessage.PROGRAM_CHANGE -> channel.programChange(m.getData1());
                        case ShortMessage.PITCH_BEND -> channel.setPitchBend(m.getData1() | m.getData2() << 7);
                        case ShortMessage.CHANNEL_PRESSURE -> channel.setChannelPressure(m.getData1());
                        case ShortMessage.POLY_PRESSURE -> channel.setPolyPressure(m.getData1(), m.getData2());
                        default -> {}
                    }
                }
                case SysexMessage m -> {
                    byte[] d = m.getData();
                    // universal realtime master volume
                    if (d.length >= 6 && d[0] == 0x7f && d[2] == 4 && d[3] == 1) {
                        masterGain = (d[4] | d[5] << 7) / 16383f;
                    }
                }
                default -> {}
            }
        }

        @Override
        public void close() {
            closed = true;
            receivers.remove(this);
        }

        @Override
        public MidiDevice getMidiDevice() {
            return SaxSynthesizer.this;
        }
    }
}
