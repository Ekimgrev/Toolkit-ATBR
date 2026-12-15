# Toolkit: Alternate Branch (Toolkit-ATBR)

![Toolkit: Alternate Branch](docs/images/toolkit-atbr.png)

> **New here? Start with the [Quickstart guide](QUICKSTART.md)**: install Java, load your own
> game files, build the template bases and make your first mod in a few minutes.

# AI Disclaimer
I won't try to hide it;
This tool was made with AI, starting with [craftworld-foolkit](https://github.com/LBPHaxMods/craftworld-foolkit) as a base.
I'm sorry to anybody who dislikes that sort of thing. This tool is being developed with the idea of making modding more
accessible to the community as a whole.
Also, ignore my dads other repositories. This isn't my GitHub account.

# About

**Toolkit: Alternate Branch** (Toolkit-ATBR) is an alternate branch of
[craftworld-foolkit](https://github.com/LBPHaxMods/craftworld-foolkit) by
[LBPHaxMods](https://github.com/LBPHaxMods). It is an independent fork aimed at
LittleBigPlanet 3 on PS4. It is not the upstream project, and work here is not submitted
back to LBPHaxMods.

Toolkit-ATBR builds on [Craftworld Toolkit](https://github.com/ennuo/toolkit) by
[ennuo](https://github.com/ennuo), an extended version of
[farctool2](https://github.com/philosophofee/farctool2) by
[philosophofee](https://github.com/philosophofee/) for modding the mainline LittleBigPlanet
series, and on the craftworld-foolkit fork with quality-of-life work by
[Pacomatic](https://github.com/Pacomatic1).

# Features

## New in Toolkit-ATBR

**Model import** ([MODEL_IMPORT.md](MODEL_IMPORT.md))
- Import Wavefront OBJ, glTF 2.0 (`.glb` / `.gltf`) or a toolkit mesh JSON into an LBP mesh
  with **Replace > Model**, or from the command line (`ImportModel`, `ImportModelToMod`).
- Takes the skeleton, materials, costume flags and revision from a template mesh, and writes
  PS4-safe output (`gamedata_orbis` paths, retail-style vertex layout).
- Scale, fit-size, rotate, center, UV generation, material remaps and bone binding options.
- An optional diffuse texture is written as PS4 GTF (DXT1/DXT5) with mipmaps.

**New from Template** ([TEMPLATES.md](TEMPLATES.md))
- **File > New > From Template**: turn an image, a model or an audio clip into a finished
  LBP3 PS4 `.mod` in one step (also `NewModFromTemplate` on the command line).
- **Sticker** and **Model** templates (decoration or placeable object, with material
  choices). Their retail bases are **built from your own game files**: load your
  `.map` + `.farc`, then **Tools > Templates > Build Template Bases from My Game Files**
  (or `BuildTemplateBases`).
- **Magic Mouth** template: your audio becomes a Magic Mouth's voice clip, with the clip
  length patched to match.
- **Moon Song (Pod Sackbot Glitch)** template: puts your audio on the community glitch moon's
  Sackbot recording ([MOON_SONG.md](MOON_SONG.md)).
- **Custom Shirt (LBP Loves Chile)** template: your base and logo images on every character's
  LBP Loves Chile shirt, found in your own game data ([TEMPLATES.md](TEMPLATES.md#custom-shirt-lbp-loves-chile)).
- Before a template mod is saved, **Review Plans Before Saving** lets you edit each plan's
  title, description, creator, icon and category.
- Templates are data-driven (`templates.json`); extra templates can sit beside the jar.

**VoIP recordings** ([VOIP.md](VOIP.md))
- Decode `.vop` voice clips to WAV, encode audio into them, and swap clips in a mod:
  **Export > WAV** and **Replace** in the right-click menu, or `VoipTool`.
- The encoder pads the Speex stream the way the game's own recordings are, which fixed the
  Magic Mouth crash on PS4, and compensates the codec delay so export → replace → export
  lines up.

**Little profile editor** ([LITTLE_PROFILE.md](LITTLE_PROFILE.md))
- **File > Load > Savedata > Little Profile (littlefart)...** opens littlefart saves and edits the four
  player (Popit) colours with swatches, hex fields and a colour picker; also
  `LittleProfileTool`.
- Safe saves: only the colour bytes change, writes are atomic, a timestamped `.bak` is kept,
  and the result is re-checked after saving.

**Big Profile restore** ([PROFILE_RESTORE.md](PROFILE_RESTORE.md))
- `ProfileToMods` turns every user-made item and moon level in a Big Profile into organised
  restore mods; `CheckRestoreMods` verifies them.
- **Install Mod(s)** puts items and slots back exactly as they were, using the mod's
  `inventory.json`.

**Mod platform** ([MOD_PLATFORM.md](MOD_PLATFORM.md))
- A mod's `config.json` records whether it is a PS3, PS4 or Vita mod; set it in **Mod > Edit...**
  (with a **Detect** button), and it is filled in on save when the files clearly show it.

**Instruments** ([INSTRUMENTS.md](INSTRUMENTS.md))
- **Tools > Pack Game Plans into Mod...** packs every LBP3 instrument plan and all its dependencies from the
  game data you have loaded into one mod, each instrument as its own named inventory item. The same job runs
  from the command line as `PackInstruments` (`pack-instruments.bat`).

**Music Engine** ([MUSIC_ENGINE.md](MUSIC_ENGINE.md))
- **Tools > Music Engine...** (or the standalone `music-engine-<platform>.jar`) plays LBP music sequencers with
  the game's own instrument samples, shows a piano roll and every synth setting, edits notes with undo, and
  exports WAV, MIDI and a game-ready PS4 mod.

**Quality of life** ([QOL.md](QOL.md))
- **Tools > Quick Hash Folder...**: pack every plan in a folder into one hash-referenced mod.
- **Edit > Find by GUID...** (Ctrl+G): jump to an entry by GUID (`1022588`, `g1022588`, `0xF9A7C`).
- **MOL Viewer**: right-click a mesh > **View Model** (or **Tools > MOL Viewer...**, or the standalone `mol-viewer-<platform>.jar`) to orbit around it solid, wireframe or textured, with bones and stats.
- **Edit in External Editor**: right-click a texture, edit the PNG in your image editor, and every save re-imports it (format kept).
- Decompressed exports are named `.dec` (`foo.plan` → `foo.plan.dec`).
- Per-file **Read Only** flag that blocks accidental in-place writes to game data and saves.
- **Dependencies tab** with the full right-click menu (Replace, Export, Extract, Delete...);
  replacements update the hash chain (texture → material → mesh → plan).
- Export > Mod with hashinate keeps base-game references it can't load instead of turning
  them into null references.
- Parser fixes found on real LBP3 PS4 profiles (quests, live-streaming choice switches) and
  `CheckModPlatform` / `InspectMesh` helpers.

## From Craftworld Toolkit
- Read and edit gamedata files and resources from every mainline LittleBigPlanet game
- Browse FileDBs (`.map`) and FARC archives
- Texture viewing, exporting, and importing
- Model exporting to either Wavefront OBJ or glTF 2.0
- Convert inventory items, levels, and other common resources to/from JSON
- Save editor: edit levels and items in your Big Profile
- Pack/Slot editor for modifying story levels and extra content
- Mod file install/export to both game and save data

Back up your files before editing them: a bad edit can corrupt a save or game data.

# What's bundled

Toolkit-ATBR's code is MIT licensed (see [LICENSE](LICENSE); Copyright (c) 2024 ennuo).
The repository and the release jars contain **no files from the LittleBigPlanet games** (Sony
Interactive Entertainment / Media Molecule):

- The retail template bases (screw decoration, sandwich object, egg sticker) are **built on your
  machine from your own LBP3 PS4 game data**: load your `blurayguids.map` and `.farc` archives
  (File > Load > Gamedata), then **Tools > Templates > Build Template Bases from My Game Files...**
  (or `BuildTemplateBases --map ... --farc ...`). They go to `~/.toolkit-atbr/template-bases`,
  never into the repo. See [TEMPLATES.md](TEMPLATES.md#retail-bases-built-from-your-game-files).
- The built-in Sackboy skeletons (`characters.boneset`, for `--skeleton`) and the Sackboy
  animation template (`template.anim`, for animation import) aren't shipped either. Put your own
  copies in `~/.toolkit-atbr/game-files/` (or `$TOOLKIT_ATBR_GAME_FILES`), or import against a
  template mesh from your game instead.
- The slot images (`images/slots/`) are original placeholder art, not LBP logos.
- Two template bases are bundled, both user-made items, not game files:
  - `moon-song-sackbot.mod`, the community glitch moon, shared with the permission of its
    creator, qoreqore;
  - `magic-mouth-voice.mod`, grevlar's own "Test Voiceclip" Magic Mouth.
- GUID lists (`gmat_lbp1.txt`, `poppet_lbp1.txt`) are plain lists of numbers used to look things
  up in your game data.

# Building
Just get [maven](https://maven.apache.org/) and JDK 17, and run the shell scripts I made. So long as you installed maven correctly, this should work. Hopefully.

The build should appear in `./toolkit/target/`.

(Tested on Windows with maven 3.9.11, JDK 17, but it's one simple command so I **hope** that it's the same for other platforms.)
