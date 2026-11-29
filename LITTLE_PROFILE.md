# Little profiles (littlefart / `.toot`): viewing and recolouring (Toolkit-ATBR)

This fork can open a **little profile** (the "littlefart" save, which you also keep as `.toot`), show
what's in it, and edit the **player colours** other players see (primary, secondary, tertiary,
emphasis). It edits profile files only.

## What was already in the toolkit
| Piece | Where | What it does |
|---|---|---|
| `SaveArchive` | `lib/cwlib/.../types/archives/SaveArchive.java` | Reads and writes FAR2–FAR5 save archives. Already detects the PS4 little-endian key. |
| `RLocalProfile` | `lib/cwlib/.../resources/RLocalProfile.java` | The little profile's root resource: player, inventory, pod, and so on. |
| `RSyncedProfile` | `lib/cwlib/.../resources/RSyncedProfile.java` | Holds the colours, the sackboy Thing and the unique number. |
| `Psyncer` | `toolkit/.../executables/Psyncer.java` | CLI that dumps or replaces a littlefart's synced profile as JSON. |
| Savedata menu | `Toolkit.java` | Big Profile, Profile Backup, Vita Profile, and *Swap FAR4 Endianness (PS3/PS4)*. There was no little-profile viewer. |

## What each colour does (LBP3, PS4)
Confirmed in-game: the user tested the editor and checked screenshots (test palette: primary #FFEC1300 red, secondary #FF000000
black, tertiary #FF15FF00 neon green, emphasis #FFE6D71E yellow):

| Field | Editor label | What it colours |
|---|---|---|
| `primary` | **Primary — Popit accents** | Popit accents: section labels, selection box, page dots, arrows. The wiki also lists tooltips, adaptive costume pieces and player ownership. |
| `secondary` | **Secondary — Popit gradient top** | The **top** of the Popit background gradient. The wiki calls LBP3 secondary "menu backgrounds". |
| `tertiary` | **Tertiary — Popit background / gradient bottom** | The lower, main part of the Popit panel / background gradient. |
| `emphasis` | **Emphasis — emphasised text (unconfirmed)** | Not visible on the Popit. The [Imagisphere wiki](https://wiki.imagisphere.me/Player_Color) says LBP2/LBP3 use it for emphasised text (strings wrapped in `<em></em>`). This isn't confirmed in-game, and neither CWLIB nor the PlayerColour script (g43458) says more. It only defines it as the 4th palette colour. |

Hover a colour name in the editor to see these notes. The CLI's usage text lists them too.
These labels differ from the wiki's LBP3 list (primary = highlights, secondary = backgrounds,
tertiary = accents). The table above follows what the user saw in-game.

## Format notes
* A little profile is a **FAR4 save archive**, with its table and a key at the **end** of the file ("FAR4" trailer).
  * PS3 writes the key big-endian.
  * PS4 writes it **little-endian**. The resources inside are the same.
* The archive root is `LOCAL_PROFILE` (RLocalProfile). It has a hash dependency on a `SYNCED_PROFILE` (RSyncedProfile).
* `RSyncedProfile` stores, in order: `..., uniqueNumber, primary, secondary, tertiary, [emphasis]`.
  * Each colour is a 32-bit `0xAARRGGBB`.
  * Emphasis exists from resource version 0x3a7 (LBP2 and later).
  * In LBP3 resources (rev 0x21803f9, compression flags 7) the colours are written as **varints**, so the byte length can change with the value.
* The bigfart (UGC) is a separate file and isn't touched.
* LBP1/LBP2 PS3 little profiles use the same structure with a big-endian key. LBP1 (≤0x3a6) has no emphasis colour. Only the PS4 LBP3 sample was tested.

### Your sample (`.toot`, 432,792 bytes)
* FAR4, little-endian key (PS4), game revision 0x021803f9, 8 resources, no hashinate.
* Local profile: player `grevlar`, 9246 inventory items.
* Synced profile colours: **#FFBE3C96 / #FF000000 / #FF683DBF / #FFE6D71E** (the unedited Funkian palette).

## How editing works
1. Only the colour bytes in the synced profile's payload are patched. The rest of that payload is kept byte-for-byte.
2. It's recompressed with the same revision and flags, and the original dependency table is kept.
3. In the local profile, the one 20-byte reference to the old synced-profile hash is swapped for the new one. Nothing else is re-serialized.
4. The archive is rebuilt with the same FAR4 key and endianness. Saving with unchanged colours writes the original bytes kept in memory (the source file does not have to still be on disk).

**Verified on the sample:**
* After recolouring, every other resource is identical.
* The local profile differs only in the 20 hash bytes.
* Setting the colours back to the originals reproduces **the original file byte-for-byte**.

## Using it
### GUI
1. Run `java -jar toolkit-atbr-linux-amd64.jar`, or `toolkit-atbr-windows-amd64.jar` on Windows.
2. Open **File → Open Little Profile...** (also under *File → Load → Savedata → Little Profile*). Any file name is accepted (`.toot`, `LITTLEFART`, ...).
3. The table shows the readable fields:
   * archive and platform, game revision, local and synced hashes;
   * player and owner, inventory count, pod level, unique number;
   * the colours.
4. Edit a colour in one of these ways:
   * type `AARRGGBB`, or `RRGGBB` (alpha is then FF), and press Enter;
   * or use **Pick...**, which keeps the existing alpha byte.
5. Save:
   * **Save As...** suggests `<name>_edited.toot`.
   * **Save (keeps .bak)** overwrites the file after copying a non-empty target to a timestamped `<file>.yyyyMMdd-HHmmss.bak` (empty targets are not backed up, and an existing backup is never replaced with a smaller or empty file).
   * The original file is kept in memory, so a save does not re-read the source from disk. After writing, the toolkit checks that the output is non-empty and still opens as a little profile. Writes go to a temp file first, then replace the destination, so a failed write cannot truncate it to 0 bytes.
6. **Revert** reloads the file from disk.

### CLI
```
java -cp toolkit-atbr-linux-amd64.jar executables.LittleProfileTool info  profile.toot
java -cp toolkit-atbr-linux-amd64.jar executables.LittleProfileTool set   profile.toot out.toot \
     --primary FFBE3C96 --secondary FF000000 --tertiary FF683DBF --emphasis FFE6D71E
```

## Safety and limits
* Keep a backup of the original save.
* PS4 saves must be decrypted to get the littlefart out, then put back and re-encrypted with your save tool (e.g. Apollo). This tool only reads and writes the decrypted file.
* If a save has a non-empty hashinate, it's recomputed on save. The PS4 sample has none, so that path is untested.
* Colours are written as-is. Whether the game or server accepts off-palette values is up to the game. Your hand edits suggest it does.
* Other fields are read-only for now.
* LBP1 profiles (resource version 0x3a6 or lower) have no emphasis colour, so the editor hides that row.
* Some LBP3 resources, such as one image entry in the sample, aren't serialized resources. They're passed through untouched.

## Files
* `lib/cwlib/src/main/java/cwlib/types/save/LittleProfile.java`: loading, `describe()`, colour patching and saving.
* `lib/cwlib/src/main/java/cwlib/resources/RSyncedProfile.java`:
  * now records where the colours sit in the payload;
  * also fixes `creatureToPodAs` being serialized from `creatureToSpawnAs`.
* `toolkit/src/main/java/toolkit/windows/utilities/LittleProfileEditor.java`: the dialog.
* `toolkit/src/main/java/executables/LittleProfileTool.java`: the CLI.
* `Toolkit.java` (menu items) and `FileChooser.java` (absolute default paths).
