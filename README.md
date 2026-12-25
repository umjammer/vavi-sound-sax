[![Release](https://jitpack.io/v/umjammer/vavi-sound-sax.svg)](https://jitpack.io/#umjammer/vavi-sound-sax)
[![Java CI](https://github.com/umjammer/vavi-sound-sax/actions/workflows/maven.yml/badge.svg)](https://github.com/umjammer/vavi-sound-sax/actions/workflows/maven.yml)
[![CodeQL](https://github.com/umjammer/vavi-sound-sax/actions/workflows/codeql.yml/badge.svg)](https://github.com/umjammer/vavi-sound-sax/actions/workflows/codeql.yml)
![Java](https://img.shields.io/badge/Java-25-b07219)

# vavi-sound-sax

<img alt="logo" src="src/test/resources/duke_sax.png" width="160" />

A physically modelled saxophone for wind controllers, as a `javax.sound.midi` synthesizer.

No samples and no oscillators. Breath goes through the slit between a reed and a mouthpiece into
the computed air column of a real saxophone shape, and the sound is what that loop does:
the timbre opens up with breath, slurs connect, and it overblows if you make it.

 * soprano, alto, tenor and baritone, 12 presets, low B♭ (baritone: A) up into the altissimo
 * made for the EWI-USB: breath CC 2, bite CC 1, bend plates. a keyboard works as well (velocity blows)
 * 25 playing techniques as controllers: growl, flutter, subtone, slap, overtones, multiphonics, scoop ...
 * pure Java, no dependencies, one voice takes about 3 % of a core (M2), 21 ms audio buffer

## Install

 * [maven](https://jitpack.io/#umjammer/vavi-sound-sax)

## Usage

### play

```shell
$ mvn compile exec:java                        # connects "EWI" and opens the panel
$ mvn compile exec:java -Dexec.args="-l"       # lists the MIDI inputs
$ mvn compile exec:java -Dexec.args="-p 4 IAC" # tenor, from the IAC bus
$ mvn compile exec:java -Dexec.args="-n -v"    # no window, prints what the controller sends
```

`mvn test` renders a phrase with every preset to `target/demo-*.wav`.

### as a synthesizer

```java
MidiDevice.Info info = Arrays.stream(MidiSystem.getMidiDeviceInfo())
        .filter(i -> i.getName().equals("Sax MIDI Synthesizer")).findFirst().orElseThrow();
Synthesizer synthesizer = (Synthesizer) MidiSystem.getMidiDevice(info);
synthesizer.open();
ewi.getTransmitter().setReceiver(synthesizer.getReceiver());
```

### programs

| | | | |
|---|---|---|---|
| 0 Alto Jazz | 1 Alto Classical | 2 Alto Funk | 3 Alto Ballad |
| 4 Tenor Jazz | 5 Tenor Subtone | 6 Tenor Rock | 7 Tenor Classical |
| 8 Soprano Jazz | 9 Soprano Classical | 10 Baritone Jazz | 11 Baritone Slap |

64 .. 67 are the General MIDI saxophones.

### controllers

| CC | | CC | |
|---|---|---|---|
| 2 (34) | breath, or channel pressure | 24 | overtone: 1, 2, 3 resonances higher on the same fingering |
| 1 | bite: jaw pressure, up to about +40 cents, for vibrato | 25 | multiphonic |
| 5 | glide | 26 | tongue, breath attack .. hard |
| 16 | embouchure, pinched .. loose | 27 | slap tongue |
| 17 | reed, soft .. hard | 28 | scoop into the notes |
| 18 | subtone | 29 | key noise |
| 19 | growl, singing into the horn | 30 | legato, time the pads take |
| 20 | flutter tongue | 31 | human, involuntary movement |
| 21 | air noise | 74 | tone |
| 22, 23 | throat resonance, its depth | 76, 77, 78 | vibrato rate, depth, delay |
| 85 | growls by itself above some breath | 91 | reverb |
| 86 | subtone by itself on soft low notes | 7, 10, 11 | volume, pan, expression |

An EWI has few hands left, that is what 85 and 86 are for: technique that follows the breath.
`SaxSynthesizer#map(controller, parameter)` puts anything anywhere.

### system properties

| `vavi.sound.sax.` | default | |
|---|---|---|
| `breath` | `0,1,1` | `low,high,curve`: where your sensor rests and tops out, 0 .. 1, and an exponent, above 1 for finer soft notes |
| `bend` | 2 | pitch bend range in semitones, RPN 0 as well |
| `program` | 0 | to start with |
| `block`, `buffer` | 128, 8 | frames per block and blocks buffered. too small a buffer sounds noisy, so it doubles by itself (with a warning in the log) when the device needs more |

An EWI-USB blown normally may send no more than 40 of 127, which is a very soft saxophone. If it sounds
thin and quiet, look at CC 2 with `-v` and set the top there, e.g. `-Dvavi.sound.sax.breath=0,0.4,1`.

## How it works

 1. **the workshop** ([`Bore`](src/main/java/vavi/sound/sax/Bore.java), [`SaxMaker`](src/main/java/vavi/sound/sax/SaxMaker.java)).
    mouthpiece, cone, bell and 20 tone holes as a transmission line with viscothermal losses and radiation.
    the holes are drilled one by one where they are in tune, and two octave vents are added.
    all of it is analytic in the complex frequency, so up to 96 resonances per fingering are found exactly,
    each with its coupling to the reed and to two microphones in front of the horn
 2. **the reed** ([`SaxEngine`](src/main/java/vavi/sound/sax/SaxEngine.java)). a damped spring that rolls up on
    the lay and beats, Bernoulli flow, turbulence that follows the jet, a throat resonance upstream.
    solved without a delay in the loop at 96 kHz. a slur glides the resonances of one fingering into those of the next
 3. **the player**. a bare model plays like a beginner: low notes jump up, slurs over the octave break stick.
    so there is a player who voices each note, tongues, leans on the right resonance after a leap, and listens:
    the lip corrects the intonation within about a tenth of a second
 4. **the lessons** ([`SaxTuner`](src/main/java/vavi/sound/sax/SaxTuner.java)) play every note at every loudness
    and write down threshold, voicing, tuning and balance into `src/main/resources/vavi/sound/sax/*.sax`.
    after changing the bore or the reed run them again (half a minute):
    ```shell
    $ mvn compile exec:java -Dexec.mainClass=vavi.sound.sax.SaxTuner -Dexec.args=src/main/resources/vavi/sound/sax
    ```

The reed and lip constants were fitted to the harmonics of the anechoic alto recordings of the
University of Iowa (pp, mf, ff). no recording is contained in or needed by this project.

### Limits

 * the shapes are typical measures, not a copy of a certain make. only the alto was compared with recordings
 * low B♭ and its neighbours are darker than the recordings, and the lowest notes of the big horns take
   up to 0.2 s to speak
 * multiphonics are a detuned bore, not real cross fingerings

## References

 * [G. Scavone, Time-Domain Synthesis of Conical Bore Instrument Sounds](https://ccrma.stanford.edu/~gary/papers/icmc2002a.pdf)
 * [E. Maestre, J. Smith, G. Scavone, analysis-synthesis of saxophone input impedances with recursive parallel filters](https://isma2017.cirmmt.mcgill.ca/proceedings/pdf/ISMA_2017_paper_61.pdf)
 * [T. Colinot et al., multistability of saxophone oscillation regimes](https://acta-acustica.edpsciences.org/articles/aacus/full_html/2021/01/aacus200059/aacus200059.html)
 * [F. Silva et al., Simulation of Single Reed Instruments Oscillations Based on Modal Decomposition](https://arxiv.org/pdf/0705.2803)
 * [C. Darabundit, V. Chatziioannou, G. Scavone, Distributed Single-Reed Modeling](https://dafx25.dii.univpm.it/wp-content/uploads/2025/07/DAFx25_paper_3.pdf)
 * [J. Chen, J. Smith, J. Wolfe, Saxophones and the vocal tract](https://www.phys.unsw.edu.au/jw/SaxTract.html)
 * [University of Iowa Musical Instrument Samples](https://theremin.music.uiowa.edu/MISaltosaxophone.html)

## TODO

 * compare soprano, tenor and baritone with recordings
 * real cross fingerings
 * the glide plate and the hold keys of the EWI

---

<sub>image designed by @umjammer, drawn by nano banana</sub>
