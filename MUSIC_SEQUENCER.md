# Music Sequencer to MIDI

Export an LBP3 Music Sequencer as a Standard MIDI File (Format 1, 96 PPQ).

- Right-click a **.plan** or level **.bin** > **Export... > Music Sequencer to MIDI (.mid)...**
- **Tools > Export Music Sequencer to MIDI...** picks a `.plan`, `.bin` or `.mod` from disk (in a mod, the first plan or level with music is used).

## How the sequencer maps to MIDI

| LBP | MIDI |
| --- | --- |
| `PSequencer.tempo` (BPM) | tempo meta event (4/4 time signature); 120 BPM when there's no sequencer |
| One grid square on the circuit board = 16 steps; one step = a 16th note | 24 ticks per step |
| Instrument position: component `x` is one square right of its left edge (any length), so start step = (round(x / 52.5) - 1) * 16 | note times offset by that |
| Board row + instrument type | one MIDI track (`Name [g129084] row N`) |
| `Note.y` | MIDI note number (unchanged) |
| `Note.volume` / `timbre` | velocity / CC74; changes inside a chained note become CC11 / CC74 ramps |
| Chained points (no end flag) up to the point with the end flag | one note, from the first point to the end point's step + 1; pitch changes become pitch bend (range 24 semitones, set with RPN 0) |
| `PInstrument.level` / `pan` | CC7 / CC10 |
| Drum kits | channel 10, with the kit's own LBP note numbers (not General MIDI drum notes) |

Other instruments get a General MIDI program guessed from the name. Every track also has `lbp:instrument` and `lbp:placement` text events (instrument ID and .rinst path, board x/y, length scale, level, pan, key, scale, loops, colour), so a later MIDI import can rebuild the board.

## Where the instrument IDs live

`PInstrument.instrument` is a resource reference (type INSTRUMENT) to an `.rinst` file under `gamedata/audio/music/instruments/<family>/<name>.rinst`, eg. `synth/sine_wave.rinst` = **g129084**. Saved/packed plans can point at it by SHA1 instead; the export then looks the hash up in the mod or the loaded FileDB/archives to get the GUID and path. Each `.rinst` lists its `.smp` samples (`gamedata/audio/music/samples/...`); the sequencer icon is a separate `gamedata/texture_library/ui/seq_instrument_*.tex`.
