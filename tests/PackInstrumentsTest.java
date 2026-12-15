import cwlib.enums.InventoryObjectType;
import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.io.imports.TextureEncoder;
import cwlib.io.serializer.SerializationData;
import cwlib.resources.RPlan;
import cwlib.resources.RTranslationTable;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PStickers;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.GameFiles;
import cwlib.types.mods.GamePlanPack;
import cwlib.types.mods.HashFolderExport;
import cwlib.types.mods.Mod;
import cwlib.types.mods.ModInventory;
import cwlib.types.mods.ModPlatform;
import cwlib.util.Resources;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Verifies the instrument packer (cwlib GameFiles + GamePlanPack, executables.PackInstruments) on a
 * synthetic game: a real .map and two real .farc archives plus one loose file, instrument plans
 * with shared, hash-only, missing and excluded dependencies, a language table, then the written
 * mod is reopened and checked. No retail game files are needed.
 *
 *   java -cp toolkit.jar tests/PackInstrumentsTest.java [--fixture some.mod ...]
 *
 * --fixture packs every plan of a real .mod (treated as a game) and checks the same things.
 */
public class PackInstrumentsTest
{
    static int failures = 0;
    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static final Revision REV = new Revision(0x1a003f9);
    static final byte COMPRESSION = 7;

