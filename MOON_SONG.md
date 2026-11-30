# Moon Song (Pod Sackbot Glitch)

A well-known LBP community glitch: a custom **moon** for your Pod with a **Sackbot glued to it**.
That Sackbot's **Act behaviour** holds a recording, and the recording includes a voice clip. When the
moon loads in your Pod, the Sackbot "performs" the recording and its voice clip plays. Anyone who
visits your Pod hears it too. The template `File > New > From Template > Moon Song (Pod Sackbot Glitch)`
(CLI: `NewModFromTemplate moon`) swaps that clip for your audio.

## How it works, in plain words

1. **The item is a moon, not an object.** The plan's inventory entry is type `USER_PLANET`,
   sub type `1` = `MOON`. That's the item type the game uses for a saved, custom-decorated planet.
   The root Thing is the moon itself: script `g21454`, named `moon2`, with `Spin`, `Pitch`,
   `SpinSpeed` and `OriginalPos` fields, and mesh `g15982`. Every other Thing is parented to it, so
   everything rides along on the moon.
2. **There's a whole Sackbot on the moon.** Thing 8 is a Sackbot: `PCreature`, `PCostume`, `PNpc`,
   a `PMicrochip` circuit board, plan GUID `g86908`, character settings `g8389`, at about half size.
   Its board (Thing 16) holds one behaviour (Thing 22): `sackbotBehavior.type = 4`, the **Act**
   behaviour that replays a recorded performance. The board has no input wires, so the behaviour is
   simply on (inferred: an unwired behaviour chip is active).
3. **The recording is fake, and that's the trick.** A Sackbot recording is a stream of inputs, one
   entry per 1/30 s (`offsetBuffer`), plus a VoIP clip (`actingData.VoIPRecording`). In real recordings
   from grevlar's profile, `offsetBuffer` holds rising offsets into thousands of input bytes. In the
   glitch moon it's **one input byte (0) replayed for 5,411 frames**: all offsets are 0. So the
   Sackbot stands still for 180.37 s while its 180.34 s clip (9,017 Speex frames) plays.
   `5411 = ceil(9017 x 0.6)`: exactly enough 1/30 s frames to cover the clip. A Sackbot item in his
   profile, *"Minions immortal music extended Sackbot"* by EBOOT_BINformat, has the identical shape:
   one input byte, all-zero offsets, a 141.78 s clip, and `4254 = ceil(7089 x 0.6)`.
4. **A music object is always on.** Thing 14 is a music player: script `g18256` with fields
   `FSB = g125297`, `SettingsFile = g125316`, `Pair_0_Volume = 0`, the other pairs 1, a radius trigger
   of 600, and a sticker. Thing 15 is a NOT gate with no inputs, so it's always on, and it feeds the
   music player. Its purpose is a guess: probably to override the Pod's own music so the song is
   heard. The template leaves it alone.
5. **A tweaker on the Sackbot's board** (Thing 21, `PPhysicsTweak`, plan `g73985`) most likely keeps
   it in place (inferred).

Formats: the plan is LBP2 format (r1016) and the clip is r830. LBP3 loads both, the same way it
loads old items in profiles. In the mod, the clip row has **no GUID** (hash only) and the plan row is
GUID 1. The archive is FAR4 with a hashinate.

## Limits

* No length field caps the clip. The only length tie is the recording's frame count,
  `ceil(clip frames x 0.6)`, which the template sets.
* Proven lengths: 180.34 s (this moon) and 141.78 s (the Minions Sackbot). The template warns above
  180.3 s and refuses over 600 s.
* The clip is 8 kHz mono Speex at quality 8, the game's VoIP format, so music sounds like a phone
  call. Speex frames need the libspeex terminator padding (see VOIP.md); the template's encoder
  writes it.
* Whether a clip shorter than the recording, or the recording itself, loops isn't known yet. Test
  mod 3 answers it.

## Getting it onto the moon (inferred, check in game)

Install the mod the same way as the original. The item is a moon (`USER_PLANET`/`MOON`), so it should
be listed with the planets in the Pod customisation section of your Popit. Pick it as your moon,
then look at or go to the moon in your Pod. Each test mod replaces the same item (plan GUID 1), so
install one at a time.

## What the template changes

The output is a minimal delta from the base mod, built at the file level, because cwlib's `Mod`
can't keep a GUID-0 row.

* The clip is re-encoded in the base clip's format: r830, flags 7, quality 8, terminator padding.
* In the plan's Thing data, exactly two places change: the clip hash in `actingData.VoIPRecording`,
  and the `offsetBuffer` count (`ceil(frames x 0.6)`, still all zeros). The dependency table replaces
  the clip hash in place, so the order is kept.
* Title, description and author are optional. `--keep-details` keeps the base's name and creator
  byte for byte. The LBP2 creator is a bare handle with no platform bytes, and the Things'
  `PGroup` creators are never touched.
* data.map keeps its rows, paths, timestamps and GUIDs, with new hashes and sizes. data.farc is
  rebuilt with the base's save key and a fresh hashinate. Re-running the base clip through the
  template reproduces the original data.farc, data.map and config.json **byte for byte**
  (`tests/MoonSongIdentity.java`).

The Toolkit's mod editor can't open these mods because of the GUID-0 row. It now says so clearly
instead of throwing a NullPointerException.
