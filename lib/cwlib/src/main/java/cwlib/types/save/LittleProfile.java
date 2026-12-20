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
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;

/**
 * A little profile ("littlefart").
 * <p>
 * It is a FAR4 save archive: the key is big-endian on PS3 and little-endian on PS4. Its root is
 * an {@link RLocalProfile} with a hash dependency on an {@link RSyncedProfile}. The synced
 * profile carries the player (Popit) colours that other players see.
 * <p>
 * Colour edits patch only the colour bytes of the synced profile's payload; nothing else in the
 * save is re-serialized, and the local profile only has its synced-profile hash swapped.
 * Saving the original colours back reproduces the original file byte for byte.
 */
public class LittleProfile
{
    /**
     * The four player colours, in the order the synced profile stores them (0xAARRGGBB each).
     * Labels describe what each one does in LBP3 on PS4: confirmed in-game by the user for
     * primary, secondary and tertiary, and taken from the Imagisphere wiki's Player Color page for
     * emphasis.
     */
    public enum Colour
    {
        PRIMARY("Primary", "Popit accents",
            "Popit accents: section labels, selection box, page dots, arrows (confirmed in-game). " +
            "The wiki also lists tooltips, adaptive costume pieces and player ownership."),
        SECONDARY("Secondary", "Popit gradient top",
            "Top of the Popit background gradient (confirmed in-game). " +
            "The Imagisphere wiki lists LBP3 secondary as \"menu backgrounds\"."),
        TERTIARY("Tertiary", "Popit background / gradient bottom",
            "The lower, main part of the Popit panel / background gradient (confirmed in-game)."),
        EMPHASIS("Emphasis", "emphasised text (unconfirmed)",
            "Colour of emphasised text, i.e. strings wrapped in <em></em> tags " +
            "(Imagisphere wiki; not confirmed in-game). LBP2 and later only.");

        public final String name;
        /** Short in-game role for labels, or null if unknown. */
        public final String role;
        public final String description;

        Colour(String name, String role, String description)
        {
            this.name = name;
            this.role = role;
            this.description = description;
        }

        /** e.g. "Primary — Popit accents". */
        public String label() { return role == null ? name : name + " \u2014 " + role; }

        /** Command-line option, e.g. "--primary". */
        public String option() { return "--" + name.toLowerCase(); }
    }

    /** Last resource version without an emphasis colour (LBP1). */
    private static final int LAST_VERSION_WITHOUT_EMPHASIS = 0x3a6;
    /** Offset of the dependency-table offset in a serialized resource header. */
    private static final int DEPENDENCY_TABLE_OFFSET_FIELD = 8;

    private final File file;
    private final byte[] originalBytes;
    private final SaveArchive archive;
    private final SerializedResource localResource, syncedResource;
    private final SHA1 syncedHash;
    private final RLocalProfile local;    // null if it couldn't be parsed (colour editing still works)
    private final String localError;
    private final RSyncedProfile synced;
    /** The original synced and local profile resources, as stored in the loaded archive. */
    private final byte[] originalSynced, originalLocal;
    private final int[] originalColours;
    private final int[] colours;

    public LittleProfile(File file)
    {
        this.file = file;
        byte[] data = FileIO.read(file.getAbsolutePath());
        if (data == null || data.length == 0)
            throw new IllegalArgumentException("Couldn't read little profile: " + file);
        this.originalBytes = data;
        this.archive = new SaveArchive(data);
        if (archive.getKey().getRootType() != ResourceType.LOCAL_PROFILE)
            throw new IllegalArgumentException("Not a little profile: the save's root is " +
                archive.getKey().getRootType() + ", not LOCAL_PROFILE (is this a bigfart?)");
        byte[] root = archive.extract(archive.getKey().getRootHash());
        originalLocal = root;
        if (root == null) throw new IllegalArgumentException("The save's root resource is missing.");
        localResource = new SerializedResource(root);

        RLocalProfile parsed = null;
        String error = null;
        try { parsed = localResource.loadResource(RLocalProfile.class); }
        catch (Throwable ex) { error = ex.toString(); }
        local = parsed;
        localError = error;

        syncedHash = findSyncedHash();
        byte[] syncedData = archive.extract(syncedHash);
        if (syncedData == null)
            throw new IllegalArgumentException("Synced profile " + syncedHash + " is not in the save.");
        originalSynced = syncedData;
        syncedResource = new SerializedResource(syncedData);
        synced = syncedResource.loadResource(RSyncedProfile.class);
        if (synced.colourOffset < 0)
            throw new IllegalArgumentException("This profile revision has no player colours.");
        originalColours = new int[] { synced.primary, synced.secondary, synced.tertiary, synced.emphasis };
        colours = originalColours.clone();
    }

