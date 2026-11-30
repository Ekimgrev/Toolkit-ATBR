package toolkit.templates;

import cwlib.enums.InventoryObjectType;
import cwlib.enums.ResourceType;
import cwlib.io.imports.MeshTexturer;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.io.imports.TextureEncoder;
import cwlib.resources.RPlan;
import cwlib.resources.RTexture;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.util.Resources;
import cwlib.types.data.GatherData;

import javax.swing.ImageIcon;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import java.util.List;

/**
 * One-size-fits-all custom shirt, built on the "LBP Loves Chile" costume shirts: one torso
 * costume per character, all sharing the same shirt textures. Nothing retail is shipped: the
 * shirts are found in the game data the user loaded (by their title key, see TITLE_KEY), their
 * shared textures are worked out from the meshes' materials, and the mod gets the user's images
 * in their place.
 */
public final class ChileShirt
{
    private ChileShirt() { }

    /**
     * Title translation key of the LBP Loves Chile shirts (category 3929138272 = torso, creator
     * The_Station). Verified against zhaxxy's LBP plan browser (LBP3 1.28 plan list) and the five
     * copies in grevlar's LBP3 PS4 profile.
     */
    public static final long TITLE_KEY = 865125118L;

    /**
     * The shirts' plans in LBP3 1.28 (zhaxxy's LBP plan browser): one torso costume per character,
     * gamedata/lbp3/dlc/chileshirt/palettes/cos_chileshirt_shirt{,_q,_g,_d,_b}_torso.plan. Tried
     * first; if the loaded game data doesn't have them (another version), the plans are searched.
     * The *_torso_outfit.plan rows (category 4111572649) are outfits, not the shirts.
     */
    public static final long[] KNOWN_PLANS = { 953327, 953328, 953329, 953330, 953331 };

    /**
     * The shirts' shared textures in LBP3 PS4, verified from Export > Mod > Hash of all five shirts:
     * the base g990628 chileshirt_shirt_to_diffuse.tex (GTF DXT1 1024x1024, flags 0x6, 11 mips, in
     * chileshirt_shirt_to.gmat g953192 and _edges.gmat g954752) and the logo g990629
     * chileshirt_print_to_diffuse.tex (GTF DXT5 128x128, flags 0x6, 8 mips, in chileshirt_print_to.gmat
     * g953193). The other two shared ones are library textures (sack_1_bump g1631, hoze_normal
     * g176820). Used as the defaults when present; otherwise the guesses below.
     */
    public static final long KNOWN_BASE = 990628, KNOWN_LOGO = 990629;

    /** Mean chroma below which a texture counts as plain grey. */
    static final double GREY = 6;

    /** A shirt texture shared by every shirt (a candidate for the base or the logo). */
    public record Texture(GUID guid, String path, int width, int height, int flags, boolean gtf, boolean alpha,
                          double colour, BufferedImage preview)
    {
        @Override public String toString()
        {
            return String.format("g%d %s (%dx%d%s)", guid.getValue(), path.replaceFirst("^.*/", ""), width, height,
                alpha ? ", alpha" : "");
        }
    }

    /** What the scan found: the shirt plans, the textures they all share, and the guesses. */
    public record Scan(List<FileEntry> plans, List<Texture> shared, Texture base, Texture logo, List<String> log) { }

    public static final class Request
    {
        public BufferedImage base, logo;
        /** Texture GUIDs to replace; 0 = the scan's guess. logoTexture -1 = leave the logo alone. */
        public long baseTexture, logoTexture;
        public ModTemplates.Details details = new ModTemplates.Details("Custom Shirt", "", "");
    }

    public static final class ShirtException extends IOException
    {
        public ShirtException(String message) { super(message); }
    }

    static final String LOAD = "Load your LBP3 PS4 game data first: File > Load > Gamedata > FileDB (.MAP) " +
                               "(blurayguids.map), then File Archive (.FARC) for your .farc archives (CLI: --map/--farc).";

