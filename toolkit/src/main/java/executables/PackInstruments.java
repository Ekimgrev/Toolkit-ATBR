package executables;

import cwlib.types.mods.GameFiles;
import cwlib.types.mods.GamePlanPack;
import cwlib.types.mods.ModPlatform;
import cwlib.util.FileIO;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Packs every LittleBigPlanet instrument plan, and every file the instruments depend on, from
 * your own game files into ONE .mod. Each instrument is its own inventory item (named from the
 * game's language table) when the mod is installed into a profile. Nothing is changed in the game
 * files; the data in the mod is exactly what the game has.
 *
 * <pre>
 * java -Xmx4g -cp toolkit.jar executables.PackInstruments &lt;game files...&gt; [-o out.mod] [options]
 * </pre>
 */
public class PackInstruments
{
    private static final String USAGE = """
        Usage: java -Xmx4g -cp toolkit.jar executables.PackInstruments <game files...> [options]

        <game files>   Your own extracted LBP3 game data, any mix of:
                         - a folder (searched recursively for .map and .farc files; also used as the
                           place to look for loose extracted files under their game path)
                         - a .map file (the game's file database, eg. blurayguids.map)
                         - a .farc file (a game archive)
        Options:
          -o <out.mod>        Output (default LBP3-Instruments-all.mod in the current folder)
          --list <file>       Use this list of game paths (one per line) instead of the built-in 86
          --filter            Also add every plan in the map whose file name starts with instr_ or
                              contains "instrument" (never mat_brass_instruments)
          --only-filter       Use only that name filter, not the list
          --language <text>   Language table to name items with, a piece of its path (default: English)
          --title <text>      Mod title (default "LBP3 Instruments (all)")
          --author <text>     Mod author (default Toolkit-ATBR)
          --id <text>         Mod ID (default: a unique one)
          --platform <p>      ps4 (default), ps3, vita or unknown
          --exclude <regex>   Leave out dependencies whose game path matches (they stay GUID references)
          --no-verify         Skip reopening and checking the written mod
        Exit codes: 0 ok, 1 usage, 2 no instrument plan found, 4 couldn't write, 5 check failed.
        """;

    public static void main(String[] args) throws Exception
    {
        List<File> inputs = new ArrayList<>();
        File output = new File("LBP3-Instruments-all.mod");
        File listFile = null;
        boolean filter = false, onlyFilter = false, verify = true;
        String language = null;
        GamePlanPack.Options options = new GamePlanPack.Options();
        for (int i = 0; i < args.length; ++i)
        {
            switch (args[i])
            {
                case "-o" -> output = new File(args[++i]);
                case "--list" -> listFile = new File(args[++i]);
                case "--filter" -> filter = true;
                case "--only-filter" -> { filter = true; onlyFilter = true; }
                case "--language" -> language = args[++i];
                case "--title" -> options.title = args[++i];
                case "--author" -> options.author = args[++i];
                case "--id" -> options.id = args[++i];
                case "--platform" -> options.platform = ModPlatform.orUnknown(ModPlatform.valueOf(args[++i].toUpperCase(Locale.ROOT)));
                case "--exclude" -> options.exclude.add(Pattern.compile(args[++i], Pattern.CASE_INSENSITIVE));
                case "--no-verify" -> verify = false;
                case "-h", "--help" -> { System.out.print(USAGE); return; }
                default ->
                {
                    if (args[i].startsWith("-")) { System.err.println("Unknown option " + args[i]); System.out.print(USAGE); System.exit(1); }
                    inputs.add(new File(args[i]));
                }
            }
        }
        if (inputs.isEmpty()) { System.out.print(USAGE); System.exit(1); }

        System.out.println("Loading game files...");
        GameFiles game = GameFiles.open(inputs, System.out);
        for (String note : game.notes()) System.out.println("  note: " + note);
        if (game.rowCount() == 0)
        {
            System.err.println("No file database (.map) could be read from the given paths, so nothing can be looked up.");
            System.exit(2);
        }
        System.out.println(game.rowCount() + " files in the map, " + game.archiveCount() + " archive(s).");

        String used = GamePlanPack.loadTranslations(game, language);
        System.out.println("Language: " + (used == null ? "no language table found, items are named from their file names" : used));

        LinkedHashSet<String> wanted = new LinkedHashSet<>();
        if (!onlyFilter)
        {
            String text;
            if (listFile != null) text = Files.readString(listFile.toPath(), StandardCharsets.UTF_8);
            else
            {
                try (InputStream in = PackInstruments.class.getResourceAsStream("/instrument-plans.txt"))
                {
                    if (in == null) throw new IllegalStateException("The built-in instrument list is missing from this jar.");
                    text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
            wanted.addAll(GamePlanPack.parseList(text));
            System.out.println(wanted.size() + " instrument paths in the list.");
        }
        int fromList = wanted.size();
        if (filter)
        {
            // Skip filter hits that are already in the list under the same file name.
            LinkedHashSet<String> names = new LinkedHashSet<>();
            for (String p : wanted) names.add(p.replace('\\', '/').toLowerCase(Locale.ROOT));
            int added = 0;
            for (String path : GamePlanPack.filterInstrumentPlans(game))
                if (!names.contains(path.replace('\\', '/').toLowerCase(Locale.ROOT)) && wanted.add(path)) added++;
            System.out.println("Name filter (instr_ / instrument) added " + added + " more plan(s) from the map.");
        }
        if (wanted.isEmpty()) { System.err.println("Nothing to pack."); System.exit(2); }

        System.out.println("Collecting plans and dependencies...");
        GamePlanPack.Result result = GamePlanPack.build(game, new ArrayList<>(wanted), options, System.out);

        List<GamePlanPack.PlanResult> notPacked = new ArrayList<>();
        for (GamePlanPack.PlanResult plan : result.plans) if (!plan.packed) notPacked.add(plan);
        if (result.planCount == 0)
        {
            System.err.println("None of the " + wanted.size() + " instrument plans could be packed.");
            for (GamePlanPack.PlanResult plan : notPacked) System.err.println("  " + plan.requested + ": " + plan.problem);
            System.exit(2);
        }

        File parent = output.getAbsoluteFile().getParentFile();
        if (parent != null) parent.mkdirs();
        System.out.println("Writing " + output.getAbsolutePath() + " ...");
        if (!result.mod.save(output))
        {
            System.err.println("Failed to write " + output.getAbsolutePath());
            System.exit(4);
        }

        // ---- summary
        System.out.println();
        System.out.println("==== Summary ====");
        System.out.printf("Instruments packed : %d of %d%n", result.planCount, result.plans.size());
        System.out.printf("  as inventory items : %d%n", result.inventoryEntries);
        if (!notPacked.isEmpty())
        {
            System.out.println("Instruments MISSING (" + notPacked.size() + "):");
            for (GamePlanPack.PlanResult plan : notPacked)
                System.out.println("  " + plan.requested + " - " + plan.problem);
        }
        System.out.printf("Files in the mod   : %d (%d hash-only)%n", result.files, result.hashOnlyFiles);
        System.out.printf("Data size          : %.1f MB, mod file %.1f MB%n", result.bytes / 1048576.0, output.length() / 1048576.0);
        System.out.println("Files by type      :");
        for (Map.Entry<String, Integer> e : result.typeCounts.entrySet())
            System.out.printf("  %-18s %6d files %9.1f MB%n", e.getKey(), e.getValue(), result.typeBytes.get(e.getKey()) / 1048576.0);
        if (result.sha1Differences > 0)
            System.out.println("Note: " + result.sha1Differences + " file(s) differ from the SHA1 the map lists (stored as found).");
        if (!result.excluded.isEmpty())
            System.out.println("Excluded " + result.excluded.size() + " file(s) by --exclude.");
        if (!result.missing.isEmpty())
        {
            System.out.println("Dependencies skipped because they couldn't be found (" + result.missing.size() + "):");
            int shown = 0;
            for (String line : result.missing)
            {
                if (shown++ == 40) { System.out.println("  ... and " + (result.missing.size() - 40) + " more"); break; }
                System.out.println("  " + line);
            }
        }
        System.out.println("Mod ID / platform  : " + result.mod.getConfig().ID + " / " + result.mod.getConfig().getPlatform());
        System.out.println("Plan revisions     : " + result.revisions);

        int exit = 0;
        if (verify)
        {
            System.out.println();
            System.out.println("Checking the written mod...");
            GamePlanPack.Verification v = GamePlanPack.verify(output, result.skippedRefs);
            System.out.printf("  rows %d, plans %d, inventory items %d, platform %s%n", v.rows, v.plans, v.inventoryEntries, v.platform);
            System.out.printf("  SHA1 mismatches: %d, rows without data: %d, unresolved references: %d, inventory problems: %d%n",
                v.sha1Mismatches.size(), v.noData.size(), v.unresolved.size(), v.inventoryProblems.size());
            for (String line : v.unresolved.subList(0, Math.min(10, v.unresolved.size()))) System.out.println("    unresolved: " + line);
            for (String line : v.inventoryProblems) System.out.println("    inventory: " + line);
            if (v.plans < result.planCount) { System.out.println("  FAILED: fewer plans than packed"); exit = 5; }
            if (!v.ok()) { System.out.println("  CHECK FAILED"); exit = 5; }
            else System.out.println("  Check passed.");
        }
        System.out.println();
        System.out.println(exit == 0 ? "Done: " + output.getAbsolutePath() : "Finished with problems: " + output.getAbsolutePath());
        System.exit(exit);
    }
}