    static byte[] texture(int shade) throws Exception
    {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; ++y)
            for (int x = 0; x < 16; ++x)
                image.setRGB(x, y, 0xFF000000 | (shade * 40 + x * 3) << 16 | (y * 9) << 8 | shade);
        return TextureEncoder.encode(image, TextureEncoder.FLAG_PS4, 16, true).data();
    }

    /** A sticker-style plan that names tag, with extra dependencies written into its table. */
    static byte[] plan(String tag, ResourceDescriptor texture, ResourceDescriptor... extra)
    {
        Thing thing = new Thing(1);
        thing.setPart(Part.STICKERS, new PStickers(texture));
        InventoryItemDetails details = new InventoryItemDetails();
        details.type = EnumSet.of(InventoryObjectType.STICKER);
        details.icon = texture;
        details.titleKey = RTranslationTable.makeLamsKeyID(tag + "_NAME");
        details.descriptionKey = RTranslationTable.makeLamsKeyID(tag + "_DESC");
        RPlan plan = new RPlan(REV, COMPRESSION, thing, details);
        byte[] data = SerializedResource.compress(plan.build());
        if (extra.length == 0) return data;
        SerializedResource parsed = new SerializedResource(data);
        List<ResourceDescriptor> deps = new ArrayList<>(Arrays.asList(parsed.getDependencies()));
        deps.addAll(Arrays.asList(extra));
        return SerializedResource.compress(new SerializationData(plan.build(REV, COMPRESSION).getBuffer(), REV,
            COMPRESSION, ResourceType.PLAN, SerializationType.BINARY, deps.toArray(ResourceDescriptor[]::new)));
    }

    static byte[] unhex(String hex)
    {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; ++i) out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    /** A real FARC: the data, the 0x1c byte fat rows (hash, offset, size), the row count and "FARC". */
    static void writeFarc(File file, List<byte[]> blobs) throws Exception
    {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        ByteArrayOutputStream fat = new ByteArrayOutputStream();
        DataOutputStream fatOut = new DataOutputStream(fat);
        for (byte[] blob : blobs)
        {
            fatOut.write(unhex(SHA1.fromBuffer(blob).toString()));
            fatOut.writeInt(body.size());
            fatOut.writeInt(blob.length);
            body.write(blob);
        }
        DataOutputStream out = new DataOutputStream(Files.newOutputStream(file.toPath()));
        out.write(body.toByteArray());
        out.write(fat.toByteArray());
        out.writeInt(blobs.size());
        out.write(new byte[] { 0x46, 0x41, 0x52, 0x43 });
        out.close();
    }

    static class SynthGame
    {
        final FileDB db = new FileDB(0x01480100);
        final Map<String, byte[]> dataByPath = new LinkedHashMap<>();
        final List<byte[]> farcA = new ArrayList<>(), farcB = new ArrayList<>();

        /** A map row; archive 0 = none (loose file only or no data), 1 = first farc, 2 = second farc. */
        void add(String path, long guid, byte[] data, int archive) throws Exception
        {
            FileDBRow row = db.newFileDBRow(path, new GUID(guid));
            row.setSHA1(SHA1.fromBuffer(data));
            row.setSize(data.length);
            dataByPath.put(path, data);
            if (archive == 1) farcA.add(data);
            if (archive == 2) farcB.add(data);
        }

        void write(File folder) throws Exception
        {
            File data = new File(folder, "gamedata_root");
            data.mkdirs();
            check(db.save(new File(data, "blurayguids.map")), "wrote the .map");
            writeFarc(new File(data, "data_a.farc"), farcA);
            writeFarc(new File(data, "data_b.farc"), farcB);
        }
    }

    public static void main(String[] args) throws Exception
    {
        List<String> fixtures = new ArrayList<>();
        for (int i = 0; i < args.length; ++i) if (args[i].equals("--fixture")) fixtures.add(args[++i]);
        Path temp = Files.createTempDirectory("pack-instruments-test");
        File root = temp.toFile();

        // ---- name rules
        check(GamePlanPack.looksLikeInstrument("gamedata/x/instr_instrument_keys_piano.plan"), "instr_ plan is an instrument");
        check(GamePlanPack.looksLikeInstrument("a/b/GAD_Instrument_Synth_Sine_Wave.PLAN"), "name containing instrument (any case) is an instrument");
        check(!GamePlanPack.looksLikeInstrument("a/mat_brass_instruments.plan"), "mat_brass_instruments is left out");
        check(!GamePlanPack.looksLikeInstrument("a/instr_piano.tex"), "only .plan files");
        check(!GamePlanPack.looksLikeInstrument("a/piano.plan"), "an ordinary plan is not an instrument");
        check(GamePlanPack.parseList("# c\n\n a/b.plan \r\na/b.plan\nc/d.plan\n").equals(List.of("a/b.plan", "c/d.plan")),
            "list parsing: comments, blanks, trims, duplicates");

        // ---- the built-in list
        List<String> builtin;
        try (InputStream in = new File("toolkit/src/main/resources/instrument-plans.txt").exists() ?
            Files.newInputStream(Path.of("toolkit/src/main/resources/instrument-plans.txt")) :
            PackInstrumentsTest.class.getResourceAsStream("/instrument-plans.txt"))
        {
            builtin = GamePlanPack.parseList(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        check(builtin.size() == 86, "built-in list has 86 instrument paths (" + builtin.size() + ")");
        boolean allPlans = true, noBrassMat = true;
        for (String p : builtin) { allPlans &= p.endsWith(".plan"); noBrassMat &= !p.contains("mat_brass_instruments"); }
        check(allPlans && noBrassMat, "every built-in path is a .plan and none is mat_brass_instruments");
        long rightNames = builtin.stream().filter(GamePlanPack::looksLikeInstrument).count();
        check(rightNames == 86, "the name filter would also pick all 86 built-in paths (" + rightNames + ")");

        // ---- synthetic game
        SynthGame game = new SynthGame();
        byte[] t1 = texture(1), t2 = texture(2), t3 = texture(3), t4 = texture(4), t5 = texture(5);
        ResourceDescriptor d1 = new ResourceDescriptor(new GUID(1001), ResourceType.TEXTURE);
        ResourceDescriptor d2 = new ResourceDescriptor(new GUID(1002), ResourceType.TEXTURE);
        ResourceDescriptor d3hash = new ResourceDescriptor(SHA1.fromBuffer(t3), ResourceType.TEXTURE);
        ResourceDescriptor d4 = new ResourceDescriptor(new GUID(1004), ResourceType.TEXTURE);   // map row, no data anywhere
        ResourceDescriptor dGone = new ResourceDescriptor(new GUID(9999), ResourceType.TEXTURE); // not in the map
        ResourceDescriptor dGoneHash = new ResourceDescriptor(SHA1.fromBuffer(new byte[] { 9, 9, 9 }), ResourceType.TEXTURE);
        ResourceDescriptor dLooseOnly = new ResourceDescriptor(new GUID(1005), ResourceType.TEXTURE);

        byte[] planOne = plan("INSTR_ONE", d1, d3hash);
        byte[] planTwo = plan("INSTR_TWO", d1, d2, new ResourceDescriptor(new GUID(2001), ResourceType.PLAN), d4, dGone, dGoneHash, dLooseOnly);
        byte[] planThree = plan("GAD_THREE", d2);
        byte[] planOther = plan("OTHER", d2);
        byte[] planBrass = plan("BRASS", d2);
        RTranslationTable lams = new RTranslationTable();
        lams.add("INSTR_ONE_NAME", "Instrument One");
        lams.add("INSTR_TWO_NAME", "Instrument Two");
        lams.add("GAD_THREE_NAME", "Synth Three");
        lams.add("OTHER_NAME", "Not an instrument");
        byte[] trans = lams.build();
        RTranslationTable french = new RTranslationTable();
        french.add("INSTR_ONE_NAME", "Un");
        byte[] transFr = french.build();

        game.add("gamedata/tex/a.tex", 1001, t1, 1);
        game.add("gamedata/tex/b.tex", 1002, t2, 0);          // only as a loose file
        game.add("gamedata/tex/d.tex", 1004, t4, 0);          // the map lists it, nothing has its data
        game.dataByPath.remove("gamedata/tex/d.tex");
        game.add("gamedata/tex/loose.tex", 1005, t5, 0);
        game.add("gamedata/lbp2/palettes/instr_instrument_one.plan", 2001, planOne, 1);
        game.add("gamedata/lbp3/palettes/instr_instrument_two.plan", 2002, planTwo, 2);
        game.add("gamedata/lbp3/palettes/gad_instrument_three.plan", 2003, planThree, 2);
        game.add("gamedata/lbp3/palettes/other.plan", 2004, planOther, 2);
        game.add("gamedata/lbp3/palettes/mat_brass_instruments.plan", 2005, planBrass, 2);
        game.add("gamedata/lbp3/translations/translations_en-us.trans", 3000, trans, 1);
        game.add("gamedata/lbp3/translations/translations_fr-fr.trans", 3001, transFr, 1);
        game.farcA.add(t3);                                    // hash-only dependency: in an archive, in no map row
        // Row 1004's data isn't anywhere; row 1002 and 1005 exist as loose files.
        File gameFolder = new File(root, "game");
        game.write(gameFolder);
        for (String loose : new String[] { "gamedata/tex/b.tex", "gamedata/tex/loose.tex" })
        {
            File file = new File(new File(gameFolder, "gamedata_root"), loose);
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), game.dataByPath.get(loose));
        }

        GameFiles files = GameFiles.open(List.of(gameFolder), null);
        check(files.rowCount() == 11, "map read from a folder: 11 rows (" + files.rowCount() + ")");
        check(files.archiveCount() == 2, "both .farc files found in the folder (" + files.archiveCount() + ")");
        check(files.get("GAMEDATA\\lbp3\\palettes\\other.plan") != null, "path lookup ignores case and slash direction");
        check(files.extract(files.get(new GUID(1002))) != null, "a row with no archive entry is read from its loose file");
        check(files.extract(files.get(new GUID(1004))) == null, "a row with no data anywhere gives null");
        check(Arrays.equals(files.extract(files.get(new GUID(2002))), planTwo), "archive data is byte for byte the original");

        List<String> picked = GamePlanPack.filterInstrumentPlans(files);
        check(picked.size() == 3, "name filter finds the 3 instrument plans, not other.plan or the brass material (" + picked + ")");
        String language = GamePlanPack.loadTranslations(files, null);
        check(language != null && language.startsWith("en-us"), "English language table chosen: " + language);

        // GameFiles from single files too
        GameFiles single = GameFiles.open(List.of(new File(gameFolder, "gamedata_root/blurayguids.map"),
            new File(gameFolder, "gamedata_root/data_a.farc")), null);
        check(single.rowCount() == 11 && single.archiveCount() == 1, "a .map and a .farc given as files load too");

        // ---- pack
        List<String> wanted = new ArrayList<>(picked);
        wanted.add("gamedata/lbp3/palettes/does_not_exist.plan");
        wanted.add("gamedata/lbp3/palettes/other.plan");                         // exists, picked by hand
        wanted.add("gamedata_orbis/lbp3/palettes/instr_instrument_one.plan");    // other folder, same name -> file-name match
        GamePlanPack.Options options = new GamePlanPack.Options();
        GamePlanPack.Result result = GamePlanPack.build(files, wanted, options, null);

        long packed = result.plans.stream().filter(p -> p.packed).count();
        check(result.planCount == 4 && packed == 4, "packed plans: 3 instruments + other.plan; the file-name match of one is the same plan, listed once (planCount "
            + result.planCount + ", packed rows " + packed + ")");
        check(result.plans.stream().anyMatch(p -> !p.packed && "not in the file map".equals(p.problem)), "a path that isn't in the map is reported");
        GameFiles.Row byName = files.byFileName("instr_instrument_one.plan").get(0);
        GamePlanPack.Result nameOnly = GamePlanPack.build(files, List.of("gamedata_orbis/lbp3/palettes/instr_instrument_one.plan"), new GamePlanPack.Options(), null);
        check(nameOnly.planCount == 1 && nameOnly.plans.get(0).matchedBy.startsWith("file name") &&
              nameOnly.plans.get(0).row == byName, "a path that's in another folder is found by its file name and reported as such");
        // Files: 4 plans (one, two, three, other) + t1, t2, t3(hash), t4? no data, t5 loose + 0 = 4 + 4 = 8
        check(result.files == 8, "distinct files: 4 plans, 3 mapped textures + 1 hash-only (" + result.files + ")");
        check(result.hashOnlyFiles == 1, "one hash-only dependency bundled");
        check(result.missing.stream().anyMatch(m -> m.contains("g9999")), "a GUID missing from the map is reported");
        check(result.missing.stream().anyMatch(m -> m.contains("g1004") && m.contains("data isn't in any archive")), "a row with no data is reported");
        check(result.missing.stream().anyMatch(m -> m.startsWith("hash ")), "a missing hash is reported");
        check(result.missing.size() == 3, "exactly 3 missing items, each reported once (" + result.missing.size() + ")");
        check(result.inventoryEntries == 4, "each packed plan has an inventory entry (" + result.inventoryEntries + ")");
        check(result.sha1Differences == 0, "no SHA1 differences from the map");

        File out = new File(root, "out/instruments.mod");
        out.getParentFile().mkdirs();
        check(result.mod.save(out), "mod written");
        Mod reopened = new Mod(out);
        check(reopened.getConfig().getPlatform() == ModPlatform.PS4, "platform stored as PS4");
        check("LBP3 Instruments (all)".equals(reopened.getConfig().title), "title is LBP3 Instruments (all)");
        check(reopened.getConfig().ID.startsWith("lbp3-instruments-all-"), "ID: " + reopened.getConfig().ID);
        GamePlanPack.Result again = GamePlanPack.build(files, picked, new GamePlanPack.Options(), null);
        check(!again.mod.getConfig().ID.equals(result.mod.getConfig().ID), "a second pack gets a different (unique) mod ID");
        check(reopened.getEntryCount() == 8, "mod has 8 rows (" + reopened.getEntryCount() + ")");
        FileDBRow planRow = reopened.get(new GUID(2002));
        check(planRow != null && planRow.getPath().equals("gamedata/lbp3/palettes/instr_instrument_two.plan"), "plan keeps its game GUID and path");
        check(planRow != null && planRow.getSHA1().equals(SHA1.fromBuffer(planTwo)) &&
              Arrays.equals(reopened.extract(planRow.getSHA1()), planTwo), "plan data is byte for byte the game's");

        GamePlanPack.Verification v = GamePlanPack.verify(out, result.skippedRefs);
        check(v.sha1Mismatches.isEmpty() && v.noData.isEmpty(), "reopened mod: every row's SHA1 matches its data (" + v.rows + " rows)");
        check(v.unresolved.isEmpty(), "reopened mod: 0 unresolved references (" + v.unresolved + ")");
        check(v.plans == 4 && v.inventoryEntries == 4 && v.inventoryProblems.isEmpty(), "reopened mod: 4 plans, 4 inventory entries (" + v.plans + ", " + v.inventoryEntries + ", " + v.inventoryProblems + ")");
        GamePlanPack.Verification strict = GamePlanPack.verify(out, Set.of());
        check(strict.unresolved.size() == 3, "without the allowance the 3 skipped references show up as unresolved (" + strict.unresolved.size() + ")");

        ModInventory inventory = reopened.getInventory();
        Set<String> titles = new TreeSet<>();
        for (ModInventory.Entry e : inventory.entries) titles.add(e.title);
        check(titles.equals(new TreeSet<>(List.of("Instrument One", "Instrument Two", "Synth Three", "Not an instrument"))),
            "inventory items are named from the language table: " + titles);
        // Each entry points at a plan in the mod and unpacks back into an inventory item.
        boolean unpack = true;
        for (ModInventory.Entry e : inventory.entries)
        {
            try { unpack &= cwlib.types.mods.ModInstaller.unpack(e.data, cwlib.structs.profile.InventoryItem.class, inventory).details != null; }
            catch (Exception ex) { unpack = false; }
        }
        check(unpack, "every inventory entry's item data unpacks");

        // No language table: named from the plan file.
        GameFiles noLang = GameFiles.open(List.of(new File(gameFolder, "gamedata_root/blurayguids.map"), new File(gameFolder, "gamedata_root/data_b.farc")), null);
        GamePlanPack.Result bare = GamePlanPack.build(noLang, List.of("gamedata/lbp3/palettes/gad_instrument_three.plan"), new GamePlanPack.Options(), null);
        check(bare.planCount == 1 && bare.plans.get(0).title.equals("gad_instrument_three"),
            "without a language table the item still gets a name (" + bare.plans.get(0).title + ")");

        // ---- --exclude
        GamePlanPack.Options ex = new GamePlanPack.Options();
        ex.exclude.add(java.util.regex.Pattern.compile("tex/b\\.tex"));
        ex.id = "fixed-id";
        GamePlanPack.Result excluded = GamePlanPack.build(files, picked, ex, null);
        File exOut = new File(root, "out/excluded.mod");
        excluded.mod.save(exOut);
        GamePlanPack.Verification exv = GamePlanPack.verify(exOut, excluded.skippedRefs);
        check(excluded.excluded.size() == 1 && new Mod(exOut).get(new GUID(1002)) == null, "--exclude leaves the matching file out");
        check(exv.ok() && "fixed-id".equals(new Mod(exOut).getConfig().ID), "excluded mod still verifies; --id is used");

        // ---- the command line, as a separate process
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        File listFile = new File(root, "list.txt");
        Files.writeString(listFile.toPath(), "# test list\n" + String.join("\n", picked) + "\ngamedata/missing/instr_instrument_gone.plan\n");
        File cliOut = new File(root, "cli/cli.mod");
        Process process = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), "executables.PackInstruments",
            gameFolder.getPath(), "--list", listFile.getPath(), "-o", cliOut.getPath()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = process.waitFor();
        System.out.println(indent(output));
        check(code == 0, "command line exit code 0 (" + code + ")");
        check(output.contains("Instruments packed : 3 of 4") && output.contains("gamedata/missing/instr_instrument_gone.plan - not in the file map"),
            "command line summary: 3 of 4 packed, the missing one named");
        check(output.contains("Check passed."), "command line reopened and checked the mod");
        check(new Mod(cliOut).getInventory().entries.size() == 3, "command line mod holds 3 inventory items");

        Process filtered = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), "executables.PackInstruments",
            new File(gameFolder, "gamedata_root/blurayguids.map").getPath(), new File(gameFolder, "gamedata_root/data_a.farc").getPath(),
            new File(gameFolder, "gamedata_root/data_b.farc").getPath(), gameFolder.getPath(), "--only-filter", "--title", "T", "-o", new File(root, "cli/f.mod").getPath())
            .redirectErrorStream(true).start();
        String filteredOut = new String(filtered.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        check(filtered.waitFor() == 0 && filteredOut.contains("Instruments packed : 3 of 3"), "command line --only-filter packs the 3 instruments found by name");

        Process none = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), "executables.PackInstruments",
            gameFolder.getPath(), "--list", new File(root, "list.txt").getPath().replace("list.txt", "nolist-" + "x.txt"), "-o", new File(root, "cli/n.mod").getPath())
            .redirectErrorStream(true).start();
        none.getInputStream().readAllBytes();
        check(none.waitFor() != 0, "command line with an unreadable list file fails");

        // ---- real mod fixtures as the "game"
        for (String fixture : fixtures) fixtureRoundTrip(new File(fixture), root);

        System.out.println();
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        deleteTree(root);
        System.exit(failures == 0 ? 0 : 1);
    }

    static String indent(String text)
    {
        StringBuilder b = new StringBuilder();
        for (String line : text.split("\\R")) b.append("    | ").append(line).append('\n');
        return b.toString();
    }

    /** Treats a .mod's rows as a game, packs every plan in it and checks the result. */
    static void fixtureRoundTrip(File modFile, File root) throws Exception
    {
        System.out.println("-- fixture " + modFile.getName());
        Mod source = new Mod(modFile);
        SynthGame game = new SynthGame();
        List<String> plans = new ArrayList<>();
        Set<SHA1> original = new HashSet<>();
        for (FileDBRow row : source)
        {
            byte[] data = source.extract(row.getSHA1());
            if (data == null) continue;
            game.add(row.getPath(), row.getGUID().getValue(), data, 1);
            original.add(SHA1.fromBuffer(data));
            if (HashFolderExport.isPlan(data)) plans.add(row.getPath());
        }
        File folder = new File(root, "fixture-" + modFile.getName());
        game.write(folder);
        GameFiles files = GameFiles.open(List.of(folder), null);
        GamePlanPack.Result result = GamePlanPack.build(files, plans, new GamePlanPack.Options(), null);
        File out = new File(root, "fixture-" + modFile.getName() + ".out.mod");
        check(result.mod.save(out), "fixture " + modFile.getName() + ": written");
        GamePlanPack.Verification v = GamePlanPack.verify(out, result.skippedRefs);
        check(result.planCount == plans.size() && plans.size() > 0, "fixture " + modFile.getName() + ": all " + plans.size() + " plan(s) packed");
        check(v.ok(), "fixture " + modFile.getName() + ": reopened, SHA1s match, 0 unresolved refs, inventory ok (" + v.rows + " rows, plans " + v.plans + ")");
        Mod reopened = new Mod(out);
        boolean same = true;
        for (FileDBRow row : reopened) same &= original.contains(SHA1.fromBuffer(reopened.extract(row.getSHA1())));
        check(same, "fixture " + modFile.getName() + ": every packed file is byte for byte one of the source's");
    }

    static void deleteTree(File f)
    {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }
}