    /**
     * Finds the Chile shirts in the loaded game data.
     *
     * @param planGUIDs Shirt plan GUIDs to use instead of searching (empty = search)
     */
    public static Scan scan(long[] planGUIDs) throws ShirtException
    {
        if (!TemplateBases.gameDataLoaded()) throw new ShirtException("The LBP Loves Chile shirts are retail items, " +
            "so Toolkit-ATBR doesn't ship them. " + LOAD);
        ArrayList<String> log = new ArrayList<>();
        ArrayList<FileEntry> plans = new ArrayList<>();
        if (planGUIDs != null && planGUIDs.length != 0)
        {
            for (long guid : planGUIDs)
            {
                FileEntry entry = ResourceSystem.get(new GUID(guid));
                if (entry == null) throw new ShirtException("Plan g" + guid + " isn't in the loaded .map.");
                plans.add(entry);
            }
            log.add("Shirt plans given: " + plans.size());
        }
        else
        {
            for (long guid : KNOWN_PLANS)
            {
                FileEntry entry = ResourceSystem.get(new GUID(guid));
                if (entry != null && isShirt(entry)) plans.add(entry);
            }
            if (!plans.isEmpty()) log.add("Found " + plans.size() + " of the " + KNOWN_PLANS.length + " known shirt plans (g953327-g953331)");
        }
        if (plans.isEmpty() && (planGUIDs == null || planGUIDs.length == 0))
        {
            // Quick passes first (paths naming Chile, then costume paths), then every plan.
            String[][] passes = { { "chile" }, { "costume" }, { "" } };
            HashSet<FileEntry> tried = new HashSet<>();
            int scanned = 0;
            for (String[] pass : passes)
            {
                for (var database : ResourceSystem.getDatabases())
                {
                    if (!(database instanceof FileDB db) || database instanceof Mod) continue;
                    for (FileDBRow row : db)
                    {
                        String path = row.getPath().toLowerCase(Locale.ROOT);
                        if (!path.endsWith(".plan") || !path.contains(pass[0]) || !tried.add(row)) continue;
                        scanned++;
                        if (isShirt(row)) plans.add(row);
                    }
                }
                if (!plans.isEmpty()) break;
            }
            log.add(String.format("Searched %d plans for the LBP Loves Chile shirts (title key %d): found %d",
                scanned, TITLE_KEY, plans.size()));
        }
        if (plans.isEmpty())
            throw new ShirtException("No LBP Loves Chile shirt (a torso costume with title key " + TITLE_KEY +
                                     ") is in the loaded game data. Load the .map and .farc that have the LBP Loves " +
                                     "Chile costumes (CLI: or name the plans with --plan g<guid>).");
        plans.sort(Comparator.comparing(FileEntry::getPath));
        for (FileEntry plan : plans) log.add("  shirt plan " + describe(plan));

        // The textures every shirt's materials use.
        LinkedHashSet<GUID> shared = null;
        for (FileEntry plan : plans)
        {
            LinkedHashSet<GUID> textures = materialTextures(plan);
            if (shared == null) shared = textures;
            else shared.retainAll(textures);
        }
        if (shared == null || shared.isEmpty())
            throw new ShirtException("The " + plans.size() + " shirts don't share a texture in their materials, or the " +
                                     "materials and textures aren't in the loaded .farc archives.");
        ArrayList<Texture> textures = new ArrayList<>();
        for (GUID guid : shared)
        {
            Texture texture = texture(guid);
            if (texture != null) textures.add(texture);
        }
        if (textures.isEmpty()) throw new ShirtException("The shirts' shared textures couldn't be read.");
        // Guess, from the shirts in grevlar's profile: the base is the biggest coloured opaque texture
        // (the shirt's diffuse); the logo is the most colourful of the rest (the print, which the
        // shirts also use as their icon). Plain grey textures (fabric detail, flat fill) are skipped.
        ArrayList<Texture> coloured = new ArrayList<>();
        for (Texture t : textures) if (t.colour() >= GREY) coloured.add(t);
        Texture base = coloured.stream().filter(t -> !t.alpha())
            .max(Comparator.comparingInt((Texture t) -> t.width() * t.height()).thenComparingDouble(Texture::colour))
            .orElse(coloured.isEmpty() ? null : coloured.get(0));
        Texture guessedLogo = coloured.stream().filter(t -> t != base).max(Comparator.comparingDouble(Texture::colour)).orElse(null);
        Texture knownBase = textures.stream().filter(t -> t.guid().getValue() == KNOWN_BASE).findFirst().orElse(null);
        Texture knownLogo = textures.stream().filter(t -> t.guid().getValue() == KNOWN_LOGO).findFirst().orElse(null);
        if (knownBase != null && knownLogo != null)
        {
            log.add("Using the verified LBP3 shirt textures (base g" + KNOWN_BASE + ", logo g" + KNOWN_LOGO + ")");
            return finish(plans, textures, knownBase, knownLogo, log);
        }
        return finish(plans, textures, base, guessedLogo, log);
    }

