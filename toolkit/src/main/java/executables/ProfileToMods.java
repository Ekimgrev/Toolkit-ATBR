package executables;

import cwlib.enums.CostumePieceCategory;
import cwlib.enums.InventoryObjectSubType;
import cwlib.enums.InventoryObjectType;
import cwlib.enums.ResourceType;
import cwlib.io.Serializable;
import cwlib.io.serializer.Serializer;
import cwlib.resources.RAdventureCreateProfile;
import cwlib.resources.RBigProfile;
import cwlib.resources.RPlan;
import cwlib.resources.RTexture;
import cwlib.structs.profile.InventoryItem;
import cwlib.structs.profile.SortString;
import cwlib.structs.slot.Slot;
import cwlib.types.SerializedResource;
import cwlib.types.archives.SaveArchive;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.mods.Mod;
import cwlib.types.mods.ModInstaller;
import cwlib.types.mods.ModInventory;
import cwlib.types.save.BigSave;
import cwlib.util.Images;
import cwlib.util.Resources;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Turns every user-created inventory item and moon slot in a Big Profile into restore mods:
 * Category/Type/category-type-NN.mod with at most N roots each. A mod carries its roots plus
 * every hash dependency whose data is in the profile; GUID dependencies (base game / DLC)
 * and hashes the profile doesn't store are left as references. Each mod has an
 * inventory.json with the original profile item/slot metadata, which Install Mod(s) uses
 * to put them back the way they were.
 */
public class ProfileToMods
{
    private static final String USAGE = """
        Usage: java -cp toolkit.jar executables.ProfileToMods <bigprofile> -o <folder> [options]
          --per-mod <n>     Items (or levels) per mod (default 10)
          --author <name>   Mod author (default: the profile's own creator name)
          --guid-base <n>   First GUID for mod rows (default 0x0A000000); unique across all mods
        Writes <folder>/<Category>/<Type>/<category>-<type>-NN.mod, index.csv and README.txt.
        """;

    static class Root
    {
        String kind, title, category, type, sha1Hex;
        InventoryItem item;
        Slot slot;
        SHA1 sha1;
        String modFile;
        int bundled, guidRefs;
        List<String> missing = new ArrayList<>();
        List<String> notes = new ArrayList<>();
    }

    private static SaveArchive archive;
    private static Revision revision;
    private static byte compression;
    private static final HashMap<SHA1, GUID> guids = new HashMap<>();
    private static long nextGUID = 0x0A000000L;

