# Toolkit: Alternate Branch (Toolkit-ATBR)

A fork of [craftworld-foolkit](https://github.com/LBPHaxMods/craftworld-foolkit) for LittleBigPlanet 3 on PS4. Changes since upstream `7dc4cfa`. This project is independent and is not submitted back to LBPHaxMods.

## Unreleased
- **Language files: export and a default per profile / archive.** Right-click a language file (a game translation table) for **Export Language File...** (saves a game-format `.trans`, or a readable `.json` of key to text, by the file name you pick) and **Set as Default Language for This Profile/Archive**, which loads it now and every time the current profile, or the FileDB/mod that holds it, is opened (found again by GUID, then path, then hash; a language that has gone missing is skipped with a note in the console). The new **File > Language** submenu has **Load Language File...** (a `.trans` or `.json` from disk), **Export Loaded Language...**, **Set Default Language File...** (a file on disk, for the current profile) and **Clear Default Language**, and shows the current default; **File > Settings > Language** does the same. Saved in `config.json` (the profile's `defaultLanguage` and `archiveLanguages`). Code: LanguageDefaults, LanguageRef.
- **Bookmarks for any file or folder.** Right-click any file or folder in a FileDB, mod or archive tree > **Add Bookmark** (**Remove Bookmark** if it already is one). The new **Bookmarks** menu (before Help) lists them (hover for the path; `(No bookmarks yet)` when empty); clicking one switches to the tab that has it and selects it in the tree, or says which path wasn't found in the open tabs. **Bookmark Current Selection** bookmarks whatever is selected, and **Manage Bookmarks...** lets you go to, rename, remove or clear them. Saved in `config.json` as name/path/isFolder. Code: Bookmarks, Bookmark, with tests/GuiLanguageAndBookmarks.

## v0.3.0 - 2026-12-11
- **Advanced Plan Editor:** right-click a plan, mesh (.mol), material or other resource that Export > JSON can write and choose **Advanced Plan Editor…** to see every field in an expandable tree, so you no longer have to export JSON, edit it and Replace > JSON it back. Rows read like `costume {5 fields}`, `regionIDsToHide [1 item]` or `hairMorphs: "HAT"`; long lists (mesh vertex data) show 200 items at a time with a **Show More Items** row, so big meshes open instantly. **Search** jumps between matching field names, values and part names. Edit a value in place (text, number, True/False or empty), **Add Item** / **Remove Selected Item** / **Clear List** on lists (one click to empty `regionIDsToHide` so a helmet stops hiding the back of the head), **Add Field** / **Remove Field** on objects, and **Add Part…** on a plan's object: a searchable list of every part the plan's revision supports that the object doesn't have yet, each with a plain-English explanation, added with default values. **Save** rebuilds the resource exactly like Replace > JSON (references updated, GUID/hash setting respected); a value the game format can't hold is reported and your edits stay. Known parts (all 54) and about 200 common fields (regionIDsToHide, costumeCategoriesUsed, hairMorphs, costumePieces, inventory details, gameplay data, shapes, checkpoints, emitters...) are explained in hover tooltips, in the description panel and in the Add Part list. Code: FieldTreeDialog, FieldDescriptions, PartPicker, tests/GuiFieldTreeEditor.
- **Tools menu reorganised:** everyday actions on top (Install Mod(s), Quick Hash Folder..., Level Backup to Level File...), then MOL Viewer..., VoIP Clip Converter... and Stop External Edits, then submenus: **Archives** (FARC Integrity Check, Merge Archives, Swap FAR4 Endianness), **File Utilities** (PNG/JPG to TEX, Decompress Resource, Compressinator), **Database & Dependencies** (Calculate Dependency Table, Get FileDB Diffs, the dependency lists), **Templates**, and **Developer** (Gfx Compiler, scene graph exports). Items that open a dialog end in ...; the dependency collectors have plainer names. No feature changed. Code: the menu wiring in Toolkit is split into small methods (organizeToolsMenu, addTemplateMenus, addReadOnlyMenuItem, addHelpMenu), with tests/GuiToolsMenu.
- **Model import: a piece parented to a bone keeps its place on the template's bone.** A rigid mesh parented to a bone in the glTF/GLB (eg. a horn parented to the head bone in Blender) is now placed relative to that bone on the template's skeleton, instead of at its absolute position in the file. A Sackboy skeleton that went through Blender had its head about 44 units above the template's (Blender drops the root bone's scale), so a horn lined up against it floated above the head in the MOL Viewer and in game.
- **Update checker:** Toolkit looks on GitHub for a newer release when it starts (quietly, in the background; nothing happens if you're offline or up to date) and **Help > Check for Updates...** checks on demand. When there's a newer one, **Update Available** shows your version, the latest and its release notes, with **Download Update** (saves the jar for your system next to the running one as eg. `toolkit-atbr-v0.3.0-windows-amd64.jar`, or in your Downloads folder if that isn't writable, with a progress bar and Cancel; then **Launch New Version** / **Open Folder** / **Done**), **Open Release Page**, **Skip This Version** and **Later**. Turn the startup check off with **File > Settings > Check for Updates on Startup**. Settings are kept in the same `config.json`, so the new jar picks them up. The release version lives in one place, `UpdateChecker.CURRENT_VERSION`.
- **Model import size fix:** *Fit to the original mesh* / *Fit to a size* / `--fit-template` / `--fit-size` now scale the model about its own centre. They scaled about the origin (the feet, for a costume), so a small piece modelled in place (eg. a horn on a costume's head) came out twice as big and floating far above where it was. For a glTF/GLB the size dialog now preselects *Keep the file's units*, and a fit-to-template that rescales by more than 1.5x warns about it.
- MOL Viewer: a banner warns that 3D viewing is experimental and may not match the game.
- **Tools > Level Backup to Level File...:** turns an LBP level backup (the game's own backup data: one file, or a folder of fragments named 0, 1, 2 ...) into the level resource (the RLevel `.bin`) so you can open it in Toolkit and use Export > JSON on it. It lists the levels in the backup with their name, author and description, writes the level (and optionally everything it uses, plus a `.farc` and a `.json`), and can open the result in Toolkit. See QOL.md.
- **Streamed levels:** the objects of a streamed LBP3 level live in streaming chunks (CHKb), which Toolkit can now read: each chunk object's bounds, checkpoints/quest/collectable lists, GUIDs/hashes and its things (an embedded plan). Right-click a chunk > **Export > JSON** works, and **Level Backup to Level File...** writes one `<level> chunk N.json` per chunk plus `<level> (all objects).json` (world things + every chunk's things, with a summary). Chunks the level lists but the backup doesn't contain are shown as missing in the dialog and listed in the JSON. Chunks are read-only for JSON (no Replace > JSON; written back unchanged).
- **LBP3 r35128313 (head 0x3f9) fixes:** script field layouts store their machine/fish types as single bytes from 0x3d9, and the Controlinator's parent bone index is a single byte after 0x3f8; both made some plans in such levels fail to load.

### Quality of life

- **Give Part Its Own Material...** (right-click a mesh in a mod): copies a material (eg. the body's) as a new entry, points one part of the mesh at it **by hash**, like retail meshes (a GUID that only exists in the mod may not be found by the game, and then the part isn't drawn; referring by GUID is an opt-in with a warning), and lists the copy in the plans that use the mesh. It can also swap that part's UV channels so the copy lines up: a material's UV channel is compiled into its shader, so putting the body material on wings laid out on UV1 needs the wings' UVs moved to UV0, not a material edit. Only that part's vertices change (it refuses if they're shared with another part).
- **Copy Hash (SHA1) / Copy GUID** on the right-click menu of any entry (asset browser and Dependencies tab), and on the dependency lists of the Dependinator, Compressinator and Resource Picker. Copy GUID is greyed out for an entry without one; the GUID is copied as Toolkit shows it (eg. g12345).
- **Hash to GUID references:** when replacing a resource in a mod changes its hash and other resources reference it by hash (eg. a material using a texture), Toolkit asks whether to change those references to the resource's GUID, so later replaces don't have to update them. **Use GUID** / **Keep hash**, with **Don't ask again** remembered in **File > Settings > Replacing Resources** (ask / always GUID / always hash). **Convert References to GUID** on an entry's menu does it on demand.
- **Replacing a resource in a mod** (right-click > Replace..., or Edit in External Editor) now re-points every resource in the mod that referenced its old SHA1 (eg. a material using a texture) at the new data, wherever the replace was started. Before, only replaces started from the Dependencies tab did this, so a replaced texture could stay unused by its materials, in the MOL Viewer and in game.
- **MOL Viewer textures:** which texture a layered material shows is now decided by the material graph (the diffuse slot of the multiply/blend chain) before colour statistics, so a user's replacement texture of any colour (even light grey) is shown instead of a near-white "dirt" overlay.
- **Settings:** preferences moved out of the menus into **File > Settings**, grouped under General, Templates and External Editing: **Review Plans Before Saving** (was Tools > Templates) and **External Editor** (was Tools > External Editor...); new **Show Welcome Popup on Startup** option.
- **Enable 3D (Experimental)** removed from Settings; it did nothing since the 3D viewport was never implemented. The MOL Viewer is always available. Old configs that still have the setting load as before.
- **File > Open Little Profile...** removed; it was the same as **File > Load > Savedata > Little Profile (littlefart)...**.
- Dropped the old custom file-extension wording from menus and docs (the game's own name "littlefart" stays).
- **MOL Viewer textures:** materials that build their colour from several textures (eg. a near-white "dirt" overlay multiplied with the diffuse, blended by a mask, as on the Knights of Old dragon torso) now show the colour/diffuse texture instead of the first sample found, so such parts are no longer plain white. The colour path is traced backwards from the output's diffuse port through every wire.
- **MOL Viewer:** the details panel lists **Unresolved** materials (material not found, material without textures, or textures not found) and which source to add.
- **MOL Viewer:** a Toolkit mod is recognised as a texture source by its contents, so a mod saved with another extension (eg. `model.bin`) can be added.

## v0.2.0

### Quality of life

- **Edit in External Editor:** right-click a texture (`.tex` / PS4 GTF) to open it as a PNG in your image editor; every save re-imports it with the original format and flags.
- **Tools > External Editor...** sets the program (leave it blank to use the system default). **Tools > Stop External Edits**, closing the tab, or quitting ends the watch. Vita (GXT) textures aren't supported; read-only files keep the change in memory until you Save As.
- **MOL Viewer:** right-click a mesh > **View Model** (or **Tools > MOL Viewer...**) for a pure-Java 3D view with orbit/pan/zoom, solid, wireframe and textured modes, bones, normals and stats; also a standalone `mol-viewer-<platform>.jar` (open, drag-and-drop or a path argument, plus a textures folder, `.map`, `.farc` or `.mod`).
- **Progress bars:** long operations (Build Template Bases, folder / Quick Hash Folder export, Install Mod(s), Export > Mod, template builds, saving, and loading archives or profiles) run in the background with a progress dialog. A Cancel button appears when it's safe to stop between items; destination files are only written at the end (or via a temp file).

## v0.1.0

The first public release: [v0.1.0](https://github.com/Ekimgrev/Toolkit-ATBR/releases/tag/v0.1.0).

### Templates

- **File > New > From Template:** Sticker, Model (decoration or placeable object), Magic Mouth, Moon Song (Pod Sackbot Glitch), and Custom Shirt (LBP Loves Chile). Extra templates can sit beside the jar.
- Retail bases (screw decoration, sandwich object, egg sticker) are built from your own LBP3 game data via **Tools > Templates > Build Template Bases from My Game Files...**
- **Review Plans Before Saving** lets you edit a template mod's plans (title, description, icon, and so on) before it's written. Not shown for Moon Song or the CLI.
- No game files are shipped. The Moon Song and Magic Mouth bases are user-made items (the moon is included with its creator's permission).
- Magic Mouth no longer crashes the game when placed: unloaded base-game references stay intact, clips are padded like the game's recordings, and the creator ID and dependency order are kept.
- Moon Song, Magic Mouth, and VoIP Replace have been confirmed working on PS4.

### Modding tools

- **Replace > Model** imports Wavefront OBJ, glTF 2.0, or toolkit mesh JSON into an LBP mesh, using the current mesh as a template. Output is PS4-safe, with scale, fit, rotate, UV, material and skeleton options. One diffuse texture per model; no morphs or softbody; max 65,534 vertices.
- **VoIP:** decode a `.vop` clip to WAV, encode audio into one, and replace a clip in its original format (right-click **Export > WAV** or **Replace**).
- **ProfileToMods** turns a Big Profile's user-made items and moon levels into organised restore mods. **Install Mod(s)** puts items and slots back as they were when the mod includes inventory details.

### Quality of life

- **Tools > Quick Hash Folder...** packs every plan in a folder of files into one hash-referenced mod.
- Right-click a folder in loaded game data > **Export Plans as Mod (Hash)...** does the same from the asset tree.
- **Edit > Find by GUID...** (Ctrl+G) jumps to an entry by decimal, `g`-prefixed, hex, or 7-bit GUID.
- Decompressed exports are named `.dec` (for example `foo.plan` → `foo.plan.dec`).
- A per-file **Read Only** flag blocks accidental saves over game data or profiles. Save As to a new path is still allowed.
- Tooltips on the less obvious menu items, inspector rows, item details, the Dependencies tab, template fields, and Compressinator flags.
- The **Dependencies** tab has the same right-click menu as the asset tree; replacing a dependency updates hash references.
- **File > Load > Savedata > Little Profile (littlefart)...** edits the four Popit colours in a littlefart save. Saves are atomic, with a timestamped backup; only the colour bytes change. Encrypted PS4 saves still need decrypting (for example with Apollo) first.

### Docs

- A [quickstart guide](QUICKSTART.md) and a first-run **Welcome** popup, also under **Help > Welcome / Quickstart**.
- The app is branded **Toolkit: Alternate Branch** (Toolkit-ATBR). Further guides cover [templates](TEMPLATES.md), [model import](MODEL_IMPORT.md), [VoIP](VOIP.md), [little profiles](LITTLE_PROFILE.md), [profile restore](PROFILE_RESTORE.md), and [quality of life](QOL.md).

### Fixes

- Opening a Big Profile no longer fails on quest types 1–4 or live-streaming choice switches.
- Material names like `g0m0` no longer crash model import.
- Opening a mod with a missing GUID no longer crashes the window.
- Other parser and serialization fixes from real LBP3 PS4 files, including a synced-profile save bug.