    private static Scan finish(List<FileEntry> plans, List<Texture> textures, Texture base, Texture logo, List<String> log)
    {
        if (base == null) log.add("None of the shared textures has colour; pick the base yourself (CLI: --base-texture).");
        log.add("Shared shirt textures: " + textures.size());
        boolean known = base != null && logo != null && base.guid().getValue() == KNOWN_BASE && logo.guid().getValue() == KNOWN_LOGO;
        String how = known ? "" : " (guess)";
        for (Texture t : textures)
            log.add("  " + t + (t == base ? "  <- base" + how : t == logo ? "  <- logo" + how : ""));
        return new Scan(plans, textures, base, logo, log);
    }

    static boolean isShirt(FileEntry row)
    {
        try
        {
            byte[] data = ResourceSystem.extract(row);
            if (data == null || data.length < 4 || data[0] != 'P' || data[1] != 'L' || data[2] != 'N') return false;
            RPlan plan = new SerializedResource(data).loadResource(RPlan.class);
            return plan.inventoryData != null && plan.inventoryData.titleKey == TITLE_KEY &&
                   plan.inventoryData.type.contains(InventoryObjectType.COSTUME);
        }
        catch (Exception ex) { return false; }
    }

    static String describe(FileEntry entry)
    {
        return (entry instanceof FileDBRow row ? "g" + row.getGUID().getValue() + " " : "") + entry.getPath();
    }

    /** Textures the plan's meshes' materials use: plan -> MESH -> GFX_MATERIAL -> TEXTURE. */
    static LinkedHashSet<GUID> materialTextures(FileEntry plan)
    {
        LinkedHashSet<GUID> textures = new LinkedHashSet<>();
        for (ResourceDescriptor mesh : dependencies(plan, ResourceType.MESH))
            for (ResourceDescriptor material : dependencies(ResourceSystem.get(mesh.getGUID()), ResourceType.GFX_MATERIAL))
                for (ResourceDescriptor texture : dependencies(ResourceSystem.get(material.getGUID()), ResourceType.TEXTURE))
                    textures.add(texture.getGUID());
        return textures;
    }

    static List<ResourceDescriptor> dependencies(FileEntry entry, ResourceType type)
    {
        ArrayList<ResourceDescriptor> out = new ArrayList<>();
        if (entry == null) return out;
        for (ResourceDescriptor dep : dependencies(ResourceSystem.extract(entry)))
            if (dep.isGUID() && dep.getType() == type) out.add(dep);
        return out;
    }

    static List<ResourceDescriptor> dependencies(byte[] data)
    {
        ArrayList<ResourceDescriptor> out = new ArrayList<>();
        if (data == null || data.length < 4 || data[3] != 'b') return out;
        try
        {
            ResourceDescriptor[] deps = new SerializedResource(data).getDependencies();
            if (deps != null) for (ResourceDescriptor dep : deps) if (dep != null) out.add(dep);
        }
        catch (Exception ignored) { }
        return out;
    }

    static Texture texture(GUID guid)
    {
        FileEntry entry = ResourceSystem.get(guid);
        byte[] data = entry == null ? null : ResourceSystem.extract(entry);
        if (data == null) return null;
        try
        {
            BufferedImage image = new RTexture(data).getImage();
            boolean gtf = new String(data, 0, 4).equals("GTF ");
            int flags = TextureEncoder.FLAG_PS4;
            if (gtf)
            {
                var info = new SerializedResource(data).getTextureInfo();
                if (info != null) flags = info.getFlags();
            }
            // Colourfulness (mean chroma) and whether the alpha channel is used, on a small sample.
            BufferedImage small = scale(image, 64, 64);
            double chroma = 0;
            int transparent = 0;
            for (int y = 0; y < 64; y++)
                for (int x = 0; x < 64; x++)
                {
                    int argb = small.getRGB(x, y), r = argb >> 16 & 0xff, g = argb >> 8 & 0xff, b = argb & 0xff;
                    chroma += Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
                    if ((argb >>> 24) < 128) transparent++;
                }
            return new Texture(guid, entry.getPath(), image.getWidth(), image.getHeight(), flags, gtf,
                transparent > 64 * 64 / 20, chroma / (64 * 64), scale(image, 96, 96));
        }
        catch (Exception ex)
        {
            System.err.println("[ChileShirt] Couldn't read texture g" + guid.getValue() + ": " + ex);
            return null;
        }
    }

