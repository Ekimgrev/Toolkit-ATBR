# Quality of life (Toolkit-ATBR)

How to use the quality-of-life features in Toolkit: Alternate Branch for LittleBigPlanet 3 on PS4. A short list of what's new is in [CHANGELOG.md](CHANGELOG.md).

## Level Backup to Level File

Turns an LBP **level backup** into the level resource (the RLevel, normally a `.bin`), so you can open it in Toolkit and use **Export > JSON** to read what's in it.

**GUI:** **Tools > Level Backup to Level File...**

1. Pick the backup with **File...** (one backup file) or **Folder...** (a folder with the fragments named `0`, `1`, `2` ...). The levels in it are listed with their name, author and description (from the backup's slot list).
2. Select the level, choose the output folder, and tick what you want:
   * **Also extract everything the level uses** - the textures, plans and chunks it depends on, as files (named by SHA1) in a `<level> dependencies` folder, and together with the level in a `.farc`.
   * **Also export the level as JSON** - writes `<level>.json`, the same as right-click > Export > JSON.
   * **Open the level in Toolkit when done** - loads the `<level>.farc` as an archive; right-click the level in it > Export > JSON.
3. **Convert** writes `<level>.bin` and whatever else you ticked. A progress bar shows while it works.

**CLI:** `java -cp toolkit.jar toolkit.functions.LevelBackup <backup file or folder> [output folder]` lists the levels and, with an output folder, writes the first one with its dependencies and JSON.

How it works: a level backup is a FAR4 save archive (root: a slot list that points at the level) that the game encrypts with XXTEA, the same scheme as profile backups. Toolkit works out the layout by itself: one encrypted file, a folder of fragments, one file of 0x240000-byte fragments, or an archive that is already decrypted.

Limits:

* A save that is still wrapped in the console's own savedata encryption (rather than the game's backup data) has to be unpacked first; Toolkit says it doesn't recognise it.
* Chunks the level lists but the backup doesn't contain can't be read; they're shown as **missing** in the dialog's **Chunks** column and listed under `missingChunks` in the all-objects JSON.
* An object whose things can't be read keeps its bounds and lists, with `parseError` set and `thingCount` -1, and the summary counts it.

### Streamed levels (chunks)

In a streamed LBP3 level the level resource holds little more than the world; the objects are in **streaming chunks** (`.chk`, CHKb) listed in `PWorld > streamingManager > levelData > chunkFileList`. With **Also export the level as JSON** ticked, the tool also writes:

* `<level> chunk N.json` for each chunk in the backup (N is its place in the level's list): every object with its bounds (`min` / `max`), checkpoint / quest / collectable lists, the GUIDs and hashes it uses, and its `things` with all their parts.
* `<level> (all objects).json`: a `summary` (world things, chunks, missing chunks, chunk things, total things, objects that failed to read), `missingChunks`, `worldThings` and every chunk.

A chunk entry in a loaded archive or mod also has right-click > **Export > JSON**. Chunks are read for export only: there's no Replace > JSON for them, and saving writes them back unchanged.

## Quick Hash Folder

Packs every plan in a folder into **one** `.mod`, the same way the restore mods do: the plans and any **custom (hash)** files they use are copied in by SHA1, and **GUID** references (base game / DLC) stay references.

**GUI:** **Tools > Quick Hash Folder…** (next to **Install Mod(s)**). Pick the folder, then where to save the `.mod`.

**CLI:**

```
java -cp toolkit.jar executables.QuickHashFolder <folder> -o <out.mod> \
    [--title name] [--author name] [--description text] [--yes]
```

How it behaves:

* Plans are detected by the `PLN` resource header, not the file extension. A `.bin` that is actually a plan is included; a `.plan` that isn't is skipped.
* Only the chosen folder is scanned (not subfolders). Anything that isn't a plan is skipped as a root item and listed. Those files can still be pulled in if a plan depends on them by hash.
* Custom dependencies are taken from the same folder, or from any databases / archives / profile you already have open in the toolkit. GUID references are left alone and are never rewritten or bundled.
* Each plan's inventory details (title, description, icon, category / location) go into `inventory.json`, so **Tools > Install Mod(s)** into a Big Profile restores them as inventory items instead of turning every dependency plan into its own item.
* If the folder has **more than ten plans**, you get a warning. In the GUI you can continue or cancel; the CLI stops unless you pass `--yes`.

This is not the older single-plan **Export as Mod (hashinate)** path: that can rewrite GUID dependencies into hashes if the game files are loaded. Quick Hash Folder never does that.

## Export Plans as Mod (Hash) from a game data folder

Right-click a **folder** in a loaded FileDB's asset tree (for example
`gamedata/lbp3/dlc/chileshirt/palettes`) > **Export Plans as Mod (Hash)...**. Every `.plan` in that
folder goes into one mod, each gathered exactly like **Export > Mod > Hash** does for a single plan
(the plan and everything it uses, referenced by hash, from the loaded `.map` + `.farc`).

