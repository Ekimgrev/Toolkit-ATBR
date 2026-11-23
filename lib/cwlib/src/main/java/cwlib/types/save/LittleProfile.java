package cwlib.types.save;

import cwlib.enums.ResourceType;
import cwlib.io.serializer.Serializer;
import cwlib.resources.RLocalProfile;
import cwlib.resources.RSyncedProfile;
import cwlib.types.SerializedResource;
import cwlib.types.archives.SaveArchive;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.util.FileIO;

import java.io.File;
import java.util.Arrays;
import java.util.LinkedHashMap;

/**
 * A little profile ("littlefart", also saved as .toot): a FAR4 save archive (big-endian key on
 * PS3, little-endian on PS4) whose root is an RLocalProfile that points at an RSyncedProfile.
 * The synced profile carries the player colours (primary, secondary, tertiary, emphasis as
 * 0xAARRGGBB) that other players see.
 *
 * Colour edits patch only the colour bytes of the synced profile's payload; nothing else in
 * the save is re-serialized. The local profile only gets its synced-profile hash swapped.
 */
public class LittleProfile
{
    public static final String[] EXTENSIONS = { "toot", "littlefart" };
    public static final String[] COLOUR_NAMES = { "Primary", "Secondary", "Tertiary", "Emphasis" };

    private final File file;
    private final SaveArchive archive;
    private final SerializedResource localResource, syncedResource;
    private final SHA1 syncedHash;
    private RLocalProfile local;          // null if it couldn't be parsed (editing still works)
    private String localError;
    private final RSyncedProfile synced;
    private final int[] colours;

    public LittleProfile(File file)
    {
        this.file = file;
        this.archive = new SaveArchive(file);
        if (archive.getKey().getRootType() != ResourceType.LOCAL_PROFILE)
            throw new IllegalArgumentException("Not a little profile: the save's root is " +
                                               archive.getKey().getRootType() + ", not LOCAL_PROFILE (a bigfart?)");
        byte[] root = archive.extract(archive.getKey().getRootHash());
        if (root == null) throw new IllegalArgumentException("The save's root resource is missing.");
        localResource = new SerializedResource(root);

        SHA1 hash = null;
        for (ResourceDescriptor dependency : localResource.getDependencies())
            if (dependency.getType() == ResourceType.SYNCED_PROFILE && dependency.isHash())
                hash = dependency.getSHA1();
        try { local = localResource.loadResource(RLocalProfile.class); }
        catch (Throwable ex) { localError = ex.toString(); }
        if (hash == null && local != null && local.syncedProfile != null) hash = local.syncedProfile.getSHA1();
        if (hash == null) throw new IllegalArgumentException("The local profile has no synced profile.");
        byte[] syncedData = archive.extract(hash);
        if (syncedData == null) throw new IllegalArgumentException("Synced profile " + hash + " is not in the save.");
        syncedHash = hash;
        syncedResource = new SerializedResource(syncedData);
        synced = syncedResource.loadResource(RSyncedProfile.class);
        if (synced.colourOffset < 0) throw new IllegalArgumentException("This profile revision has no player colours.");
        colours = new int[] { synced.primary, synced.secondary, synced.tertiary, synced.emphasis };
    }

    public static boolean isLittleProfileName(String name)
    {
        String lower = name.toLowerCase();
        for (String ext : EXTENSIONS) if (lower.endsWith("." + ext) || lower.startsWith(ext)) return true;
        return false;
    }

    public File getFile() { return file; }
    public SaveArchive getArchive() { return archive; }
    public RLocalProfile getLocal() { return local; }
    public RSyncedProfile getSynced() { return synced; }
    /** Primary, secondary, tertiary, emphasis as 0xAARRGGBB. */
    public int[] getColours() { return colours.clone(); }
    /** Whether the profile has an emphasis colour (LBP2 and later). */
    public boolean hasEmphasis() { return syncedResource.getRevision().getVersion() > 0x3a6; }

    public void setColour(int index, int argb) { colours[index] = argb; }

    /** Readable summary of the save. */
    public LinkedHashMap<String, String> describe()
    {
        LinkedHashMap<String, String> info = new LinkedHashMap<>();
        info.put("File", file.getName() + " (" + file.length() + " bytes)");
        info.put("Archive", "FAR" + archive.getArchiveRevision() + ", " +
                            (archive.isLittleEndian() ? "little-endian key (PS4)" : "big-endian key (PS3)") +
                            ", " + archive.getEntryCount() + " resources, hashinate " +
                            (archive.getHashinate() == null || archive.getHashinate().equals(SHA1.EMPTY) ? "none" : archive.getHashinate()));
        info.put("Game revision", String.format("0x%08x branch 0x%x", archive.getGameRevision().getHead(),
            archive.getGameRevision().getBranchID() & 0xffff));
        info.put("Local profile", archive.getKey().getRootHash() + String.format(" (rev 0x%x, %d dependencies)",
            localResource.getRevision().getHead(), localResource.getDependencies().length));
        if (local != null)
        {
            info.put("Player", String.valueOf(local.playerId));
            info.put("Owner", String.valueOf(local.ownerPlayerId));
            info.put("Inventory items", String.valueOf(local.inventory == null ? 0 : local.inventory.size()));
            info.put("Pod level", String.valueOf(local.podLevel));
            info.put("Avatar icon", String.valueOf(local.avatarIcon));
        }
        else info.put("Local profile parse", "failed (" + localError + "); colour editing still works");
        info.put("Synced profile", syncedHash + String.format(" (rev 0x%x, flags %d)",
            syncedResource.getRevision().getHead(), syncedResource.getCompressionFlags()));
        info.put("Synced player ID", String.valueOf(synced.playerID));
        info.put("Unique number", String.format("0x%016x", synced.uniqueNumber));
        for (int i = 0; i < 4; i++)
            if (i < 3 || hasEmphasis()) info.put(COLOUR_NAMES[i] + " colour", String.format("#%08X", colours[i]));
        return info;
    }