    static BufferedImage scale(BufferedImage image, int width, int height)
    {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, width, height, null);
        g.dispose();
        return out;
    }

    /** The logo, kept in proportion, centred on a transparent canvas of the given size. */
    static BufferedImage fit(BufferedImage image, int width, int height)
    {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        double s = Math.min(width / (double) image.getWidth(), height / (double) image.getHeight());
        int w = (int) Math.round(image.getWidth() * s), h = (int) Math.round(image.getHeight() * s);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(image, (width - w) / 2, (height - h) / 2, w, h, null);
        g.dispose();
        return out;
    }

    /** Builds the mod: every shirt, hashinated, with the user's textures, details and new GUIDs. */
    public static ModTemplates.Output build(Request request, Scan scan) throws IOException
    {
        if (request.base == null) throw new IllegalArgumentException("A shirt base image is needed.");
        ArrayList<String> log = new ArrayList<>(scan.log()), warnings = new ArrayList<>();
        Texture base = pick(scan, request.baseTexture, scan.base(), "base");
        Texture logo = request.logoTexture < 0 ? null : pick(scan, request.logoTexture, scan.logo(), "logo");
        if (logo != null && request.logo == null) logo = null;
        if (logo != null && logo.guid().equals(base.guid()))
            throw new IllegalArgumentException("The base and the logo can't be the same texture (g" + base.guid().getValue() + ").");
        if (request.logo != null && logo == null)
            warnings.add("The shirts share only one texture, so the logo image isn't used.");
        String safe = ModTemplates.safeName(request.details.title);

        // Export > Mod (hashinate) of every shirt into one mod.
        Mod mod = new Mod();
        for (FileEntry plan : scan.plans())
        {
            GUID guid = ((FileDBRow) plan).getGUID();
            byte[] data = ResourceSystem.extract(plan);
            if (data == null) throw new ShirtException(describe(plan) + " is in the map, but its data isn't in any loaded .farc.");
            for (GatherData gathered : Resources.hashinate(data, new ResourceDescriptor(guid, ResourceType.PLAN)))
            {
                if (gathered.getGUID() == null) continue;
                if (mod.get(gathered.getGUID()) == null) mod.add(gathered.getPath(), gathered.getData(), gathered.getGUID());
            }
            if (mod.get(guid) == null) throw new ShirtException(describe(plan) + " couldn't be gathered.");
        }

        replace(mod, base, request.base, false, safe + "_base", log);
        if (logo != null) replace(mod, logo, request.logo, true, safe + "_logo", log);

        // Inventory icon: the base with the logo on it.
        BufferedImage preview = scale(request.base, 256, 256);
        if (request.logo != null)
        {
            Graphics2D g = preview.createGraphics();
            g.drawImage(fit(request.logo, 176, 176), 40, 40, null);
            g.dispose();
        }
        TextureEncoder.EncodedTexture iconTexture = TextureEncoder.encode(preview, TextureEncoder.FLAG_PS4, 256);
        FileDBRow iconRow = MeshTexturer.addRow(mod, "gamedata_orbis/custom/shirts/" + safe + "/" + safe + "_icon.tex",
            iconTexture.data());
        ResourceDescriptor icon = new ResourceDescriptor(iconRow.getSHA1(), ResourceType.TEXTURE);

        // Each shirt plan: the user's title, description and creator, the new icon.
        for (FileEntry entry : scan.plans())
        {
            FileDBRow row = mod.get(((FileDBRow) entry).getGUID());
            try
            {
                PlanEdits.Entry plan = new PlanEdits.Entry(row, mod.extract(row.getSHA1()));
                ModTemplates.applyDetails(plan.plan.inventoryData, request.details, warnings, null);
                plan.plan.inventoryData.icon = icon;
                ReferenceUpdater.replaceRow(mod, row, PlanEdits.rebuild(plan));
            }
            catch (IOException | RuntimeException ex) { throw ex; }
            catch (Exception ex) { throw new IOException(describe(entry) + ": " + ex.getMessage(), ex); }
        }

        // The shirts' old icons aren't used any more.
        HashSet<SHA1> used = new HashSet<>();
        HashSet<GUID> usedGUIDs = new HashSet<>();
        for (FileDBRow row : mod)
            for (ResourceDescriptor dep : dependencies(mod.extract(row.getSHA1())))
            {
                if (dep.isHash()) used.add(dep.getSHA1());
                if (dep.isGUID()) usedGUIDs.add(dep.getGUID());
            }
        ArrayList<FileDBRow> rows = new ArrayList<>();
        for (FileDBRow row : mod) rows.add(row);
        for (FileDBRow row : rows)
            if (row.getPath().endsWith(".tex") && !used.contains(row.getSHA1()) && !usedGUIDs.contains(row.getGUID()))
            {
                log.add("Dropped the unused old icon " + row.getPath());
                mod.remove(row);
            }

        // New GUIDs and paths for every row (references are by hash), so the mod never overrides
        // the game's own Chile shirts. Rows still referenced by GUID inside the mod keep theirs.
        HashSet<GUID> referenced = new HashSet<>();
        for (GUID guid : usedGUIDs) if (mod.get(guid) != null) referenced.add(guid);
        Mod out = new Mod();
        int shirt = 0;
        HashSet<GUID> planGUIDs = new HashSet<>();
        for (FileEntry entry : scan.plans()) planGUIDs.add(((FileDBRow) entry).getGUID());
        for (FileDBRow row : mod)
        {
            byte[] data = mod.extract(row.getSHA1());
            if (data == null) continue;
            String name = row.getPath().replaceFirst("^.*/", "");
            boolean isPlan = planGUIDs.contains(row.getGUID());
            String path = isPlan ? "gamedata/custom/shirts/" + safe + "/" + safe + "_" + (++shirt) + ".plan"
                                 : row.getPath().startsWith("gamedata/custom/") || row.getPath().startsWith("gamedata_orbis/custom/")
                                   ? row.getPath() : "gamedata_orbis/custom/shirts/" + safe + "/" + name;
            GUID guid = referenced.contains(row.getGUID()) ? row.getGUID() : ModTemplates.freshGUID(out, "shirt:" + safe + ":" + path);
            out.add(path, data, guid);
            if (isPlan) log.add(String.format("Shirt %d: %s (g%d) from %s", shirt, path, guid.getValue(),
                describe(findPlan(scan, row.getGUID()))));
        }
        out.getConfig().title = request.details.title;
        out.getConfig().description = request.details.description;
        if (!request.details.author.isEmpty()) out.getConfig().author = request.details.author;
        out.setIcon(new ImageIcon(preview));
        log.add(String.format("%d shirts, %d rows, every reference by hash; install the mod into your profile " +
                              "(Tools > Install Mod(s)) to get them in your inventory", shirt, out.getEntryCount()));
        FileDBRow first = null;
        for (FileDBRow row : out) if (row.getPath().endsWith("_1.plan")) first = row;
        return new ModTemplates.Output(out, log, preview, first, null, warnings);
    }

    static FileEntry findPlan(Scan scan, GUID guid)
    {
        for (FileEntry entry : scan.plans()) if (((FileDBRow) entry).getGUID().equals(guid)) return entry;
        return null;
    }

    static Texture pick(Scan scan, long guid, Texture guess, String role)
    {
        if (guid <= 0)
        {
            if (guess == null) throw new IllegalArgumentException("No texture to use as the " + role + ".");
            return guess;
        }
        for (Texture t : scan.shared()) if (t.guid().getValue() == guid) return t;
        throw new IllegalArgumentException("g" + guid + " isn't one of the shirts' shared textures: " + scan.shared());
    }

    /** Swaps a shared texture for the image (same size, PS4 GTF, the original's flags) and repoints everything. */
    static void replace(Mod mod, Texture texture, BufferedImage image, boolean logo, String name, List<String> log)
    {
        FileDBRow old = mod.get(texture.guid());
        if (old == null) throw new IllegalStateException("Texture g" + texture.guid().getValue() + " wasn't gathered with the shirts.");
        BufferedImage sized = logo ? fit(image, texture.width(), texture.height())
                                   : scale(image, texture.width(), texture.height());
        TextureEncoder.EncodedTexture encoded = TextureEncoder.encode(sized, texture.flags(),
            Math.max(texture.width(), texture.height()), logo);
        SHA1 oldSHA1 = old.getSHA1();
        FileDBRow row = MeshTexturer.addRow(mod, "gamedata_orbis/custom/shirts/" + ModTemplates.safeName(name) + ".tex",
            encoded.data());
        List<String> updated = ReferenceUpdater.update(mod, oldSHA1, row.getSHA1(), ResourceType.TEXTURE,
            (r, d) -> ReferenceUpdater.replaceRow(mod, r, d));
        mod.remove(old);
        log.add(String.format("%s texture: %s -> %dx%d %s, %d mips, flags 0x%x (from %s); %s",
            logo ? "Logo" : "Base", texture.path(), encoded.width(), encoded.height(), encoded.format(), encoded.mips(),
            encoded.flags(), texture.gtf() ? "the original GTF" : "PS4 default", new LinkedHashSet<>(updated).size() + " rows repointed"));
    }
}
