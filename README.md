# FMSYNTHM3

A compact Android music workstation built around a six-part, four-operator FM instrument.

## DAW foundation (0.2.0)

- Ableton-inspired Arrangement and Session workspaces.
- Six named MONOMACHINE parts with independent FM sound, sequencer, mute/solo, level and pan.
- MIDI-style piano-roll editor for the existing 16-step monophonic part sequencer.
- Per-step automation lanes for filter, resonance, volume, pan, delay, reverb, drive, compressor and tremolo.
- Per-part effects: filter/drive, three-band EQ, compressor, saturator, tremolo, bitcrusher, ring modulator, chorus/flanger, delay and reverb.
- Master level and swing controls.
- Dark and light appearance plus a user-selectable accent hue.
- Existing WAV recording/export and project save/autosave retained.

## Current scope

This is the first DAW foundation, not yet a full desktop-class multitrack workstation. The audio engine still runs six monophonic FM step-sequencer parts; MIDI clips are 16-step pattern snapshots, and Session scene launch loads those snapshots into the six parts. Full bar-based arrangement playback, polyphonic piano-roll notes, audio/sample tracks, MIDI import/export, plugin routing and a proper master-bus FX chain remain future work.

## Build

Open the project in Android Studio or run `gradle assembleDebug`. GitHub Actions builds a debug APK on every push.
