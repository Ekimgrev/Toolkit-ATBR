# Music Sequencer to MIDI

Export an LBP3 Music Sequencer as a Standard MIDI File (Format 1, 96 PPQ).

- Right-click a **.plan** or level **.bin** > **Export... > Music Sequencer to MIDI (.mid)...**
- **Tools > Export Music Sequencer to MIDI...** picks a `.plan`, `.bin` or `.mod` from disk (in a mod, the first plan or level with music is used).

Music Sequencer MIDI export is **experimental**: turn on **File > Settings > Experimental > Enable Experimental Features** (off by default) to see these menu items. The change applies as soon as the Settings dialog closes.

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
| Drum kits | channel 10, notes remapped to General MIDI percussion (see below) |

Other instruments get a General MIDI program guessed from the name. Every track also has `lbp:instrument` and `lbp:placement` text events (instrument ID and .rinst path, board x/y, length scale, level, pan, key, scale, loops, colour), so a later MIDI import can rebuild the board.

## Where the instrument IDs live

`PInstrument.instrument` is a resource reference (type INSTRUMENT) to an `.rinst` file under `gamedata/audio/music/instruments/<family>/<name>.rinst`, eg. `synth/sine_wave.rinst` = **g129084**. Saved/packed plans can point at it by SHA1 instead; the export then looks the hash up in the mod or the loaded FileDB/archives to get the GUID and path. Each `.rinst` lists its `.smp` samples (`gamedata/audio/music/samples/...`); the sequencer icon is a separate `gamedata/texture_library/ui/seq_instrument_*.tex`.

## Drum kits

A kit's `.rinst` holds up to 8 samples and 9 **split notes** (raw MIDI numbers, the same scale as Note.y; high to low). Zone i plays sample i for notes from splitNotes[i+1] up to (not including) splitNotes[i]; the note is the sample re-pitched from its base note. baiyon_drums_1 (g148321) is `[87,84,60,48,36,30,24,12,0]`:

| LBP note | zone | sample | GM note |
| --- | --- | --- | --- |
| 12-23 (song uses 12) | [12,24) | kick.smp | 36 Kick |
| 24-29 (24) | [24,30) | snare_re_4.smp | 38 Snare |
| 30-35 | [30,36) | rim_re_3.smp | 37 Side Stick |
| 36-47 (36, 40) | [36,48) | h_1.smp | 42 / 44 Hi-Hat |
| 48-59 | [48,60) | hh.smp | closed hi-hat |
| 60-83 | [60,84) | hihat_open_re_3.smp | 46 Open Hi-Hat |
| 0-11 | [0,12) | h_2.smp | hi-hat |

The sample's file name picks the GM family; notes the song uses get distinct GM notes, so two zones of one family land on different notes. Without the kit's .rinst or samples in the mod or loaded databases, this standard layout (shared by most LBP kits) is used and a warning is shown. The table is stored in the drum track as `lbp:drumkit` and `lbp:drummap id=... lbp=12 gm=36 zone=6 sample=... family=Kick` text events.

When a song plays a drum sample at several pitches, all notes of the same GM family are ordered by LBP pitch and spread over the family's GM notes from low to high (a single pitch uses the family's usual note, eg. kick 36; more pitches than GM notes share notes). A recognized drum never keeps its raw LBP number. The lbp:drummap events list every LBP note.