- If the folder has subfolders, it asks whether to include their plans too.
- Non-plans in the folder are skipped (the result says how many).
- More than 10 plans: it asks before exporting.
- The mod is titled after the folder; pick where to save it.

![Folder right-click menu](docs/images/folder-export-plans-menu.png)

This works on the game data tree. **Tools > Quick Hash Folder...** (above) is still there for a
folder of plan files on disk.

## Find by GUID

**Edit > Find by GUID...** (**Ctrl+G**) selects an entry in the open FileDB and mod tabs by its
GUID and scrolls it into view, so the inspector shows it. It looks in the selected tab first, then
the others, switches to the tab that has it, and clears a search filter that was hiding it.

It accepts `1022588`, `g1022588`, hex (`0xF9A7C`, or hex digits with a letter in them, e.g.
`f9a7c`) and the 7-bit encoded bytes a GUID is stored as inside resources (`7bit: fc f4 3e`, or
just the bytes). If nothing has it, it says so: "No entry with GUID g… (0x…) in the N open
FileDB/mod tabs." FARC archives alone have no GUIDs; load the `.map` (File > Load > Gamedata >
FileDB (.MAP)). The Edit menu appears once a FileDB, mod or profile tab is open.

The search box's own `res:g1022588` filter still works for showing every row with that GUID.

## Decompressed exports use `.dec`

Exporting a **decompressed** asset now defaults to the original name plus `.dec`, for example `foo.plan` → `foo.plan.dec`. Compressed / raw extracts are unchanged.

This applies to:

* Right-click **Extract… > Decompress** (one file or a batch)
* **Tools > File Utilities > Decompress Resource...**
* **Profile > Extract Profile** (debug extract of the decompressed `RBigProfile`), default name `profile.bpr.dec`

**Replace > Decompressed** is an import, so its file names are not changed.

## Read-only FARCs and profiles

A per-file **Read Only** flag stops you accidentally saving over a copy of the game's files (or a profile you want to leave alone). It is stored in the toolkit `config.json` by absolute path, so it sticks across sessions.

Turn it on or off from:

* **File > Read Only** (the currently selected tab: a Big Profile, FileDB, or mod)
* Right-click the loaded archive / profile **tab**
* Right-click an archive in **Archive > Manage Archives**

A lock (`🔒`) appears on the tab title, and in front of the path in the Archive Manager.

When a file is read-only, **Save**, **Save As** *over that same path*, **Tools > Install Mod(s)** into it, and any other in-place write (including Archive Manager **Save**, merging into that FARC, or an integrity-check rewrite) are blocked with a message. **Save As** to a *different* path is allowed, and the copy is not automatically marked read-only.

When you load something that looks like base game data (`data.farc`, a `blurayguids*.map`, or a `.farc` / `.map` inside a `gamedata` / `gamedata_orbis` folder), the toolkit *offers* to mark it read-only. It never forces it, and it won't ask about that path again.

## Edit in External Editor

Right-click a texture > **Edit in External Editor** (between Export... and Replace...). The texture is
exported to `~/.toolkit-atbr/external-edit/<name>.png` and opened in your image editor; **every time you
save** that PNG the texture is re-imported with the original's format and flags (GTF flags and DXT1/DXT5,
or `.tex` DXT1/3/5, mipmaps and noSRGB) and the file is marked as changed, like Replace > Texture/Image.
A toast in the corner of the window says when it re-imported.

