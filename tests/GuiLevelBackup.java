import configurations.Config;
import cwlib.enums.CompressionFlags;
import cwlib.enums.ResourceType;
import cwlib.resources.RLevel;
import cwlib.resources.RSlotList;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.archives.FileArchive;
import cwlib.types.archives.SaveArchive;
import cwlib.types.data.NetworkPlayerID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.util.Crypto;
import cwlib.enums.Part;
import cwlib.enums.SerializationType;
import cwlib.resources.RPlan;
import cwlib.resources.RStreamingChunk;
import cwlib.structs.slot.Slot;
import cwlib.structs.streaming.ChunkFile;
import cwlib.structs.streaming.LevelData;
import cwlib.structs.streaming.StreamingChunkObject;
import cwlib.structs.streaming.StreamingManager;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PMetadata;
import cwlib.structs.things.parts.PPos;
import cwlib.structs.things.parts.PWorld;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceInfo;
import cwlib.types.data.WrappedResource;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Vector3f;
import toolkit.functions.LevelBackup;
import toolkit.windows.LevelBackupDialog;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;

/**
 * Test of Tools > Level Backup to Level File..., with a synthetic backup (no game or user files): a
 * FAR4 save archive (slot list -> level -> texture) encrypted like the game does it. Covers every layout
 * (one encrypted file, a file or a folder of 0x240000-byte fragments, already decrypted), a file that
 * isn't a backup, the written level / dependencies / .farc / JSON, the menu item and the dialog under xvfb.
 *   xvfb-run -a java -cp toolkit.jar tests/GuiLevelBackup.java [screenshot-dir]
 */
