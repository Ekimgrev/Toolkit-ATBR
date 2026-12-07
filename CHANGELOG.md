# Toolkit: Alternate Branch (Toolkit-ATBR) — changelog

Changes since upstream [craftworld-foolkit](https://github.com/LBPHaxMods/craftworld-foolkit) `7dc4cfa`, on the `model-import` branch. This is a private alternate branch and is not pushed to the LBPHaxMods project. Target: **LittleBigPlanet 3 on PS4**.

Current tip: see the commit history below.

---

## Edit in External Editor (textures)

- Textures were annoying to export, open, edit and replace. Right-click a texture (`.tex` / PS4 GTF) > **Edit in External Editor** now exports it to a PNG in `~/.toolkit-atbr/external-edit/`, opens it in your image editor, and **re-imports it every time you save the file** (`toolkit.functions.ExternalEdit`).
- The editor is your system default (Paint on Windows via the "edit" verb, falling back to open / `xdg-open`), or the program set in **Tools > External Editor...** (config key `externalEditorPath`).
- Saves are found by polling size, modified time and a content hash, debounced 500 ms, so editors that save by writing a temp file and renaming it over the PNG work, and saving the same pixels again or saving a half-written / non-image file is ignored (with a note).
- Re-import keeps the original's format: GTF textures keep their flags (PS4 and normal-map bits) and DXT1/DXT5 (DXT1 becomes DXT5 only if you added transparency); `.tex` textures keep DXT1/3/5, mipmaps and noSRGB. It goes through the same `ResourceSystem.replace` as Replace > Texture/Image, so the database / archive is marked changed.
- A small toast in the corner of the window (and the log) says what was re-imported. If the file is marked **Read Only** the change stays in memory (Save to that path is still blocked) and the toast says so.
- **Tools > Stop External Edits** ends every watch and deletes the temp PNGs; closing the database's tab, or quitting, also stops them.
- Not supported: Vita (GXT) textures, and texture files that aren't resources in a database (loose PNG/JPG).
- Test: `tests/GuiExternalEdit.java` (menu item + tooltip + placement, temp+rename and in-place saves, format/flags kept, ignored saves, read-only, Stop, tab close).

---

## Tooltips for the less obvious

- Short, plain-language tooltips, each checked against what the code does:
  - **Menus:** File > New (FileDB types, File Archive, Mod); File > Load (FileDB, File Archive, Big Profile, Profile Backup, Vita Profile, Mod); Mod > Edit; Install Mod(s); Remap; PNG/JPG to TEX; Decompress Resource; the debug collectors; Change Revision; New > Sticker; Replace > JSON; the Read Only popups. Templates, Build Template Bases, Review Plans, Find by GUID, Quick Hash Folder, Export > Mod modes, Replace > Model/VoIP and folder Export Plans as Mod already had one.
  - **Item details:** LAMS vs String, Location, Category, Creator, Icon.
  - **Inspector:** a tooltip on every row (Path, Timestamp, SHA1, Size, GUID, GUID (Hex), GUID (7-bit), Revision).
  - **Dependencies tab:** what it shows, and that right-click gives the asset tree's menu.
  - **Template dialogs:** every field and checkbox (title, author rules, Speex quality, gain, texture size, material, sizing, new-item GUIDs, shirt textures...).
  - **Compressinator:** compression flags (zlib, integers, vectors, matrices) and branch.
- The little profile editor already had tooltips on every colour row.
- Test: `tests/GuiTooltips.java` (a sample of menu items, every inspector row, the Dependencies tab).

---

## Export Plans as Mod (Hash) from a game data folder (ALM-11)

- Quick Hash Folder only worked on a folder of files on disk, while what was wanted is the game data tree. Now you can right-click a **folder** in a loaded FileDB's asset tree (eg. `gamedata/lbp3/dlc/chileshirt/palettes`, which only showed New... / New Folder before) > **Export Plans as Mod (Hash)...** (`toolkit.functions.FolderPlanExport`).
- Every `.plan` under it goes into one mod, each gathered like **Export > Mod > Hash** (`Resources.hashinate`). It asks whether to include subfolders (when there are any), skips non-plans, and asks first when there are more than 10 plans.
- **Tools > Quick Hash Folder...** is unchanged.
- Test: `tests/GuiFolderPlanExport.java` (the menu, subfolders yes/no, the non-plan skipped, the 10-plan warning, Quick Hash Folder still in Tools). Screenshot: `docs/images/folder-export-plans-menu.png`.

---

## Custom Shirt (LBP Loves Chile) template

- **File > New > From Template > Custom Shirt (LBP Loves Chile)...** and `NewModFromTemplate shirt <base-image> --logo <image> -o out.mod --map ... --farc ...` (`--list` shows what was found). Your base (colour) image and logo image go on every character's LBP Loves Chile torso costume, in one mod.
- Nothing retail is shipped. The shirts are found in your loaded LBP3 game data: first the known plans g953327-g953331 (`gamedata/lbp3/dlc/chileshirt/palettes/cos_chileshirt_shirt{,_q,_g,_d,_b}_torso.plan`, from zhaxxy's LBP plan browser, LBP3 1.28), otherwise any COSTUME plan with title key 865125118. The textures every shirt's materials share (plan > mesh > gmat > texture) are the candidates; the base guess is the biggest coloured opaque one, the logo guess the most colourful of the rest. Both can be picked (GUI thumbnails, CLI `--base-texture`/`--logo-texture`/`--no-logo`).
- Your images are encoded at each original's size as PS4 GTF (the original's GTF flags when it is GTF; DXT5 for the logo, keeping transparency). Every reference is repointed by hash, each row gets a new GUID and a `custom/shirts/<title>/` path (the game's shirts aren't overridden), each plan gets your title, description, creator and an icon of the logo on the base. It goes through Review Plans Before Saving.
- Verified against Export > Mod > Hash of all five retail shirts: base g990628 `chileshirt_shirt_to_diffuse.tex` (GTF DXT1 1024, flags 0x6), logo g990629 `chileshirt_print_to_diffuse.tex` (GTF DXT5 128, flags 0x6). These are now the defaults when present (`ChileShirt.KNOWN_BASE/KNOWN_LOGO`); the guesses (which picked the same two) are the fallback. `MakeChileShirtFixture --all` builds test game data from such exports.
- Clear errors when game data isn't loaded or the shirts aren't in it.
- Tests: `tests/ChileShirtFromGameData.java` and `tests/GuiCustomShirt.java`, against stand-in game data made by `tests/MakeChileShirtFixture.java` from your own profile copies of the shirts (kept outside the repo). `GuiTemplatesAndDependencies` expects the new menu item.

---

## Template plan review, Find by GUID

- **Review Plans Before Saving:** after a Sticker, Model or Magic Mouth template builds its mod, and before it's written, a dialog lists the mod's plans. **Edit Details...** opens the existing plan editor (ItemManager) in a modal window, covering title, description, creator, icon, category/location, type and creation history. **Continue** saves and **Cancel** saves nothing.
  - Only edited plans are re-saved (`toolkit.templates.PlanEdits`): the Thing data must stay byte for byte, and the dependency table keeps its original order. Unedited plans keep their exact bytes.
  - **Don't ask again** sets `reviewTemplatePlans` to false in `config.json`. **Tools > Templates > Review Plans Before Saving** turns it back on.
  - It isn't shown for Moon Song, in the CLI, headless, or with `-Dtoolkit.noPlanReview`.
- **Edit > Find by GUID... (Ctrl+G):** selects and reveals an entry in the open FileDB/mod tabs by GUID.
  - Accepts decimal, `g`-prefixed, hex (`0xF9A7C`), and 7-bit encoded bytes.
  - Switches to the tab that has the entry, clears a search filter hiding it, and updates the inspector.
  - Says clearly when nothing is found, or when nothing is loaded.
- Tests: `tests/GuiPlanReview.java`, `tests/GuiGuidSearch.java`. `GuiTemplatesAndDependencies` turns the review off for its run.

---

## Quickstart guide and first-run welcome popup

- New [QUICKSTART.md](QUICKSTART.md), linked at the top of the README. It covers Java, running the jar, which of your own game files the toolkit needs (`blurayguids.map`, `data.farc`), loading them, browsing, building the template bases, a first template mod, installing/exporting mods, Popit colours and VoIP replace. Every menu path was checked against the menu code.
- First-run **Welcome** popup (`toolkit.windows.WelcomeDialog`) with five first steps, **Open Quickstart** (opens the GitHub page, or shows the URL and steps without a browser), **Close** and **Don't show this again** (saved as `showWelcome` in `config.json`).
- New **Help > Welcome / Quickstart** menu reopens it.
- It's shown only when the app starts through the Launcher: never in CLI tools, headless mode, with `-Dtoolkit.noWelcome` or `$TOOLKIT_ATBR_NO_WELCOME`, or in tests that build the window directly.
- Test: `tests/GuiWelcome.java`.

---

## No game files shipped: retail template bases built from your game data

The repo and jars no longer contain files from the LittleBigPlanet games, so Toolkit-ATBR can be shared (code MIT, ennuo's notice kept).

- Removed:
  - the retail template bases `sandwich-object.mod`, `screw-decoration.mod` and `sticker-egg.mod`;
  - `characters.boneset` (Sackboy skeletons from retail meshes) and `template.anim` (a retail Sackboy animation);
  - the LBP logo/slot art in `images/slots/`, replaced with original placeholders.
- Kept: `moon-song-sackbot.mod` (shared with qoreqore's permission) and `magic-mouth-voice.mod` (grevlar's own item).
- Retail bases are built at runtime from the loaded `.map` + `.farc` by the GUIDs in `templates.json` (`retailBases`), into `~/.toolkit-atbr/template-bases` (`$TOOLKIT_ATBR_BASES`):
  - GUI: **Tools > Templates > Build Template Bases from My Game Files...**; templates build their base on demand, and without game data they say what to load and offer the build.
  - CLI: new `BuildTemplateBases`; `NewModFromTemplate --map/--farc/--bases`, exit code 3 when a base is missing, `list` shows built/not built.
- The skeleton and animation importers read `characters.boneset` / `template.anim` from `~/.toolkit-atbr/game-files` (`$TOOLKIT_ATBR_GAME_FILES`) and explain how to supply them otherwise.
- Tests: `TemplateBasesFromGameData` (vs the old bases kept outside the repo; every resource byte-identical), `GuiTemplateBases`; `GuiTemplatesAndDependencies` skips without bases.
- Git history is unchanged, so earlier commits still contain the removed files.

---

## Moon Song (Pod Sackbot Glitch) template

PS4 confirmed: mod 2, bisect-4 and bisect-5 work. The Speex terminator padding was the Magic Mouth crash, and Magic Mouth plus VoIP Replace are verified.

- Reverse-engineered the community glitch moon (see MOON_SONG.md):
  - The item is a `USER_PLANET`/`MOON` with a Sackbot glued on.
  - The Sackbot's Act behaviour (`sackbotBehavior.type 4`) holds a fake recording: one input byte replayed for `ceil(clip frames x 0.6)` 1/30 s frames, plus the VoIP clip.
  - An always-on music object rides along.
  - The "Minions immortal music extended Sackbot" item in grevlar's profile has the same shape.
- New template, `File > New > From Template > Moon Song (Pod Sackbot Glitch)...` / `NewModFromTemplate moon`:
  - It swaps the clip (fixed encoder) and sets the recording length. Only two places in the Thing data change, and the dependency order and creator are kept.
  - The mod is edited at the file level, because its clip row has no GUID: map rows are kept, and the FAR4 is rebuilt with the same save key and hashinate.
  - With the base's own clip, the result is byte-identical to the base.
  - Clips over 180.3 s warn; clips over 600 s are refused.
- Opening a mod or database with a GUID-0 row now gives a clear message instead of a NullPointerException.
- Tests: `tests/MoonSongIdentity.java`, `tests/GuiMoonSong.java`. Test mods: `templates-samples/moon-song/`.

---

## Magic Mouth crash, round 2: encoder padding, creator ID, dependency order

PS4 result: the profile's own mouth (mod 1) works; template mods 3 and 4 still crashed when placed. A byte diff of every resource found three differences beyond the clip hash and length:

- **Clip frames (leading cause):** every one of the 25,178 frames in his 72 game clips ends with libspeex terminator padding: `0111` after submode 5's 300 bits, and `0` after submode 8's 79 bits. JSpeex leaves the padding bits zero, and 100% of our frames had `0000`. The encoder now pads like libspeex. `VoipRecording.isTerminated` checks a clip, and `CheckModPlatform` flags old clips.
- **Creator ID:** `--author` rebuilt the item's creator as a blank NpId, which zeroed its platform bytes (`a0usps4`, reserved `01`). The creator is now left as saved when the name matches, and otherwise keeps those bytes (`NetworkPlayerID.withHandle`; `clone()` also copied the wrong handle).
- **Dependency order:** `SerializedResource` kept dependencies in a `HashSet`, so rebuilt plans wrote their table in hash order, not the game's. It now keeps file order (`LinkedHashSet`), and `replaceDependency` replaces in place.
- No other differences: revision, branch, flags, descriptor types, Thing data (only the hash and `DialogueLengthMs`), icon, and the container header all match. The longest game clip in the profile is 141.8 s, so length isn't the issue.
- Bisect mods: `templates-samples/magic-mouth-bisect/` (also `magic-mouth-bisect.zip`).

---

## Magic Mouth crash fix, VoIP Export / Replace

- **Crash:** `magic-mouth-beeps.mod` crashed LBP3 PS4 when the mouth was taken out of the Popit. Its plan came from the template base, which had been made with Export > Mod (hashinate) from the profile with no game data loaded: `Resources.hashinate` turned the base-game GUIDs it couldn't load into the empty hash, which serializes as a **null reference**. The mouth's `PRenderMesh` lost its mesh (g22542) and animation (g22545), and both left the dependency table. Reproduced byte for byte from the profile (`5b2e259c…`).
- `Resources.hashinate` keeps references it can't load (`tests/HashinateKeepsBaseGameRefs.java`).
- The Magic Mouth base is the profile's intact plan (`30847b3f…`). The template refuses damaged bases, and checks the result parses, speaks the new clip with the right length, and keeps its mesh.
- `cwlib.util.PlanCheck` flags a render mesh with no mesh. `CheckModPlatform` reports it as a plan problem.
- **VoIP Replace** (GUI context menu and `VoipTool replace`) shares `cwlib.io.audio.VoipReplace`. It keeps the original's container, revision, flags and Speex quality, and repoints what speaks the clip (hash and `DialogueLengthMs`).
- **VoIP Export:** context menu Export > WAV, and `VoipTool export` (a clip, or a clip inside a mod).
- The encoder compensates Speex's 80-sample lookahead, so export → replace → export lines up (correlation 0.99). Tests: `tests/VoipRoundTrip.java`, `tests/GuiVoip.java`.
- A `.vop` can feed the Magic Mouth template as-is (control mods built from your own recordings).
- Test mods: `templates-samples/magic-mouth/1-original-control.mod` … `4-beeps.mod`.

---

## Rebrand as Toolkit: Alternate Branch

- The user-facing name is now **Toolkit: Alternate Branch** (Toolkit-ATBR). This is a private alternate branch of [craftworld-foolkit](https://github.com/LBPHaxMods/craftworld-foolkit) by LBPHaxMods. The LICENSE file and upstream credit are unchanged. Java packages and class names were not renamed.
- The main window title is **Toolkit: Alternate Branch**.
- Build artifacts are named `toolkit-atbr-windows-amd64.jar` and `toolkit-atbr-linux-amd64.jar`.

---

## Little profile save safety

- A little profile's original bytes are kept in memory at load. Saving without colour changes writes those bytes and never re-reads the source, so a missing `.toot` / littlefart can no longer truncate the destination to 0 bytes (the bug that wiped a friend's `littlefart14` after `littlefart14_edited.toot` disappeared).
- `FileIO.write` rejects null data without creating or truncating the target, writes to a temp file in the same directory, then atomically replaces the destination (try-with-resources).
- The editor copies an existing non-empty target to a timestamped `name.yyyyMMdd-HHmmss.bak` and will not overwrite an existing backup with a smaller or empty file, or back up a 0-byte target.
- Failed saves show a clear error dialog instead of a raw NPE. After a save, the output is checked to be non-empty and to re-parse as a little profile (GUI and `LittleProfileTool`).
- Colour edits were not the cause of this incident (the first Save As correctly took the modified path). The editor now applies only the colours the profile actually stores before saving.

---

## Model import (OBJ / glTF / JSON → mesh)

- **Replace > Model** and CLI `executables.ImportModel` / `ImportModelToMod`.
- Imports Wavefront OBJ, glTF 2.0 (`.glb` / `.gltf`), or a toolkit MESH JSON export into an LBP mesh (`.mol`).
- Uses a template mesh (normally the one you're replacing) for skeleton, materials, costume flags and revision.
- PS4-safe output: retail-like vertex padding, edge list, tangent / smooth-normal layout, and `gamedata_orbis` paths.
- Options for scale, fit-size, rotate, center, sit, UV generation, material remaps, skeleton, and bone binding.
- **Textures:** one diffuse texture per model (GUI prompt or `--texture`). Written as PS4 GTF (DXT1 / DXT5) with mipmaps; the template material is copied and its diffuse slot repointed.
- **Material names:** only whole tokens `g<digits>` or `h<40hex>` count as GUID/SHA1 references (fixes the crash from names like `g0m0`).
- Helpers: `InspectMesh`, `CheckModPlatform`.
- Docs: `MODEL_IMPORT.md`.

Known limits: max 65,534 vertices; no morphs / softbody; one texture per model for now; morph / adjacency not generated.

---

## Mod templates

- **File > New > From Template** submenu (Sticker…, Model…, Magic Mouth…), plus CLI `executables.NewModFromTemplate` (`sticker`, `model`, `mouth`). The old standalone File > New Mod from Template… item is gone.
- **Sticker template:** image + title, description, author → PS4 sticker mod, based on the retail egg sticker (`stick_egg` / g600701).
- **Model template:** model + texture + material choice + title / description / author.
  - **Use as a decoration** (default): based on the retail screw decoration.
  - Unticked: placeable **object**, based on the retail sandwich (rigid; softbody dropped; collision outline regenerated).
- Material choices: keep base, copy template gmat with your texture, screw / sandwich gmats, or a custom `g<guid>`.
- Default overrides the retail item GUID (same pattern as working ripped mods); `--new-item` makes fresh GUIDs for profile install.
- Templates are data-driven (`resources/templates/templates.json`); extra templates can sit beside the jar.
- **Magic Mouth template:** audio file + title / description / author → a Magic Mouth speaking the clip (Speex q8, 8 kHz like the game's recordings), based on a user-made LBP3 PS4 Magic Mouth. The plan's clip reference (`VoIPResource`, by hash) and `DialogueLengthMs` are byte-patched and re-parsed to check; overrides the demo mouth by default, `--new-item` for fresh GUIDs; optional icon.
- Docs: `TEMPLATES.md`.

---

## VoIP recordings (`.vop`)

- `cwlib.io.audio.VoipRecording` / `AudioIO`: parse, inspect, decode (Speex NB 8 kHz) and encode `.vop` clips; WAV I/O with ffmpeg fallback.
- `executables.VoipTool` (info / decode / encode / wrap / unwrap / replace) and GUI Export / Replace actions for VoIP resources.
- Docs: `VOIP.md`.

---

## Dependencies tab

- Right-click a dependency for the **full asset-browser menu**: Replace (including Model / Image / JSON / Decompressed / Dependencies), Export, Extract, Edit, Change Revision, Duplicate, Zero, Delete (where applicable).
- After a replace, hash references update in a chain (e.g. texture → material → mesh → plan) and the tab refreshes.

---

## Little profile (littlefart / `.toot`) editor

- **File > Open Little Profile…** (also under Load → Savedata). Opens `.toot`, `LITTLEFART`, or any little-profile save.
- Shows readable fields and the four player colours (LBP2+).
- Edit colours with swatches, hex fields and a colour picker; **Save** (keeps `.bak`) or **Save As…**.
- Only colour bytes are rewritten; the rest of the file is left alone.
- CLI: `executables.LittleProfileTool info|set …`.
- Labels (from in-game testing):
  - **Primary — Popit accents** (labels, selection, page dots, arrows)
  - **Secondary — Popit gradient top**
  - **Tertiary — Popit background / gradient bottom**
  - **Emphasis — emphasised text (unconfirmed)** (wiki: `<em></em>` text; not confirmed in-game)
- Also fixed a synced-profile save bug (`creatureToPodAs` was written from the wrong field).
- Docs: `LITTLE_PROFILE.md`.

Note: encrypted PS4 saves still need decrypt / re-encrypt with Apollo outside the toolkit.

---


## QOL: Quick Hash Folder, `.dec` exports, and read-only files

- **Tools > Quick Hash Folder…** and CLI `executables.QuickHashFolder`: pack every plan in a folder into one hash-referenced mod (custom SHA1 dependencies bundled from the folder or loaded databases; GUID references left as references; plans detected by the PLN header; skipped non-plan files listed; warns when there are more than ten plans). Each plan's title, description, icon and category go into `inventory.json` so **Install Mod(s)** restores them like the profile restore mods.
- Decompressed exports append `.dec` after the original name (`foo.plan` → `foo.plan.dec`) in Extract > Decompress, Tools > File Utilities > Decompress Resource, and Profile > Extract Profile. Compressed / raw extract names are unchanged.
- Per-file **Read Only** flag (File > Read Only, right-click a tab, or right-click an archive in Archive Manager), persisted in `config.json` by absolute path. Save / Save As over that file, Install Mod(s) into it, and other in-place writes are blocked; Save As to a different path is allowed. Tabs and the Archive Manager show a lock. Opening a file that looks like base game data (`data.farc`, `gamedata`) *suggests* read-only but does not force it.
- Docs: `QOL.md`.

---
## Big Profile → restore mods

- CLI `executables.ProfileToMods`: every user-created inventory item and moon level/adventure in a Big Profile becomes `Category/Type/<category>-<type>-NN.mod` (10 per mod by default), with `index.csv`, `mods.csv` and `README.txt`. Only data the profile stores is bundled; GUID (base game / DLC) references and hashes the profile doesn't have stay references.
- Mods can carry `inventory.json` (`ModInventory`): the original profile item / slot entries and their category and creator strings.
- **Install Mod(s)** into a Big Profile now goes through `ModInstaller`: with `inventory.json`, items and slots come back exactly as they were (no extra items for dependency plans, no duplicates); without it, plan category/location keys are mapped into the profile's string table.
- `BigSave.addData / installItem / installSlot`; `SaveArchive.get/setLocalUserID` (a new PS4 archive needs it to be read back as little endian).
- CLI `executables.CheckRestoreMods`: reload + parse every row, byte-compare with the profile, and a full install round trip into an empty profile.
- Parser fixes found on a real LBP3 PS4 profile: `PQuest` types 1–4 (eg. quest goals in user objects) no longer throw "Unsupported quest type"; `PSwitch` live streaming choice switches read their 4/5 choice names instead of throwing "UNSUPPORTED!"; array errors keep their cause.
- Docs: `PROFILE_RESTORE.md`.

---

## Supporting fixes and tools

- Signed varint (`s32`) round-trips correctly.
- Bone skin poses in JSON keep full precision.
- Compressed matrices keep `-0.0`; LBP3 Things write parts revision `0x3f` like retail.
- `CheckModPlatform` no longer crashes on text resources; only Cg gmats count as PS3.
- Sample / validation helpers used during development (PS4 test mods, texture / material name tests).

---

## Deliverables in `/workspace/out/final/`

| File | What it is |
| --- | --- |
| `toolkit-atbr-windows-amd64.jar` | Windows toolkit build |
| `toolkit-atbr-linux-amd64.jar` | Linux toolkit build |
| `craftworld-foolkit-model-import-src.zip` | Source snapshot |
| `model-import.patch` | Diff against upstream `7dc4cfa` |
| `MODEL_IMPORT.md` | Model import guide |
| `TEMPLATES.md` | Templates guide |
| `LITTLE_PROFILE.md` | Little profile guide |
| `VOIP.md` | VoIP clip guide |
| `PROFILE_RESTORE.md` | Big Profile → restore mods guide |
| `templates-samples/` | Template sample mods (incl. `magic-mouth-*.mod`) and validation logs |
| `CHANGELOG.md` | This file |

Related side work (not in the toolkit jar): LBP asset / FISH reference Pages, and an LBP1→LBP3 Popit colour-picker port attempt that can't work because LBP3 removed `SetPlayerColour3` (see `/workspace/out/popit-color-lbp3/`).

---

## Commit history (newest first)

1. *(this commit)* — Tooltips for the less obvious
1. `b1ba364` — Custom Shirt: verified LBP3 shirt textures as defaults
1. `42fecd5` — Export Plans as Mod (Hash) from a game data folder (ALM-11)
1. `d29a4de` — Custom Shirt (LBP Loves Chile) template
1. `142d006` — Template plan review, Find by GUID
1. `41ab39b` — Quickstart guide and first-run welcome popup
1. `975e21a` — README: new main screenshot
1. `2ee2a07` — README: features section
1. `305a97c` — No game files shipped; retail template bases built from your game data (history rewritten to remove game files; the hashes below are from before the rewrite)
1. `29d85e3` — CHANGELOG for the Moon Song template
1. `b00fa0e` — Moon Song (Pod Sackbot Glitch) template, MOON_SONG.md, tests
1. `758c23c` — CHANGELOG: list 92795de
1. `92795de` — Magic Mouth crash round 2: Speex terminator padding, creator NpId kept, dependency order kept; bisect mods
1. `e83cf96` — CHANGELOG: list 88d4633
1. `88d4633` — Magic Mouth crash fix (hashinate nulled base-game refs), VoIP Export / Replace in the original's format
1. `aa8008a` — Little profile save: in-memory bytes, atomic writes, timestamped backups
1. `d1ad977` — CHANGELOG: list ce121c5
1. `ce121c5` — QOL: Quick Hash Folder, `.dec` exports, read-only FARCs/profiles
1. `00da97e` — ProfileToMods: sort categories/types
1. `dc8183b` — Big Profile → restore mods (ProfileToMods, CheckRestoreMods, inventory.json install), PQuest/PSwitch parser fixes
1. `ad4447b` — Magic Mouth voice clip template; File > New > From Template submenu
2. `d92fe36` — VoIP recordings: decode, encode, replace
3. `1335843` — Little profile: tidy code, labelled player colours
4. `94742a8` — Little profile viewer and colour editor
5. `06f46d8` — Mod templates + Dependencies-tab full menu
6. `f2d7623` — Material-name crash fix, per-model textures, ImportModelToMod
7. `42b131b` — Model import (OBJ / glTF / JSON → RMesh), PS4-safe
