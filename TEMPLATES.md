# New Mod from Template (LBP3 PS4)

Templates turn an image or a model into a finished `.mod` for **LittleBigPlanet 3 on PS4**
in one step. Each template is a retail PS4 item mod (bundled in the jar) whose
mesh/texture/plan gets swapped for yours. These PS4 rules are always followed:

* render assets (textures, materials) go under `gamedata_orbis/`; plans stay under
  `gamedata/` at the retail plan revision;
* materials are copies of retail **ORBIS** gmats (or a gmat you name by GUID), never PS3
  Cg gmats;
* textures are GTF with the PS4 flags copied from the retail texture they replace;
* meshes keep the template's retail revision, skeleton and conventions.

See also [MODEL_IMPORT.md](MODEL_IMPORT.md) for the importer itself.

## In the Toolkit window

**File > New Mod from Template...**, then pick **Sticker** or **Model**.

* **Sticker**: pick a PNG/JPG, then fill in title, description, author (a PSN-style ID)
  and the texture size (512 by default, like the retail sticker). Tick **New sticker with
  its own GUID** for a new item instead of replacing the template's sticker. Pick where to
  save; the result window lists what was written and offers to open the mod.
* **Model**: pick an `.obj`, `.glb` or `.gltf`, then fill in:
  * title, description, author;
  * **Use as a decoration**: ticked = a decoration (stuck on surfaces, built on the retail
    screw). Unticked = a placeable object (built on the retail sandwich);
  * texture (a PNG/JPG next to the model with the same name is filled in for you);
  * material (see [Materials](#materials)), with **Another PS4 material by GUID...** for any
    gmat in your game;
  * largest side in game units (the template's default: 100 for decorations, 200 for objects);
  * **The model is Y-up** (most OBJ/glTF exports; on by default) stands it up the way the
    game expects (+Z up, front facing -Y);
  * **New item with its own GUIDs** instead of replacing the template's item.

## Command line

```
java -cp toolkit.jar executables.NewModFromTemplate list
java -cp toolkit.jar executables.NewModFromTemplate sticker <image> -o <out.mod> \
     --title T --description D --author A [--new-item] [--size 512] [--template id]
java -cp toolkit.jar executables.NewModFromTemplate model <model> -o <out.mod> \
     --texture <image> [--decoration | --no-decoration] [--material copy|base|<preset>|g<guid>] \
     --title T --description D --author A [--new-item] [--rotate 90,0,0] [--fit-size n] ...
```

Examples (the samples in `templates-samples/` were made with these):

```
# Decoration from a Y-up OBJ and its texture
NewModFromTemplate model model.obj --texture texture.png --decoration --rotate 90,0,0 \
    -o decoration.mod --title "Big Smoke" --description "..." --author grevlar
# Placeable object
NewModFromTemplate model model.obj --texture texture.png --no-decoration --rotate 90,0,0 \
    -o object.mod --title "Big Smoke Object" --description "..." --author grevlar
# Sticker
NewModFromTemplate sticker texture.png -o sticker.mod --title "My Sticker" --description "..." --author grevlar
```

Without sizing options the template's sizing is used (`--fit-size`, `--center`, `--sit`);
any ImportModel option (`--rotate`, `--fit-size`, `--scale`, `--sit`, ...) goes on top.
`--keep-unused` keeps template rows the new item no longer uses; `--no-icon` keeps the
template's inventory icon instead of rendering one from the model.

## Override or new item

* **Default: override the template's item.** The mod keeps the template's plan GUID (and
  mesh GUID for models), so wherever that item is used you get yours: in your popit if you
  own it, in levels that use it. This is how the PS4-tested screw mod works. Only rows the
  new item uses are kept, so the template's other retail files are left alone.
  Your title, description and icon are in the plan, but **the game caches item details in
  your profile**, so an item you already own may keep showing its old name/icon.
* **`--new-item` / "New item"**: fresh GUIDs for the plan (and mesh), everything referenced
  by hash. "Install Mod(s)" into a **profile** (BigSave) adds it to the inventory as a new
  item; installed into a game database it only adds the files.

## What each template does

### Sticker (`sticker`, base: retail `stick_egg.plan`, g600701)

The retail PS4 egg sticker from LBP3's Jacob's Well (the user's rip). Its plan is kept as
is (revision `0x1ae03f9`, one Thing with PStickers + PGeneratedMesh (palette_identity) +
PShape (200x200 square) + PGroup, type STICKER, its decal half-axes and colour). Your image
becomes a new texture row with the retail sticker's format and flags (DXT5, flags 0x02,
full mip chain); the decal and the icon are pointed at it by hash. The retail
`foliage_egg.tex` row is left out, so the real egg sticker in levels isn't touched. The item
details get your title/description (`UserCreatedDetails`), the LAMS title/description keys
are cleared, and the author becomes the creator. A non-square image is centred on a
transparent square so it keeps its shape.

Round trip: the retail plan re-serialises with an identical payload and the same
dependency set (only the order of the dependency table differs, which the game doesn't use
as data). The sample's plan differs from retail only in: the texture hash (decal + icon),
titleKey/descriptionKey 0, userCreatedDetails, creator.

`sticker-scratch` builds a sticker plan from nothing (the toolkit's old sticker layout at the
LBP3 PS4 revision). It's kept as a fallback; prefer `sticker`.

### Decoration (`decoration`, base: retail `decor_screws.plan`, g206492)

The PS4 screw decoration (the base of the PS4-tested 3b mod). Your mesh replaces
`screws.mol` (g206489), the plan is pointed at it, the item details are set as for the
sticker and an icon is rendered from the model.

### Object (`object`, base: retail `obj_sandwich.plan`, g597915)

The PS4 sandwich: a placeable READYMADE object (one Thing: PBody, PRenderMesh, PPos,
PShape, PGroup). Your mesh replaces `sandwich.mol` (g274124). What changes vs. what's kept:

| | |
|---|---|
| **Regenerated** | the collision outline (PShape polygon): your mesh's front silhouette in the Thing's space (the bone's inverse skin pose: Thing x/y/z = mesh x/z/-y), convex hull, at most 12 points, clockwise, pulled 8% inwards like the retail outline sits inside the sandwich; the shape thickness = half the mesh depth (the retail formula: 166.019 = 332.04 / 2); the mesh's bone bounds |
| **Copied unchanged** | the shape's physics material (base_sponge.mat), mass depth, sound (SPONGE), flags, bevel, and the PBody/PPos/PGroup/PRenderMesh settings |
| **Dropped** | the sandwich's soft-body data: springs, cluster and its `kabuki_comp_he.sph` settings (they depend on the sandwich's vertices). Your object is rigid |

The sandwich material's specular and normal maps are drawn for the sandwich's UVs, so the
copy replaces them with flat ones (a dark grey specular, a flat normal in the game's layout:
y in RGB, x in alpha, DXT5, flags 0x01 like the retail normal map).

## Materials

| choice | what you get | how verified |
|---|---|---|
| `copy` (default) | the template's retail ORBIS gmat copied, its diffuse slot pointed at your texture (and, for the sandwich, its specular/normal maps flattened) | ORBIS shaders kept byte for byte, structure and references checked; not yet tested in game |
| `base` | the template's gmat untouched (your texture isn't used) | screw: tested on PS4 (3b) |
| `screw` | retail `screw.gmat` (diffuse + aluminium reflection), copied with your texture | retail PS4 data; unchanged it's what 3b used; the copy is checked structurally |
| `sandwich` | retail `sandwich.gmat` (diffuse + specular + normal), copied with your texture | retail PS4 data; the copy is checked structurally |
| `g<guid>` | any gmat in your game, referenced by GUID (your texture isn't used, since the material isn't in the mod to repoint) | not checked at all: it must be a PS4 ORBIS gmat |

## Adding templates

Templates are data: `toolkit/src/main/resources/templates/templates.json` plus the base
mods beside it. To add more without rebuilding, put a `templates.json` (same layout, base
paths relative to it) in a `templates` folder next to the jar or in the working directory,
or pass `--templates <dir>`. An entry with the same `id` replaces a bundled one.

```json
{
  "models": [{
    "id": "my-object", "name": "My object (retail PS4 thing)", "decoration": false,
    "base": "my-object.mod", "mesh": 123, "plan": 456,
    "shape": "fit",            // "fit" the PShape to the new mesh, or "keep" it
    "drop": [789],             // rows to leave out (eg. soft-body settings)
    "fitSize": 200, "center": true, "sit": "z",
    "materials": ["copy", "base", "screw"], "defaultMaterial": "copy"
  }],
  "materials": [{ "id": "screw", "name": "...", "base": "screw-decoration.mod", "gmat": 206487, "verified": "..." }],
  "stickers": [{ "id": "my-sticker", "name": "...", "base": "my-sticker.mod", "plan": 600701, "maxSize": 512 }]
}
```

A base must be a mod ripped from the PS4 game with the item's plan, mesh (models), its
material and textures; make sure `CheckModPlatform` reports only ORBIS gmats.

## Checking a result

```
java -cp toolkit.jar executables.CheckModPlatform out.mod   # only ORBIS gmats, PS4 texture flags
java -cp toolkit.jar executables.InspectMesh mesh.mol       # mesh sanity
```

`tests/TemplateCheck.java <mod>...` (in the source zip's tests) reloads mods and parses every
row, checking every hash reference is in the mod.

## PS4 risks

* Only the screw decoration path (3b) has been confirmed on a PS4. The textured copy of a
  material, the object template and both sticker templates are checked structurally only.
* Overriding a retail item changes it everywhere it's used; the profile may keep showing
  the item's cached name and icon.
* `--new-item` needs installing into a profile; that path hasn't been tested on PS4.
* Objects are rigid (no soft-body), and the collision outline is a convex hull: concave
  shapes (an L or a ring) collide as their hull.
