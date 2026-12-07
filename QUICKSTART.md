# Quickstart (Toolkit-ATBR, LBP3 PS4)

A short guide to making your first LittleBigPlanet 3 PS4 mod with **Toolkit: Alternate Branch**.
Every menu path below is what the app shows. When you want more detail, follow the links at
the end of each step.

> **Back up first.** Copy your saves and game files somewhere safe before you edit anything.
> A bad edit can corrupt a save or your game data. Toolkit-ATBR offers to mark base game data
> **Read Only** (File > Read Only) so it can't be overwritten by accident. Say yes.

## 1. Install Java

Toolkit-ATBR needs **Java 17 or newer** (64-bit).

- Check with `java -version` in a terminal or Command Prompt.
- If it's missing or older than 17, install a JDK or JRE 17+, e.g. [Adoptium Temurin](https://adoptium.net/).
  On Linux, your package manager works too (e.g. `sudo apt install openjdk-17-jre`).

## 2. Run the toolkit

Download the jar for your system (or build it, see the README), then:

- **Windows:** double-click `toolkit-atbr-windows-amd64.jar`, or run
  `java -jar toolkit-atbr-windows-amd64.jar`.
- **Linux:** `java -jar toolkit-atbr-linux-amd64.jar`.

The first time, a **Welcome** popup lists the first steps. Reopen it any time with
**Help > Welcome / Quickstart**.

## 3. Get your own game files

Toolkit-ATBR ships **no game files**. It works on the files from **your own copy** of LBP3 for
PS4, e.g. a dump of the game you installed on your own console. The toolkit only needs:

- the **FileDB**: `blurayguids.map` (a `.map` file listing every game file by GUID);
- the **file archive(s)**: `data.farc` (plus any other `.farc` that goes with your `.map`).

Copy them to your computer. Keep the originals untouched.

## 4. Load your game data

1. **File > Load > Gamedata > FileDB (.MAP)** and pick `blurayguids.map`.
2. **File > Load > Gamedata > File Archive (.FARC)** and pick `data.farc` (repeat for other archives).

The FileDB opens in a tab. Expand the folders to **browse assets**. Selecting an entry shows its
details and a preview (textures, item names and icons). Right-click an entry for **Export...**
(PNG, OBJ/glTF, JSON, Mod...), **Extract...** and **Replace...**.

Know an item's GUID? **Edit > Find by GUID...** (**Ctrl+G**) jumps straight to it
(`1022588`, `g1022588` or `0xF9A7C`).

## 5. Build the template bases

The Sticker and Model templates sit on three retail items (a screw, a sandwich and an egg
sticker). The toolkit copies them out of your loaded game data, once:

**Tools > Templates > Build Template Bases from My Game Files...**

They're saved in `~/.toolkit-atbr/template-bases` (never shared). If you forget, a template
reminds you which files to load and offers to build them.
More: [TEMPLATES.md](TEMPLATES.md#retail-bases-built-from-your-game-files).

## 6. Make your first mod from a template

**File > New > From Template**, then pick one:

- **Sticker...**: an image (PNG/JPG) becomes a sticker.
- **Model...**: an `.obj` / `.glb` / `.gltf` model and its texture become a decoration or a
  placeable object.
- **Magic Mouth...**: an audio clip becomes a Magic Mouth's voice.
- **Moon Song (Pod Sackbot Glitch)...**: an audio clip becomes the song the Sackbot plays on
  your moon ([MOON_SONG.md](MOON_SONG.md)).
- **Custom Shirt (LBP Loves Chile)...**: pick a base (colour) image and a logo; every
  character's LBP Loves Chile shirt gets them. Needs your LBP3 `.map` + `.farc` loaded (the
  shirts come from your game data). Install the mod into your profile.

Fill in the title, description and author, and choose where to save the `.mod`. Before it's
saved, **Review Plans Before Saving** lists the plans in the mod: select one and click
**Edit Details...** to change its title, description, creator, icon or category, then
**Continue** (or **Cancel** to save nothing). Tick **Don't ask again** to skip it; turn it back on
in **File > Settings > Templates > Review Plans Before Saving**. The result window lists what was written
and offers to open the mod.
More: [TEMPLATES.md](TEMPLATES.md), [MODEL_IMPORT.md](MODEL_IMPORT.md).

## 7. Install or export mods

- **Open a mod:** **File > Load > Mod**.
- **Install into a save:** load your (decrypted) Big Profile with
  **File > Load > Savedata > Big Profile**, select it, then **Tools > Install Mod(s)** and pick
  your `.mod` files. Save with **File > Save** (or **Save as...** for a copy).
  PS4 saves have to be decrypted and re-encrypted with your save tool (e.g. Apollo); the
  toolkit only edits the decrypted files.
- **Export a mod:** right-click an item (a plan) in a FileDB, profile or mod, then
  **Export... > Mod > Hash**. **Tools > Quick Hash Folder...** packs a whole folder of plans
  into one mod ([QOL.md](QOL.md)).
- **Restore your own creations** from a Big Profile into mods: [PROFILE_RESTORE.md](PROFILE_RESTORE.md).

## 8. Edit your Popit colours

1. **File > Open Little Profile...** (also **File > Load > Savedata > Little Profile (.toot / littlefart)...**)
   and pick your decrypted little profile (`.toot` / `LITTLEFART`).
2. Change the four colours with the swatches, hex fields or **Pick...**.
3. **Save (keeps .bak)** keeps a timestamped backup; **Save As...** writes a copy.

More: [LITTLE_PROFILE.md](LITTLE_PROFILE.md).

## 9. Replace a voice clip (VoIP)

Recorded voice clips (`.vop`) can be swapped for your own audio:

1. Open the mod or profile that has the clip and find the VoIP recording entry.
2. Right-click it: **Export... > WAV** saves the clip as a WAV;
   **Replace... > VoIP from audio (WAV/OGG/MP3...)** encodes your audio in the clip's own format
   and updates whatever speaks it.

**Tools > VoIP Clip Converter...** converts between `.vop` and WAV without a mod. Clips are
always 8 kHz Speex, the game's own quality. MP3/OGG need `ffmpeg` on your PATH.
More: [VOIP.md](VOIP.md).

## Detailed docs

- [README.md](README.md): features and what's bundled
- [TEMPLATES.md](TEMPLATES.md): every template, the command line, adding your own
- [MODEL_IMPORT.md](MODEL_IMPORT.md): model import options
- [MOON_SONG.md](MOON_SONG.md): the Moon Song template
- [VOIP.md](VOIP.md): voice clips
- [LITTLE_PROFILE.md](LITTLE_PROFILE.md): the Popit colour editor
- [PROFILE_RESTORE.md](PROFILE_RESTORE.md): Big Profile to restore mods
- [QOL.md](QOL.md): Quick Hash Folder, Find by GUID, `.dec` exports, Read Only
- [CHANGELOG.md](CHANGELOG.md): what changed
