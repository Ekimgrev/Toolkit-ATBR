# LBP Music Engine

A separate program in the Toolkit: Alternate `ranch suite that plays Little`igPlanet 3 music sequencers with the
game's own instrument samples, edits them, and exports WAV, MIDI and game-ready mods. Phase 1.

## Opening it

- **From the Toolkit:** **Tools > Music Engine...** (next to MOL Viewer...), or right-click a plan or level that
  contains a Music Sequencer > **Open in Music Engine**. When opened from the Toolkit it also finds instruments and
  samples in the game data you have loaded (FileDBs, archives, mods).
- **Standalone:** `music-engine-<platform>.jar` (double-click, or `java -jar music-engine-windows-amd64.jar`), or from the Toolkit jar:

  ```
  java -cp toolkit-atbr-windows-amd64.jar executables.MusicEngine [song.plan|level.bin|song.mod] [--instruments pack.mod]...
  java -cp toolkit-atbr-windows-amd64.jar executables.MusicEngine song.mod -i pack.mod --wav song.wav --midi song.mid
  ```

  With `--wav` / `--midi` it renders without opening a window. The standalone program remembers the instrument
  packs you add (up to 8).

Sounds come from: the song's own mod, any **instrument pack** you add with **File > Add Instrument Pack...** (eg. the
mod made by **Tools > Pack Game Plans into Mod...** with "All instruments"), and the Toolkit's loaded data. Tracks
whose instrument isn't found are marked "(no sound)" and listed on the Warnings tab.

## Architecture

Same pattern as the MOL Viewer: one code base, two entry points.

