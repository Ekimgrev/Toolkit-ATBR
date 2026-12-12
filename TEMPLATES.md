# New from Template (Toolkit-ATBR, LBP3 PS4)

Templates turn an image, a model or an audio clip into a finished `.mod` for **LittleBigPlanet 3 on PS4**
in one step. Each template is a PS4 item mod whose mesh/texture/plan gets swapped for yours.
The retail bases (screw, sandwich, egg sticker) are **not shipped**: they're built from your own
game data the first time (see [Retail bases](#retail-bases-built-from-your-game-files)). The
Magic Mouth and Moon Song bases are user-made items bundled in the jar.

These PS4 rules are always followed:

* render assets (textures, materials) go under `gamedata_orbis/`; plans stay under
  `gamedata/` at the retail plan revision;
* materials are copies of retail **ORBIS** gmats (or a gmat you name by GUID), never PS3
  Cg gmats;
* textures are GTF with the PS4 flags copied from the retail texture they replace;
* meshes keep the template's retail revision, skeleton and conventions.

See also [MODEL_IMPORT.md](MODEL_IMPORT.md) for the importer itself.

## In the Toolkit window

**File > New > From Template**, then **Sticker...**, **Model...**, **Magic Mouth...**, **Moon Song...** or
**Custom Shirt (LBP Loves Chile)...** (see [below](#custom-shirt-lbp-loves-chile)) or
**Custom Material...** (see [below](#custom-material)) or
**Custom Animation Tweaker...** (see [below](#custom-animation-tweaker)).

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
* **Magic Mouth**: pick an audio file (WAV; MP3/OGG/FLAC/M4A... need `ffmpeg` on the PATH),
  then fill in title, description, author, Speex quality (8, what the game records at),
  **Normalize** (peak to -1 dBFS, on by default), gain in dB, an optional icon image and
  **New Magic Mouth with its own GUID**. See [Magic Mouth](#magic-mouth-magic-mouth-base-lbp3-ps4-user-made-mouth-g1572866).

### Review the plans before saving

After a Sticker, Model or Magic Mouth template builds the mod, and before it's written, a
**Review Plans Before Saving** window lists the plans in it (path, GUID, title, description,
creator). Select one and use **Edit Details...** (or double-click) to change its item details in
the plan editor: title, description, creator, icon, category / location keys and tags, item
type, creation history and so on. **OK** keeps the changes, **Cancel** drops them.

* **Continue** saves the mod with your edits; **Cancel** saves nothing.
* Only plans you edited are re-saved. Their Thing data is checked to be byte for byte the same,
  and the dependency table keeps its original order. Unedited plans keep their exact bytes.
* **Don't ask again** turns the review off. **File > Settings > Templates > Review Plans Before Saving**
  turns it back on (stored as `reviewTemplatePlans` in `config.json`).
* The Moon Song template and the command line (`NewModFromTemplate`) don't show it. It's also
  skipped headless or with `-Dtoolkit.noPlanReview`.
* The editor's icon preview may say "No icon available" because the mod isn't open yet; the
  icon reference itself is shown and kept.

## Retail bases, built from your game files

The Sticker and Model templates sit on three retail LBP3 PS4 items. Toolkit-ATBR doesn't
ship them; it rips them from the game data you load, by the GUIDs in `templates.json`
(`retailBases`):

| Base | Plan | Also needs | Used by |
|------|------|------------|---------|
| `screw-decoration.mod` | g206492 `decor_screws.plan` | mesh g206489, gmat g206487 | Model (decoration), `screw` material |
| `sandwich-object.mod` | g597915 `obj_sandwich.plan` | mesh g274124, gmat g274120 | Model (object), `sandwich` material |
| `sticker-egg.mod` | g600701 `stick_egg.plan` | texture g199328 | Sticker |
| `material-wood.mod` | g31701 `palette_primitives_372.plan` (Basic Wood) | gmat g10811, .mat g10717, bevel g10790 | Custom Material |
| `animation-tweaker.mod` | g231773 (the game's Animation Tweaker) | nothing else required | Custom Animation Tweaker |

Each is built like **Export > Mod (hashinate)**: the plan and everything it references that's
in your loaded data, with dependencies turned into hashes. Built from the same game data, the
result has the same resources byte for byte as the bases older builds shipped.

**In the Toolkit window:** File > Load > Gamedata > **FileDB (.MAP)** (`blurayguids.map`), then
**File Archive (.FARC)** for your archives, then **Tools > Templates > Build Template Bases from
My Game Files...**. Using a template with game data loaded builds its base on the spot. Without
game data, the template says which files to load and offers to build the bases.

**Command line:**

```
java -cp toolkit.jar executables.BuildTemplateBases --map blurayguids.map --farc data.farc [--farc more.farc] [--out <dir>]
java -cp toolkit.jar executables.NewModFromTemplate sticker egg.png -o egg.mod --map blurayguids.map --farc data.farc
```

`NewModFromTemplate` exits with code 3 and the same instructions when a base isn't built and
no game data is given. `NewModFromTemplate list` shows each base as `[built]` / `[not built]`.

**Where they go:** `~/.toolkit-atbr/template-bases/`, or `--bases <dir>`, `$TOOLKIT_ATBR_BASES`,
or `-Dtoolkit.bases=<dir>`. Never the repository.

**Tests:** `tests/TemplateBasesFromGameData.java` checks a runtime build against the old bases
kept outside the repo (`TOOLKIT_ATBR_FIXTURES=<dir>`); it uses your real game data when
`TOOLKIT_ATBR_GAME_MAP` / `TOOLKIT_ATBR_GAME_FARC` are set, otherwise it rebuilds a stand-in map
and FARC from the fixtures, and prints `SKIP` without fixtures. `tests/GuiTemplateBases.java`
drives the Tools menu action. `tests/GuiTemplatesAndDependencies.java` skips unless the bases
are built (or `TOOLKIT_ATBR_FIXTURES` is set).

## Command line

```
java -cp toolkit.jar executables.NewModFromTemplate list
java -cp toolkit.jar executables.NewModFromTemplate sticker <image> -o <out.mod> \
     --title T --description D --author A [--new-item] [--size 512] [--template id]
java -cp toolkit.jar executables.NewModFromTemplate model <model> -o <out.mod> \
     --texture <image> [--decoration | --no-decoration] [--material copy|base|<preset>|g<guid>] \
     --title T --description D --author A [--new-item] [--rotate 90,0,0] [--fit-size n] ...
java -cp toolkit.jar executables.NewModFromTemplate mouth <audio> -o <out.mod> \
     --title T --description D --author A [--new-item] [--quality 0-8] [--gain dB] \
     [--no-normalize] [--icon image.png]          # "voice" works as well as "mouth"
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
# Magic Mouth speaking a clip
NewModFromTemplate mouth test_beeps.wav -o magic-mouth-beeps.mod --title "Beep Mouth" \
    --description "Magic Mouth test: 330/660 Hz beeps" --author grevlar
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

### Magic Mouth (`magic-mouth`, base: LBP3 PS4 user-made mouth, g1572866)

The base is a Magic Mouth saved from LBP3 on PS4 ("Test Voiceclip", bundled as
`magic-mouth-voice.mod`): three rows, `g1572864` the inventory icon (a `TEX ` texture),
`g1572865` the VoIP clip (`.vop`, 6.18 s) and `g1572866` the plan (rev `0x21803f9`). Since
the crash fix, all three are **byte for byte the copies in grevlar's Big Profile** (plan
`30847b3f…`, clip `8ebaabf7…`). It isn't a retail item, so there's no retail GUID to
override: the default overrides that demo mouth.

> **The first base crashed LBP3 when the mouth was taken out of the Popit.** It had been
> exported with Export > Mod (hashinate) from the profile with no game data loaded, and
> that export turned every base-game GUID it couldn't load into a null reference: the
> mouth's `PRenderMesh` lost its mesh (g22542) and animation (g22545), and both left the
> dependency table. A render mesh with no mesh crashes the game when the item is placed.
> The export is fixed (it now keeps GUIDs it can't load), the base was replaced with the
> profile's intact plan, and templates, `CheckModPlatform` and VoIP Replace now refuse or
> flag plans with a render mesh that has no mesh (`cwlib.util.PlanCheck`).

**How the mouth references its clip.** The plan holds one Thing (plan g31769, the retail
Magic Mouth) whose `PScript` is an instance of the speech bubble script (g18420). Two of its
fields matter:

* `VoIPResource`: an object reference holding the clip **by SHA1 hash**
  (`VOIP_RECORDING`), also listed in the plan's dependency table;
* `DialogueLengthMs`: the clip's length in milliseconds (frames x 20 ms; 309 frames =
  6180 in the demo).

The rest (the mouth mesh g22542 and its animation g22545, `VoiceType` 1, `Sound`
"gibberish/no_voice", the gibberish list g430169, the editor bubble g20571, randoms g16361,
trigger and display settings) is kept as saved. In all 67 voice-clip mouths in the profile,
`DialogueLengthMs` is exactly frames x 20.

**What the template does.** Your audio is resampled to 8 kHz mono, optionally normalized
and gained, and Speex-encoded in the demo clip's format (quality 8, its revision and flags;
see [VOIP.md](VOIP.md)); it replaces row g1572865. A `.vop` input (eg. one of your own game
recordings) is used as-is, without re-encoding. cwlib can't write LBP3 script
instances back byte for byte (re-serializing the Things shrinks them), so the plan's Thing
data is **byte-patched**: the single 21-byte reference to the old clip hash is swapped
for the new one, and the `DialogueLengthMs` value (found once, just before it) is rewritten.
The patched plan is re-parsed and must read back the new hash and length, keep its mesh,
and the Thing data must survive the rebuild unchanged, or the build stops. Only those two
places in the Thing data differ from the profile's plan. Title, description and author go into the plan's inventory details. The creator ID is kept
byte for byte when the author matches it; otherwise only the name changes, and the PS4
platform bytes stay. The mouth's `PGroup` creator stays the original. The dependency table
keeps the game's order; the dependency table points at the new clip (and a
new icon if you give one). Bundle rows are renamed after their new hashes, so nothing in the
mod mentions the old clip. `--new-item` gives the plan and clip fresh GUIDs under
`gamedata/custom/voice/`. Clips over 30 s get a warning (longer ones are untested).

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
mods beside it (only user-made bases are bundled; a base listed in `retailBases` is found in
the base cache instead). To add more without rebuilding, put a `templates.json` (same layout, base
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
  "stickers": [{ "id": "my-sticker", "name": "...", "base": "my-sticker.mod", "plan": 600701, "maxSize": 512 }],
  "voices": [{
    "id": "my-mouth", "name": "...", "base": "my-mouth.mod",
    "plan": 1572866, "voip": 1572865,     // the plan and the .vop row in the base
    "lengthField": "DialogueLengthMs", "resourceField": "VoIPResource",
    "warnSeconds": 30, "verified": "..."
  }]
}
```

A base must be a mod ripped from the PS4 game with the item's plan, mesh (models), its
material and textures; make sure `CheckModPlatform` reports only ORBIS gmats. A voice base
is any PS4 mod whose plan has a script field holding a VoIP clip by hash, plus a length
field in ms just before it (eg. export a Magic Mouth you recorded in game).

## Checking a result

```
java -cp toolkit.jar executables.CheckModPlatform out.mod   # only ORBIS gmats, PS4 texture flags, plan problems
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
* Magic Mouth: the first sample (`magic-mouth-beeps.mod`) crashed LBP3 when placed (see
  above; fixed). With the intact base, the profile's own mouth worked but re-encoded mouths
  still crashed. Three differences were found and fixed: Speex frames without the
  terminator padding the game writes (leading suspect), a blanked creator ID, and dependency
  tables in hash order. `templates-samples/magic-mouth-bisect/` isolates each of them. Test the samples in `templates-samples/magic-mouth/` in order: 1 is the
  profile's own mouth untouched, 2 the template with a game recording, 3 and 4 our encoder.
* Magic Mouth: the base is a user-made LBP3 PS4 plan (rev `0x21803f9`), not a retail one;
  its scripts (g18420, g20571, g16361) and gibberish list (g430169) are retail LBP3 files
  referenced by GUID, so they must be in your game (they are in LBP3). The icon is the
  game's own `TEX ` texture. The clip format matches the game's recordings, but the 0x40
  frame flag the game sets on some frames isn't understood and is never set. The longest
  clip the game accepts is unknown. Checked structurally (re-parse, CheckModPlatform,
  reload, decode), **not in game**.
* Objects are rigid (no soft-body), and the collision outline is a convex hull: concave
  shapes (an L or a ring) collide as their hull.

## Moon Song (Pod Sackbot Glitch)

`File > New > From Template > Moon Song (Pod Sackbot Glitch)...` or

    java -cp toolkit.jar executables.NewModFromTemplate moon song.mp3 -o moon.mod \
        [--title "Moon Song"] [--description ...] [--author <PSN id>] [--keep-details] \
        [--quality 0-8] [--gain dB] [--no-normalize] [--base other-glitch-moon.mod]

The base is the community glitch moon, bundled as `templates/moon-song-sackbot.mod`. Your audio
(WAV/OGG/MP3/anything ffmpeg reads, or a `.vop` used as-is) replaces the voice clip of the Sackbot's
Act recording, and the recording's length (`offsetBuffer`, `ceil(frames x 0.6)`) follows it. Nothing
else changes. Clips over 180.3 s warn, and clips over 600 s are refused. How the glitch works and
how to test it: [MOON_SONG.md](MOON_SONG.md). Test mods are in `templates-samples/moon-song/`.

## Custom Shirt (LBP Loves Chile)

`File > New > From Template > Custom Shirt (LBP Loves Chile)...` or

    java -cp toolkit.jar executables.NewModFromTemplate shirt base.png --logo logo.png -o shirt.mod \
        --map blurayguids.map --farc data.farc [--farc ...] \
        [--title "Custom Shirt"] [--description ...] [--author <PSN id>] \
        [--list] [--plan g<guid> ...] [--base-texture g<guid>] [--logo-texture g<guid>] [--no-logo]

One mod with every character's LBP Loves Chile torso costume, wearing your images. In the
window: load your game data first (File > Load > Gamedata > FileDB, then the FARCs), then pick
the base image and the logo image (cancel the logo to keep the print), fill in the details and
check the base/logo texture pickers (thumbnails), then review the plans and save.

**What it needs from your game data (nothing is shipped):**

| What | Value | Verified |
| --- | --- | --- |
| Shirt plans | g953327 `cos_chileshirt_shirt_torso.plan`, g953328 `_q_`, g953329 `_g_`, g953330 `_d_`, g953331 `_b_torso.plan` in `gamedata/lbp3/dlc/chileshirt/palettes/` | zhaxxy's LBP plan browser (LBP3 1.28 plan list); tried first |
| Title key / category | 865125118 / 3929138272 (torso), type COSTUME, creator The_Station | plan browser and the five copies in a real LBP3 PS4 profile; used to search when the GUIDs above aren't there |
| Outfits | `*_torso_outfit.plan` g990646-g990650 (category 4111572649) | plan browser; not used |
| Base texture | g990628 `gamedata_orbis/lbp3/dlc/chileshirt/costumes/shirt/chileshirt_shirt_to_diffuse.tex`: GTF DXT1 1024x1024, flags 0x6, 11 mips (gmats `chileshirt_shirt_to.gmat` g953192 and `chileshirt_shirt_to_edges.gmat` g954752) | Verified from Export > Mod > Hash of all five retail shirts; the default when present |
| Logo texture | g990629 `.../chileshirt_print_to_diffuse.tex`: GTF DXT5 128x128, flags 0x6, 8 mips (`chileshirt_print_to.gmat` g953193) | Verified the same way |
| Other shared | g1631 `sack_1_bump.tex` (DXT5 1024, flags 0x3), g176820 `hoze_normal.tex` (DXT5 256, flags 0x1): library textures, left alone | Verified |
| Icons | one per shirt, 512x512 DXT5 (g996312, g990644, g990641, g990639, g990637): not shared, replaced by the new icon | Verified |

With other game data (the verified GUIDs missing), base guess: the biggest coloured opaque shared texture; logo guess: the most colourful of the
rest; plain grey textures aren't guessed. Your base is stretched to the original's size, the logo
fitted (transparency kept, DXT5; the retail print is only 128x128, so keep the logo simple); both are PS4 GTF with the original's flags when it is GTF.
References are repointed by hash, every row gets a new GUID and a `custom/shirts/<title>/` path
(so the game's shirts aren't overridden), and each plan gets your title, description, creator and
a new icon (logo on base). Install the mod into your profile (Tools > Install Mod(s)).

Errors say what to load when there's no game data, or when the shirts or their textures aren't in
the loaded `.map`/`.farc`. Tests: `tests/ChileShirtFromGameData.java`, `tests/GuiCustomShirt.java`
(stand-in data from `tests/MakeChileShirtFixture.java`, kept outside the repo).

## Custom Material

`File > New > From Template > Custom Material...`: a Popit material (a `PRIMITIVE_MATERIAL` plan, in Materials) with your
texture and physics.

**In the dialog:** name, description and author; **Texture** (PNG, JPG or .tex; it becomes the diffuse texture of the
material, and the Popit icon unless you pick an **Icon**); **Base material**; **Physics**.

**What a real PS4 material looks like** (checked against a real LBP3 PS4 Basic Wood material mod, plan g31701):

| Part | Real value |
| --- | --- |
| Plan | `gamedata/plans/palettes/palette_primitives_372.plan`, revision 0x397, compression 7, type PRIMITIVE_MATERIAL, location and category key 3325975096 |
| Thing | BODY, POS, GENERATED_MESH, SHAPE (no group): a 200x200 square shape, thickness 90, mass depth 1, bevel size 10, flags 7 |
| References | all by hash: gmat, bevel (g10790 `general_rounded.bev`), .mat (g10717 `base_wood.mat`), icon |
| gmat | `gamedata_orbis/gmat/proc_base_wood.gmat` (g10811), revision 0x19c03f9, **10 compiled PS4 shaders**; slot 0 = diffuse (DXT1, flags 0x2) wired to output port 0; slot 1 = bump (DXT5, flags 0x3) wired to port 3; specular = diffuse x a constant |
| .mat | 71 bytes, revision 0x132: traction 1, density 2, bounce 0.3, friction 0.8 / 1.8, sound WOOD |

**Base material (where the PS4 shader comes from).** Toolkit can't compile a PS4 shader, so the gmat is always a copy:

* **Your game's Basic Wood material** (default): `material-wood.mod`, built from your own game data by
  Tools > Templates > Build Template Bases from My Game Files (or on the spot with game data loaded). The plan's Thing is
  kept as it is.
* **A material .mod / .bin**: any mod holding a material plan (for example a Basic Wood you exported from your game).
* **A .gmat file**: an ORBIS gmat with a compiled shader; a plan in the real layout is generated around it (no bevel).
* **Basic**: a generated diffuse-only gmat with **no compiled shader**. It shows in Toolkit's viewer and is fine for testing,
  but it won't render properly in LBP3 on PS4.

The copied gmat keeps its shaders byte for byte; slot 0 points at your texture and, with **Flat surface** (default), slot 1
at a flat normal map (untick to copy the base's own bump map; that is a game texture, so don't share such a mod).

**Physics.** Always a `.mat` row of its own (new GUID, referenced by hash), never a game file overridden:

* **A preset:** Wood is exactly the real `base_wood.mat`; Cardboard, Sponge, Polystyrene / Foam, Metal, Glass, Stone,
  Concrete, Rubber and Dissolve are **approximations** (Toolkit can't read values it doesn't have), flagged as such. Tick
  *use the game's own .mat* to copy the real `base_<name>.mat` from your loaded game data instead (as a new row).
  Dark Matter and Sticker Panel depend on shape settings that aren't verified, so use the game's own .mat for those.
* **The game's own .mat:** any `.mat` in your loaded game data.
* **A .mat file:** used as it is (checked to be a readable .mat).
* **Custom physics:** friction, rolling friction, bounciness, density, traction, sound, grabbable, destructible (breakable),
  dissolves, collidable go into the .mat; **stickable** and **movable (static)** are fields of the plan's shape, which the real
  0x397 plan can't hold, so choosing them stores the plan at the newer PS4 plan revision (not tested in game).
* **Same as the base:** the base mod's own .mat.

Output: plan, gmat, diffuse texture, flat bump texture, .mat (and a separate icon only if it differs from the texture), all
under `custom/materials/<name>/`. It's a new item: install the mod into a profile to get it in the Popit's Materials.
**Not tested in game**: the layout is checked against the real material, the shader is the game's own, but nobody has
run a generated material on a PS4 yet. Test: `tests/GuiCustomMaterialTemplate.java` (synthetic data; with a real material
mod as an argument or in `TOOLKIT_ATBR_MATERIAL_SAMPLE` it also checks the layout, the base build and that no retail row is
copied unchanged; it skips that without the file, and nothing from it is committed).

## Custom Animation Tweaker

`File > New > From Template > Custom Animation Tweaker...`: an Animation Tweaker (the LBP3 gadget that plays an animation on
Sackboy) that plays your animation.

> **Only Mixamo animations for Sackboy are guaranteed to work.** LBP3's other characters (OddSock, Toggle and Swoop) aren't
> humanoid, so Mixamo's humanoid animations are only retargeted onto Sackboy. Other rigs are matched by bone-name guesses
> (best effort). The dialog shows this warning whenever the source is an .fbx / .glb.

**In the dialog:** name, description and author; an optional **Icon** (PNG, JPG or .tex; blank keeps the base's);
**Animation source**: a **Mixamo .fbx / .glb** (binary FBX or .glb/.gltf, retargeted onto Sackboy with the importer from
Import Animation: FPS, Loop, In place, Hip motion scale, **Bone Mapping...** for the mapping table and its saved presets) or
**an .anim file** you already have; an optional **Target skeleton** (blank uses the base's own .anim, so no separate skeleton
file is needed); **Keep the base animation's face (morph) rest pose**; the **Base Animation Tweaker**; and **Playback**:
speed, blend time, start / end (0 to 1 of the clip), loop playback and restart when switched off.

**What a real PS4 Animation Tweaker looks like** (checked against a real LBP3 PS4 Animation Tweaker saved as a user object):

| Part | Real value |
| --- | --- |
| Rows | icon `.tex`, the `.anim` and the `.plan`, all referenced by hash |
| Plan | revision 0x21803f9, compression 7, type USER_OBJECT; 5 Things |
| Thing 0 | SWITCH (microchip), GROUP (plan g231773, creator Sumo_Digital), MICROCHIP, SEQUENCER (animation sequencer), ANIMATION_TWEAK; plan GUID g231773 |
| Others | a circuit-board SWITCH child and 3 GROUP Things |
| ANIMATION_TWEAK | `anim` (by hash), animSpeed 1, animBlendTime 0.258, animLoop, animStart 0 / animEnd 1, animResetOnInactive, animToOverride 46, tweakMeshFile / cachedMeshFile g1087, containerType 6 |
| .anim | revision 0x37b, compression 7: 43 bones (Sackboy's Bip01 rig plus zip and face bones), 29 face morphs, 30 fps |

**Base Animation Tweaker:**

* **Your game's Animation Tweaker** (default when built or when game data is loaded): `animation-tweaker.mod`, built from
  your own game data (plan g231773) by Tools > Templates > Build Template Bases from My Game Files.
* **An Animation Tweaker .mod / .bin**: any mod holding a plan with an animation tweak part (for example one you saved
  from your profile).

The base's Things are kept as they are (microchip, sequencer, switches, groups); only the tweak part's `anim` is pointed, by
hash, at the new animation, and the playback fields are written (the play position is reset to the start). A Mixamo
animation is retargeted onto the base's own .anim (Sackboy's 43 bones), keeping the base's face morph rest weights unless you
untick that. An .anim from disk is used byte for byte (with a warning if its bones differ from the base's).

Output: the `.anim`, the `.plan` and the icon (yours, or the base's copied) under `custom/animation_tweakers/<name>/`, each with
a **new GUID**, so no game file is overridden and nothing points at the base's animation. Install the mod into a profile and
find it in your Popit. **Not tested in game**: the plan is checked against a real Animation Tweaker, but nobody has placed a
generated one on a PS4 yet. Test: `tests/GuiCustomAnimationTweakerTemplate.java` (synthetic base, .fbx, .glb and .anim
always; the private real tweaker and Mixamo file under `/workspace/anim-debug/` when present, skipped otherwise; nothing from
them is committed).
