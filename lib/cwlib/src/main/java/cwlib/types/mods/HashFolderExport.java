package cwlib.types.mods;

import cwlib.enums.ResourceType;
import cwlib.io.Serializable;
import cwlib.io.serializer.Serializer;
import cwlib.resources.RPlan;
import cwlib.resources.RTexture;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.profile.InventoryItem;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileEntry;
import cwlib.util.FileIO;
import cwlib.util.Images;
import cwlib.util.Resources;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Packs every plan in a folder into one hash-referenced mod: plans and the custom
 * (SHA1) files they depend on are bundled as-is, GUID references stay references, and
 * each plan's inventory details go into {@code inventory.json} so Install Mod(s) can
 * put them back with title, description, icon and category.
 * <p>
 * Plans are detected by the PLN resource header, not the file extension. Anything else
 * in the folder is skipped (and listed) unless a plan depends on it by hash.
 */
public final class HashFolderExport
{
    public static final int PLAN_WARN_LIMIT = 10;

    public static class Options
    {
        public String title;
        public String author;
        public String description;
        public long guidBase = 0x0A000000L;
    }

    public static class PlanInfo
    {
        public File file;
        public String title, description, category, location;
        public SHA1 sha1;
        public int bundled, guidRefs;
        public List<String> missing = new ArrayList<>();
    }

    /** Optional progress while packing a folder; return false (or report cancelled) to stop before the next plan. */
    public interface Progress
    {
        void report(int current, int total, String message);
        default boolean cancelled() { return false; }
    }

    public static class Result
    {
        public Mod mod;
        public final List<PlanInfo> plans = new ArrayList<>();
        public final List<String> skipped = new ArrayList<>();
        public final List<String> missing = new ArrayList<>();
        public int guidRefs;
        public int rows;
        public boolean cancelled;
    }

    private HashFolderExport() { }

    public static boolean isPlan(byte[] data)
    {
        return data != null && data.length >= 4 &&
            Resources.getResourceType(data) == ResourceType.PLAN;
    }

    public static Result build(File folder, Options options)
    {
        return build(folder, options, null);
    }