    public static void main(String[] args) throws Exception
    {
        if (args.length < 3) { System.out.print(USAGE); System.exit(1); }
        File input = new File(args[0]);
        File out = null;
        int perMod = 10;
        String author = null;
        for (int i = 1; i < args.length; ++i)
        {
            switch (args[i])
            {
                case "-o" -> out = new File(args[++i]);
                case "--per-mod" -> perMod = Integer.parseInt(args[++i]);
                case "--author" -> author = args[++i];
                case "--guid-base" -> nextGUID = Long.decode(args[++i]);
                default -> { System.err.println("Unknown option " + args[i]); System.exit(1); }
            }
        }
        if (out == null) { System.out.print(USAGE); System.exit(1); }

        BigSave save = new BigSave(input);
        archive = save.getArchive();
        RBigProfile profile = save.getProfile();
        SerializedResource rootResource =
            new SerializedResource(archive.extract(archive.getKey().getRootHash()));
        revision = rootResource.getRevision();
        compression = rootResource.getCompressionFlags();

        HashMap<Integer, SortString> strings = new HashMap<>();
        for (SortString string : profile.stringTable) strings.put(string.index, string);

        if (author == null) author = mostCommonCreator(profile);

        // Gather roots, grouped by category/type in profile order.
        LinkedHashMap<String, List<Root>> groups = new LinkedHashMap<>();
        List<Root> all = new ArrayList<>();
        int guidPlanItems = 0;
        for (InventoryItem item : profile.inventory)
        {
            if (item.plan == null || !item.plan.isHash())
            {
                guidPlanItems++; // Base-game/DLC item, the game has it; nothing to back up.
                continue;
            }
            Root root = new Root();
            root.kind = "item";
            root.item = item;
            root.sha1 = item.plan.getSHA1();
            root.category = categoryOf(item);
            root.type = typeOf(item);
            root.title = titleOf(item);
            all.add(root);
        }
        List<Slot> slots = new ArrayList<>(profile.myMoonSlots.values());
        slots.sort(Comparator.comparingInt((Slot s) -> s.id.slotType.ordinal())
            .thenComparingLong(s -> s.id.slotNumber));
        for (Slot slot : slots)
        {
            ResourceDescriptor descriptor = slot.isAdventure() ? slot.adventure : slot.root;
            if (descriptor == null || !descriptor.isHash()) continue;
            Root root = new Root();
            root.kind = slot.isAdventure() ? "adventure" : "level";
            root.slot = slot;
            root.sha1 = descriptor.getSHA1();
            root.category = slot.isAdventure() ? "Adventures" : "Levels";
            root.type = "My Moon";
            root.title = (slot.name == null || slot.name.isEmpty()) ? "Unnamed " +
                (slot.isAdventure() ? "Adventure" : "Level") : unescape(slot.name);
            all.add(root);
        }
        for (Root root : all)
            groups.computeIfAbsent(root.category + "\u0000" + root.type, k -> new ArrayList<>()).add(root);
        // Popit pages first (alphabetical), moon last; types alphabetical within a page.
        List<String> keys = new ArrayList<>(groups.keySet());
        keys.sort(Comparator.comparing((String k) -> k.startsWith("Levels\u0000") ||
            k.startsWith("Adventures\u0000")).thenComparing(String.CASE_INSENSITIVE_ORDER));
        LinkedHashMap<String, List<Root>> sorted = new LinkedHashMap<>();
        for (String key : keys) sorted.put(key, groups.get(key));
        groups = sorted;

        out.mkdirs();
        HashSet<SHA1> reachable = new HashSet<>();
        reachable.add(archive.getKey().getRootHash());
        int modCount = 0;
        List<String[]> modRows = new ArrayList<>();

        for (List<Root> group : groups.values())
        {
            String category = group.get(0).category, type = group.get(0).type;
            String folderCategory = safe(category), folderType = safe(type);
            File folder = new File(out, folderCategory + "/" + folderType);
            folder.mkdirs();
            int parts = (group.size() + perMod - 1) / perMod;
            for (int part = 0; part < parts; ++part)
            {
                List<Root> chunk = group.subList(part * perMod, Math.min(group.size(),
                    (part + 1) * perMod));
                String fileName = slug(category) + "-" + slug(type) + "-" +
                    String.format("%02d", part + 1) + ".mod";
                File file = new File(folder, fileName);
                String relative = folderCategory + "/" + folderType + "/" + fileName;

                Mod mod = new Mod();
                ModInventory inventory = new ModInventory();
                inventory.head = revision.getHead();
                inventory.branchID = revision.getBranchID();
                inventory.branchRevision = revision.getBranchRevision();
                inventory.compressionFlags = compression;

                StringBuilder description = new StringBuilder("Restored from " +
                    input.getName() + ". Contains: ");
                BufferedImage icon = null;
                for (int i = 0; i < chunk.size(); ++i)
                {
                    Root root = chunk.get(i);
                    root.modFile = relative;
                    Serializable struct = root.item != null ? root.item : root.slot;
                    LinkedHashSet<SHA1> closure = new LinkedHashSet<>();
                    Set<String> guidRefs = new TreeSet<>();
                    closure.add(root.sha1);
                    walk(root.sha1, closure, guidRefs, root.missing);
                    for (ResourceDescriptor descriptor : structDependencies(struct))
                        visit(descriptor, closure, guidRefs, root.missing);
                    reachable.addAll(closure);

                    String rootPath = rootPath(root);
                    for (SHA1 sha1 : closure)
                    {
                        if (mod.get(sha1) != null) continue;
                        byte[] data = archive.extract(sha1);
                        String path = sha1.equals(root.sha1) ? rootPath :
                            save.generatePath(data, sha1);
                        if (mod.get(path) != null) path = path + "." + sha1;
                        mod.add(path, data, guidFor(sha1));
                    }
                    root.bundled = closure.size();
                    root.guidRefs = guidRefs.size();

                    ModInventory.Entry entry = new ModInventory.Entry();
                    entry.kind = root.kind;
                    entry.sha1 = root.sha1.toString();
                    entry.title = root.title;
                    if (root.item != null)
                    {
                        SortString cat = strings.get((int) root.item.details.categoryIndex);
                        SortString loc = strings.get((int) root.item.details.locationIndex);
                        if (cat != null) { entry.category = cat.string; entry.categoryKey = cat.lamsKeyID; }
                        if (loc != null) { entry.location = loc.string; entry.locationKey = loc.lamsKeyID; }
                    }
                    entry.data = ModInstaller.pack(struct, revision, compression);
                    inventory.entries.add(entry);

                    if (icon == null) icon = iconOf(root);
                    if (i != 0) description.append("; ");
                    description.append(root.title);
                }

                mod.setInventory(inventory);
                mod.getConfig().ID = slug(category) + "-" + slug(type) + "-" +
                    String.format("%02d", part + 1);
                mod.getConfig().title = category + " - " + type + " " +
                    String.format("%02d", part + 1);
                mod.getConfig().author = author;
                mod.getConfig().description = description.toString();
                mod.getConfig().type = "pack";
                if (icon != null) mod.setIcon(Images.getImageIcon(icon, 128, 128));
                mod.save(file);
                modCount++;
                modRows.add(new String[] { relative, category, type,
                    String.valueOf(chunk.size()), String.valueOf(mod.getEntryCount()),
                    String.valueOf(file.length()) });
                System.out.println(String.format("%-70s %2d roots %4d rows %9d bytes", relative,
                    chunk.size(), mod.getEntryCount(), file.length()));
            }
        }

        // Anything in the archive no item/slot needs.
        Map<String, Integer> unreferenced = new TreeMap<>();
        for (var fat : archive)
        {
            if (reachable.contains(fat.getSHA1())) continue;
            byte[] data = fat.extract();
            ResourceType resourceType = Resources.getResourceType(data);
            unreferenced.merge(resourceType == ResourceType.INVALID ? magic(data) :
                resourceType.name(), 1, Integer::sum);
        }

        writeIndex(new File(out, "index.csv"), all);
        writeModList(new File(out, "mods.csv"), modRows);
        writeReadme(new File(out, "README.txt"), input, profile, groups, all, modCount,
            guidPlanItems, unreferenced, perMod);

        int missing = 0;
        for (Root root : all) if (!root.missing.isEmpty()) missing++;
        System.out.println(all.size() + " roots (inventory items, levels and adventures) in " +
            modCount + " mods; " + guidPlanItems +
            " base-game items left out; " + missing + " root(s) with hash references not in " +
            "the profile; unreferenced archive entries: " + unreferenced);
    }

