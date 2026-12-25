/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.midi.sax;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import javax.sound.midi.MidiDevice;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.MidiUnavailableException;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Transmitter;
import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JSlider;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import vavi.sound.sax.SaxParameter;
import vavi.sound.sax.SaxPreset;


/**
 * Main. plugs a wind controller into the saxophone.
 * <pre>
 * usage: Main [-l] [-n] [-v] [-p program] [input]
 *  -l          lists the MIDI inputs
 *  -n          no window
 *  -v          prints what the controller sends
 *  -p program  0 ..
 *  input       a part of the name of the input, "EWI" by default
 * </pre>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-25 nsano initial version <br>
 */
public final class Main {

    private Main() {}

    /** on a mac the name of an EWI-USB is "Unknown name", and what it is called is its description */
    private static String name(MidiDevice.Info info) {
        return info.getName() + " (" + info.getDescription() + ")";
    }

    private static MidiDevice[] inputs() {
        return Arrays.stream(MidiSystem.getMidiDeviceInfo()).map(info -> {
            try {
                return MidiSystem.getMidiDevice(info);
            } catch (MidiUnavailableException | IllegalArgumentException e) {
                return null;
            }
        }).filter(d -> d != null && d.getMaxTransmitters() != 0 && !(d instanceof javax.sound.midi.Sequencer)).toArray(MidiDevice[]::new);
    }

    public static void main(String[] args) throws Exception {
        boolean window = true, verbose = false;
        int program = 0;
        String wanted = "EWI";
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "-l" -> {
                    Arrays.stream(inputs()).forEach(d -> System.out.println(name(d.getDeviceInfo())));
                    return;
                }
                case "-n" -> window = false;
                case "-v" -> verbose = true;
                case "-p" -> program = Integer.parseInt(args[++i]);
                default -> wanted = args[i];
            }
        }

        SaxSynthesizer synthesizer = new SaxSynthesizer();
        synthesizer.open();
        Receiver receiver = synthesizer.getReceiver();
        for (int channel = 0; channel < 16; channel++) {
            synthesizer.getChannels()[channel].programChange(program);
        }

        MidiDevice input = null;
        for (MidiDevice device : inputs()) {
            if (name(device.getDeviceInfo()).toLowerCase().contains(wanted.toLowerCase())) {
                input = device;
                break;
            }
        }
        if (input == null) {
            System.err.println("no such input: " + wanted + ", see -l");
        } else {
            input.open();
            Transmitter transmitter = input.getTransmitter();
            transmitter.setReceiver(verbose ? new Printer(receiver) : receiver);
            System.out.println(name(input.getDeviceInfo()) + " -> " + SaxPreset.of(program));
        }

        if (window) {
            String title = input == null ? "no input" : name(input.getDeviceInfo());
            int first = program;
            SwingUtilities.invokeLater(() -> new Panel(synthesizer, first, title));
        } else {
            Thread.currentThread().join();
        }
    }

    /** */
    private record Printer(Receiver next) implements Receiver {

        @Override
        public void send(MidiMessage message, long timeStamp) {
            if (message instanceof ShortMessage m && m.getStatus() < 0xf0) {
                System.out.printf("%02x %3d %3d%n", m.getStatus(), m.getData1(), m.getData2());
            }
            next.send(message, timeStamp);
        }

        @Override
        public void close() {
            next.close();
        }
    }

    /** a slider for everything, they follow the preset and move all channels */
    private static final class Panel {

        private final Map<SaxParameter, JSlider> sliders = new EnumMap<>(SaxParameter.class);
        private boolean loading;

        Panel(SaxSynthesizer synthesizer, int program, String title) {
            JFrame frame = new JFrame("Sax - " + title);
            JPanel grid = new JPanel(new GridLayout(0, 2, 12, 2));
            grid.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
            for (SaxParameter parameter : SaxParameter.values()) {
                JSlider slider = new JSlider(0, 127);
                slider.setToolTipText("CC " + parameter.controller);
                slider.addChangeListener(e -> {
                    if (!loading) {
                        for (int c = 0; c < 16; c++) {
                            synthesizer.setParameter(c, parameter, slider.getValue() / 127f);
                        }
                    }
                });
                sliders.put(parameter, slider);
                JPanel row = new JPanel(new BorderLayout(6, 0));
                JLabel label = new JLabel(parameter.label);
                label.setPreferredSize(new Dimension(105, 20));
                row.add(label, BorderLayout.WEST);
                row.add(slider, BorderLayout.CENTER);
                grid.add(row);
            }

            JComboBox<SaxPreset> presets = new JComboBox<>(SaxPreset.ALL.toArray(SaxPreset[]::new));
            presets.setSelectedIndex(SaxPreset.ALL.indexOf(SaxPreset.of(program)));
            presets.addActionListener(e -> {
                for (int c = 0; c < 16; c++) {
                    synthesizer.getChannels()[c].programChange(presets.getSelectedIndex());
                }
                show((SaxPreset) presets.getSelectedItem());
            });
            show((SaxPreset) presets.getSelectedItem());

            JProgressBar meter = new JProgressBar(0, 100);
            new Timer(50, e -> meter.setValue(Math.round(synthesizer.getLevel() * 100))).start();

            frame.add(presets, BorderLayout.NORTH);
            frame.add(grid, BorderLayout.CENTER);
            frame.add(meter, BorderLayout.SOUTH);
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.pack();
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        }

        private void show(SaxPreset preset) {
            loading = true;
            sliders.forEach((parameter, slider) -> slider.setValue(Math.round(preset.value(parameter) * 127)));
            loading = false;
        }
    }
}
