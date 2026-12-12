import cwlib.singleton.ResourceSystem;
import cwlib.types.archives.FileArchive;
import cwlib.types.data.GUID;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import toolkit.templates.TemplateBases;
import toolkit.templates.TemplateCatalog;

import java.io.File;
import java.nio.file.*;
import java.util.*;

/**
 * Retail template bases are built at run time from the user's game data. This checks the build
 * against the old bundled bases (kept OUTSIDE the repo as fixtures):
 * <pre>
 * TOOLKIT_ATBR_FIXTURES=/workspace/template-fixtures java -cp toolkit.jar tests/TemplateBasesFromGameData.java
 * </pre>
 * With TOOLKIT_ATBR_GAME_MAP and TOOLKIT_ATBR_GAME_FARC (comma-separated) it uses real game data;
 * otherwise it makes a stand-in blurayguids.map + data.farc holding exactly the fixtures' rows
 * (the same GUIDs, paths and bytes the game files have). Without fixtures it prints SKIP.
 */
public class TemplateBasesFromGameData
{
    static int failures = 0;

    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        String fixtures = args.length > 0 ? args[0] : System.getenv("TOOLKIT_ATBR_FIXTURES");
        if (fixtures == null || !new File(fixtures).isDirectory())
        {
            System.out.println("SKIP: set TOOLKIT_ATBR_FIXTURES to a folder with the old bases (sandwich-object.mod, " +
                               "screw-decoration.mod, sticker-egg.mod)");
            return;
        }
        Path work = Files.createTempDirectory("bases-test");
        System.setProperty(TemplateBases.PROPERTY, work.resolve("bases").toString());
        TemplateCatalog catalog = TemplateCatalog.load();
        check(catalog.retailBases.size() == 5, "templates.json lists 5 retail bases");

        // 1. Without game data: a clear message, no crash.
        ResourceSystem.reset();
        try
        {
            catalog.model("decoration").baseFile();
            check(false, "missing base is reported");
        }
        catch (TemplateBases.MissingBaseException ex)
        {
            check(ex.getMessage().contains("Load your game data") && ex.getMessage().contains("FileDB (.MAP)"),
                "no game data: MissingBaseException tells the user to load their game files");
        }

        // 2. Game data: real, or a stand-in made of the fixtures' rows.
        String realMap = System.getenv("TOOLKIT_ATBR_GAME_MAP"), realFarc = System.getenv("TOOLKIT_ATBR_GAME_FARC");
        List<File> maps = new ArrayList<>(), farcs = new ArrayList<>();
        if (realMap != null && realFarc != null)
        {
            maps.add(new File(realMap));
            for (String f : realFarc.split(",")) farcs.add(new File(f));
            System.out.println("Using real game data: " + maps + " " + farcs);
        }
        else
        {
            FileDB map = new FileDB(0x01480100);
            File farcFile = work.resolve("data.farc").toFile();
            Files.write(farcFile.toPath(), new byte[] { 0, 0, 0, 0, 0x46, 0x41, 0x52, 0x43 });
            FileArchive farc = new FileArchive(farcFile);
            // The fixtures are hashinated exports: references by hash, rows with the game's GUIDs
            // and paths. Turning each hash reference back into the row's GUID gives the game's form.
            Map<cwlib.types.data.SHA1, GUID> guids = new HashMap<>();
            for (File fixture : fixtureFiles(fixtures))
                for (FileDBRow row : new Mod(fixture)) guids.put(row.getSHA1(), row.getGUID());
            for (File fixture : fixtureFiles(fixtures))
            {
                Mod mod = new Mod(fixture);
                for (FileDBRow row : mod)
                {
                    if (map.get(row.getGUID()) != null) continue;
                    byte[] data = gameForm(mod.extract(row.getSHA1()), guids);
                    FileDBRow added = map.newFileDBRow(row.getPath(), row.getGUID());
                    added.setDetails(data);
                    farc.add(data);
                }
            }
            // Decoys: unrelated game rows the build must not pick up.
            byte[] decoy = "decoy resource".getBytes();
            map.newFileDBRow("gamedata/decoy/unrelated.plan", new GUID(999999)).setDetails(decoy);
            farc.add(decoy);
            File mapFile = work.resolve("blurayguids.map").toFile();
            map.save(mapFile);
            farc.save();
            maps.add(mapFile);
            farcs.add(farcFile);
            System.out.println("Using a stand-in blurayguids.map + data.farc made from the fixtures' rows");
        }
        executables.BuildTemplateBases.loadGameData(maps, farcs);
        List<String> log = TemplateBases.buildAll(catalog);
        log.forEach(line -> System.out.println("  " + line));