* Pick the program in **File > Settings > External Editing > External Editor** (blank = your system's default image editor).
* Editors that save through a temp file + rename work; saves are debounced (500 ms). Saving identical
  pixels or a non-image file does nothing.
* **Tools > Stop External Edits**, closing the database tab or quitting stops watching and removes the PNGs.
* Read-only files: the edit lands in memory only; Save over the read-only path is still blocked.
* Not for Vita (GXT) textures. Keep the image size; sizes are rounded down to a power of two (max 1024, or the original if larger).


## MOL Viewer

Right-click a mesh > **View Model** opens it in the MOL Viewer, with its materials' diffuse
textures looked up in whatever the Toolkit has loaded. **Tools > MOL Viewer...** opens an empty
one. It's pure Java (no OpenGL or native libraries), so it runs anywhere the Toolkit does, and
uses the Toolkit's look.

* Left-drag orbits, right- or middle-drag (or Shift+drag) pans, the wheel zooms; double-click or
  **Reset view** (R) frames the model again.
* **Solid** (a flat colour per primitive), **Wireframe** and **Textured** (primitives whose texture
  isn't found keep their colour). **Bones** draws the bind-pose skeleton, **Normals** the vertex
  normals, **Z up** stands costumes upright (picked automatically for meshes with a full skeleton).
* The side panel lists vertices, triangles, primitives, materials, bones, UV channels and morphs,
  plus each primitive's material; the title shows the path and GUID.
* It's also a program of its own: `java -jar mol-viewer-linux-amd64.jar [model.mol] [--textures <folder|.map|.farc|.mod>]...`
  (or `java -cp toolkit-atbr-<platform>.jar executables.MolViewer ...`). Open files with
  **File > Open...**, by dropping them on the window, or on the command line. Materials and
  textures saved next to the `.mol` are found automatically (by hash, or named `g<GUID>`); add more
  places to look under the File menu or by dropping a folder, `.map`, `.farc` or `.mod`.
* Damaged or non-mesh files show a short explanation instead of an error dump.

## Settings

**File > Settings...** is a compact, resizable dialog (it stays inside the usable screen, above the taskbar)
with three tabs that scroll when they need to:
**General** (Startup: Show Welcome Popup, Check for Updates; Files and Troubleshooting: Legacy File Dialogue,
Debug Mode; **Experimental**: Enable Experimental Features, off by default, which shows unfinished tools such
as Music Sequencer MIDI export), **Editing** (Confirmations: delete, zero, add to archive on copy; Replacing
Resources: what to do with references by hash to a replaced resource, ask, always GUID or always hash; see
below) and **Tools & Language** (External Editing: the External Editor program with Browse...; Templates:
Review Plans Before Saving; Language). Everything is saved to `config.json` when the dialog closes.
The old experimental **Enable 3D** option is gone; the MOL Viewer doesn't need it.

## Updating Toolkit

Help > Check for Updates... (and the check on startup) shows what's new. **Download Update** asks how to
install it when Toolkit runs from a jar it can write to: **Replace Current Toolkit & Restart** downloads the
new jar, closes Toolkit, installs it over the running one and starts the new version for you (a small helper
script in your temp folder does this and is deleted by the new Toolkit when it starts; on Windows the old jar is
kept as a .bak while it swaps and restored if anything fails), or **Save to a Different File** to keep this
Toolkit and save the new one as a separate jar. Save your work first.

## Copy Hash / Copy GUID and references by GUID

Right-click any entry (in the asset browser or the Dependencies tab) > **Copy Hash (SHA1)** or
**Copy GUID** to put it on the clipboard (the GUID as Toolkit shows it, eg. g12345; greyed out if
the entry has none). The dependency lists in the Dependinator, Compressinator and Resource Picker
have the same two items.

Resources in a mod usually reference each other (a material its textures, a plan its mesh) by
hash, and a hash changes every time the data does, so each replace had to rewrite those references.
When you replace a resource and others reference it by hash, Toolkit now asks **Change these
references to a GUID?** **Use GUID** points them at the resource's GUID (which stays the same when it
is replaced again, so nothing else needs updating); **Keep hash** rewrites the hash like before.
**Don't ask again** remembers the answer, and **File > Settings > Replacing Resources** changes it
later (ask each time / always use GUID / always keep hash). **Convert References to GUID** on an
entry's right-click menu does the same on demand for a mod.

Limits: only resources in a mod are rewritten; the resources that hold the references still get a
new hash (as with any edit), and what references *those* by hash is updated as before. References
the game stores only as GUIDs (music settings, samples, files of bytes) are left as they are. A
GUID must be unique among everything the game loads, so avoid GUIDs that another mod uses.

## Progress bars

Long operations that used to freeze the window (Build Template Bases, Export Plans as Mod from a folder, Quick Hash Folder, Install Mod(s), Export > Mod, template builds, saving, and loading a large archive or profile) now run in the background with a progress dialog. When the item count is known the bar is determinate (for example "Exporting plan 3 of 12"); otherwise it pulses. **Cancel** is offered when the work can stop between items without leaving a half-written file (saves and loads have no Cancel). FileDB loading still uses the existing indeterminate bar at the bottom of the window.

## Tooltips

Hover over the less obvious menu items, the inspector rows (GUID, GUID (Hex), GUID (7-bit),
Revision...), the item details (LAMS vs String, Location, Category), the Dependencies tab, the
template dialog fields and the Compressinator flags for a short explanation of what each does.