    /** The synced profile's hash: from the dependency table, else from the parsed local profile. */
    private SHA1 findSyncedHash()
    {
        for (ResourceDescriptor dependency : localResource.getDependencies())
            if (dependency.getType() == ResourceType.SYNCED_PROFILE && dependency.isHash())
                return dependency.getSHA1();
        if (local != null && local.syncedProfile != null && local.syncedProfile.isHash())
            return local.syncedProfile.getSHA1();
        throw new IllegalArgumentException("The local profile has no synced profile.");
    }

    public File getFile() { return file; }

    /** Whether the profile has an emphasis colour (LBP2 and later). */
    public boolean hasEmphasis()
    {
        return syncedResource.getRevision().getVersion() > LAST_VERSION_WITHOUT_EMPHASIS;
    }

    /** The colours this profile stores: all four, or only the first three on LBP1. */
    public Colour[] storedColours()
    {
        return hasEmphasis() ? Colour.values() : Arrays.copyOf(Colour.values(), 3);
    }

    public int getColour(Colour colour) { return colours[colour.ordinal()]; }

    public void setColour(Colour colour, int argb) { colours[colour.ordinal()] = argb; }

    public boolean isModified() { return !Arrays.equals(originalColours, colours); }

    private boolean isHashinated()
    {
        return archive.getHashinate() != null && !archive.getHashinate().equals(SHA1.EMPTY);
    }

    /** A readable summary of the save, in display order. */
    public LinkedHashMap<String, String> describe()
    {
        LinkedHashMap<String, String> info = new LinkedHashMap<>();
        info.put("File", file.getName() + " (" + originalBytes.length + " bytes)");
        info.put("Archive", String.format("FAR%d, %s, %d resources, hashinate %s",
            archive.getArchiveRevision(),
            archive.isLittleEndian() ? "little-endian key (PS4)" : "big-endian key (PS3)",
            archive.getEntryCount(),
            isHashinated() ? archive.getHashinate() : "none"));
        info.put("Game revision", String.format("0x%08x branch 0x%x",
            archive.getGameRevision().getHead(), archive.getGameRevision().getBranchID() & 0xffff));
        info.put("Local profile", String.format("%s (rev 0x%x, %d dependencies)",
            archive.getKey().getRootHash(), localResource.getRevision().getHead(),
            localResource.getDependencies().length));
        if (local != null)
        {
            info.put("Player", String.valueOf(local.playerId));
            info.put("Owner", String.valueOf(local.ownerPlayerId));
            info.put("Inventory items", String.valueOf(local.inventory == null ? 0 : local.inventory.size()));
            info.put("Pod level", String.valueOf(local.podLevel));
            info.put("Avatar icon", String.valueOf(local.avatarIcon));
        }
        else info.put("Local profile parse", "failed (" + localError + "); colour editing still works");
        info.put("Synced profile", String.format("%s (rev 0x%x, flags %d)", syncedHash,
            syncedResource.getRevision().getHead(), syncedResource.getCompressionFlags()));
        info.put("Synced player ID", String.valueOf(synced.playerID));
        info.put("Unique number", String.format("0x%016x", synced.uniqueNumber));
        for (Colour colour : storedColours())
            info.put(colour.label(), "#" + hex(getColour(colour)));
        return info;
    }

    /** The synced profile resource with only its colour bytes replaced. */
    private byte[] buildSynced()
    {
        // Re-encode just the colour block with the resource's own revision and compression
        // flags (LBP3 writes these as varints, so the block's length can change).
        Serializer writer = new Serializer(0x40, syncedResource.getRevision(), syncedResource.getCompressionFlags());
        for (Colour colour : storedColours()) writer.i32(getColour(colour));
        byte[] block = writer.getBuffer();

        byte[] payload = syncedResource.getStream().getBuffer();
        int start = synced.colourOffset, end = synced.colourEnd, tail = payload.length - end;
        byte[] patched = new byte[start + block.length + tail];
        System.arraycopy(payload, 0, patched, 0, start);
        System.arraycopy(block, 0, patched, start, block.length);
        System.arraycopy(payload, end, patched, start + block.length, tail);

        return keepDependencyOrder(originalSynced, syncedResource.compress(patched), null, null);
    }

    /** The local profile resource with its synced-profile hash swapped to {@code newSynced}. */
    private byte[] buildLocal(SHA1 newSynced)
    {
        byte[] original = originalLocal;
        SerializedResource copy = new SerializedResource(original);
        copy.replaceDependency(new ResourceDescriptor(syncedHash, ResourceType.SYNCED_PROFILE),
            new ResourceDescriptor(newSynced, ResourceType.SYNCED_PROFILE));
        return keepDependencyOrder(original, copy.compress(), syncedHash, newSynced);
    }

