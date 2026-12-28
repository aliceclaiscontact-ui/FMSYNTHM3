# FMSYNTHM3

An Android music workstation built around a six-part, four-operator FM instrument.

## DAW foundation

- Ableton-inspired Arrangement and Session workspaces.
- Four-scene, four-bar arrangement loop. Each scene is a 16-step clip per MONOMACHINE part; the audio engine switches clips at bar boundaries.
- Six named MONOMACHINE parts with independent FM sound, step sequencer, mute/solo, level and pan.
- MIDI-style piano-roll editor for the existing 16-step monophonic part sequencer.
- Per-step automation lanes for filter cutoff, resonance, volume, pan, delay, reverb, drive, compressor and tremolo.
- Per-part device rack: multimode LP/HP/BP filter, 3-band EQ, compressor, saturator, tremolo, bitcrusher, ring modulator, chorus/flanger, delay and reverb.
- Master level and swing controls.
- Dark and light themes with a custom accent hue.
- Project autosave, clip-slot persistence and WAV recording/export.

## Current scope and next steps

This is the first DAW foundation, not yet a full desktop-class workstation. The current audio engine provides six monophonic FM parts and a 16-step pattern per clip. Piano-roll editing is monophonic per part. The arrangement currently loops four bars (four scenes); arbitrary-length song timelines, polyphonic MIDI, audio/sample tracks, MIDI import/export, external plugin hosting, independent instrument tracks and a dedicated master-bus FX chain remain future work.

## Build

Open the project in Android Studio or run `gradle assembleDebug`. GitHub Actions builds a debug APK on every push.
