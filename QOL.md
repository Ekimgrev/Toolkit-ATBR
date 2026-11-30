# QOL: Quick Hash Folder, Find by GUID, `.dec` exports, and read-only files (Toolkit-ATBR, LBP3 PS4)

These three quality-of-life features live on the local `model-import` branch only.

## Quick Hash Folder

Packs every plan in a folder into **one** `.mod`, the same way the restore mods do: the plans and any **custom (hash)** files they use are copied in by SHA1, and **GUID** references (base game / DLC) stay references.

**GUI:** **Tools > Quick Hash Folder…** (just above **Install Mod(s)**). Pick the folder, then where to save the `.mod`.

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
* **Tools > File Utilities > Decompress Resource**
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