    // ---- dependency walking ----

    private static void walk(SHA1 sha1, LinkedHashSet<SHA1> closure, Set<String> guidRefs,
                             List<String> missing)
    {
        byte[] data = archive.extract(sha1);
        if (data == null) return;
        for (ResourceDescriptor descriptor : Resources.getDependencyTable(data))
            visit(descriptor, closure, guidRefs, missing);
    }

    private static void visit(ResourceDescriptor descriptor, LinkedHashSet<SHA1> closure,
                              Set<String> guidRefs, List<String> missing)
    {
        if (descriptor == null || !descriptor.isValid()) return;
        SHA1 sha1 = descriptor.isHash() ? descriptor.getSHA1() : null;
        if (sha1 != null && archive.exists(sha1))
        {
            if (closure.add(sha1)) walk(sha1, closure, guidRefs, missing);
            return;
        }
        if (descriptor.isGUID()) { guidRefs.add(descriptor.toString()); return; }
        String text = descriptor.getType() + " " + descriptor;
        if (!missing.contains(text)) missing.add(text);
    }

    /** Resources an InventoryItem/Slot points at (icons, photo data, roots...). */
    private static ResourceDescriptor[] structDependencies(Serializable struct)
    {
        Serializer serializer = new Serializer(0x1000, revision, compression);
        serializer.struct(struct, (Class<Serializable>) struct.getClass());
        return serializer.getDependencies();
    }

    private static GUID guidFor(SHA1 sha1)
    {
        return guids.computeIfAbsent(sha1, k -> new GUID(nextGUID++));
    }

    // ---- naming ----