public class GuiLevelBackup
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static final Revision REVISION = new Revision(Revision.LBP1_FINAL_REVISION);

    /** A decrypted FAR4 save archive; {@code filler} bytes of unreadable data are listed as a dependency. */
    static byte[] archive(String name, int filler) throws Exception
    {
        byte[] texture = new byte[300];
        new Random(1).nextBytes(texture);
        SHA1 textureHash = SHA1.fromBuffer(texture);

        RLevel rlevel = new RLevel();
        NetworkPlayerID[] ids = rlevel.playerRecord.getPlayerIDs();
        for (int i = 0; i < ids.length; i++) ids[i] = new NetworkPlayerID();
        SerializedResource level = new SerializedResource(
            SerializedResource.compress(rlevel, REVISION, CompressionFlags.USE_NO_COMPRESSION));
        level.addDependency(new ResourceDescriptor(textureHash, ResourceType.TEXTURE), null);
        byte[] fillerBytes = null;
        if (filler > 0)
        {
            fillerBytes = new byte[filler];
            new Random(2).nextBytes(fillerBytes);
            level.addDependency(new ResourceDescriptor(SHA1.fromBuffer(fillerBytes), ResourceType.TEXTURE), null);
        }
        byte[] levelBytes = level.compress();
        SHA1 levelHash = SHA1.fromBuffer(levelBytes);

        Slot slot = new Slot();
        slot.name = name;
        slot.description = "A synthetic level for the test";
        slot.authorName = "tester";
        slot.root = new ResourceDescriptor(levelHash, ResourceType.LEVEL);
        byte[] slotList = SerializedResource.compress(new RSlotList(new Slot[] { slot }), REVISION,
            CompressionFlags.USE_NO_COMPRESSION);

        SaveArchive archive = new SaveArchive(new Revision(0x272, 0x4c44, 0x17), 4);
        archive.setLittleEndian(true);
        archive.setLocalUserID(0x1234);
        archive.add(texture);
        if (fillerBytes != null) archive.add(fillerBytes);
        archive.add(levelBytes);
        SHA1 root = archive.add(slotList);
        archive.getKey().setRootType(ResourceType.SLOT_LIST);
        archive.getKey().setRootHash(root);
        return archive.build(false);
    }

    /** Encrypts like the game: everything but the trailing FAR magic, in one piece. */
    static byte[] encryptWhole(byte[] archive)
    {
        byte[] encrypted = Crypto.XXTEA(Arrays.copyOf(archive, archive.length - 4), false);
        byte[] out = Arrays.copyOf(encrypted, encrypted.length + 4);
        System.arraycopy(archive, archive.length - 4, out, encrypted.length, 4);
        return out;
    }

    /** The archive split into encrypted fragments (the last one keeps the plain magic). */
    static byte[][] encryptFragments(byte[] archive)
    {
        byte[] body = Arrays.copyOf(archive, archive.length - 4);
        int count = (body.length + LevelBackup.FRAGMENT_SIZE - 1) / LevelBackup.FRAGMENT_SIZE;
        byte[][] out = new byte[count][];
        for (int i = 0; i < count; i++)
        {
            out[i] = Crypto.XXTEA(Arrays.copyOfRange(body, i * LevelBackup.FRAGMENT_SIZE,
                Math.min(body.length, (i + 1) * LevelBackup.FRAGMENT_SIZE)), false);
            if (i + 1 == count)
            {
                out[i] = Arrays.copyOf(out[i], out[i].length + 4);
                System.arraycopy(archive, archive.length - 4, out[i], out[i].length - 4, 4);
            }
        }
        return out;
    }

    static byte[] concat(byte[][] parts) throws Exception
    {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part);
        return out.toByteArray();
    }

    static void expectLevel(LevelBackup.Backup backup, String layout, String name, String what)
    {
        check(backup.layout.startsWith(layout), what + ": layout is '" + backup.layout + "'");
        check(backup.levels.size() == 1, what + ": one level");
        if (backup.levels.size() != 1) return;
        LevelBackup.Level level = backup.levels.get(0);
        check(name.equals(level.name), what + ": slot name '" + level.name + "'");
        check("tester".equals(level.author), what + ": slot author");
        check(level.description.startsWith("A synthetic"), what + ": slot description");
        check(level.present && level.dependencyCount >= 1, what + ": level resource present, " + level.dependencyCount + " dependencies");
    }


    static final Revision LBP3 = new Revision(0x021803f9);
    static final SHA1 MISSING_CHUNK = new SHA1("0123456789abcdef0123456789abcdef01234567");

    /** A synthetic streaming chunk: one object with two things, one whose embedded plan is broken. */
    static byte[] chunk() throws Exception
    {
        Thing a = new Thing(10);
        a.setPart(Part.POS, new PPos());
        Thing b = new Thing(11);
        b.setPart(Part.POS, new PPos());
        b.parent = a;
        byte[] plan = SerializedResource.compress(new RPlan(REVISION, CompressionFlags.USE_NO_COMPRESSION,
            new Thing[] { a, b }, new PMetadata()).build());

        RStreamingChunk chunk = new RStreamingChunk();
        StreamingChunkObject good = new StreamingChunkObject();
        good.index = 1;
        good.flags = 0x80;
        good.min = new Vector3f(1, 2, 3);
        good.max = new Vector3f(4, 5, 6);
        good.planData = plan;
        good.guids.add(new GUID(1234));
        good.hashes.add(SHA1.fromBuffer(new byte[] { 1 }));
        StreamingChunkObject bad = new StreamingChunkObject();
        bad.index = 2;
        bad.flags = 0x81;
        bad.min = new Vector3f();
        bad.max = new Vector3f();
        bad.planData = new byte[] { 'P', 'L', 'N', 'b', 0, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8 };
        chunk.objects.add(good);
        chunk.objects.add(bad);
        return SerializedResource.compress(chunk.build(LBP3, CompressionFlags.USE_NO_COMPRESSION));
    }

    /** A decrypted backup of a streamed LBP3 level that lists the synthetic chunk and one that's missing. */
    static byte[] streamedArchive(byte[] chunk) throws Exception
    {
        RLevel rlevel = new RLevel();
        NetworkPlayerID[] ids = rlevel.playerRecord.getPlayerIDs();
        for (int i = 0; i < ids.length; i++) ids[i] = new NetworkPlayerID();
        StreamingManager manager = new StreamingManager();
        LevelData data = new LevelData();
        for (SHA1 hash : new SHA1[] { MISSING_CHUNK, SHA1.fromBuffer(chunk) })
        {
            ChunkFile file = new ChunkFile();
            file.chunkHash = hash;
            data.chunkFileList.add(file);
        }
        manager.levelData = new LevelData[] { data };
        ((PWorld) rlevel.worldThing.getPart(Part.WORLD)).streamingManager = manager;
        byte[] levelBytes = SerializedResource.compress(rlevel, LBP3, CompressionFlags.USE_NO_COMPRESSION);

        Slot slot = new Slot();
        slot.name = "Streamed Level";
        slot.description = "A synthetic level for the test";
        slot.authorName = "tester";
        slot.root = new ResourceDescriptor(SHA1.fromBuffer(levelBytes), ResourceType.LEVEL);
        byte[] slotList = SerializedResource.compress(new RSlotList(new Slot[] { slot }), REVISION,
            CompressionFlags.USE_NO_COMPRESSION);

        SaveArchive archive = new SaveArchive(new Revision(0x272, 0x4c44, 0x17), 4);
        archive.setLittleEndian(true);
        archive.setLocalUserID(0x1234);
        archive.add(chunk);
        archive.add(levelBytes);
        SHA1 root = archive.add(slotList);
        archive.getKey().setRootType(ResourceType.SLOT_LIST);
        archive.getKey().setRootHash(root);
        return archive.build(false);
    }

    static void streamingChunks(File dir) throws Exception
    {
        byte[] chunkBytes = chunk();
        SerializedResource resource = new SerializedResource(chunkBytes);
        check(resource.getResourceType() == ResourceType.STREAMING_CHUNK, "synthetic chunk is a CHKb");
        check(ResourceType.STREAMING_CHUNK.getReadable() == RStreamingChunk.class
              && ResourceType.STREAMING_CHUNK.getCompressable() == null, "chunks are readable, not converted");
        RStreamingChunk chunk = resource.loadResource(RStreamingChunk.class);
        check(chunk.objects.size() == 2, "chunk has 2 objects");
        StreamingChunkObject good = chunk.objects.get(0), bad = chunk.objects.get(1);
        check(good.thingCount == 2 && good.things.length == 2 && good.parseError == null, "object 1: 2 things read");
        check(good.min.y == 2 && good.max.z == 6 && good.guids.size() == 1 && good.hashes.size() == 1, "object 1: bounds, GUIDs, hashes");
        check(bad.parseError != null && bad.things == null && bad.thingCount == -1, "object 2: broken plan reported: " + bad.parseError);
        check(chunk.getThingCount() == 2 && chunk.getFailedObjectCount() == 1, "chunk totals");
        byte[] rebuilt = SerializedResource.compress(chunk.build(resource.getRevision(), resource.getCompressionFlags()));
        check(Arrays.equals(new SerializedResource(rebuilt).getStream().getBuffer(), resource.getStream().getBuffer()), "chunk writes back byte for byte");

        ResourceInfo info = new ResourceInfo("synthetic.chk", chunkBytes);
        check(info.getResource() instanceof RStreamingChunk && info.getMethod() == SerializationType.BINARY,
            "the asset browser loads chunks, so right-click > Export > JSON is offered");
        String chunkJson = new String(new WrappedResource(resource).toJSON(), java.nio.charset.StandardCharsets.UTF_8);
        JsonObject parsed = JsonParser.parseString(chunkJson).getAsJsonObject();
        JsonArray objects = parsed.getAsJsonObject("resource").getAsJsonArray("objects");
        check("STREAMING_CHUNK".equals(parsed.get("type").getAsString()) && objects.size() == 2, "chunk JSON has the objects");
        check(objects.get(0).getAsJsonObject().getAsJsonArray("things").size() == 2
              && objects.get(0).getAsJsonObject().getAsJsonArray("things").get(0).getAsJsonObject().has("PPos"), "chunk JSON has the things and their parts");
        check(!chunkJson.contains("planData"), "chunk JSON leaves out the raw plan bytes");

        File backupFile = new File(dir, "streamed.bin");
        Files.write(backupFile.toPath(), encryptWhole(streamedArchive(chunkBytes)));
        LevelBackup.Backup backup = LevelBackup.open(backupFile);
        LevelBackup.Level level = backup.levels.get(0);
        check(level.chunks.size() == 2 && level.missingChunks.size() == 1 && level.missingChunks.get(0).equals(MISSING_CHUNK),
            "the level lists 2 chunks, 1 missing");
        check("1 of 2 (1 missing)".equals(level.chunkSummary()), "chunk summary: " + level.chunkSummary());

        File out = new File(dir, "streamed-out");
        LevelBackup.Result result = LevelBackup.extract(backup, level, out, true, true, false, null);
        check(result.chunks.size() == 2 && !result.chunks.get(0).present && result.chunks.get(1).present, "chunk results in level order");
        LevelBackup.ChunkInfo present = result.chunks.get(1);
        check(present.objects == 2 && present.things == 2 && present.failedObjects == 1 && present.errors.size() == 1, "chunk stats: 2 objects, 2 things, 1 failed");
        check(present.jsonFile != null && present.jsonFile.getName().equals("Streamed Level chunk 2.json") && present.jsonFile.length() > 0, "chunk JSON next to the level JSON");
        check(result.allObjectsFile != null && result.allObjectsFile.getName().equals("Streamed Level (all objects).json"), "all-objects JSON written");
        JsonObject all = JsonParser.parseString(Files.readString(result.allObjectsFile.toPath())).getAsJsonObject();
        JsonObject summary = all.getAsJsonObject("summary");
        check(summary.get("totalThings").getAsInt() == 1 + 2 && summary.get("chunksMissing").getAsInt() == 1
              && summary.get("chunkObjectsThatFailedToRead").getAsInt() == 1, "all-objects summary: " + summary);
        check(all.getAsJsonArray("missingChunks").size() == 1 && all.getAsJsonArray("missingChunks").get(0).getAsString().equals(MISSING_CHUNK.toString()), "all-objects lists the missing chunk");
        check(all.getAsJsonArray("worldThings").size() == 1, "all-objects has the world things");
        JsonArray chunks = all.getAsJsonArray("chunks");
        check(chunks.size() == 2 && !chunks.get(0).getAsJsonObject().get("present").getAsBoolean()
              && chunks.get(1).getAsJsonObject().getAsJsonObject("chunk").getAsJsonArray("objects").size() == 2, "all-objects has every chunk, present or not");
        check(result.notes.stream().anyMatch(n -> n.contains(MISSING_CHUNK.toString())), "the result notes the missing chunk");
        streamedBackup = backupFile;
    }

    static File streamedBackup;

    public static void main(String[] args)
    {
        try { run(args); }
        catch (Throwable ex)
        {
            ex.printStackTrace(OUT);
            OUT.println("FAIL exception: " + ex);
            System.exit(1);
        }
        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static void run(String[] args) throws Exception
    {
        File shots = args.length > 0 ? new File(args[0]) : null;
        if (shots != null) shots.mkdirs();
        File dir = Files.createTempDirectory("levelbackup").toFile();

        // --- layouts
        byte[] small = archive("Synthetic Level", 0);
        File one = new File(dir, "backup.bin");
        Files.write(one.toPath(), encryptWhole(small));
        expectLevel(LevelBackup.open(one), "Encrypted level backup", "Synthetic Level", "one encrypted file");

        File plain = new File(dir, "decrypted.far");
        Files.write(plain.toPath(), small);
        expectLevel(LevelBackup.open(plain), "Decrypted", "Synthetic Level", "decrypted archive");

        byte[] big = archive("Big Level", 3_000_000);
        File bigOne = new File(dir, "big-one.bin");
        Files.write(bigOne.toPath(), encryptWhole(big));
        expectLevel(LevelBackup.open(bigOne), "Encrypted level backup", "Big Level", "one big encrypted file");

        byte[][] fragments = encryptFragments(big);
        check(fragments.length == 2, "the big archive splits into 2 fragments (" + fragments.length + ")");
        File joined = new File(dir, "joined.bin");
        Files.write(joined.toPath(), concat(fragments));
        expectLevel(LevelBackup.open(joined), "Encrypted level backup, 2 fragments in one file", "Big Level",
            "fragments in one file");

        File folder = new File(dir, "BACKUP0000");
        folder.mkdirs();
        for (int i = 0; i < fragments.length; i++) Files.write(new File(folder, String.valueOf(i)).toPath(), fragments[i]);
        Files.write(new File(folder, "PARAM.SFO").toPath(), new byte[] { 1, 2, 3 });
        expectLevel(LevelBackup.open(folder), "Encrypted level backup, 2 fragment files", "Big Level", "folder of fragments");

        File garbage = new File(dir, "garbage.bin");
        byte[] junk = new byte[5000];
        new Random(3).nextBytes(junk);
        System.arraycopy("FAR4".getBytes(), 0, junk, junk.length - 4, 4);
        Files.write(garbage.toPath(), junk);
        try { LevelBackup.open(garbage); check(false, "a file that isn't a backup is rejected"); }
        catch (java.io.IOException ex) { check(ex.getMessage().contains("level backup"), "a file that isn't a backup is rejected: " + ex.getMessage().substring(0, 40)); }
        File text = new File(dir, "notes.txt");
        Files.writeString(text.toPath(), "hello");
        try { LevelBackup.open(text); check(false, "a text file is rejected"); }
        catch (java.io.IOException ex) { check(true, "a text file is rejected"); }

        // --- extraction
        LevelBackup.Backup backup = LevelBackup.open(one);
        File out = new File(dir, "out");
        LevelBackup.Level level = backup.levels.get(0);
        LevelBackup.Result result = LevelBackup.extract(backup, level, out, true, true, true, null);
        check(result.levelFile.getName().equals("Synthetic Level.bin") && result.levelFile.length() > 0, "level .bin written");
        check(SHA1.fromBuffer(Files.readAllBytes(result.levelFile.toPath())).equals(level.hash), "the .bin is the level resource byte for byte");
        check(new SerializedResource(Files.readAllBytes(result.levelFile.toPath())).getResourceType() == ResourceType.LEVEL, "the .bin is a level");
        check(result.dependencies == 1 && result.dependencyFolder != null && result.dependencyFolder.list().length == 1, "dependency written");
        String json = Files.readString(result.jsonFile.toPath());
        check(json.contains("\"type\": \"LEVEL\"") && json.trim().startsWith("{") && json.trim().endsWith("}"), "JSON written, " + json.length() + " chars");
        check(result.things == 1, "the world has 1 thing (" + result.things + ")");
        FileArchive farc = new FileArchive(result.archiveFile);
        check(farc.getEntryCount() == 2 && farc.exists(level.hash), ".farc holds the level and its dependency (" + farc.getEntryCount() + ")");

        LevelBackup.Result bare = LevelBackup.extract(backup, level, new File(dir, "bare"), false, false, false, null);
        check(bare.jsonFile == null && bare.archiveFile == null && bare.dependencyFolder == null && bare.levelFile.exists(), "options off: only the .bin");

        // --- streaming chunks
        streamingChunks(dir);

        // --- GUI
        Config.path = Files.createTempDirectory("levelbackupcfg").resolve("config.json");
        Config.initialize();
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        JMenuItem[] item = { null };
        EventQueue.invokeAndWait(() ->
        {
            for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
            {
                JMenu menu = tk.getJMenuBar().getMenu(i);
                if (menu == null || !"Tools".equals(menu.getText())) continue;
                for (Component c : menu.getMenuComponents())
                    if (c instanceof JMenuItem m && "levelBackupToLevel".equals(m.getName())) item[0] = m;
            }
        });
        check(item[0] != null, "Tools > Level Backup to Level File... exists");
        check(item[0] != null && item[0].getToolTipText() != null && !item[0].getToolTipText().isBlank(), "the menu item has a tooltip");
        if (item[0] != null) check(item[0].getText().equals("Level Backup to Level File..."), "menu text");

        LevelBackupDialog[] dialog = { null };
        EventQueue.invokeAndWait(() ->
        {
            dialog[0] = new LevelBackupDialog(tk);
            dialog[0].quiet = true;
            dialog[0].setVisible(true);
        });
        LevelBackupDialog d = dialog[0];
        check(!d.table.isEnabled() || d.table.getRowCount() == 0, "dialog starts empty");

        EventQueue.invokeAndWait(() -> d.loadBackup(one));
        check(d.table.getRowCount() == 1 && "Synthetic Level".equals(d.table.getValueAt(0, 0)), "dialog lists the level");
        check(d.table.getSelectedRow() == 0, "the level is selected");
        check(d.outputField.getText().endsWith("backup.bin level"), "output folder defaults next to the backup: " + d.outputField.getText());
        check(!d.status.getText().isBlank(), "status: " + d.status.getText());
        boolean tooltips = true;
        for (JComponent c : new JComponent[] { d.backupField, d.outputField, d.dependencies, d.json, d.open, d.table })
            if (c.getToolTipText() == null || c.getToolTipText().isBlank()) { tooltips = false; OUT.println("  no tooltip: " + c.getName()); }
        check(tooltips, "the dialog's controls have tooltips");

        File guiOut = new File(dir, "gui-out");
        EventQueue.invokeAndWait(() -> d.outputField.setText(guiOut.getAbsolutePath()));
        int archivesBefore = ResourceSystem.getArchives().size();
        EventQueue.invokeAndWait(() -> d.convert());
        LevelBackup.Result r = d.lastResult();
        check(r != null && r.levelFile.exists() && r.jsonFile != null && r.jsonFile.exists(), "Convert writes the level and its JSON (JSON is on by default)");
        check(ResourceSystem.getArchives().size() == archivesBefore + 1, "the level is opened in Toolkit as an archive");
        check(d.lastMessage.contains("Synthetic Level.bin") && d.lastMessage.contains("1 thing in the world"), "summary: " + d.lastMessage.replace('\n', ' '));

        EventQueue.invokeAndWait(() -> d.loadBackup(streamedBackup));
        check("1 of 2 (1 missing)".equals(d.table.getValueAt(0, 3)), "dialog Chunks column: " + d.table.getValueAt(0, 3));
        check(d.status.getText().contains("missing"), "dialog status mentions the missing chunk: " + d.status.getText());
        File streamedOut = new File(dir, "gui-streamed");
        EventQueue.invokeAndWait(() -> { d.outputField.setText(streamedOut.getAbsolutePath()); d.open.setSelected(false); });
        EventQueue.invokeAndWait(() -> d.convert());
        check(d.lastMessage.contains("2 things in 2 objects") && d.lastMessage.contains("missing from the backup")
              && d.lastMessage.contains("(all objects).json"), "summary lists chunk things and the missing chunk");
        if (shots != null) shot(d, new File(shots, "level-backup.png"));

        EventQueue.invokeAndWait(() -> d.loadBackup(garbage));
        check(d.table.getRowCount() == 0 && !d.convert.isEnabled(), "a bad backup leaves the list empty and Convert disabled");
        check(d.lastMessage.contains("level backup"), "and says why");

        EventQueue.invokeAndWait(() -> { d.dispose(); tk.dispose(); });
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(500);
        Rectangle[] r = { null };
        EventQueue.invokeAndWait(() -> r[0] = window.getBounds());
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", file);
        OUT.println("  screenshot " + file);
    }
}