    /**
     * cwlib keeps dependencies in a HashSet, so a rebuilt resource lists them in a different
     * order than the game wrote them. This puts the original dependency table back after the
     * rebuilt header and payload, optionally with one hash swapped, so the rest of the resource
     * stays byte-identical. Falls back to {@code rebuilt} if the layout isn't as expected.
     */
    private static byte[] keepDependencyOrder(byte[] original, byte[] rebuilt, SHA1 oldHash, SHA1 newHash)
    {
        try
        {
            int oldOffset = dependencyTableOffset(original), newOffset = dependencyTableOffset(rebuilt);
            if (oldOffset < 0 || newOffset < 0 || original.length - oldOffset != rebuilt.length - newOffset)
                return rebuilt;

            byte[] table = Arrays.copyOfRange(original, oldOffset, original.length);
            if (oldHash != null && replaceAll(table, oldHash.getHash(), newHash.getHash()) != 1)
                return rebuilt;

            byte[] out = Arrays.copyOf(rebuilt, newOffset + table.length);
            System.arraycopy(table, 0, out, newOffset, table.length);
            return sameDependencies(out, rebuilt) ? out : rebuilt;
        }
        catch (Exception ex) { return rebuilt; }
    }

    /** The dependency-table offset from a resource header, or -1 if it's implausible. */
    private static int dependencyTableOffset(byte[] resource)
    {
        int offset = ByteBuffer.wrap(resource, DEPENDENCY_TABLE_OFFSET_FIELD, 4).getInt();
        return offset > DEPENDENCY_TABLE_OFFSET_FIELD + 4 && offset < resource.length ? offset : -1;
    }

    /** Replaces every occurrence of {@code from} with {@code to}; returns how many it replaced. */
    private static int replaceAll(byte[] data, byte[] from, byte[] to)
    {
        int count = 0;
        for (int i = 0; i + from.length <= data.length; i++)
        {
            if (!Arrays.equals(data, i, i + from.length, from, 0, from.length)) continue;
            System.arraycopy(to, 0, data, i, to.length);
            count++;
            i += from.length - 1;
        }
        return count;
    }

    private static boolean sameDependencies(byte[] a, byte[] b)
    {
        return new HashSet<>(Arrays.asList(new SerializedResource(a).getDependencies()))
            .equals(new HashSet<>(Arrays.asList(new SerializedResource(b).getDependencies())));
    }

    /**
     * Writes the save with the current colours to {@code output} (which may be the source file).
     * An unmodified profile is written from the bytes loaded into memory, so the source file
     * does not need to still exist. Returns the synced-profile hash in the output.
     */
    public SHA1 save(File output)
    {
        if (output == null)
            throw new IllegalArgumentException("No output file");

        byte[] data;
        SHA1 hash;
        if (!isModified())
        {
            data = originalBytes;
            hash = syncedHash;
        }
        else
        {
            // Build from a fresh copy of the loaded archive every time. Building drops the
            // resources the new root no longer uses (the old local and synced profiles), so
            // reusing the loaded archive would lose them and a second save would fail.
            SaveArchive target = new SaveArchive(originalBytes);
            SHA1 newSynced = target.add(buildSynced());
            SHA1 newRoot = target.add(buildLocal(newSynced));
            target.getKey().setRootHash(newRoot);
            data = target.build(isHashinated());
            hash = newSynced;
        }

        if (data == null || data.length == 0)
            throw new IllegalStateException("Refusing to write an empty little profile to " + output);
        if (!FileIO.write(data, output.getAbsolutePath()))
            throw new IllegalStateException("Couldn't write " + output);
        return hash;
    }

    /**
     * Checks that {@code file} exists, is non-empty, and re-parses as a little profile.
     * Used after a save to make sure the output is usable.
     */
    public static LittleProfile verifySaved(File file)
    {
        if (file == null || !file.isFile() || file.length() == 0)
            throw new IllegalStateException("The saved file is missing or empty: " + file);
        try
        {
            return new LittleProfile(file);
        }
        catch (Exception ex)
        {
            throw new IllegalStateException("The saved file could not be re-opened as a little profile: " +
                ex.getMessage(), ex);
        }
    }

    /** AARRGGBB, upper case, no prefix. */
    public static String hex(int argb) { return String.format("%08X", argb); }

    /** Parses AARRGGBB or RRGGBB (alpha FF), with an optional "#" or "0x" prefix. */
    public static int parseHex(String text)
    {
        String digits = text.trim();
        if (digits.startsWith("#")) digits = digits.substring(1);
        else if (digits.toLowerCase().startsWith("0x")) digits = digits.substring(2);
        if (digits.length() == 6) digits = "FF" + digits;
        if (digits.length() != 8 || !digits.matches("[0-9A-Fa-f]{8}"))
            throw new NumberFormatException("Use AARRGGBB or RRGGBB: " + text);
        return (int) Long.parseLong(digits, 16);
    }
}