    private static String categoryOf(InventoryItem item)
    {
        EnumSet<InventoryObjectType> t = item.details.type;
        if (t.contains(InventoryObjectType.USER_POD)) return "Pods";
        if (t.contains(InventoryObjectType.USER_PLANET)) return "Planets";
        if (t.contains(InventoryObjectType.LEVEL_KEY)) return "Tools";
        if (t.contains(InventoryObjectType.USER_STICKER) || t.contains(InventoryObjectType.STICKER)
            || t.contains(InventoryObjectType.EYETOY) || t.contains(InventoryObjectType.PHOTOBOOTH))
            return "Stickers";
        if (t.contains(InventoryObjectType.USER_COSTUME) || t.contains(InventoryObjectType.COSTUME))
            return "Costumes";
        if (t.contains(InventoryObjectType.COSTUME_MATERIAL)) return "Costume Materials";
        if (t.contains(InventoryObjectType.PRIMITIVE_MATERIAL)) return "Materials";
        if (t.contains(InventoryObjectType.DECORATION)) return "Decorations";
        if (t.contains(InventoryObjectType.USER_OBJECT)) return "Objects";
        if (t.contains(InventoryObjectType.READYMADE)) return "Readymades";
        if (t.contains(InventoryObjectType.GADGET)) return "Gadgets";
        if (t.contains(InventoryObjectType.GAMEPLAY_KIT)) return "Gameplay Kits";
        if (t.contains(InventoryObjectType.MUSIC)) return "Music";
        if (t.contains(InventoryObjectType.SOUND)) return "Sounds";
        if (t.contains(InventoryObjectType.SEQUENCER)) return "Sequencers";
        if (t.contains(InventoryObjectType.BACKGROUND)) return "Backgrounds";
        if (t.contains(InventoryObjectType.TOOL)) return "Tools";
        String name = InventoryObjectType.getPrimaryName(t).replace('_', ' ');
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String typeOf(InventoryItem item)
    {
        String category = item.details.translatedCategory;
        if (category != null && !category.isBlank()) return unescape(category.trim());
        EnumSet<InventoryObjectType> t = item.details.type;
        if (t.contains(InventoryObjectType.COSTUME) || t.contains(InventoryObjectType.USER_COSTUME))
        {
            if ((item.details.subType & InventoryObjectSubType.FULL_COSTUME) != 0) return "Outfits";
            String piece = CostumePieceCategory.getPrimaryName(
                CostumePieceCategory.fromFlags(item.details.subType));
            if (piece != null && !piece.isBlank())
                return Character.toUpperCase(piece.charAt(0)) + piece.substring(1).toLowerCase();
        }
        return "Uncategorized";
    }

    private static String titleOf(InventoryItem item)
    {
        if (item.details.userCreatedDetails != null && item.details.userCreatedDetails.name != null
            && !item.details.userCreatedDetails.name.isBlank())
            return unescape(item.details.userCreatedDetails.name.trim());
        // Retail-named items (titleKey) and unnamed user content: fall back to the plan's own
        // details, then to a generic name.
        try
        {
            RPlan plan = new SerializedResource(archive.extract(item.plan.getSHA1()))
                .loadResource(RPlan.class);
            if (plan.inventoryData.userCreatedDetails != null &&
                plan.inventoryData.userCreatedDetails.name != null &&
                !plan.inventoryData.userCreatedDetails.name.isBlank())
                return unescape(plan.inventoryData.userCreatedDetails.name.trim());
        }
        catch (Exception ignored) { }
        String base = categoryOf(item);
        if (item.details.titleKey != 0)
            return "Untitled " + base + " (title key " + Long.toUnsignedString(item.details.titleKey) + ")";
        return "Untitled " + base;
    }

    private static String rootPath(Root root)
    {
        String name = safe(root.title);
        if (name.length() > 60) name = name.substring(0, 60);
        String suffix = "-" + root.sha1.toString().substring(0, 8);
        return switch (root.kind)
        {
            case "level" -> "levels/" + name + suffix + ".bin";
            case "adventure" -> "adventures/" + name + suffix + ".adc";
            default -> "items/" + slug(root.category) + "/" + slug(root.type) + "/" + name +
                suffix + ".plan";
        };
    }

    private static BufferedImage iconOf(Root root)
    {
        ResourceDescriptor icon = root.item != null ? root.item.details.icon : root.slot.icon;
        if ((icon == null || !icon.isHash()) && root.item != null)
        {
            try
            {
                icon = new SerializedResource(archive.extract(root.sha1)).loadResource(RPlan.class)
                    .inventoryData.icon;
            }
            catch (Exception ignored) { }
        }
        if (icon == null || !icon.isHash() || !archive.exists(icon.getSHA1())) return null;
        try { return new RTexture(archive.extract(icon.getSHA1())).getImage(); }
        catch (Exception ex) { return null; }
    }

    private static String mostCommonCreator(RBigProfile profile)
    {
        HashMap<String, Integer> counts = new HashMap<>();
        for (InventoryItem item : profile.inventory)
        {
            if (item.details.creator == null) continue;
            String name = item.details.creator.toString();
            if (name != null && !name.isBlank()) counts.merge(name.trim(), 1, Integer::sum);
        }
        return counts.entrySet().stream().max(Map.Entry.comparingByValue())
            .map(Map.Entry::getKey).orElse("Sackthing");
    }

    private static String unescape(String s)
    {
        return s.replace("&apos;", "'").replace("&amp;", "&").replace("&quot;", "\"")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&#x2f;", "/");
    }

    private static String safe(String s)
    {
        String r = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (r.endsWith(".")) r = r.substring(0, r.length() - 1);
        return r.isEmpty() ? "_" : r;
    }

    private static String slug(String s)
    {
        String r = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return r.isEmpty() ? "x" : r;
    }

    private static String magic(byte[] data)
    {
        if (data.length < 4) return "tiny";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 4; ++i)
            b.append(data[i] >= 0x20 && data[i] < 0x7f ? (char) data[i] : '?');
        return b.toString();
    }

