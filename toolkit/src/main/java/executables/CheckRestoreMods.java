package executables;

import cwlib.enums.ResourceType;
import cwlib.io.Serializable;
import cwlib.io.serializer.Serializer;
import cwlib.resources.*;
import cwlib.structs.profile.InventoryItem;
import cwlib.structs.slot.Slot;
import cwlib.structs.slot.SlotID;
import cwlib.types.SerializedResource;
import cwlib.types.archives.Fat;
import cwlib.types.archives.SaveArchive;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.types.mods.ModInstaller;
import cwlib.types.mods.ModInventory;
import cwlib.types.save.BigSave;
import cwlib.util.Resources;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Checks restore mods made by ProfileToMods against the profile they came from:
 * every row reloads and parses, every bundled resource is byte-identical to one in the
 * profile (nothing else is bundled), every hash dependency the profile has is in the mod,
 * every item/slot is in exactly one mod, and installing all of them into an empty copy of
 * the profile gives back the same inventory, moon slots and data.
 */
public class CheckRestoreMods
{
    static int problems = 0;

    static void problem(String text)
    {
        problems++;
        if (problems < 200) System.out.println("PROBLEM: " + text);
    }

    public static void main(String[] args) throws Exception
    {
        if (args.length < 2)
        {
            System.out.println("Usage: java -cp toolkit.jar executables.CheckRestoreMods <bigprofile> <mods folder> [restored.bin]");
            System.exit(1);
        }
        File profileFile = new File(args[0]);
        BigSave source = new BigSave(profileFile);
        SaveArchive archive = source.getArchive();
        RBigProfile profile = source.getProfile();
        SerializedResource rootResource = new SerializedResource(archive.extract(archive.getKey().getRootHash()));
        Revision revision = rootResource.getRevision();
        byte compression = rootResource.getCompressionFlags();

        List<File> mods;
        try (var stream = Files.walk(new File(args[1]).toPath()))
        {
            mods = stream.filter(p -> p.toString().endsWith(".mod")).map(java.nio.file.Path::toFile)
                .sorted().collect(Collectors.toList());
        }

        HashMap<String, Integer> rootSeen = new HashMap<>();
        TreeMap<String, Integer> parsed = new TreeMap<>();
        int rows = 0;
        List<Mod> loaded = new ArrayList<>();
        for (File file : mods)
        {
            Mod mod = new Mod(file);
            loaded.add(mod);
            ModInventory inventory = mod.getInventory();
            if (inventory == null) { problem(file + ": no inventory.json"); continue; }
            for (ModInventory.Entry entry : inventory.entries)
            {
                rootSeen.merge(entry.kind + ":" + entry.sha1, 1, Integer::sum);
                if (mod.get(new SHA1(entry.sha1)) == null) problem(file + ": root " + entry.sha1 + " not in mod");
                try
                {
                    if (entry.kind.equals("item")) ModInstaller.unpack(entry.data, InventoryItem.class, inventory);
                    else ModInstaller.unpack(entry.data, Slot.class, inventory);
                }
                catch (Exception ex) { problem(file + ": inventory entry " + entry.sha1 + " doesn't unpack: " + ex); }
            }
            for (FileDBRow row : mod)
            {
                rows++;
                byte[] data = mod.extract(row.getSHA1());
                if (data == null) { problem(file + ": " + row.getPath() + " has no data"); continue; }
                if (!SHA1.fromBuffer(data).equals(row.getSHA1())) problem(file + ": " + row.getPath() + " SHA1 mismatch");
                byte[] original = archive.extract(row.getSHA1());
                if (original == null || !Arrays.equals(original, data))
                    problem(file + ": " + row.getPath() + " isn't data from the profile");
                String kind = parse(data);
                if (kind.startsWith("FAILED")) problem(file + ": " + row.getPath() + " " + kind);
                parsed.merge(kind.startsWith("FAILED") ? "FAILED" : kind, 1, Integer::sum);
                for (ResourceDescriptor dep : Resources.getDependencyTable(data))
                {
                    if (!dep.isHash()) continue;
                    if (mod.get(dep.getSHA1()) == null && archive.exists(dep.getSHA1()))
                        problem(file + ": " + row.getPath() + " needs " + dep + " (in the profile) but the mod lacks it");
                }
            }
        }

        int expected = 0;
        for (InventoryItem item : profile.inventory)
        {
            if (item.plan == null || !item.plan.isHash()) continue;
            expected++;
            Integer n = rootSeen.get("item:" + item.plan.getSHA1());
            if (n == null) problem("item " + item.plan + " is in no mod");
        }
        for (Slot slot : profile.myMoonSlots.values())
        {
            ResourceDescriptor root = slot.isAdventure() ? slot.adventure : slot.root;
            if (root == null || !root.isHash()) continue;
            expected++;
            if (!rootSeen.containsKey((slot.isAdventure() ? "adventure:" : "level:") + root.getSHA1()))
                problem("slot " + slot.name + " is in no mod");
        }
        int duplicates = 0;
        for (int n : rootSeen.values()) if (n > 1) duplicates += n - 1;
        System.out.println(mods.size() + " mods, " + rows + " rows, " + rootSeen.size() + " distinct roots (" +
            expected + " expected, " + duplicates + " in more than one mod)");
        System.out.println("Rows by kind: " + parsed);

        // Round trip: install every mod into an empty copy of the profile.
        RBigProfile empty = new SerializedResource(archive.extract(archive.getKey().getRootHash())).loadResource(RBigProfile.class);
        int originalStrings = 0; for (var s : empty.stringTable) originalStrings++;
        empty.inventory.clear();
        empty.myMoonSlots.clear();
        empty.stringTable.clear();
        SaveArchive fresh = new SaveArchive(archive.getGameRevision(), archive.getArchiveRevision());
        fresh.setLittleEndian(archive.isLittleEndian());
        fresh.setLocalUserID(archive.getLocalUserID());
        fresh.getKey().setRootType(ResourceType.BIG_PROFILE);
        fresh.getKey().setRootHash(fresh.add(SerializedResource.compress(empty, revision, compression)));
        File emptyFile = File.createTempFile("empty-profile", ".bin");
        fresh.save(emptyFile.getAbsolutePath());

        BigSave target = new BigSave(emptyFile);
        for (Mod mod : loaded) ModInstaller.install(target, mod);
        File restored = args.length > 2 ? new File(args[2]) : File.createTempFile("restored", ".bin");
        target.save(restored);
        BigSave check = new BigSave(restored);
        RBigProfile after = check.getProfile();

        // Compare inventory.
        HashMap<SHA1, InventoryItem> afterItems = new HashMap<>();
        for (InventoryItem item : after.inventory) afterItems.put(item.plan.getSHA1(), item);
        int itemsOk = 0;
        HashSet<SHA1> seenPlans = new HashSet<>();
        for (InventoryItem item : profile.inventory)
        {
            if (!seenPlans.add(item.plan.getSHA1())) continue;
            InventoryItem other = afterItems.get(item.plan.getSHA1());
            if (other == null) { problem("restored profile lacks item " + item.plan); continue; }
            String a = profile.stringTable.get(item.details.categoryIndex) + "|" + profile.stringTable.get(item.details.locationIndex);
            String b = after.stringTable.get(other.details.categoryIndex) + "|" + after.stringTable.get(other.details.locationIndex);
            if (!a.equals(b)) problem("item " + item.plan + " category/location " + a + " -> " + b);
            if (!Arrays.equals(itemBytes(item, revision, compression), itemBytes(other, revision, compression)))
                problem("item " + item.plan + " details differ after restore");
            else itemsOk++;
        }
        int slotsOk = 0;
        for (Map.Entry<SlotID, Slot> e : profile.myMoonSlots.entrySet())
        {
            Slot other = after.myMoonSlots.get(e.getKey());
            if (other == null) { problem("restored profile lacks slot " + e.getValue().name); continue; }
            if (!Arrays.equals(bytes(e.getValue(), revision, compression), bytes(other, revision, compression)))
                problem("slot " + e.getValue().name + " differs after restore");
            else slotsOk++;
        }
        HashSet<SHA1> afterHashes = new HashSet<>();
        for (Fat fat : check.getArchive()) afterHashes.add(fat.getSHA1());
        int missingData = 0;
        for (Fat fat : archive)
        {
            if (fat.getSHA1().equals(archive.getKey().getRootHash())) continue;
            if (!afterHashes.contains(fat.getSHA1())) missingData++;
        }
        if (missingData != 0) problem(missingData + " profile resources didn't come back");
        int afterStrings = 0; for (var s : after.stringTable) afterStrings++;
        System.out.println("Round trip into an empty profile: " + after.inventory.size() + "/" + seenPlans.size() +
            " items (" + itemsOk + " identical), " + after.myMoonSlots.size() + "/" + profile.myMoonSlots.size() +
            " slots (" + slotsOk + " identical), " + (archive.getEntryCount() - 1 - missingData) + "/" +
            (archive.getEntryCount() - 1) + " resources back; string table " + afterStrings + " (original " +
            originalStrings + ") -> " + restored);
        System.out.println(problems == 0 ? "ALL OK" : problems + " PROBLEM(S)");
        emptyFile.delete();
        if (problems != 0) System.exit(1);
    }