    public static Result build(File folder, Options options, Progress progress)
    {
        if (options == null) options = new Options();
        if (folder == null || !folder.isDirectory())
            throw new IllegalArgumentException("Not a directory: " + folder);

        File[] listing = folder.listFiles();
        if (listing == null) listing = new File[0];

        Map<SHA1, byte[]> byHash = new LinkedHashMap<>();
        Map<SHA1, String> names = new LinkedHashMap<>();
        List<File> planFiles = new ArrayList<>();
        List<String> skipped = new ArrayList<>();

        int listed = 0;
        for (File file : listing)
        {
            if (progress != null && progress.cancelled())
            {
                Result stopped = new Result();
                stopped.cancelled = true;
                stopped.skipped.addAll(skipped);
                return stopped;
            }
            if (file.isDirectory()) continue;
            if (!file.isFile()) continue;
            listed++;
            if (progress != null)
                progress.report(listed, listing.length, "Reading " + file.getName() + " (" + listed + " of " + listing.length + ")");
            byte[] data = FileIO.read(file.getAbsolutePath());
            if (data == null)
            {
                skipped.add(file.getName() + " (couldn't read)");
                continue;
            }
            SHA1 sha1 = SHA1.fromBuffer(data);
            byHash.putIfAbsent(sha1, data);
            names.putIfAbsent(sha1, file.getName());
            if (isPlan(data)) planFiles.add(file);
            else skipped.add(file.getName());
        }

        Result result = new Result();
        result.skipped.addAll(skipped);
        if (planFiles.isEmpty()) return result;

        long nextGuid = options.guidBase;
        Map<SHA1, GUID> guids = new LinkedHashMap<>();

        Mod mod = new Mod();
        ModInventory inventory = new ModInventory();
        Revision inventoryRevision = null;
        byte inventoryCompression = 0;
        BufferedImage icon = null;
        StringBuilder contains = new StringBuilder();

        int index = 0;
        for (File file : planFiles)
        {
            if (progress != null && progress.cancelled())
            {
                result.cancelled = true;
                result.mod = null;
                return result;
            }
            index++;
            if (progress != null)
                progress.report(index, planFiles.size(), "Packing plan " + index + " of " + planFiles.size() + ": " + file.getName());
            byte[] data = FileIO.read(file.getAbsolutePath());
            SHA1 sha1 = SHA1.fromBuffer(data);
            PlanInfo info = new PlanInfo();
            info.file = file;
            info.sha1 = sha1;
            info.title = stripExtension(file.getName());

            InventoryItem item = null;
            SerializedResource resource = null;
            try
            {
                resource = new SerializedResource(data);
                RPlan plan = resource.loadResource(RPlan.class);
                if (plan != null && plan.inventoryData != null)
                {
                    InventoryItemDetails details = plan.inventoryData;
                    info.title = titleOf(details, info.title);
                    info.description = descriptionOf(details);
                    info.category = categoryOf(details);
                    info.location = locationOf(details);
                    item = new InventoryItem();
                    item.plan = new ResourceDescriptor(sha1, ResourceType.PLAN);
                    item.details = details;
                    if (inventoryRevision == null)
                    {
                        inventoryRevision = resource.getRevision();
                        inventoryCompression = resource.getCompressionFlags();
                    }
                    if (icon == null) icon = iconOf(details, byHash);
                }
            }
            catch (Exception ex)
            {
                info.missing.add("failed to parse plan: " + ex.getMessage());
            }

            LinkedHashSet<SHA1> closure = new LinkedHashSet<>();
            Set<String> guidRefs = new TreeSet<>();
            closure.add(sha1);
            walk(sha1, data, byHash, closure, guidRefs, info.missing);
            if (item != null)
                for (ResourceDescriptor descriptor : structDependencies(item,
                    inventoryRevision, inventoryCompression))
                    visit(descriptor, byHash, closure, guidRefs, info.missing);

            for (SHA1 hash : closure)
            {
                if (mod.get(hash) != null) continue;
                byte[] payload = resolve(hash, byHash);
                if (payload == null) continue;
                String path = pathFor(hash, payload, names, info);
                GUID guid = guids.get(hash);
                if (guid == null)
                {
                    guid = new GUID(nextGuid++);
                    guids.put(hash, guid);
                }
                if (mod.get(path) != null) path = path + "." + hash;
                mod.add(path, payload, guid);
            }

            info.bundled = closure.size();
            info.guidRefs = guidRefs.size();
            result.guidRefs += guidRefs.size();
            result.missing.addAll(info.missing);
            result.plans.add(info);

            if (item != null && inventoryRevision != null)
            {
                ModInventory.Entry entry = new ModInventory.Entry();
                entry.kind = "item";
                entry.sha1 = sha1.toString();
                entry.title = info.title;
                entry.category = info.category;
                entry.location = info.location;
                if (item.details != null)
                {
                    entry.categoryKey = (int) item.details.category;
                    entry.locationKey = (int) item.details.location;
                }
                entry.data = ModInstaller.pack(item, inventoryRevision, inventoryCompression);
                inventory.entries.add(entry);
            }

            if (contains.length() > 0) contains.append("; ");
            contains.append(info.title);
        }

        if (inventoryRevision != null)
        {
            inventory.head = inventoryRevision.getHead();
            inventory.branchID = inventoryRevision.getBranchID();
            inventory.branchRevision = inventoryRevision.getBranchRevision();
            inventory.compressionFlags = inventoryCompression;
            mod.setInventory(inventory);
        }

        String folderName = folder.getName();
        String title = (options.title == null || options.title.isBlank()) ? folderName :
            options.title;
        String author = options.author == null ? "" : options.author;
        String description = options.description;
        if (description == null || description.isBlank())
            description = "Quick Hash Folder of " + result.plans.size() + " plan(s) from " +
                folder.getName() + ": " + contains;

        mod.getConfig().ID = slug(folderName);
        mod.getConfig().title = title;
        mod.getConfig().author = author;
        mod.getConfig().description = description;
        mod.getConfig().type = "pack";
        if (icon != null) mod.setIcon(Images.getImageIcon(icon, 128, 128));

        result.mod = mod;
        result.rows = mod.getEntryCount();
        return result;
    }

    private static byte[] resolve(SHA1 sha1, Map<SHA1, byte[]> folder)
    {
        byte[] data = folder.get(sha1);
        if (data != null) return data;
        return ResourceSystem.extract(sha1);
    }

    private static void walk(SHA1 sha1, byte[] data, Map<SHA1, byte[]> folder,
                             LinkedHashSet<SHA1> closure, Set<String> guidRefs,
                             List<String> missing)
    {
        if (data == null) data = resolve(sha1, folder);
        if (data == null) return;
        for (ResourceDescriptor descriptor : Resources.getDependencyTable(data))
            visit(descriptor, folder, closure, guidRefs, missing);
    }

