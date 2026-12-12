package toolkit.functions;

import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.resources.RLevel;
import cwlib.resources.RSlotList;
import cwlib.resources.RStreamingChunk;
import cwlib.structs.streaming.ChunkFile;
import cwlib.structs.streaming.LevelData;
import cwlib.structs.slot.Slot;
import cwlib.structs.things.parts.PWorld;
import cwlib.types.SerializedResource;
import cwlib.types.archives.Fat;
import cwlib.types.archives.FileArchive;
import cwlib.types.archives.SaveArchive;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.data.WrappedResource;
import cwlib.util.Crypto;
import cwlib.util.FileIO;
import cwlib.util.GsonUtils;
import toolkit.utilities.ProgressTask;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads a LittleBigPlanet level backup (the savedata the game writes for Backup Level) and pulls the
 * level resource (the RLevel, normally a .bin) out of it, so the Toolkit can open it and use its JSON
 * export.
 *
 * <p>A level backup is a FAR4 save archive (root: a slot list, whose slot points at the level) that the
 * game encrypts with XXTEA ({@link Crypto#TEA_KEY}), the same scheme as profile backups. The last four
 * bytes ("FAR4") are not encrypted. Supported layouts:
 * <ul>
 * <li>one encrypted file (what PS4 level backups look like),</li>
 * <li>a folder of encrypted fragments (files named 0, 1, 2 ...) that are each encrypted separately,</li>
 * <li>one file made of several 0x240000-byte encrypted fragments, and</li>
 * <li>an archive that is already decrypted.</li>
 * </ul>
 * Anything else (for example a PS4 save that is still wrapped in the console's own savedata
 * encryption) has to be decrypted/unpacked first, eg. with a save-data tool; this tool says so.
 */
public final class LevelBackup
{
    private LevelBackup() { }

    /** Size of the encrypted fragments of a split backup. */
    public static final int FRAGMENT_SIZE = 0x240000;

    /** One level in a backup. */
    public static final class Level
    {
        public final Slot slot;
        public final String name;
        public final String description;
        public final String author;
        public final SHA1 hash;
        /** Whether the level resource is actually stored in the backup. */
        public final boolean present;
        /** Resources (other than the level) in the backup that the level uses. */
        public final int dependencyCount;
        /** Size of the level resource in bytes. */
        public final int size;
        /** Streaming chunks the level lists (a streamed level keeps its objects in them). */
        public final List<SHA1> chunks = new ArrayList<>();
        /** Listed chunks that aren't in the backup. */
        public final List<SHA1> missingChunks = new ArrayList<>();

        Level(Slot slot, String name, String description, String author, SHA1 hash, boolean present,
              int dependencyCount, int size)
        {
            this.slot = slot;
            this.name = name;
            this.description = description;
            this.author = author;
            this.hash = hash;
            this.present = present;
            this.dependencyCount = dependencyCount;
            this.size = size;
        }

        /** A name that is safe to use as a file name. */
        public String fileName()
        {
            String safe = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
            if (safe.length() > 60) safe = safe.substring(0, 60).trim();
            while (safe.endsWith(".")) safe = safe.substring(0, safe.length() - 1);
            if (safe.isEmpty()) safe = "level-" + hash.toString().substring(0, 8);
            return toolkit.utilities.SafeFilenames.sanitize(safe);
        }

        /** "2 of 3 (1 missing)", "none" ... for the dialog. */
        public String chunkSummary()
        {
            if (chunks.isEmpty()) return "none";
            int present = chunks.size() - missingChunks.size();
            return present + " of " + chunks.size() + (missingChunks.isEmpty() ? "" : " (" + missingChunks.size() + " missing)");
        }

        @Override
        public String toString() { return name; }
    }

    /** What was read from one streaming chunk. */
    public static final class ChunkInfo
    {
        public SHA1 hash;
        public boolean present;
        public int objects;
        public int things;
        public int failedObjects;
        /** Errors of the objects that couldn't be read (index: message). */
        public final List<String> errors = new ArrayList<>();
        public File jsonFile;
    }

    /** An opened backup. */
    public static final class Backup
    {
        public final File source;
        /** How the backup was stored, in words. */
        public final String layout;
        public final SaveArchive archive;
        public final List<Level> levels;

        Backup(File source, String layout, SaveArchive archive, List<Level> levels)
        {
            this.source = source;
            this.layout = layout;
            this.archive = archive;
            this.levels = levels;
        }
    }

    /** What an extraction wrote. */
    public static final class Result
    {
        public File levelFile;
        public File jsonFile;
        public File archiveFile;
        public File dependencyFolder;
        public int dependencies;
        /** Things in the level's world, when the JSON was exported (-1 otherwise). */
        public int things = -1;
        /** The level's streaming chunks (when the JSON was exported), in the order the level lists them. */
        public final List<ChunkInfo> chunks = new ArrayList<>();
        /** World things and the things of every chunk in one file. */
        public File allObjectsFile;
        /** Things read from all chunks. */
        public int chunkThings;
        public final List<String> notes = new ArrayList<>();
    }

    // ---------------------------------------------------------------------------------------------
    // Opening

    public static Backup open(File file) throws IOException
    {
        if (file == null || !file.exists())
            throw new IOException("That file or folder doesn't exist.");

        if (file.isDirectory())
        {
            File[] files = file.listFiles(File::isFile);
            if (files == null) files = new File[0];
            Pattern fragment = Pattern.compile("\\d+");
            File[] fragments = Arrays.stream(files)
                .filter(f -> fragment.matcher(f.getName()).matches())
                .sorted(Comparator.comparingLong(f -> Long.parseLong(f.getName())))
                .toArray(File[]::new);
            if (fragments.length == 0)
            {
                // A folder with one backup file in it (not PARAM.SFO / ICON0.PNG and friends).
                File[] others = Arrays.stream(files)
                    .filter(f -> !f.getName().equalsIgnoreCase("PARAM.SFO")
                                 && !f.getName().toLowerCase().matches(".*\\.(png|sfo|json|txt)$"))
                    .toArray(File[]::new);
                if (others.length == 1) return open(others[0]);
                throw new IOException("Couldn't find a level backup in this folder (expected the fragment " +
                                      "files named 0, 1, 2 ... or a single backup file).");
            }
            if (fragments.length == 1) return open(fragments[0]);

            // Fragments are encrypted one by one; only the last one has the (plain) FAR magic.
            byte[][] parts = new byte[fragments.length][];
            for (int i = 0; i < fragments.length; ++i)
            {
                byte[] part = Files.readAllBytes(fragments[i].toPath());
                if (i + 1 == fragments.length)
                {
                    if (part.length < 4) throw new IOException("The last fragment is too short.");
                    part = Arrays.copyOf(part, part.length - 4);
                }
                parts[i] = decrypt(part);
            }
            byte[] magic = new byte[4];
            byte[] last = Files.readAllBytes(fragments[fragments.length - 1].toPath());
            System.arraycopy(last, last.length - 4, magic, 0, 4);
            byte[] all = join(parts, magic);
            SaveArchive archive = parse(all);
            if (archive == null) throw notALevelBackup();
            return new Backup(file, "Encrypted level backup, " + fragments.length + " fragment files",
                archive, levels(archive));
        }

        byte[] data = Files.readAllBytes(file.toPath());
        return open(file, data);
    }

    /** Opens a backup from memory; {@code source} is only used for reporting. */
    public static Backup open(File source, byte[] data) throws IOException
    {
        if (data.length < 8) throw notALevelBackup();

        SaveArchive archive = parse(data);
        if (archive != null)
            return new Backup(source, "Decrypted save archive", archive, levels(archive));

        if (!hasFarMagic(data)) throw notALevelBackup();
        byte[] magic = Arrays.copyOfRange(data, data.length - 4, data.length);
        byte[] body = Arrays.copyOf(data, data.length - 4);

        if (body.length % 4 == 0)
        {
            archive = parse(join(new byte[][] { decrypt(body) }, magic));
            if (archive != null)
                return new Backup(source, "Encrypted level backup", archive, levels(archive));

            if (body.length > FRAGMENT_SIZE)
            {
                int count = (body.length + FRAGMENT_SIZE - 1) / FRAGMENT_SIZE;
                byte[][] parts = new byte[count][];
                for (int i = 0; i < count; ++i)
                    parts[i] = decrypt(Arrays.copyOfRange(body, i * FRAGMENT_SIZE,
                        Math.min(body.length, (i + 1) * FRAGMENT_SIZE)));
                archive = parse(join(parts, magic));
                if (archive != null)
                    return new Backup(source, "Encrypted level backup, " + count + " fragments in one file",
                        archive, levels(archive));
            }
        }
        throw notALevelBackup();
    }

    private static IOException notALevelBackup()
    {
        return new IOException("This doesn't look like an LBP level backup the Toolkit can read. It has to " +
                               "be the game's own backup data (one file, or a folder of fragments named 0, " +
                               "1, 2 ...). If it comes straight off a PS4 save that is still wrapped in the " +
                               "console's savedata encryption, unpack it first.");
    }

    private static byte[] decrypt(byte[] data)
    {
        return Crypto.XXTEA(data, true);
    }

    private static byte[] join(byte[][] parts, byte[] magic)
    {
        int size = magic.length;
        for (byte[] part : parts) size += part.length;
        byte[] out = new byte[size];
        int offset = 0;
        for (byte[] part : parts)
        {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        System.arraycopy(magic, 0, out, offset, magic.length);
        return out;
    }

    private static boolean hasFarMagic(byte[] data)
    {
        int n = data.length;
        return n >= 8 && data[n - 4] == 'F' && data[n - 3] == 'A' && data[n - 2] == 'R'
               && data[n - 1] >= '2' && data[n - 1] <= '5';
    }

    /**
     * Parses a decrypted save archive, or returns null when the data isn't one. The FAT is checked
     * before handing the data to {@link SaveArchive} so garbage (a still-encrypted file) can't ask it for
     * absurd allocations.
     */
    static SaveArchive parse(byte[] data)
    {
        if (!hasFarMagic(data)) return null;
        int revision = data[data.length - 1] - '0';
        int count = ByteBuffer.wrap(data, data.length - 8, 4).getInt();
        long fatSize = count * 0x1cL;
        long tail = 8 + fatSize + (revision > 2 ? 0x14 : 0) + (revision == 5 ? 4 : 0);
        if (count <= 0 || tail >= data.length) return null;

        long fatOffset = data.length - tail;
        ByteBuffer fat = ByteBuffer.wrap(data, (int) fatOffset, (int) fatSize);
        for (int i = 0; i < count; ++i)
        {
            fat.position((int) fatOffset + i * 0x1c + 0x14);
            long offset = fat.getInt() & 0xFFFFFFFFL;
            long size = fat.getInt() & 0xFFFFFFFFL;
            if (offset + size > fatOffset) return null;
        }

        try
        {
            SaveArchive archive = new SaveArchive(data);
            SHA1 root = archive.getKey().getRootHash();
            if (root != null && archive.exists(root)) return archive;
            for (Fat entry : archive)
            {
                byte[] bytes = archive.extract(entry);
                if (bytes != null && bytes.length > 3 && bytes[0] == 'L' && bytes[1] == 'V' && bytes[2] == 'L')
                    return archive;
            }
            return null;
        }
        catch (Exception | StackOverflowError | OutOfMemoryError ex)
        {
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Listing

    static List<Level> levels(SaveArchive archive)
    {
        List<Level> levels = new ArrayList<>();
        SHA1 rootHash = archive.getKey().getRootHash();
        byte[] root = rootHash == null ? null : archive.extract(rootHash);

        if (root != null)
        {
            try
            {
                SerializedResource resource = new SerializedResource(root);
                if (resource.getResourceType() == ResourceType.SLOT_LIST)
                {
                    RSlotList list = resource.loadResource(RSlotList.class);
                    for (Slot slot : list)
                    {
                        if (slot.root == null || !slot.root.isHash()) continue;
                        SHA1 hash = slot.root.getSHA1();
                        boolean present = archive.exists(hash);
                        String name = slot.name == null || slot.name.isBlank() ? null : slot.name;
                        levels.add(describe(archive, slot, name, slot.description,
                            slot.authorName, hash, present));
                    }
                }
                else if (resource.getResourceType() == ResourceType.LEVEL)
                    levels.add(describe(archive, null, null, null, null, rootHash, true));
            }
            catch (Exception ex)
            {
                // Fall through to scanning the entries below.
            }
        }

        if (levels.isEmpty())
        {
            for (Fat entry : archive)
            {
                byte[] bytes = archive.extract(entry);
                if (bytes != null && bytes.length > 3 && bytes[0] == 'L' && bytes[1] == 'V' && bytes[2] == 'L')
                    levels.add(describe(archive, null, null, null, null, entry.getSHA1(), true));
            }
        }
        return levels;
    }

    private static Level describe(SaveArchive archive, Slot slot, String name, String description,
                                  String author, SHA1 hash, boolean present)
    {
        int dependencies = 0, size = 0;
        if (present)
        {
            byte[] bytes = archive.extract(hash);
            size = bytes.length;
            dependencies = dependencies(archive, hash).size();
        }
        if (name == null) name = "Untitled level (" + hash.toString().substring(0, 8) + ")";
        Level level = new Level(slot, name, description == null ? "" : description,
            author == null ? "" : author, hash, present, dependencies, size);
        if (present)
        {
            for (SHA1 chunk : chunks(archive.extract(hash)))
            {
                level.chunks.add(chunk);
                if (!archive.exists(chunk)) level.missingChunks.add(chunk);
            }
        }
        return level;
    }

    /** Streaming chunks a level lists (PWorld > streamingManager > levelData > chunkFileList), in order. */
    public static List<SHA1> chunks(byte[] levelBytes)
    {
        List<SHA1> out = new ArrayList<>();
        try
        {
            RLevel level = new SerializedResource(levelBytes).loadResource(RLevel.class);
            PWorld world = level.worldThing == null ? null : level.worldThing.getPart(Part.WORLD);
            if (world == null || world.streamingManager == null || world.streamingManager.levelData == null)
                return out;
            for (LevelData data : world.streamingManager.levelData)
            {
                if (data == null || data.chunkFileList == null) continue;
                for (ChunkFile file : data.chunkFileList)
                    if (file != null && file.chunkHash != null && !file.chunkHash.equals(SHA1.EMPTY)
                        && !out.contains(file.chunkHash))
                        out.add(file.chunkHash);
            }
        }
        catch (Exception ex) { /* not a level the library can read: no chunks listed */ }
        return out;
    }

    /** Hashes of the resources in the backup that the resource {@code hash} uses (not itself). */
    public static HashSet<SHA1> dependencies(SaveArchive archive, SHA1 hash)
    {
        HashSet<SHA1> set = new HashSet<>();
        byte[] bytes = archive.extract(hash);
        if (bytes != null)
        {
            try { archive.getFilterList(bytes, set); }
            catch (Exception ex) { /* a resource that can't be read just has no listed dependencies */ }
        }
        set.remove(hash);
        return set;
    }

    // ---------------------------------------------------------------------------------------------
    // Extracting

    /**
     * Writes the level to {@code folder}.
     *
     * @param dependencies also write everything the level uses (textures, plans, chunks...) to a
     *                     "NAME dependencies" folder and bundle level + dependencies into NAME.farc
     * @param json         also export the level as JSON (NAME.json), the same way Export > JSON does
     * @param farc         write NAME.farc (level + dependencies when requested) so the Toolkit can load it
     */
    public static Result extract(Backup backup, Level level, File folder, boolean dependencies,
                                 boolean json, boolean farc, ProgressTask.Progress progress)
        throws IOException
    {
        if (!level.present)
            throw new IOException("The backup doesn't contain the level resource for this slot.");
        if (!folder.isDirectory() && !folder.mkdirs())
            throw new IOException("Couldn't create " + folder.getAbsolutePath());

        Result result = new Result();
        String name = level.fileName();

        byte[] levelBytes = backup.archive.extract(level.hash);
        HashSet<SHA1> deps = dependencies || farc ? dependencies(backup.archive, level.hash) : new HashSet<>();
        SHA1[] sorted = deps.stream().sorted(Comparator.comparing(SHA1::toString)).toArray(SHA1[]::new);

        int total = 1 + (dependencies ? sorted.length : 0) + (json ? 2 + level.chunks.size() : 0) + (farc ? 1 : 0);
        int step = 0;

        if (progress != null) progress.item(step++, total, "Writing " + name + ".bin");
        result.levelFile = new File(folder, name + ".bin");
        if (!FileIO.write(levelBytes, result.levelFile.getAbsolutePath()))
            throw new IOException("Couldn't write " + result.levelFile.getAbsolutePath());

        if (dependencies)
        {
            result.dependencyFolder = new File(folder, name + " dependencies");
            for (SHA1 sha1 : sorted)
            {
                if (progress != null)
                {
                    progress.throwIfCancelled();
                    progress.item(step, total, "Writing dependency " + (step) + " of " + sorted.length);
                }
                step++;
                byte[] bytes = backup.archive.extract(sha1);
                if (bytes == null) continue;
                File out = new File(result.dependencyFolder, sha1 + extension(bytes));
                if (!FileIO.write(bytes, out.getAbsolutePath()))
                    throw new IOException("Couldn't write " + out.getAbsolutePath());
                result.dependencies++;
            }
            if (sorted.length == 0) result.dependencyFolder = null;
        }

        if (json)
        {
            if (progress != null) progress.item(step, total, "Exporting JSON");
            step++;
            RLevel rlevel = null;
            cwlib.types.data.Revision revision = null;
            try
            {
                result.jsonFile = new File(folder, name + ".json");
                SerializedResource resource = new SerializedResource(levelBytes);
                revision = resource.getRevision();
                WrappedResource wrapper = new WrappedResource(resource);
                if (wrapper.resource instanceof RLevel rl && rl.worldThing != null)
                {
                    rlevel = rl;
                    PWorld world = rl.worldThing.getPart(Part.WORLD);
                    if (world != null) result.things = world.things.size();
                }
                if (!FileIO.write(wrapper.toJSON(), result.jsonFile.getAbsolutePath()))
                    throw new IOException("write failed");
            }
            catch (Exception ex)
            {
                result.jsonFile = null;
                result.notes.add("JSON export failed: " + ex);
            }

            // Streaming chunks: one JSON each, then everything together.
            List<Map<String, Object>> merged = new ArrayList<>();
            for (int i = 0; i < level.chunks.size(); ++i)
            {
                SHA1 chunkHash = level.chunks.get(i);
                if (progress != null)
                {
                    progress.throwIfCancelled();
                    progress.item(step, total, "Reading chunk " + (i + 1) + " of " + level.chunks.size());
                }
                step++;
                ChunkInfo info = new ChunkInfo();
                info.hash = chunkHash;
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("chunkHash", chunkHash.toString());
                byte[] chunkBytes = backup.archive.extract(chunkHash);
                info.present = chunkBytes != null;
                entry.put("present", info.present);
                if (chunkBytes != null)
                {
                    try
                    {
                        WrappedResource wrapper = new WrappedResource(new SerializedResource(chunkBytes));
                        RStreamingChunk chunk = (RStreamingChunk) wrapper.resource;
                        info.objects = chunk.objects.size();
                        info.things = chunk.getThingCount();
                        info.failedObjects = chunk.getFailedObjectCount();
                        for (var object : chunk.objects)
                            if (object.parseError != null) info.errors.add(object.index + ": " + object.parseError);
                        info.jsonFile = new File(folder, name + " chunk " + (i + 1) + ".json");
                        if (!FileIO.write(wrapper.toJSON(), info.jsonFile.getAbsolutePath()))
                            throw new IOException("write failed");
                        result.chunkThings += info.things;
                        entry.put("objects", info.objects);
                        entry.put("things", info.things);
                        entry.put("failedObjects", info.failedObjects);
                        entry.put("chunk", chunk);
                    }
                    catch (Exception ex)
                    {
                        info.jsonFile = null;
                        entry.put("error", ex.toString());
                        result.notes.add("Chunk " + (i + 1) + " (" + chunkHash + ") couldn't be read: " + ex);
                    }
                }
                result.chunks.add(info);
                merged.add(entry);
            }

            if (progress != null) progress.item(step, total, "Writing all objects");
            step++;
            try
            {
                List<String> missing = new ArrayList<>();
                for (SHA1 sha1 : level.missingChunks) missing.add(sha1.toString());
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("worldThings", Math.max(result.things, 0));
                summary.put("chunks", level.chunks.size());
                summary.put("chunksInBackup", level.chunks.size() - level.missingChunks.size());
                summary.put("chunksMissing", level.missingChunks.size());
                summary.put("chunkThings", result.chunkThings);
                summary.put("totalThings", Math.max(result.things, 0) + result.chunkThings);
                int failed = 0;
                for (ChunkInfo info : result.chunks) failed += info.failedObjects;
                summary.put("chunkObjectsThatFailedToRead", failed);

                Map<String, Object> all = new LinkedHashMap<>();
                all.put("level", level.name);
                all.put("levelHash", level.hash.toString());
                all.put("revision", revision == null ? null : revision.getHead());
                all.put("summary", summary);
                all.put("missingChunks", missing);
                PWorld world = rlevel == null ? null : rlevel.worldThing.getPart(Part.WORLD);
                all.put("worldThings", world == null ? new ArrayList<>() : world.things);
                all.put("chunks", merged);
                result.allObjectsFile = new File(folder, name + " (all objects).json");
                String text = revision == null ? GsonUtils.toJSON(all) : GsonUtils.toJSON(all, revision);
                if (!FileIO.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    result.allObjectsFile.getAbsolutePath()))
                    throw new IOException("write failed");
            }
            catch (Exception ex)
            {
                result.allObjectsFile = null;
                result.notes.add("All-objects JSON failed: " + ex);
            }
            if (!level.missingChunks.isEmpty())
                result.notes.add(level.missingChunks.size() + " chunk" + (level.missingChunks.size() == 1 ? " isn't" : "s aren't") +
                                 " in the backup: " + String.join(", ", level.missingChunks.stream().map(SHA1::toString).toList()));
        }

        if (farc)
        {
            if (progress != null) progress.item(step, total, "Writing " + name + ".farc");
            result.archiveFile = new File(folder, name + ".farc");
            Files.deleteIfExists(result.archiveFile.toPath());
            FileIO.write(new byte[] { 0, 0, 0, 0, 0x46, 0x41, 0x52, 0x43 },
                result.archiveFile.getAbsolutePath());
            FileArchive out = new FileArchive(result.archiveFile);
            out.add(levelBytes);
            if (dependencies)
                for (SHA1 sha1 : sorted)
                {
                    byte[] bytes = backup.archive.extract(sha1);
                    if (bytes != null) out.add(bytes);
                }
            if (!out.save())
                throw new IOException("Couldn't write " + result.archiveFile.getAbsolutePath());
        }

        if (progress != null) progress.item(total, total, "Done");
        return result;
    }

    /** File extension for a resource, from its 3-letter header (".bin" for levels, ".plan"...). */
    static String extension(byte[] bytes)
    {
        if (bytes.length > 3)
        {
            ResourceType type = ResourceType.fromMagic(new String(bytes, 0, 3,
                java.nio.charset.StandardCharsets.ISO_8859_1));
            if (type != ResourceType.INVALID && type.getExtension() != null) return type.getExtension();
        }
        return ".bin";
    }

    /** Command line: LevelBackup backup [outFolder]: lists the levels and extracts the first (+ JSON). */
    public static void main(String[] args) throws Exception
    {
        if (args.length < 1)
        {
            System.out.println("usage: toolkit.functions.LevelBackup <backup file or folder> [output folder]");
            return;
        }
        Backup backup = open(new File(args[0]));
        System.out.println(backup.layout + ", " + backup.levels.size() + " level(s)");
        for (Level level : backup.levels)
            System.out.println("  " + level.name + " by " + level.author + " (" + level.hash + ", " +
                               level.dependencyCount + " resources, chunks: " + level.chunkSummary() + ")");
        if (args.length > 1 && !backup.levels.isEmpty())
        {
            Result result = extract(backup, backup.levels.get(0), new File(args[1]), true, true, false, null);
            System.out.println("wrote " + result.levelFile + ", " + result.jsonFile + ", " +
                               result.dependencies + " dependencies; world things " + result.things);
            for (ChunkInfo info : result.chunks)
                System.out.println("  chunk " + info.hash + (info.present ? ": " + info.objects + " objects, " +
                    info.things + " things, " + info.failedObjects + " objects failed -> " + info.jsonFile : ": missing"));
            for (String note : result.notes) System.out.println("  note: " + note);
            System.out.println("all objects: " + result.allObjectsFile);
        }
    }
}