    // ---- reports ----

    private static String csv(String s)
    {
        if (s == null) return "";
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private static void writeIndex(File file, List<Root> all) throws Exception
    {
        try (PrintWriter w = new PrintWriter(new FileOutputStream(file), false, StandardCharsets.UTF_8))
        {
            w.print('\ufeff');
            w.println("category,type,title,kind,original_hash,mod_file,profile_category," +
                "creator_or_location,resources_bundled,base_game_guid_refs,hash_refs_not_in_profile");
            for (Root r : all)
            {
                String loc = r.item != null ? r.item.details.translatedLocation : "";
                String cat = r.item != null ? r.item.details.translatedCategory : "Moon";
                w.println(String.join(",", csv(r.category), csv(r.type), csv(r.title), r.kind,
                    "h" + r.sha1, csv(r.modFile), csv(cat == null ? "" : unescape(cat)),
                    csv(loc == null ? "" : unescape(loc)), String.valueOf(r.bundled),
                    String.valueOf(r.guidRefs), csv(String.join("; ", r.missing))));
            }
        }
    }

    private static void writeModList(File file, List<String[]> rows) throws Exception
    {
        try (PrintWriter w = new PrintWriter(new FileOutputStream(file), false, StandardCharsets.UTF_8))
        {
            w.print('\ufeff');
            w.println("mod_file,category,type,items,rows,bytes");
            for (String[] r : rows)
                w.println(csv(r[0]) + "," + csv(r[1]) + "," + csv(r[2]) + "," + r[3] + "," + r[4] + "," + r[5]);
        }
    }

    private static void writeReadme(File file, File input, RBigProfile profile,
                                    LinkedHashMap<String, List<Root>> groups, List<Root> all,
                                    int modCount, int guidPlanItems,
                                    Map<String, Integer> unreferenced, int perMod) throws Exception
    {
        try (PrintWriter w = new PrintWriter(new FileOutputStream(file), false, StandardCharsets.UTF_8))
        {
            w.println("UGC restore mods for " + input.getName());
            w.println("=".repeat(40));
            w.println();
            w.println("Made by Toolkit: Alternate Branch (Toolkit-ATBR) executables.ProfileToMods. " + all.size() +
                " items/levels in " + modCount + " mods, at most " + perMod + " per mod.");
            w.println();
            w.println("Folder layout: <Category>/<Type>/<category>-<type>-NN.mod");
            w.println("  Category = the Popit page (Objects, Stickers, Costumes, Materials, ...),");
            w.println("             plus Levels and Adventures for your moon.");
            w.println("  Type     = the category the item had in your profile (My Objects,");
            w.println("             Community Photos, Torso, Outfits, ...).");
            w.println();
            w.println("Breakdown:");
            for (List<Root> group : groups.values())
                w.println(String.format("  %-20s %-28s %4d items  %3d mod(s)", group.get(0).category,
                    group.get(0).type, group.size(), (group.size() + perMod - 1) / perMod));
            w.println();
            w.println("What is inside a mod");
            w.println("  * The item plans (or level/adventure roots) and every resource they use");
            w.println("    that your profile stores (textures, meshes, materials, sounds, voice");
            w.println("    recordings, sub-plans, ...).");
            w.println("  * Base-game and DLC content is never bundled: GUID references stay GUID");
            w.println("    references, and hash references whose data isn't in the profile stay");
            w.println("    references to the game's own data (listed per item in index.csv).");
            w.println("  * inventory.json: each item's original profile entry (title,");
            w.println("    description, icon, type, its category and creator/location, flags) and");
            w.println("    each level's original moon slot (name, description, icon, settings).");
            w.println();
            w.println("Restoring");
            w.println("  Open a working LBP3 PS4 Big Profile in the toolkit, Tools > Install Mod(s),");
            w.println("  pick any number of these mods, then save the profile. Items come back");
            w.println("  with their original categories/creators; levels come back as moon slots");
            w.println("  (same slot number when it is free). Installing a mod twice doesn't");
            w.println("  duplicate items.");
            w.println();
            w.println(guidPlanItems + " inventory item(s) were base-game/DLC items (GUID plans) and " +
                "were left out: the game supplies those.");
            w.println("Archive entries no item or level uses (not in any mod): " + unreferenced);
            w.println();
            w.println("index.csv lists every item/level and its mod; mods.csv lists every mod.");
        }
    }
}