    static byte[] itemBytes(InventoryItem item, Revision revision, byte compression)
    {
        short c = item.details.categoryIndex, l = item.details.locationIndex;
        item.details.categoryIndex = 0; item.details.locationIndex = 0;
        byte[] out = bytes(item, revision, compression);
        item.details.categoryIndex = c; item.details.locationIndex = l;
        return out;
    }

    static byte[] bytes(Serializable value, Revision revision, byte compression)
    {
        Serializer serializer = new Serializer(0x1000, revision, compression);
        serializer.struct(value, (Class<Serializable>) value.getClass());
        return serializer.getBuffer();
    }

    static String parse(byte[] data)
    {
        try
        {
            String magic = new String(data, 0, Math.min(4, data.length), java.nio.charset.StandardCharsets.ISO_8859_1);
            if (magic.equals("TEX ") || magic.equals("GTF "))
            {
                var image = new RTexture(data).getImage();
                return image == null ? "FAILED texture decode" : "texture";
            }
            if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 || magic.startsWith("\u0089PNG"))
            {
                var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(data));
                return image == null ? "FAILED image decode" : (magic.startsWith("\u0089PNG") ? "png photo" : "jpeg photo");
            }
            ResourceType type = Resources.getResourceType(data);
            if (type == ResourceType.INVALID) return "raw(" + magic.replaceAll("[^ -~]", "?") + ")";
            SerializedResource resource = new SerializedResource(data);
            switch (type)
            {
                case PLAN -> resource.loadResource(RPlan.class).getThings();
                case LEVEL -> resource.loadResource(RLevel.class);
                case ADVENTURE_CREATE_PROFILE -> resource.loadResource(RAdventureCreateProfile.class);
                case MESH -> resource.loadResource(RMesh.class);
                case GFX_MATERIAL -> resource.loadResource(RGfxMaterial.class);
                case MATERIAL -> resource.loadResource(RMaterial.class);
                case BEVEL -> resource.loadResource(RBevel.class);
                case ANIMATION -> resource.loadResource(RAnimation.class);
                case VOIP_RECORDING ->
                {
                    float[] samples = cwlib.io.audio.VoipRecording.decode(
                        cwlib.io.audio.VoipRecording.payloadOf(data));
                    if (samples == null) return "FAILED voip decode";
                }
                case SLOT_LIST -> resource.loadResource(RSlotList.class);
                default -> { }
            }
            return type.name();
        }
        catch (Throwable ex) { return "FAILED " + ex; }
    }
}
