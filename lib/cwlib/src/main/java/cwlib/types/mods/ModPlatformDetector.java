package cwlib.types.mods;

import cwlib.enums.ResourceType;
import cwlib.resources.RGfxMaterial;
import cwlib.types.SerializedResource;
import cwlib.types.data.Revision;
import cwlib.types.databases.FileDBRow;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Works out which console a mod's data was made for, but only when the mod says so
 * unambiguously. Anything else is {@link ModPlatform#UNKNOWN}.
 * <p>
 * This is only ever run when a mod is saved or when the user presses Detect in the Mod
 * Manager. It is never run while a mod is loaded, and it never throws: a row it can't read is
 * skipped.
 * <p>
 * Signals used (each one only counts for what it can prove):
 * <ul>
 * <li><b>PS4: a path under {@code gamedata_orbis/}.</b> Retail PS4 render assets (materials,
 * textures) live there; PS3 has no such folder. Plans stay under {@code gamedata/} on PS4 too,
 * so a {@code gamedata/} path says nothing.</li>
 * <li><b>PS4: a .gmat whose compiled shaders are all ORBIS shaders</b> (they contain "Shdr").</li>
 * <li><b>PS3: a .gmat whose compiled shaders are all Cg binaries</b> (they start with "CGB"),
 * and which isn't a Vita material.</li>
 * <li><b>Vita: a binary resource header whose branch is the Vita branch</b> (branch ID D1 and a
 * head revision of 0x3c1 to 0x3e2, see {@link Revision#isVita()}), or an inventory.json saved
 * at such a revision. Only the Vita game writes that branch.</li>
 * </ul>
 * Signals that are NOT used, because PS3 and PS4 share them: the LBP3 head revision, resource
 * revisions such as the 0x378 to 0x3b1 .anim revisions, the archive (data.farc) revision and
 * byte order, and a PS4 flag on GTF textures (retail PS4 data has textures without it, and
 * it isn't known to be absent from PS3 data). The inventory.json head and branch only count
 * for Vita.
 * <p>
 * If signals for two different platforms are found (eg. an ORBIS and a Cg material), the mod is
 * mixed and the result is Unknown.
 */
public final class ModPlatformDetector
{
    /** Most resource headers read (not counting .gmat files, which are all checked). */
    public static final int MAX_HEADERS = 512;

    public static final String ORBIS_FOLDER = "gamedata_orbis/";

    public record Result(ModPlatform platform, List<String> reasons)
    {
        /** One line for the user. */
        public String summary()
        {
            if (this.platform == ModPlatform.UNKNOWN)
                return this.reasons.isEmpty() ? "Can't tell (nothing in the mod is specific to one console)" :
                    "Can't tell: " + String.join("; ", this.reasons);
            String own = this.platform.getLabel() + ": ";
            List<String> shown = new ArrayList<>();
            for (String reason : this.reasons) shown.add(reason.startsWith(own) ? reason.substring(own.length()) : reason);
            return "Detected " + this.platform.getLabel() + ": " + String.join("; ", shown);
        }
    }

    private ModPlatformDetector() { }

    /** Platform signals of a mod, as a result; never null. */
    public static Result detect(Mod mod)
    {
        Set<ModPlatform> found = new LinkedHashSet<>();
        List<String> reasons = new ArrayList<>();
        try
        {
            ModInventory inventory = mod.getInventory();
            if (inventory != null && new Revision(inventory.head, inventory.branchID,
                inventory.branchRevision).isVita())
                add(found, reasons, ModPlatform.VITA, "inventory.json was saved at a Vita revision");

            int orbisPaths = 0, orbisGmats = 0, cgGmats = 0, vitaFiles = 0, headers = 0;
            for (FileDBRow row : mod)
            {
                String path = row.getPath();
                if (path != null && path.toLowerCase(java.util.Locale.ROOT).startsWith(ORBIS_FOLDER)) orbisPaths++;
                if (row.getSHA1() == null) continue;
                boolean gmat = path != null && path.toLowerCase(java.util.Locale.ROOT).endsWith(".gmat");
                if (!gmat && headers >= MAX_HEADERS) continue;
                byte[] data;
                try { data = mod.extract(row.getSHA1()); }
                catch (Exception ex) { continue; }
                if (data == null) continue;
                if (!gmat) headers++;

                Revision revision = headerRevision(data);
                if (revision != null && revision.isVita()) { vitaFiles++; continue; }
                if (!gmat || !startsWith(data, "GMT")) continue;
                try
                {
                    RGfxMaterial material = new SerializedResource(data).loadResource(RGfxMaterial.class);
                    int cg = 0, orbis = 0;
                    if (material.shaders != null)
                    {
                        for (byte[] shader : material.shaders)
                        {
                            if (shader == null) continue;
                            String text = new String(shader, StandardCharsets.ISO_8859_1);
                            if (text.startsWith("CGB")) cg++;
                            else if (text.contains("Shdr")) orbis++;
                        }
                    }
                    if (cg != 0 && orbis == 0) cgGmats++;
                    else if (orbis != 0 && cg == 0) orbisGmats++;
                    else if (cg != 0) // both kinds inside one material
                    {
                        cgGmats++;
                        orbisGmats++;
                    }
                }
                catch (Exception ex) { /* unreadable material: no signal */ }
            }

            if (vitaFiles != 0)
                add(found, reasons, ModPlatform.VITA, vitaFiles + " resource(s) saved at a Vita revision");
            if (orbisPaths != 0)
                add(found, reasons, ModPlatform.PS4, orbisPaths + " file(s) under " + ORBIS_FOLDER);
            if (orbisGmats != 0)
                add(found, reasons, ModPlatform.PS4, orbisGmats + " material(s) with ORBIS shaders");
            if (cgGmats != 0)
                add(found, reasons, ModPlatform.PS3, cgGmats + " material(s) with Cg shaders");
        }
        catch (Exception | LinkageError ex)
        {
            return new Result(ModPlatform.UNKNOWN, List.of("couldn't inspect the mod (" + ex + ")"));
        }

        if (found.size() == 1)
            return new Result(found.iterator().next(), reasons);
        if (found.size() > 1)
            return new Result(ModPlatform.UNKNOWN, prefix("mixed signals", reasons));
        return new Result(ModPlatform.UNKNOWN, reasons);
    }

    /**
     * Fills in the mod's platform when it is still Unknown, wasn't chosen by hand and the
     * detection is unambiguous. Returns true when the platform changed.
     */
    public static boolean fillIn(Mod mod)
    {
        ModInfo config = mod.getConfig();
        if (config == null || config.platformChosen || config.getPlatform() != ModPlatform.UNKNOWN)
            return false;
        ModPlatform detected = detect(mod).platform();
        if (detected == ModPlatform.UNKNOWN) return false;
        config.platform = detected;
        return true;
    }

    /**
     * Revision from the header of a binary resource ("XXXb", head, dependency table offset,
     * branch ID, branch revision), without decompressing or parsing it; null when the data
     * isn't a binary resource with branch data.
     */
    static Revision headerRevision(byte[] data)
    {
        if (data == null || data.length < 16 || data[3] != 'b') return null;
        ResourceType type = ResourceType.fromMagic(new String(data, 0, 3, StandardCharsets.ISO_8859_1));
        if (type == ResourceType.INVALID || type == ResourceType.STATIC_MESH) return null;
        int head = ((data[4] & 0xFF) << 24) | ((data[5] & 0xFF) << 16) | ((data[6] & 0xFF) << 8) | (data[7] & 0xFF);
        if (head < 0x271) return null;
        int branchID = ((data[12] & 0xFF) << 8) | (data[13] & 0xFF);
        int branchRevision = ((data[14] & 0xFF) << 8) | (data[15] & 0xFF);
        return new Revision(head, branchID, branchRevision);
    }

    private static boolean startsWith(byte[] data, String magic)
    {
        if (data.length < magic.length()) return false;
        for (int i = 0; i < magic.length(); i++)
            if (data[i] != magic.charAt(i)) return false;
        return true;
    }

    private static void add(Set<ModPlatform> found, List<String> reasons, ModPlatform platform, String reason)
    {
        found.add(platform);
        reasons.add(platform.getLabel() + ": " + reason);
    }

    private static List<String> prefix(String first, List<String> rest)
    {
        List<String> all = new ArrayList<>();
        all.add(first);
        all.addAll(rest);
        return all;
    }
}
