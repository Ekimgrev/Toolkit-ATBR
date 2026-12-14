# Mod platform (PS3 / PS4 / Vita)

A `.mod` records which console its data was made for in its `config.json`:

```json
{ "ID": "sample", "type": "pack", "title": "My Mod", "version": "1.0", "author": "me",
  "description": "...", "platform": "ps4" }
```

| Value | Meaning |
| --- | --- |
| `"ps3"` | made for a PS3 game |
| `"ps4"` | made for LBP3 on PS4 |
| `"vita"` | made for LBP Vita |
| `"unknown"` | not set or not clear (also what a mod without the field, or with a value this Toolkit doesn't know, reads as) |

Older mods have no `platform` and read as Unknown. Other Toolkits ignore the field (checked
with a reader that doesn't have it: the other fields read as before), so mods stay compatible
both ways.

## Setting it

**Mod > Edit...** (the Mod Manager) has a **Platform** drop-down (Unknown, PS3, PS4, Vita) under
Mod Version and a **Detect** button. Detect looks at the mod's files, fills the drop-down in when
they clearly belong to one console, and says why (or that it can't tell, and then changes
nothing). Press **Save** in the dialog, then save the mod. A platform you pick is never changed
by Toolkit.

## Automatic detection

When a mod is **saved** (File > Save, Save As, and every template or tool that writes a mod) and
its platform is still Unknown, Toolkit fills it in **only if the mod is unambiguous**. It does
not touch a platform that is already set, and it never runs while a mod is opened, so opening an
old mod can't fail or change because of it. (Unknown chosen by hand in the Mod Manager is kept
until you close the mod; after that Unknown means "not set" and is detected again on the next save.)

Signals, and how far each can be trusted:

| Signal | Result | Reliability |
| --- | --- | --- |
| A file whose path starts with `gamedata_orbis/` | PS4 | High. Retail PS4 render assets live there and PS3 has no such folder. Plans stay under `gamedata/` on PS4, so a `gamedata/` path proves nothing. |
| A .gmat whose compiled shaders are all ORBIS (contain `Shdr`) | PS4 | High |
| A .gmat whose compiled shaders are all Cg (start with `CGB`), not at a Vita revision | PS3 | High for "the data is PS3 data". A PS3 material put in a PS4 mod is still called PS3 (it won't draw on PS4, see CheckModPlatform in MODEL_IMPORT.md). |
| A binary resource header (or inventory.json) at the Vita branch: branch ID `D1` (0x4431) and head revision 0x3c1 to 0x3e2 | Vita | High. Only the Vita game writes that branch. Up to 512 resource headers (plus every .gmat) are read. |

If two signals disagree (an ORBIS and a Cg material, an orbis path with a Vita resource), the mod
is mixed and stays Unknown.

Not used, because PS3 and PS4 share them, so they can't tell the two apart: the LBP3 head
revision (0x021803f9 and the like), resource revisions such as the .anim revisions 0x378 to 0x3b1,
the archive (data.farc) revision and byte order, the inventory.json head and branch (only a Vita
one counts), and the PS4 flag bit on GTF textures (retail PS4 data has textures without it, and
it isn't known to be absent from PS3 data). A mod with only plans, meshes and such therefore stays
Unknown, and you can set it yourself.

Code: `ModPlatform`, `ModInfo.platform`, `ModPlatformDetector` (cwlib.types.mods), `ModManager`.
Test: `tests/GuiModPlatform`.