        // 3. Each built base vs. the old bundled one.
        for (TemplateBases.Spec spec : catalog.retailBases)
        {
            File fixture = new File(fixtures, spec.file), built = TemplateBases.find(spec);
            if (!fixture.isFile()) { System.out.println("SKIP " + spec.file + " (no fixture)"); continue; }
            check(built != null, spec.file + " built into the cache");
            if (built == null) continue;
            Mod a = new Mod(fixture), b = new Mod(built);
            List<String> rowsA = rows(a), rowsB = rows(b);
            check(new TreeSet<>(rowsA).equals(new TreeSet<>(rowsB)), spec.file + ": same rows (GUID, path, SHA1, size) - " +
                rowsA.size() + (rowsA.equals(rowsB) ? ", same order" : ", map order differs (new: sorted by GUID, as Mod.save writes)"));
            boolean data = true;
            for (FileDBRow row : a) data &= Arrays.equals(a.extract(row.getSHA1()), b.extract(row.getSHA1()));
            check(data, spec.file + ": every resource byte-identical");
            check(Objects.equals(a.getConfig().title, b.getConfig().title) && Objects.equals(a.getConfig().author, b.getConfig().author),
                spec.file + ": config title/author \"" + b.getConfig().title + "\" / \"" + b.getConfig().author + "\"");
            byte[] farcA = entry(fixture, "data.farc"), farcB = entry(built, "data.farc");
            var archiveA = new cwlib.types.archives.SaveArchive(farcA);
            var archiveB = new cwlib.types.archives.SaveArchive(farcB);
            boolean same = archiveA.getEntryCount() == archiveB.getEntryCount();
            for (var fat : archiveA) same &= Arrays.equals(archiveA.extract(fat.getSHA1()), archiveB.extract(fat.getSHA1()));
            check(same, spec.file + ": data.farc holds the same resources; byte-identical file: " + Arrays.equals(farcA, farcB) +
                (Arrays.equals(farcA, farcB) ? "" : " (old archive was written by another tool: save-key revision/user ID " +
                 "and hashinate differ)"));
            byte[] mapA = entry(fixture, "data.map"), mapB = entry(built, "data.map");
            System.out.println("     data.map byte-identical: " + Arrays.equals(mapA, mapB) + " (it carries export timestamps)");
        }
        System.out.println(failures == 0 ? "TEMPLATE BASES PASSED" : "FAILURES: " + failures);
        if (failures != 0) System.exit(1);
    }

    static byte[] gameForm(byte[] data, Map<cwlib.types.data.SHA1, GUID> guids)
    {
        if (data.length < 4 || data[3] != 'b') return data;
        cwlib.types.SerializedResource resource;
        try { resource = new cwlib.types.SerializedResource(data); }
        catch (Exception ex) { return data; }
        boolean changed = false;
        for (cwlib.types.data.ResourceDescriptor dependency : resource.getDependencies())
        {
            if (dependency == null || !dependency.isHash() || !guids.containsKey(dependency.getSHA1())) continue;
            resource.replaceDependency(dependency, new cwlib.types.data.ResourceDescriptor(guids.get(dependency.getSHA1()),
                dependency.getType()));
            changed = true;
        }
        return changed ? resource.compress(resource.getStream().getBuffer()) : data;
    }

    static List<File> fixtureFiles(String folder)
    {
        List<File> files = new ArrayList<>();
        for (String name : new String[] { "screw-decoration.mod", "sandwich-object.mod", "sticker-egg.mod" })
            if (new File(folder, name).isFile()) files.add(new File(folder, name));
        return files;
    }

    static List<String> rows(Mod mod)
    {
        List<String> rows = new ArrayList<>();
        for (FileDBRow row : mod) rows.add("g" + row.getGUID().getValue() + " " + row.getPath() + " " + row.getSHA1() + " " + row.getSize());
        return rows;
    }

    static boolean onlyTimestamps(Mod a, Mod b)
    {
        return rows(a).equals(rows(b));
    }

    static byte[] entry(File zip, String name) throws Exception
    {
        try (var z = new java.util.zip.ZipFile(zip)) { return z.getInputStream(z.getEntry(name)).readAllBytes(); }
    }
}