    private static void visit(ResourceDescriptor descriptor, Map<SHA1, byte[]> folder,
                              LinkedHashSet<SHA1> closure, Set<String> guidRefs,
                              List<String> missing)
    {
        if (descriptor == null || !descriptor.isValid()) return;
        if (descriptor.isHash())
        {
            SHA1 sha1 = descriptor.getSHA1();
            byte[] data = resolve(sha1, folder);
            if (data != null)
            {
                if (closure.add(sha1)) walk(sha1, data, folder, closure, guidRefs, missing);
                return;
            }
            String text = descriptor.getType() + " " + descriptor;
            if (!missing.contains(text)) missing.add(text);
            return;
        }
        if (descriptor.isGUID()) guidRefs.add(descriptor.toString());
    }

    private static ResourceDescriptor[] structDependencies(Serializable struct,
                                                           Revision revision,
                                                           byte compression)
    {
        if (struct == null || revision == null) return new ResourceDescriptor[0];
        Serializer serializer = new Serializer(0x1000, revision, compression);
        serializer.struct(struct, (Class<Serializable>) struct.getClass());
        return serializer.getDependencies();
    }

    private static String pathFor(SHA1 sha1, byte[] data, Map<SHA1, String> names,
                                  PlanInfo root)
    {
        if (sha1.equals(root.sha1))
        {
            String name = root.file.getName();
            if (name == null || name.isBlank()) name = sha1 + ".plan";
            if (!name.toLowerCase(Locale.ROOT).endsWith(".plan")) name = name + ".plan";
            return "items/" + name;
        }
        if (names.containsKey(sha1))
            return "deps/" + names.get(sha1);
        FileEntry entry = ResourceSystem.get(sha1);
        if (entry != null && entry.getPath() != null && !entry.getPath().isBlank())
            return entry.getPath();
        ResourceType type = Resources.getResourceType(data);
        String folder = type == ResourceType.INVALID ? "resources" :
            type.toString().toLowerCase(Locale.ROOT);
        String ext = type == ResourceType.INVALID ? "" : type.getExtension();
        return "bundles/resources/" + folder + "/" + sha1 + ext;
    }

    private static String titleOf(InventoryItemDetails details, String fallback)
    {
        if (details.userCreatedDetails != null && details.userCreatedDetails.name != null
            && !details.userCreatedDetails.name.isBlank())
            return unescape(details.userCreatedDetails.name.trim());
        if (details.translatedTitle != null && !details.translatedTitle.isBlank())
            return unescape(details.translatedTitle.trim());
        return fallback;
    }

    private static String descriptionOf(InventoryItemDetails details)
    {
        if (details.userCreatedDetails != null && details.userCreatedDetails.description != null
            && !details.userCreatedDetails.description.isBlank())
            return unescape(details.userCreatedDetails.description.trim());
        if (details.translatedDescription != null && !details.translatedDescription.isBlank())
            return unescape(details.translatedDescription.trim());
        return "";
    }

    private static String categoryOf(InventoryItemDetails details)
    {
        if (details.translatedCategory != null && !details.translatedCategory.isBlank())
            return unescape(details.translatedCategory.trim());
        if (details.categoryTag != null && !details.categoryTag.isBlank())
            return details.categoryTag;
        return "";
    }

    private static String locationOf(InventoryItemDetails details)
    {
        if (details.translatedLocation != null && !details.translatedLocation.isBlank())
            return unescape(details.translatedLocation.trim());
        if (details.locationTag != null && !details.locationTag.isBlank())
            return details.locationTag;
        return "";
    }

    private static BufferedImage iconOf(InventoryItemDetails details, Map<SHA1, byte[]> folder)
    {
        ResourceDescriptor icon = details == null ? null : details.icon;
        if (icon == null || !icon.isHash()) return null;
        byte[] data = resolve(icon.getSHA1(), folder);
        if (data == null) return null;
        try { return new RTexture(data).getImage(); }
        catch (Exception ex) { return null; }
    }

    private static String unescape(String s)
    {
        return s.replace("&apos;", "'").replace("&amp;", "&").replace("&quot;", "\"")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&#x2f;", "/");
    }

    private static String stripExtension(String name)
    {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }

    public static String slug(String s)
    {
        if (s == null) return "folder";
        String r = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-|-$)", "");
        return r.isEmpty() ? "folder" : r;
    }
}
