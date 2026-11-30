# Toolkit: Alternate Branch (Toolkit-ATBR)

![Application](https://github.com/ennuo/toolkit/assets/67672427/b24a1bb0-eefc-4c5d-bc38-173e949e3154)

# About

**Toolkit: Alternate Branch** (Toolkit-ATBR) is an alternate branch of
[craftworld-foolkit](https://github.com/LBPHaxMods/craftworld-foolkit) by
[LBPHaxMods](https://github.com/LBPHaxMods). It is a private, independent fork aimed at
LittleBigPlanet 3 on PS4. It is not the upstream project, and work here is not submitted
back to LBPHaxMods.

Craftworld Toolkit, which this branch is based on, is an extended version of
[farctool2](https://github.com/philosophofee/farctool2)
by [philosophofee](https://github.com/philosophofee/) designed to mod the mainline LittleBigPlanet
series.


A smug basement dweller, [Pacomatic](https://github.com/Pacomatic1), then decided to try forking this and see if he can add quality of life features to auto-import stuff and use bookmarks, because he is extremely lazy but also wants this to be easier for others.

Keyword: Try. I scarcely know Java, do not expect anything because I promise you, you **will** be disappointed. But if you wanna have a go at it, go crazy bud. I believe in you.

# Features
- Read and edit gamedata files and resources from every mainline LittleBigPlanet game
- Texture viewing, exporting, and importing
- Model exporting to either Wavefront OBJ or glTF 2.0
- Model importing from Wavefront OBJ, glTF 2.0, or JSON (see [MODEL_IMPORT.md](MODEL_IMPORT.md))
- Convert inventory items, levels, and other common resources to/from JSON
- Save editor, edit levels and items in your big profile
- Pack/Slot editor for modifying story levels and extra content
- Mod file install/export to both game and save data
- Quick Hash Folder, `.dec` decompressed exports, and read-only FARCs/profiles (see [QOL.md](QOL.md))

## Plans, assuming I do them 
First up, I want to understand what this thing is, mainly on account of me being new to Java.

I told you, don't get your hopes up.

But, if I succeed, then I can go to the actual fun:
- Importing more image formats than PNGs (imports. not exports.)
- Batch exports/extracts
- Better auto-detection of all the farcs that a blurayguid wants to use
- Bookmarks bar for saves and blurayguids (all the stuff you get from profiles)
- A 'simple mod creation wizard'. Import some files, give it a title and description, and get yourself a `.mod`. 
If it was not immediately obvious, this is mostly for quality-of-life.

As you can probably imagine, this is very buggy. The old Toolkit wasn't as buggy, but this stuff requires big changes so I'm 100% going to be adding a lot of bugs. If you still want to use it (*thank you~*) I recommend you back up your stuff first.

Even if this wasn't buggy, back up your stuff first. Bugs notwithstanding, you can poretty easily corrupt stuff with this. So be careful!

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