    /** The synced profile with the colour bytes replaced, everything else byte-identical. */
    public byte[] buildSynced()
    {
        byte[] payload = syncedResource.getStream().getBuffer();
        Serializer writer = new Serializer(0x40, syncedResource.getRevision(), syncedResource.getCompressionFlags());
        writer.i32(colours[0]);
        writer.i32(colours[1]);
        writer.i32(colours[2]);
        if (hasEmphasis()) writer.i32(colours[3]);
        byte[] block = writer.getBuffer();
        byte[] patched = new byte[synced.colourOffset + block.length + (payload.length - synced.colourEnd)];
        System.arraycopy(payload, 0, patched, 0, synced.colourOffset);
        System.arraycopy(block, 0, patched, synced.colourOffset, block.length);
        System.arraycopy(payload, synced.colourEnd, patched, synced.colourOffset + block.length,
            payload.length - synced.colourEnd);
        return keepDependencyOrder(archive.extract(syncedHash), syncedResource.compress(patched), null, null);
    }

    /**
     * cwlib keeps dependencies in a HashSet, so a rebuilt resource lists them in a different
     * order than the game wrote them. This puts the original dependency table (with an optional
     * hash swapped) back after the rebuilt header and payload, so an unchanged resource comes
     * out byte-identical. Falls back to the rebuilt bytes if the layout isn't as expected.
     */
    static byte[] keepDependencyOrder(byte[] original, byte[] rebuilt, SHA1 oldHash, SHA1 newHash)
    {
        try
        {
            int oldOffset = java.nio.ByteBuffer.wrap(original, 8, 4).getInt();
            int newOffset = java.nio.ByteBuffer.wrap(rebuilt, 8, 4).getInt();
            if (oldOffset <= 12 || oldOffset >= original.length || newOffset <= 12 || newOffset >= rebuilt.length
                || original.length - oldOffset != rebuilt.length - newOffset) return rebuilt;
            byte[] table = Arrays.copyOfRange(original, oldOffset, original.length);
            if (oldHash != null)
            {
                byte[] from = oldHash.getHash(), to = newHash.getHash();
                int swaps = 0;
                for (int i = 0; i + from.length <= table.length; i++)
                    if (Arrays.equals(table, i, i + from.length, from, 0, from.length))
                    { System.arraycopy(to, 0, table, i, to.length); swaps++; i += from.length - 1; }
                if (swaps != 1) return rebuilt;
            }
            byte[] out = Arrays.copyOf(rebuilt, newOffset + table.length);
            System.arraycopy(table, 0, out, newOffset, table.length);
            // Must still describe the same dependency set.
            java.util.HashSet<ResourceDescriptor> a = new java.util.HashSet<>(Arrays.asList(new SerializedResource(out).getDependencies()));
            java.util.HashSet<ResourceDescriptor> b = new java.util.HashSet<>(Arrays.asList(new SerializedResource(rebuilt).getDependencies()));
            return a.equals(b) ? out : rebuilt;
        }
        catch (Exception ex) { return rebuilt; }
    }

    /** Writes the edited save. Returns the new synced-profile hash. */
    public SHA1 save(File output)
    {
        int[] original = { synced.primary, synced.secondary, synced.tertiary, synced.emphasis };
        if (Arrays.equals(original, colours))
        {
            FileIO.write(FileIO.read(file.getAbsolutePath()), output.getAbsolutePath());
            return syncedHash;
        }
        byte[] newSynced = buildSynced();
        SHA1 newHash = archive.add(newSynced);
        SerializedResource localCopy = new SerializedResource(archive.extract(archive.getKey().getRootHash()));
        localCopy.replaceDependency(new ResourceDescriptor(syncedHash, ResourceType.SYNCED_PROFILE),
            new ResourceDescriptor(newHash, ResourceType.SYNCED_PROFILE));
        byte[] originalRoot = archive.extract(archive.getKey().getRootHash());
        SHA1 newRoot = archive.add(keepDependencyOrder(originalRoot, localCopy.compress(), syncedHash, newHash));
        SHA1 oldRoot = archive.getKey().getRootHash();
        archive.getKey().setRootHash(newRoot);
        byte[] built;
        try
        {
            boolean hashinate = archive.getHashinate() != null && !archive.getHashinate().equals(SHA1.EMPTY);
            built = archive.build(hashinate);
        }
        finally { archive.getKey().setRootHash(oldRoot); } // keep this object reusable for another save
        if (!FileIO.write(built, output.getAbsolutePath()))
            throw new IllegalStateException("Couldn't write " + output);
        return newHash;
    }

    public static String hex(int argb) { return String.format("%08X", argb); }

    public static int parseHex(String text)
    {
        String t = text.trim().replace("#", "").replace("0x", "");
        if (t.length() == 6) t = "FF" + t;
        if (t.length() != 8) throw new NumberFormatException("Use AARRGGBB or RRGGBB: " + text);
        return (int) Long.parseLong(t, 16);
    }
}
