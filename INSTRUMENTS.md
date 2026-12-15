# Packing all instruments into one mod

`executables.PackInstruments` reads **your own** LittleBigPlanet 3 (PS4) game data and writes one
`.mod` holding every instrument plan plus every file those instruments depend on (textures, materials,
meshes, sound banks, scripts...). Nothing in your game files is changed, and no game data is ever part of
this repository: the tool only contains the plain-text list of instrument paths
(`toolkit/src/main/resources/instrument-plans.txt`, 86 plans).

## In the Toolkit (no command line)

1. Load your game data: open the game's file database (the `.map`) and its archives (the `.farc` files) with **File > Open**.
2. **Tools > Pack Game Plans into Mod...** (it says so if nothing is loaded yet).
3. Leave **Pack** on **All instruments (86)** (or pick **Instruments by name filter**, or **Custom list file...**), set the title, author, platform (PS4 by default) and where to save the `.mod`.
4. Press **Pack**. A progress bar runs in the background; when it's done a summary shows how many instruments were packed, the file count, the size and whether the check passed. **Show details...** lists any missing plans or skipped files.

The dialog reads the game data already loaded in the Toolkit; there is no folder to pick. Test: `tests/GuiPackPlans.java` (xvfb).

## Run it from the command line (Windows)

You need Java 17+ and the Toolkit jar (`toolkit-atbr-windows-amd64.jar`) built from a version that has this
tool. In a Command Prompt:

```
java -Xmx4g -cp toolkit-atbr-windows-amd64.jar executables.PackInstruments "D:\LBP3\extracted" -o "C:\Users\you\Desktop\LBP3-Instruments-all.mod"
```

or with the wrapper next to the jar:

```
pack-instruments.bat "D:\LBP3\extracted" "C:\Users\you\Desktop\LBP3-Instruments-all.mod"
```

The game location can be a folder (searched for `.map` and `.farc` files, also used as the place to look for
loose extracted files under their game paths), a `.map` file, a `.farc` file, or several of those. Example with
explicit files:

```
java -Xmx4g -cp toolkit-atbr-windows-amd64.jar executables.PackInstruments D:\LBP3\blurayguids.map D:\LBP3\data.farc D:\LBP3\dlc.farc -o out.mod
```

Options: `--list file` (your own list of game paths), `--filter` (also add every plan in the map whose file name
starts with `instr_` or contains `instrument`), `--only-filter`, `--language en-us`, `--title`, `--author`,
`--id`, `--platform`, `--exclude regex`, `--no-verify`. Run without arguments for the full help.

## What it does

1. Loads the map(s) and archives, and the game's language table (English by default) to name the items.
2. Looks every listed plan up in the map by path (falling back to a unique file name match).
3. Follows every dependency (GUID or hash), recursively. Anything it can't find (not in the map, or in the map
   but with no data) is skipped and listed, never fatal.
4. Writes one mod: files keep their game paths and GUIDs and are byte for byte what the game has, platform
   `ps4`, a unique mod ID, and an `inventory.json` with one item per instrument (title, category, location,
   icon) so each instrument shows up as its own item when the mod is installed into a profile.
5. Reopens the mod and checks it: every file's SHA1, every reference between files, plan count, inventory.

Exit code 0 means the written mod passed its own check.

## Test

`java -cp toolkit.jar tests/PackInstrumentsTest.java` builds a synthetic game (a real `.map`, two real
`.farc` files, a loose file, plans with shared, hash-only, missing and excluded dependencies), runs the packer
and the command line, and checks the reopened mod. `--fixture some.mod` repeats the check with a real mod
treated as a game.