| Piece | Where |
| --- | --- |
| Standalone main class | `executables.MusicEngine` (own jar: `music-engine-<version>.jar`, assembly execution `make-music-engine` in `toolkit/pom.xml`) |
| Window | `toolkit.musicengine.MusicEngineFrame` (`standalone` = exit on close; `useToolkitData` = search the Toolkit's ResourceSystem) |
| Toolkit launcher | `toolkit.functions.OpenMusicEngine` (`openEmpty()`, `openSelected()`), wired in `Toolkit` (Tools menu, entry right-click menu) |
| Song model | `Song` (tracks = board row + instrument, notes = views over the game's `Note` lists), `SongLoader` |
| Instruments | `InstrumentLibrary` (sources: song mod, packs, Toolkit data), `LoadedInstrument` (.rinst + decoded zones), `SampleData` (.smp = RIFF WAVE, `smpl` loop) |
| Sound | `SynthModel` (every sound rule, one function per setting), `Renderer` (offline, stereo 48 kHz), `Player` (javax.sound playback) |
| Editing | `SongEditor` (add / move / resize / delete notes, tempo, instrument, level, pan; undo / redo), `PianoRoll` |
| Saving | `SongSaver` (Save As, Export to Game, lossless re-serialization) |
| MIDI | reuses `MusicSequencerMidiExport`; GM programs now come from `resources/music/gm-mapping.csv` (same numbers as the LBP3-Instruments-GM soundfont) |

The engine doesn't copy songs into a format of its own: it edits the game's objects (`PInstrument.notes`,
`PInstrument.instrument`, `level`, `pan`, `PSequencer.tempo`) in place, so every field it doesn't understand
stays exactly as loaded.

## Lossless round trip

- An unedited song is saved with its original bytes, unchanged.
- Re-serializing an unedited plan gives a byte-identical resource payload (checked on Mike's sequencer and a synthetic
  plan). One fix was needed in cwlib: `PMicrochip.hideInPlayMode` is stored as a byte the game can set to values
  other than 0/1 (the test sequencer has 0x74); the raw byte is now kept and written back. The compressed container
  can differ in its zlib encoding only (same decompressed bytes).
- Undoing all the way back re-serializes to the original payload again.

## Playback model (phase 1)

Timing: 4 steps per beat at the sequencer's BPM, an instrument's notes start at its board column (16 steps per grid
square), triplets on a 3-per-beat grid, same as the MIDI export. Each note picks its sample zone from the .rinst's
split notes, is re-pitched from the sample's base note (plus fine tune; unpitched samples aren't), loops on the
sample's loop points while held, and uses an attack / release envelope. Chained notes glide in pitch and volume
between points. Mixed to stereo 48 kHz; if the mix would clip it is scaled down (the gain is reported).

### Settings: decoded and used

| Setting | Decoded | Used |
| --- | --- | --- |
| Sequencer tempo | yes | yes |
| Sequencer swing | yes | yes (guess: delays every 2nd step by up to half a step) |
| Sequencer loop | yes | yes (Loop checkbox) |
| Sequencer echo feedback / time / mix, reverb setting, 6 channel volumes | yes | not yet |
| Instrument level, pan | yes | yes (linear gain, equal-power pan) |
| Instrument echo send, reverb send, loops | yes | not yet |
| Instrument key / scale | yes | not applied (board note snapping only) |
| Note pitch, length, triplet, volume, timbre, chains | yes | yes |
| .rinst samples, split notes, base note, fine tune, pitched | yes | yes |
| .rinst stack count | yes | yes (detuned copies, gain / sqrt(n)) |
| .rinst arpeggio (32 steps) + arpeggiate | yes | not yet (no retail instrument arpeggiates) |
| .rinst 27 synth parameters (pairs: timbre 0 / timbre 127) | yes, all shown | 0 = attack (guess), 16 = stack detune (guess), 24 = output level (guess) |
| Sample base `PM / fit `PM | yes | not yet |
| .smp loop points | yes | yes |

The 27 parameters have no names in the game data. The Synth settings tab shows each one's values for the selected
track with the evidence used to guess it (eg. parameter 26 is only non-zero on the distorted and power guitars, so
it is probably drive). Release is generic (0.12 s) until a parameter is matched to it. Drum kits play each hit to the
end of its sample.

## Editing

Turn on **Edit notes**, then in the piano roll: double-click empty space to add a one-step note, drag a note to move
it (it stays inside its instrument's 128 steps), drag its right edge to change its length, Delete / Backspace or
right-click to remove it. Tempo is the toolbar spinner; Level and Pan are editable in the track list; **Edit > Change
Instrument...** gives a track another instrument from the loaded packs. **Edit > Undo / Redo** (Ctrl+Z / Ctrl+Y)
cover every edit. The title shows `*` while there are unsaved changes.

- **File > Save As...** writes a new file: a copy of the song's .mod with the plan replaced (same path and GUID), or a
  .plan / .bin. Choosing the original file asks before overwriting.
- **File > Export to Game (.mod)...** writes a new PS4 mod (platform `ps4`) holding the sequencer plan or level as a
  new resource with a fresh GUID, plus the other files of the song's own mod, ready for the level-backup bot.

## MIDI export

Uses the Toolkit's Music Sequencer to MIDI exporter on the edited song. What MIDI loses (also on the MIDI export tab):
the game's sounds (a soundfont makes them), the synth settings, timbre (CC74 only), overlapping glides on a track
(one pitch bend per channel), swing / echo / reverb (text events only), drum kits (remapped to GM drums on
channel 10), and more than 15 melodic tracks share channels.

## Roadmap / TODO

1. **Export to Game, step 2** (step 1 is done: new PS4 mod, fresh GUID, the song mod's files copied):
   - add an `inventory.json` entry (title, category) so the plan shows up as its own item;
   - when the song came from the Toolkit's loaded data, also pack its non-retail dependencies (follow the plan's
     dependency list the way Pack Game Plans does) and give them fresh GUIDs with references rewritten;
   - verify in game: install through the level-backup bot, place it, check the notes and tempo.
2. Write edits back into the Toolkit's loaded database / archive (replace in place, with the usual confirmation).
3. Tune against PS4 recordings (list below): attack, release, the 27 parameters, swing amount, note volume curve.
4. Echo and reverb (sequencer settings + per-instrument sends), arpeggiator, filter / drive / vibrato parameters.
5. Editing: edit synth parameters (needs writing a new .rinst), add / remove / move whole instruments on the board,
   multi-select and copy / paste, per-point editing of chained notes (glides), velocity / timbre lanes, snap and zoom
   controls, triplet notes, moving notes across instruments.
6. MIDI import (the export's `lbp:` text events already carry what's needed to rebuild the board).
7. Live re-render while playing (an edit currently stops sound until Play renders again).

## PS4 recordings that would tune it

Each one is a short sequencer recorded straight from the PS4, changing only one thing:

1. One Piano note at C4, held 4 steps, at 120 BPM: base loudness, attack, release.
2. The same note at timbre 0, 64 and 127: what timbre does.
3. The same note at volume 25%, 50%, 75%, 100%: the volume curve.
4. Bass Guitar and Square Wave, one note held 1, 4 and 16 steps: release and looping.
5. Honky Tonk Piano vs Piano, one chord: stack detune.
6. Distorted Guitar at timbre 0 and 127: drive (parameter 26).
7. Record Static held 8 steps: attack (parameter 0 is 0.76 on it).
8. A hi-hat on every step at swing 0, 50% and 100%: the swing amount.
9. One note with sequencer echo on (default settings), and one with reverb on.
10. A glide (chained note) C4 to C5 over 8 steps: glide shape.
11. One instrument at level 50%, and panned fully left and right: gain and pan law.

## Tests

- `tests/MusicEngineTest.java` (no window): synthetic song always (pitch, length vs tempo, pan, loops, clipping, WAV,
  MIDI programs, lossless round trip, edits + undo, Save As, Export to Game); Mike's private sequencer and
  instrument pack when present (render, MIDI, round trip), skipped otherwise.
- `tests/GuiMusicEngine.java` (xvfb): Tools > Music Engine..., right-click > Open in Music Engine, piano-roll mouse
  edits + undo, the standalone program as a separate process, screenshot.
