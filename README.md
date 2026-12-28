# FMSYNTHM3

An Android music workstation built around a custom real-time audio engine.

## Current DAW workspace

- **Arrangement:** dynamically sized track list, expandable song length, compact 8-bar viewport, MIDI clip regions, track mute/solo, rename and master lane.
- **Loop region:** set A and B at any bar and loop that region continuously during playback.
- **Polyphonic MIDI:** event-based notes with absolute song positions, independent note length and velocity. Up to 12 simultaneous voices per track with voice stealing.
- **Piano Roll:** four-bar editing window that can move through the full song; add overlapping notes at different pitches and change note duration and velocity.
- **Instruments:** FM Synth, subtractive Analog, morphing Hybrid (Meld-style, original implementation) and Drum Synth.
- **MONOMACHINE:** the original six-part, four-operator FM instrument remains available separately.
- **Per-track devices:** LP/HP/BP filter, resonance, 3-band EQ, drive/saturation, bitcrusher, ring modulator, chorus, delay and reverb.
- **Automation:** absolute-step keyframes for instrument and effect parameters across the whole song.
- **Mixer:** track volume/pan, mute/solo and stereo Master level.
- Dark/light theme, custom accent colour, project autosave and WAV recording/export.

## Current limitations

This is an evolving mobile DAW foundation, not yet feature-equivalent to Ableton Live or Logic Pro. Tracks currently host the built-in synthesizers and drum synth; audio recording is still a stereo master recording, not a separate audio clip track. There is not yet sample-library playback, MIDI file import/export, external plugin hosting, clip drag-and-drop, or a dedicated master-bus effects chain. Polyphony is currently limited to 12 voices per track to protect real-time performance on mobile hardware.

The Hybrid instrument is an original morphing-oscillator synth inspired by modern hybrid instruments; it is not a port or exact clone of Ableton Meld.

## Build

Open the project in Android Studio or run `gradle assembleDebug`. GitHub Actions builds a debug APK on every push.
