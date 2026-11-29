# Big Profile → restore mods (Toolkit-ATBR, LBP3 PS4)

`executables.ProfileToMods` splits every user-created item and moon slot in a Big Profile
(`bigfart` / Garlic `.bin`) into small `.mod` files you can install back into any working
profile. `executables.CheckRestoreMods` checks them against the profile they came from.

```
java -cp toolkit.jar executables.ProfileToMods <bigprofile> -o <folder> [--per-mod 10] [--author name]
java -cp toolkit.jar executables.CheckRestoreMods <bigprofile> <folder> [restored.bin]
```

## Layout

`<folder>/<Category>/<Type>/<category>-<type>-NN.mod`, at most `--per-mod` items per mod.

* **Category**: the Popit page: Objects, Stickers, Costumes, Materials, Decorations, Music,
  Readymades, Gadgets, Gameplay Kits, Pods, Tools, Costume Materials... plus **Levels** and
  **Adventures** (your moon).
* **Type**: the category the item had in the profile (My Objects, Community Objects,
  Community Photos, My Paintings, Torso, Outfits, Basic Materials...). Items with no
  category fall back to their costume slot, or `Uncategorized`.
* `index.csv`: every item/level: title, original hash, mod file, profile category,
  creator/location, how many resources were bundled, how many base-game GUIDs it uses, and
  any hash it references that the profile doesn't store.
* `mods.csv`, `README.txt`.

## What goes in a mod

* The root (plan, level or adventure) and everything it depends on **by hash** that the
  profile stores, found by walking dependency tables (plus whatever the profile's item /
  slot entry points at: icons, photo data). Data is copied byte for byte.
* **Base-game rule**: GUID references are always the game's (base game / DLC) and are
  never bundled. A hash whose data isn't in the profile is also left as a reference (the
  game resolves it from its own data) and is listed in `index.csv`. A Big Profile only
  stores data the game saved for you, so anything found in it by hash is treated as custom.
* `inventory.json`: the original `InventoryItem` / `Slot` from the profile (serialized
  at the profile's revision, base64) plus the category and creator/location strings.
  Plans keep their own inventory details too, so the mod still works without it.
* Rows get GUIDs from `0x0A000000` up, unique across the whole set (content itself is
  hash-referenced, the GUIDs only name the rows).

## Installing

**Tools > Install Mod(s)** with a Big Profile selected. For mods with `inventory.json`
(`cwlib.types.mods.ModInstaller`):

* dependency rows are added as plain data (no stray inventory items for sub-plans);
* each item comes back with its original details, flags and UID (a new UID if taken),
  and its category/creator strings are re-added to the profile's string table;
* each level/adventure comes back as a moon slot with its original slot ID when free;
* installing the same mod twice doesn't duplicate anything.

Mods without `inventory.json` install as before, except that a plan's category and
location LAMS keys are now looked up in the profile's string table instead of keeping the
plan's stale indices.

## Checks (`CheckRestoreMods`)

Every mod reloads; every row's SHA1 matches and is byte-identical to the profile's copy
(so nothing that isn't in the profile, e.g. base-game data, is bundled); every resource
parses (plans down to their thing data, levels, adventure data, meshes, materials,
textures, photos, VoIP); every hash dependency the profile has is in the same mod; every
item and slot is in exactly one mod. Then it installs all mods into an empty copy of the
profile, saves and reloads it, and compares items, slots and data with the original.
