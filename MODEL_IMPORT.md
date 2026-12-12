# Model importing (OBJ / glTF / JSON -> .mol)

Toolkit: Alternate Branch (Toolkit-ATBR), an alternate branch of craftworld-foolkit by LBPHaxMods, adds a model importer. It turns Wavefront OBJ, glTF 2.0
(`.glb`/`.gltf`) or a toolkit JSON export back into a LittleBigPlanet mesh resource
(`.mol`, RMesh), either from the Toolkit window or from the command line.

* **JSON -> .mol is lossless**: a mesh exported to JSON and imported again is byte-identical
  to the original.
* **OBJ/glTF -> .mol uses a template mesh** (normally the mesh you're replacing) for
  everything those formats can't hold: skeleton, materials, costume data, revision and
  compression.

**New:** **File > New Mod from Template** (and `executables.NewModFromTemplate`) makes a
PS4 sticker, decoration or placeable object mod from an image or a model in one step; see
[TEMPLATES.md](TEMPLATES.md).

Contents: [GUI](#in-the-toolkit-window) | [Command line](#command-line) |
[PS4 / LBP3](#ps4-lbp3-read-this-first) | [Textures](#giving-a-model-its-own-texture) |
[Orientation](#orientation-and-size) |
[Data mapping](#how-data-is-mapped) | [Tools](#helper-tools) | [Limits](#known-limits)

## In the Toolkit window

Open a mod (or a FARC/MAP) so its MESH entries show in the tree, then:

* **Right-click a MESH entry > Replace > Model (OBJ/glTF)**: pick an `.obj`, `.glb` or
  `.gltf`. The current mesh is the template (skeleton, materials, costume flags, revision,
  compression), and the entry is replaced with the new mesh. Resources in the mod that
  pointed at the old mesh by SHA1 (eg. the decoration's plan) are updated to the new one
  automatically. This is the easiest way to swap a model. In a mod you're then offered to
  give the model its own texture (see [Textures](#giving-a-model-its-own-texture)).
* **Right-click > New > Resource > Model**: adds a new MESH entry. If a mesh is selected
  you can use it as the template; otherwise you're asked for a revision (0x272 = LBP1,
  0x3f8 = LBP2, 0x21803f9 = LBP3) and an optional built-in skeleton (SACKBOY for costumes).
* **New/Replace > JSON** (part of the original toolkit) is the lossless path for JSON exports.
* **The Dependencies tab has the full right-click menu.** Select a resource (eg. a plan), open
  its Dependencies tab and right-click a dependency: Replace (Replace, Decompressed, Model,
  Image, JSON, Dependencies), Export, Extract, Edit, Change Revision, Duplicate, Delete and the
  rest act on that dependency, without finding it in the asset browser. After a replace made
  there, every resource in the mod that referenced the old data by SHA1 (eg. the material
  using a texture, then the mesh, then the plan) is pointed at the new data, and the tab is
  rebuilt with the dependency selected again. Path/GUID edits, Duplicate, Zero and Delete are
  offered only when the dependency is in the database tab that's open.

### The sizing dialog

Both Model commands ask how big the model should be:

| Choice | What it does |
| --- | --- |
| Fit to the original mesh (N units) | Scales the model so its largest side matches the template's |
| Keep the file's units | No scaling |
| Fit to a size (units)... | Scales the largest side to the number you type |
| Multiply by a factor... | Multiplies every position by the number you type |

LBP units are large: Sackboy is roughly 80 tall and a thick layer is ~100 deep. A model made
in metres or inches (eg. a 6-unit teapot) is a speck in game unless it's scaled up. When
you're done, a summary lists the vertex/triangle counts and any warnings.

The GUI keeps the model's own position and axes. For a decoration you usually also want it
rotated, centred and sat on the surface, which the command line does (see
[Orientation](#orientation-and-size)).

## Command line

```
java -cp toolkit.jar executables.ImportModel <input> [options]
```

`toolkit.jar` is the toolkit jar for your platform (eg. `toolkit-atbr-windows-amd64.jar`).
Running it with no arguments prints the option list.

| Option | Meaning |
| --- | --- |
| `<input>` | `.obj`, `.glb`, `.gltf`, or a toolkit MESH `.json` export (JSON needs no template) |
| `-o, --output <file>` | Output `.mol` (default `<input>.mol`) |
| `-t, --template <file>` | Original mesh to take skeleton, materials and flags from: a `.json` export, a `.mol` resource, or a decompressed `.mol` (then give `-r`) |
| `-r, --revision <rev>` | Revision, eg. `0x272`, `569` or `0x272:0x4c44:0x2` (head:branchId:branchRevision). Used for headerless templates and when there's no template; overrides a template's own revision (compression flags follow it). Default `0x272` |
| `--raw` / `--full` | Write a headerless payload (for Replace > Decompressed) / a full resource. Default: same as the template |
| `--scale <f>` | Multiply all positions by f |
| `--fit-size <units>` | Rescale (about the model's centre) so the largest side is `<units>` |
| `--fit-template` | Rescale (about the model's centre) to the template mesh's size; don't use it for a piece already modelled in the template's space |
| `--rotate <x,y,z>` | Rotate by Euler angles in degrees, applied first (normals too) |
| `--center` | Centre the bounding box on the origin |
| `--sit <axis>` | Shift the model to one side of an axis, eg. `-y` |
| `--material <name>=<ref>` | Map an OBJ/glTF material name to a material (`g<guid>` or `h<sha1>`), repeatable |
| `--default-material <ref>` | Material for faces that can't be resolved |
| `--remap-material <old>=<new>` | Replace a material reference in the final output, repeatable |
| `--bone <src>=<dst>` | Rename a source bone onto a skeleton bone, repeatable |
| `--skeleton <type>` | Built-in skeleton with no template: `SACKBOY`, `GIANT`, `DWARF`, `BIRD`, `QUAD`. Needs `characters.boneset` in `~/.toolkit-atbr/game-files/` (or `$TOOLKIT_ATBR_GAME_FILES`): it's derived from retail meshes, so it isn't shipped; a costume `.mol` from your game as `-t` works instead |
| `--no-material-transfer` | Don't take materials from the nearest template triangle |
| `--no-skin-transfer` | Don't copy weights from the nearest template vertex |
| `--recalc-normals` | Ignore the file's normals and recompute them |
| `--no-uv-gen` | Don't box-project UVs when the file has none |
| `--no-pad` | Don't pad the vertex count to a multiple of 8 |
| `--no-edges` | Don't write the edge list |

Examples:

```
# Lossless JSON -> .mol
java -cp toolkit.jar executables.ImportModel screws.json -o screws.mol

# Edited OBJ, original mesh (exported to JSON or extracted as .mol) as the template
java -cp toolkit.jar executables.ImportModel edited.obj -t original.mol -o new.mol

# Template is a decompressed .mol (no header), so give its revision
java -cp toolkit.jar executables.ImportModel edited.obj -t original.mol -r 569 -o new.mol

# New costume piece on the built-in Sackboy skeleton for LBP2
java -cp toolkit.jar executables.ImportModel hat.glb --skeleton SACKBOY -r 0x3f8 -o hat.mol
```

Then open the mod in the Toolkit and use **Replace > Decompressed**/**Replace** on the mesh
entry with the new `.mol` (or use Replace > Model in the GUI to skip this step).

### Straight into a mod: ImportModelToMod

```
java -cp toolkit.jar executables.ImportModelToMod <in.mod> <model> -o <out.mod> [options]
```

Does what Replace > Model does, from the command line: replaces a mesh in a `.mod` (the old
mesh is the template), points the plan and anything else that used the old mesh at the new
one, and saves a new `.mod` (it never overwrites the input). Extra options:

| Option | Meaning |
| --- | --- |
| `-o, --output <file>` | Output `.mod` (required) |
| `--mesh <ref>` | Mesh row to replace: `g<guid>`, a GUID or its path. Default: the mod's only mesh |
| `--texture <image>` | Give the model its own texture (PNG/JPG), see below |
| `--texture-size <n>` | Largest texture side (default 1024) |
| `--title <text>` | Mod title |

All the mesh options above (`--fit-size`, `--rotate`, `--center`, `--sit`, ...) work too.

## PS4 (LBP3): read this first

The mesh format is the same on PS3 and PS4, but **materials are not**. A `.gmat` contains
compiled shaders: PS3 ones are Cg binaries, PS4 ones are ORBIS shaders. A PS3 material on
PS4 can't be drawn, so the object is invisible and can crash the game when placed. If the
mod overrides a shared material (eg. g11166 `palette_identity.gmat`), everything using
that material breaks too.

Rules for PS4 mods:

1. **Only use PS4 files**: assets ripped from the PS4 game have paths under
   `gamedata_orbis/`. Anything under `gamedata/` is from PS3, so don't put it in a PS4 mod.
2. **Import onto a PS4 template and reuse its materials.** Start from a known-working PS4
   mod (eg. a screw decoration), replace its mesh with your model, and keep its material
   and texture rows unchanged. The importer reuses the template's materials by default.
   To use another of the game's materials, point at it with
   `--remap-material h<sha1>=g<guid>`, and leave PS3 material/texture rows out of the mod.
3. **Run CheckModPlatform before installing**:
   `java -cp toolkit.jar executables.CheckModPlatform my.mod`. Every material and texture
   should say PS4, and no row should be a PS3 material.

Worked example (the teapot-on-screw test that works in LBP3 on PS4):

```
# screws.mol extracted from the working PS4 screw mod
java -cp toolkit.jar executables.ImportModel teapot.obj -t screws.mol \
     --fit-size 100 --center --sit -y -o teapot.mol
java -cp toolkit.jar executables.InspectMesh teapot.mol
```

Then open the screw mod in the Toolkit, use Replace on the screw's mesh entry with
`teapot.mol` (or do it in one step with Replace > Model and "Fit to a size: 100"), and save
the mod under a new name. Run CheckModPlatform on the result. Or all in one go:

```
java -cp toolkit.jar executables.ImportModelToMod screw.mod teapot.obj -o teapot.mod \
     --fit-size 100 --center --sit -y
```

## Giving a model its own texture

The model can use its own image instead of the template's texture, without breaking PS4
rules: the material the mesh already uses (eg. the screw's PS4 `screw.gmat`) is **copied**,
the copy's diffuse texture is replaced with your image, and the mesh is pointed at the copy.
The copy keeps the original's compiled PS4 shaders, and the original material and texture
rows (including shared ones like g11166) are left alone. The new texture and material are
added as rows of their own (`gamedata_orbis/custom/<model>/...`, fresh GUIDs from
0x800000 up), because installing a mod copies only its rows.

* GUI: Replace > Model inside a mod asks "Give the model its own texture?" after the sizing
  dialog; choose Yes and pick the image.
* CLI: `ImportModelToMod ... --texture skin.png`, eg. a Y-up character:

  ```
  java -cp toolkit.jar executables.ImportModelToMod screw.mod character.obj -o character.mod \
       --rotate 90,0,0 --fit-size 100 --center --sit -y --texture character.png
  ```

The texture is written like retail PS4 textures: `GTF`, DXT1 (DXT5 if the image has
transparency), full mip chain, power-of-two sides (scaled down to at most 1024), with the
original texture's PS4 flags. UVs use the usual convention: the OBJ/glTF's UVs line up with
the image as it appears in an image editor (the importer flips OBJ V, as the exporter does).
The template material has to be in the mod (the screw mod includes `screw.gmat`), and the new
texture replaces the material's diffuse texture. If the material also uses that texture for
shine, the new image does that job too.

## Orientation and size

Measured from the retail screw decoration and its plan: in model space **-Y sticks out of
the surface towards the camera and +Z is up**.

* A model that is already modelled that way (like the teapot above) needs
  `--center --sit -y`.
* A typical Y-up model (Blender glTF/OBJ exports) standing upright on a front face needs
  `--rotate 90,0,0 --center --sit -y`.
* Use `--fit-size` (or the dialog) to set the size. 50-150 units is a reasonable decoration.

## How data is mapped

| Data | Source |
| --- | --- |
| Positions, normals, UVs (up to 3 channels), triangles | The OBJ/glTF. Polygons are fan-triangulated, vertices are split per material, and degenerate triangles are dropped. Models with no UVs get box-projected UVs (with a warning) |
| Tangents, smooth normals | Computed (tangents from UV0) and written where retail LBP3 meshes keep them (skin stream bytes 12 and 8) |
| Materials | 1. `--material` overrides, 2. a material name with a `g<guid>`/`h<sha1>` token (see below), 3. the nearest template triangle's material, 4. the template's first material / g10803 |
| Regions | `_region<N>` in the material name, else the nearest template triangle |
| Skin weights | glTF JOINTS_0/WEIGHTS_0 by bone name; otherwise a single bone, or copied from the nearest template vertex |
| Skeleton, mirroring, skeleton type, costume categories, region IDs to hide, implicit ellipsoids/planes, revision | Template |
| Bone/cull bounding boxes | Recomputed, in the same space the template uses |
| Vertex padding, edge list | Generated like retail meshes (vertex count padded to a multiple of 8; one edge quad per distinct edge) |

### Material names

A material (`usemtl`) name only counts as a reference when one of its tokens (the name split
at anything that isn't a letter or digit) is exactly `g<digits>` or `h<40 hex digits>`.
So `g10803`, `Body.g10803` and `mat_h<sha1>` are references; `g0m0` (common in ripped models),
`Material.001`, `glass` and `mesh_g123abc` are just names. A token that looks like a reference
but can't be one (`g0`, a GUID over 4294967295, an all-zero SHA1) is ignored with a warning, and
the material is picked the normal way. `o`/`g` lines in OBJ files are ignored.

## Helper tools

All run as `java -cp toolkit.jar executables.<Name>`; run with no arguments for usage.

* **ImportModel**: the command-line importer above.
* **ImportModelToMod**: replace a mesh in a `.mod`, optionally with its own texture.
* **NewModFromTemplate**: sticker/decoration/object mods from templates ([TEMPLATES.md](TEMPLATES.md)).
* **InspectMesh `<mesh>...`**: prints a mesh's revision, counts, bounds, primitives,
  materials and bones, and flags problems that make a mesh invisible or crash: bad indices,
  NaN positions, broken tangents, collapsed UVs, tiny size.
* **CheckModPlatform `<file.mod>...`**: lists every row in a mod with the platform its
  materials and textures were made for (PS3 Cg vs PS4 ORBIS shaders, PS4 GTF flag,
  `gamedata/` vs `gamedata_orbis/`). Only Cg (PS3) gmats count as PS3; textures without the
  PS4 flag are listed but not judged, since retail PS4 data has them too.

Tests (plain Java, no build needed): `java -cp toolkit.jar tests/MaterialNameTest.java [screws.mol]`
and `java -cp toolkit.jar tests/TextureTest.java [screw.mod 206489]`.

## Fixes to the original toolkit included here

* Signed varints (`s32`) were sign-extended to 10 bytes; they now round-trip exactly.
* Bone skin poses in JSON exports lost precision; they now re-import bit-exact.
* Tangent / smooth-normal stream offsets, UV reading, and NaN / -0.0 normal packing.
* OBJ export writes a `usemtl` per primitive so materials survive a round trip.

## Known limits

* Max **65,534 vertices** per mesh (16-bit indices). Above 32,767 vertices the edge list
  (which uses indices up to 2x the vertex count) is skipped, with a warning.
* **Morph targets / shape keys are not imported**. Template morphs (eg. hair) are dropped.
* **Softbody data** (springs, clusters, masses) is dropped because it depends on vertex order.
* Triangle adjacency isn't generated (written empty; LBP3 only uses it for fuzz/fur).
* Without a template, materials default to g10803 unless named `g<guid>`/`h<sha1>` or given
  with `--material`, and a single "Root" bone is used unless the glTF has a skin or
  `--skeleton` is given.
* PS3 assets don't work on PS4 (see above). The importer can't convert materials between
  platforms.
* One texture per model (the whole mesh uses the copied material). Only the diffuse texture is
  replaced; normal/specular maps aren't generated (templates flatten a template's own ones).

## Animation import (.fbx / .glb)

**Only Mixamo animations for Sackboy are guaranteed to work.** LBP3's other characters (OddSock, Toggle, Swoop) aren't humanoid, and other rigs are matched by name guesses (best effort; check the mapping table).

- Right-click an `.anim` > **Replace > Animation (.fbx / .glb)...** retargets onto that animation's own skeleton and keeps its revision.
- **New > Animation (.fbx / .glb)...** adds a new entry; **Tools > Import Animation to .anim File...** saves an `.anim` to disk. These use `template.anim` from your game files folder as the skeleton when it is there, or an `.anim`, `.mol` or Sackboy `.glb` (Export > glTF) you pick.
- Download from Mixamo as **FBX Binary** (with or without skin) at 30 fps; `.glb`/`.gltf` works too. No Blender needed.
- Options: clip, FPS (resampled), Loop (drops a repeated last frame), In place (removes horizontal hip motion), hip motion scale (on top of the automatic Sackboy/Mixamo hip-height ratio), the bone mapping table with Auto-Map, and presets saved in `config.json`.
- Not yet checked on a PS4. Mixamo finger joints past the first knuckle, HeadTop_End and toe ends are ignored (Sackboy has one bone per finger). FBX keys are sampled linearly.
