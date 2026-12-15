package cwlib.types.mods;

import cwlib.enums.ResourceType;
import cwlib.resources.RPlan;
import cwlib.resources.RTexture;
import cwlib.resources.RTranslationTable;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.profile.InventoryItem;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.util.Images;
import cwlib.util.Resources;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Packs plans taken out of a game ({@link GameFiles}) and every resource they depend on into one
 * mod. The plans keep their game paths and GUIDs and the data is byte for byte what the game
 * has, so GUID references between the files stay valid and the SHA1s match the game's. Each plan
 * also gets an inventory.json entry (title from the game's language table, category, location,
 * icon) so installing the mod into a profile makes every plan its own inventory item.
 * <p>
 * Things that can't be found (a path not in the map, a GUID the map doesn't have, a row whose
 * data isn't in any archive) are skipped and reported, never fatal.
 */
public final class GamePlanPack
{
    private GamePlanPack() { }

    public static class Options
    {
        public String title = "LBP3 Instruments (all)";
        public String author = "Toolkit-ATBR";
        public String description;
        /** Mod ID; null makes a unique one (the slug of the title plus a random suffix). */
        public String id;
        public ModPlatform platform = ModPlatform.PS4;
        /** Dependencies whose game path matches one of these are left out (still GUID references). */
        public List<Pattern> exclude = new ArrayList<>();
        /** First GUID handed to hash-only dependencies (a game has no GUID for them). */
        public long guidBase = 0x0A000000L;
    }

    public static class PlanResult
    {
        public String requested;
        public GameFiles.Row row;
        public String matchedBy = "path";
        public String title = "";
        public String category = "", location = "";
        public SHA1 sha1;
        /** Distinct files this plan needs, itself included. */
        public int files;
        public long bytes;
        public boolean packed;
        public String problem;
    }

    public static class Result
    {
        public Mod mod;
        public final List<PlanResult> plans = new ArrayList<>();
        public int planCount;
        public int files;
        public long bytes;
        public int hashOnlyFiles;
        public int sha1Differences;
        public int inventoryEntries;
        public final Map<String, Integer> typeCounts = new TreeMap<>();
        public final Map<String, Long> typeBytes = new TreeMap<>();
        /** Everything skipped, each once: "GUID g123 (TEXTURE) not in the file map, needed by x.plan". */
        public final List<String> missing = new ArrayList<>();
        public final List<String> excluded = new ArrayList<>();
        /** References packing left out on purpose or couldn't resolve, as verify() writes them: "g123" or "hash <sha1>". */
        public final Set<String> skippedRefs = new HashSet<>();
        public final Set<String> revisions = new LinkedHashSet<>();
        public String language = "none";
        public int translationKeys;
    }

    private static final class Node
    {
        String path;
        GUID guid;
        SHA1 sha1;
        final LinkedHashSet<String> children = new LinkedHashSet<>();
        long size;
    }

    // ------------------------------------------------------------------ picking plans

    /** File names an instrument plan has: instr_... or ...instrument... (never the brass material). */
    public static boolean looksLikeInstrument(String path)
    {
        String name = path.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (!name.endsWith(".plan")) return false;
        if (name.contains("mat_brass_instruments")) return false;
        return name.startsWith("instr_") || name.contains("instrument");
    }

    /** Every plan in the game's file map whose file name looks like an instrument. */
    public static List<String> filterInstrumentPlans(GameFiles game)
    {
        List<String> found = new ArrayList<>();
        for (GameFiles.Row row : game.rows())
            if (looksLikeInstrument(row.path)) found.add(row.path);
        found.sort(String.CASE_INSENSITIVE_ORDER);
        return found;
    }

    /** Reads a list: one game path per line, blank lines and lines starting with # ignored. */
    public static List<String> parseList(String text)
    {
        List<String> paths = new ArrayList<>();
        for (String line : text.split("\\R"))
        {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (!paths.contains(t)) paths.add(t);
        }
        return paths;
    }

    // ------------------------------------------------------------------ language

    /**
     * Loads the game's language tables (every .trans row for the chosen language, merged) so item
     * names can be shown. language is a part of the path such as "en-us"; null tries English names.
     * Returns the language text it used, or null when there is no table.
     */
    public static String loadTranslations(GameFiles game, String language)
    {
        List<GameFiles.Row> tables = new ArrayList<>();
        for (GameFiles.Row row : game.rows())
            if (row.path.toLowerCase(Locale.ROOT).endsWith(".trans")) tables.add(row);
        if (tables.isEmpty()) return null;
        tables.sort((a, b) -> a.path.compareToIgnoreCase(b.path));

        List<String> wanted = new ArrayList<>();
        if (language != null && !language.isBlank()) wanted.add(language.toLowerCase(Locale.ROOT));
        else wanted.addAll(List.of("en-us", "en_us", "english", "en-gb", "en_gb", "_en.", "_en_", "/en/"));

        List<GameFiles.Row> chosen = new ArrayList<>();
        String used = null;
        for (String token : wanted)
        {
            for (GameFiles.Row row : tables)
                if (row.path.toLowerCase(Locale.ROOT).contains(token)) chosen.add(row);
            if (!chosen.isEmpty()) { used = token; break; }
        }
        if (chosen.isEmpty())
        {
            chosen.add(tables.get(0));
            used = tables.get(0).path;
        }

        RTranslationTable merged = new RTranslationTable();
        int loaded = 0;
        for (GameFiles.Row row : chosen)
        {
            byte[] data = game.extract(row);
            if (data == null) continue;
            try { merged.patch(new RTranslationTable(data)); loaded++; }
            catch (Exception ex) { game.notes().add("Couldn't read language table " + row.path + ": " + ex.getMessage()); }
        }
        if (loaded == 0) return null;
        game.setTranslations(merged);
        return used + " (" + loaded + " table" + (loaded == 1 ? "" : "s") + ")";
    }

    // ------------------------------------------------------------------ packing

    /** Progress while packing; cancelled() is checked between plans (and makes build throw CancellationException). */
    public interface Progress
    {
        void report(int current, int total, String message);
        default boolean cancelled() { return false; }
    }

    public static Result build(GameFiles game, List<String> planPaths, Options options, PrintStream log)
    {
        return buildWithProgress(game, planPaths, options, log == null ? null : new Progress()
        {
            public void report(int current, int total, String message)
            {
                if (message != null && message.startsWith("  ")) log.println(message);
            }
        });
    }

    public static Result buildWithProgress(GameFiles game, List<String> planPaths, Options options, Progress log)
    {
        if (options == null) options = new Options();
        Result result = new Result();
        Mod mod = new Mod();
        result.mod = mod;

        // Names of items need the language table loaded before plans are parsed.
        ResourceSystem.setLAMS(game.translations());
        if (game.translations() == null) result.language = "none (items are named from their plan file names)";

        Map<String, Node> nodes = new LinkedHashMap<>();
        Set<String> usedPaths = new HashSet<>();
        Set<String> reported = new HashSet<>();
        long[] nextGuid = { options.guidBase };

        List<PlanResult> found = new ArrayList<>();
        Set<GUID> seenPlans = new HashSet<>();
        int index = 0;
        for (String requested : planPaths)
        {
            index++;
            if (log != null && log.cancelled()) throw new java.util.concurrent.CancellationException();
            PlanResult plan = new PlanResult();
            plan.requested = requested;
            GameFiles.Row row = game.get(requested);
            if (row == null)
            {
                String name = requested.replace('\\', '/');
                name = name.substring(name.lastIndexOf('/') + 1);
                List<GameFiles.Row> sameName = new ArrayList<>();
                for (GameFiles.Row candidate : game.byFileName(name))
                    if (candidate.path.toLowerCase(Locale.ROOT).endsWith(".plan")) sameName.add(candidate);
                if (sameName.size() == 1)
                {
                    row = sameName.get(0);
                    plan.matchedBy = "file name (the map has it at " + row.path + ")";
                }
            }
            if (row == null)
            {
                plan.problem = "not in the file map";
                result.plans.add(plan);
                continue;
            }
            if (!seenPlans.add(row.guid))
                continue; // the same plan listed twice (eg. once by path, once by file name)
            result.plans.add(plan);
            plan.row = row;
            byte[] data = game.extract(row);
            if (data == null)
            {
                plan.problem = "in the map but its data isn't in any archive or folder";
                continue;
            }
            if (!HashFolderExport.isPlan(data))
            {
                plan.problem = "not a plan (resource header is " + Resources.getResourceType(data) + ")";
                continue;
            }

            String key = visitRow(game, row, nodes, mod, usedPaths, reported, result, options, nextGuid, row.path);
            if (key == null) { plan.problem = "excluded"; continue; }
            plan.sha1 = SHA1.fromBuffer(data);
            plan.packed = true;
            plan.title = stripExtension(row.name());
            found.add(plan);

            Set<String> closure = new LinkedHashSet<>();
            reach(key, nodes, closure);
            plan.files = closure.size();
            for (String k : closure) plan.bytes += nodes.get(k).size;
            if (log != null)
                log.report(index, planPaths.size(), String.format("  [%d/%d] %-52s %4d files", index, planPaths.size(),
                    row.name(), plan.files));
        }

        // Inventory items, one per plan.
        ModInventory inventory = new ModInventory();
        Revision inventoryRevision = null;
        byte inventoryCompression = 0;
        List<Object[]> items = new ArrayList<>(); // {PlanResult, InventoryItem}
        BufferedImage icon = null;
        for (PlanResult plan : found)
        {
            byte[] data = game.extract(plan.row);
            try
            {
                SerializedResource resource = new SerializedResource(data);
                RPlan parsed = resource.loadResource(RPlan.class);
                Revision revision = resource.getRevision();
                result.revisions.add(String.format("0x%x", revision.getHead()));
                if (parsed == null || parsed.inventoryData == null)
                {
                    plan.problem = "plan has no inventory details (packed, but not listed as an item)";
                    continue;
                }
                plan.title = HashFolderExport.titleOf(parsed.inventoryData, plan.title);
                plan.category = HashFolderExport.categoryOf(parsed.inventoryData);
                plan.location = HashFolderExport.locationOf(parsed.inventoryData);
                if (plan.title.isBlank() && parsed.inventoryData.translationTag != null)
                    plan.title = parsed.inventoryData.translationTag;
                InventoryItem item = new InventoryItem();
                item.plan = new ResourceDescriptor(plan.sha1, ResourceType.PLAN);
                item.details = parsed.inventoryData;
                // One revision for the whole inventory.json: the newest of the plans.
                if (inventoryRevision == null || revision.getHead() > inventoryRevision.getHead())
                {
                    inventoryRevision = revision;
                    inventoryCompression = resource.getCompressionFlags();
                }
                items.add(new Object[] { plan, item });
                if (icon == null) icon = iconOf(game, parsed.inventoryData.icon);
            }
            catch (Exception ex)
            {
                plan.problem = "couldn't read the plan's item details: " + ex.getMessage();
            }
        }
        for (Object[] pair : items)
        {
            PlanResult plan = (PlanResult) pair[0];
            InventoryItem item = (InventoryItem) pair[1];
            ModInventory.Entry entry = new ModInventory.Entry();
            entry.kind = "item";
            entry.sha1 = plan.sha1.toString();
            entry.title = plan.title;
            entry.category = plan.category;
            entry.location = plan.location;
            entry.categoryKey = (int) item.details.category;
            entry.locationKey = (int) item.details.location;
            entry.data = ModInstaller.pack(item, inventoryRevision, inventoryCompression);
            inventory.entries.add(entry);
        }
        if (inventoryRevision != null)
        {
            inventory.head = inventoryRevision.getHead();
            inventory.branchID = inventoryRevision.getBranchID();
            inventory.branchRevision = inventoryRevision.getBranchRevision();
            inventory.compressionFlags = inventoryCompression;
            mod.setInventory(inventory);
        }
        result.inventoryEntries = inventory.entries.size();
        result.planCount = found.size();

        ModInfo config = mod.getConfig();
        config.title = options.title;
        config.author = options.author == null ? "" : options.author;
        config.ID = options.id != null && !options.id.isBlank() ? options.id :
            HashFolderExport.slug(options.title) + "-" + UUID.randomUUID().toString().substring(0, 8);
        config.type = "pack";
        config.version = "1.0";
        config.description = options.description != null && !options.description.isBlank() ?
            options.description : "All " + found.size() + " instrument plans from the game (" +
            result.files + " files) with every file they depend on, kept at their game paths and GUIDs.";
        config.choosePlatform(options.platform);
        if (icon != null) mod.setIcon(Images.getImageIcon(icon, 128, 128));

        // Totals.
        for (Node node : nodes.values()) result.bytes += node.size;
        result.files = nodes.size();
        return result;
    }

    private static void reach(String key, Map<String, Node> nodes, Set<String> seen)
    {
        // Iterative so a long dependency chain can't overflow the stack.
        java.util.ArrayDeque<String> stack = new java.util.ArrayDeque<>();
        stack.push(key);
        while (!stack.isEmpty())
        {
            String k = stack.pop();
            if (!seen.add(k)) continue;
            Node node = nodes.get(k);
            if (node != null) for (String child : node.children) stack.push(child);
        }
    }

    /** Adds a game row (and, recursively, what it depends on) to the mod. Returns its node key. */
    private static String visitRow(GameFiles game, GameFiles.Row row, Map<String, Node> nodes, Mod mod,
                                   Set<String> usedPaths, Set<String> reported, Result result,
                                   Options options, long[] nextGuid, String neededBy)
    {
        String key = "g" + row.guid.getValue();
        if (nodes.containsKey(key)) return key;
        for (Pattern pattern : options.exclude)
            if (pattern.matcher(row.path).find())
            {
                String text = row.path + " (excluded by --exclude " + pattern.pattern() + ")";
                if (reported.add("x" + key)) result.excluded.add(text);
                result.skippedRefs.add(key);
                return null;
            }
        byte[] data = game.extract(row);
        if (data == null)
        {
            result.skippedRefs.add(key);
            report(result, reported, "g" + row.guid.getValue(), row.path + " (g" + row.guid.getValue() +
                ") is in the map but its data isn't in any archive or folder, needed by " + neededBy);
            return null;
        }
        Node node = new Node();
        node.path = row.path;
        node.guid = row.guid;
        node.sha1 = SHA1.fromBuffer(data);
        node.size = data.length;
        if (!node.sha1.equals(row.sha1)) result.sha1Differences++;
        nodes.put(key, node);

        String path = row.path;
        if (!usedPaths.add(path.toLowerCase(Locale.ROOT)))
        {
            path = path + "." + row.guid.getValue();
            usedPaths.add(path.toLowerCase(Locale.ROOT));
        }
        mod.add(path, data, row.guid);
        count(result, data);
        followDependencies(game, data, node, nodes, mod, usedPaths, reported, result, options, nextGuid, row.path);
        return key;
    }

    private static String visitHash(GameFiles game, SHA1 sha1, ResourceType type, Map<String, Node> nodes,
                                    Mod mod, Set<String> usedPaths, Set<String> reported, Result result,
                                    Options options, long[] nextGuid, String neededBy)
    {
        String key = "h" + sha1;
        if (nodes.containsKey(key)) return key;
        byte[] data = game.extract(sha1);
        if (data == null)
        {
            result.skippedRefs.add("hash " + sha1);
            report(result, reported, key, "hash " + sha1 + " (" + type + ") isn't in any archive, needed by " + neededBy);
            return null;
        }
        ResourceType actual = Resources.getResourceType(data);
        String folder = actual == ResourceType.INVALID ? "resources" : actual.toString().toLowerCase(Locale.ROOT);
        String ext = actual == ResourceType.INVALID ? "" : actual.getExtension();
        String path = "bundles/resources/" + folder + "/" + sha1 + ext;
        Node node = new Node();
        node.path = path;
        node.sha1 = sha1;
        node.size = data.length;
        nodes.put(key, node);
        mod.add(path, data, new GUID(nextGuid[0]++));
        usedPaths.add(path.toLowerCase(Locale.ROOT));
        result.hashOnlyFiles++;
        count(result, data);
        followDependencies(game, data, node, nodes, mod, usedPaths, reported, result, options, nextGuid, path);
        return key;
    }

    private static void followDependencies(GameFiles game, byte[] data, Node node, Map<String, Node> nodes,
                                           Mod mod, Set<String> usedPaths, Set<String> reported,
                                           Result result, Options options, long[] nextGuid, String name)
    {
        Set<ResourceDescriptor> dependencies;
        try { dependencies = Resources.getDependencyTable(data); }
        catch (Exception ex)
        {
            report(result, reported, "dep:" + name, "couldn't read the dependency table of " + name + ": " +
                ex.getMessage());
            return;
        }
        List<ResourceDescriptor> sorted = new ArrayList<>(dependencies);
        sorted.sort((a, b) -> String.valueOf(a).compareTo(String.valueOf(b)));
        for (ResourceDescriptor descriptor : sorted)
        {
            String child = null;
            if (descriptor.isGUID())
            {
                GameFiles.Row row = game.get(descriptor.getGUID());
                if (row != null)
                    child = visitRow(game, row, nodes, mod, usedPaths, reported, result, options, nextGuid, name);
                else if (descriptor.isHash())
                    child = visitHash(game, descriptor.getSHA1(), descriptor.getType(), nodes, mod, usedPaths,
                        reported, result, options, nextGuid, name);
                else
                {
                    result.skippedRefs.add("g" + descriptor.getGUID().getValue());
                    report(result, reported, "g" + descriptor.getGUID().getValue(), "GUID g" +
                        descriptor.getGUID().getValue() + " (" + descriptor.getType() + ") isn't in the file map, needed by " + name);
                }
            }
            else if (descriptor.isHash())
                child = visitHash(game, descriptor.getSHA1(), descriptor.getType(), nodes, mod, usedPaths,
                    reported, result, options, nextGuid, name);
            if (child != null) node.children.add(child);
        }
    }

    private static void report(Result result, Set<String> reported, String key, String text)
    {
        if (reported.add(key)) result.missing.add(text);
    }

    private static void count(Result result, byte[] data)
    {
        ResourceType type = Resources.getResourceType(data);
        String name = type == ResourceType.INVALID ? "other" : type.name();
        result.typeCounts.merge(name, 1, Integer::sum);
        result.typeBytes.merge(name, (long) data.length, Long::sum);
    }

    private static BufferedImage iconOf(GameFiles game, ResourceDescriptor icon)
    {
        if (icon == null || !icon.isValid()) return null;
        try
        {
            byte[] data = null;
            if (icon.isGUID()) data = game.extract(game.get(icon.getGUID()));
            if (data == null && icon.isHash()) data = game.extract(icon.getSHA1());
            return data == null ? null : new RTexture(data).getImage();
        }
        catch (Throwable ex) { return null; }
    }

    private static String stripExtension(String name)
    {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }

    // ------------------------------------------------------------------ a whole job (CLI and GUI)

    /** A problem with a message meant to be shown to the user as is. */
    public static class PackException extends Exception
    {
        public PackException(String message) { super(message); }
    }

    public static class Job
    {
        /** Folders, .map files and .farc files. */
        public final List<File> inputs = new ArrayList<>();
        /** Also use the file databases and archives the Toolkit has loaded. */
        public boolean useLoaded;
        /** Use the built-in instrument list (or listFile when set). */
        public boolean useList = true;
        public File listFile;
        /** Also (or, without the list, only) pick plans by file name: instr_ / instrument. */
        public boolean filter;
        public String language;
        public Options options = new Options();
        public File output;
        public boolean verify = true;
    }

    public static class Outcome
    {
        public GameFiles game;
        public Result result;
        public Verification verification;
        public File output;
        public long fileBytes;
        public String language;
        public int listed, filterAdded;
        public final List<PlanResult> notPacked = new ArrayList<>();

        public boolean checkPassed() { return verification != null && verification.ok() && verification.plans >= result.planCount; }
    }

    private static List<String> builtIn;

    /** The built-in list of instrument plan paths (instrument-plans.txt in the jar). */
    public static synchronized List<String> builtInInstrumentList() throws PackException
    {
        if (builtIn == null)
        {
            try (java.io.InputStream in = GamePlanPack.class.getResourceAsStream("/instrument-plans.txt"))
            {
                if (in == null) throw new PackException("The built-in instrument list is missing from this build of Toolkit.");
                builtIn = parseList(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
            catch (java.io.IOException ex) { throw new PackException("Couldn't read the built-in instrument list."); }
        }
        return builtIn;
    }

    private static void step(Progress progress, int current, int total, String message)
    {
        if (progress == null) return;
        if (progress.cancelled()) throw new java.util.concurrent.CancellationException();
        progress.report(current, total, message);
    }

    /**
     * Loads the game, picks the plans, packs, writes and checks the mod. Problems a user can fix come
     * back as {@link PackException} with a plain message; cancelling throws CancellationException before
     * anything is written. Progress messages that start with two spaces are the per-plan lines.
     */
    public static Outcome run(Job job, Progress progress, PrintStream log) throws PackException
    {
        Outcome out = new Outcome();
        if (job.output == null) throw new PackException("Choose where to save the mod.");
        if (job.inputs.isEmpty() && !job.useLoaded)
            throw new PackException("There is no game data to read from. Load your game data in Toolkit first (the .map and .farc files).");

        step(progress, 0, 0, "Loading game files...");
        GameFiles game = new GameFiles();
        if (job.useLoaded) game.addLoaded();
        for (File input : job.inputs)
            if (!input.exists()) throw new PackException("Can't find " + input.getPath() + ".");
        game.addInputs(job.inputs, log);
        out.game = game;
        if (log != null) for (String note : game.notes()) log.println("  note: " + note);
        if (game.rowCount() == 0)
            throw new PackException("No game file database (.map) could be read from there, so no plan can be looked up. " +
                "Pick the folder that holds your LBP3 files; it should contain a .map file and the .farc archives.");
        if (log != null) log.println(game.rowCount() + " files in the map, " + game.archiveCount() + " archive(s).");

        step(progress, 0, 0, "Reading the language table...");
        out.language = loadTranslations(game, job.language);
        if (log != null) log.println("Language: " + (out.language == null ?
            "no language table found, items are named from their file names" : out.language));

        java.util.LinkedHashSet<String> wanted = new java.util.LinkedHashSet<>();
        if (job.useList)
        {
            List<String> list;
            if (job.listFile != null)
            {
                try { list = parseList(java.nio.file.Files.readString(job.listFile.toPath(), java.nio.charset.StandardCharsets.UTF_8)); }
                catch (java.io.IOException | RuntimeException ex)
                {
                    throw new PackException("Couldn't read the list file " + job.listFile.getName() +
                        ". It should be a text file with one game path per line.");
                }
                if (list.isEmpty()) throw new PackException("The list file " + job.listFile.getName() + " has no paths in it.");
            }
            else list = builtInInstrumentList();
            wanted.addAll(list);
            out.listed = wanted.size();
            if (log != null) log.println(wanted.size() + " paths in the list.");
        }
        if (job.filter)
        {
            java.util.Set<String> names = new HashSet<>();
            for (String p : wanted) names.add(GameFiles.normalize(p));
            for (String path : filterInstrumentPlans(game))
                if (!names.contains(GameFiles.normalize(path)) && wanted.add(path)) out.filterAdded++;
            if (log != null) log.println("Name filter (instr_ / instrument) added " + out.filterAdded + " more plan(s) from the map.");
        }
        if (wanted.isEmpty())
            throw new PackException("No plans to pack: the name filter found no instrument plans in this game data.");

        step(progress, 0, wanted.size(), "Collecting plans and everything they use...");
        Progress inner = progress == null ? null : new Progress()
        {
            public void report(int current, int total, String message)
            {
                progress.report(current, total, message);
            }
            public boolean cancelled() { return progress.cancelled(); }
        };
        Result result;
        try { result = buildWithProgress(game, new ArrayList<>(wanted), job.options, inner == null && log == null ? null : new Progress()
        {
            public void report(int current, int total, String message)
            {
                if (log != null && message != null && message.startsWith("  ")) log.println(message);
                if (inner != null) inner.report(current, total, "Collecting plan " + current + " of " + total + "...");
            }
            public boolean cancelled() { return inner != null && inner.cancelled(); }
        }); }
        catch (OutOfMemoryError oom)
        {
            throw new PackException("Toolkit ran out of memory while collecting the files. Close other programs and " +
                "start Toolkit with more memory (java -Xmx4g -jar ...).");
        }
        out.result = result;
        for (PlanResult plan : result.plans) if (!plan.packed) out.notPacked.add(plan);
        if (result.planCount == 0)
        {
            StringBuilder why = new StringBuilder("None of the " + result.plans.size() + " plans could be packed.");
            for (int i = 0; i < out.notPacked.size() && i < 5; ++i)
                why.append("\n  ").append(out.notPacked.get(i).requested).append(": ").append(out.notPacked.get(i).problem);
            throw new PackException(why.toString());
        }

        step(progress, 0, 0, "Writing " + job.output.getName() + "...");
        File parent = job.output.getAbsoluteFile().getParentFile();
        if (parent != null) parent.mkdirs();
        boolean saved;
        try { saved = result.mod.save(job.output); }
        catch (OutOfMemoryError oom)
        {
            throw new PackException("Toolkit ran out of memory while writing the mod. Close other programs and " +
                "start Toolkit with more memory (java -Xmx4g -jar ...).");
        }
        if (!saved)
            throw new PackException("Couldn't write " + job.output.getAbsolutePath() +
                ". Check that the folder exists, there's free space, and the file isn't read only or open elsewhere.");
        out.output = job.output;
        out.fileBytes = job.output.length();

        if (job.verify)
        {
            if (progress != null) progress.report(0, 0, "Checking the written mod...");
            out.verification = verify(job.output, result.skippedRefs);
        }
        return out;
    }

    // ------------------------------------------------------------------ checking a written mod

    public static class Verification
    {
        public int rows, plans, inventoryEntries, platformPs4;
        public final List<String> sha1Mismatches = new ArrayList<>();
        public final List<String> noData = new ArrayList<>();
        /** References between files in the mod that point at something the mod doesn't have. */
        public final List<String> unresolved = new ArrayList<>();
        public final List<String> inventoryProblems = new ArrayList<>();
        public String platform = "";
        public long fileBytes;

        public boolean ok()
        {
            return sha1Mismatches.isEmpty() && noData.isEmpty() && unresolved.isEmpty() &&
                   inventoryProblems.isEmpty();
        }
    }

    /**
     * Reopens a written mod and checks it: every row's data matches its SHA1, every reference from one
     * file to another (GUID or hash) is a row in the mod unless it is in allowedUnresolved (the
     * references packing already reported as missing or excluded), the inventory entries each point
     * at a plan in the mod. A GUID reference counts as resolved when the mod has a row with that GUID.
     */
    public static Verification verify(File file, Set<String> allowedUnresolved)
    {
        Verification v = new Verification();
        v.fileBytes = file.length();
        Mod mod = new Mod(file);
        v.platform = mod.getConfig().getPlatform().name();
        HashSet<SHA1> hashes = new HashSet<>();
        HashSet<GUID> guids = new HashSet<>();
        for (FileDBRow row : mod) { hashes.add(row.getSHA1()); guids.add(row.getGUID()); }
        for (FileDBRow row : mod)
        {
            v.rows++;
            byte[] data = mod.extract(row.getSHA1());
            if (data == null) { v.noData.add(row.getPath()); continue; }
            if (!SHA1.fromBuffer(data).equals(row.getSHA1())) { v.sha1Mismatches.add(row.getPath()); continue; }
            if (HashFolderExport.isPlan(data)) v.plans++;
            for (ResourceDescriptor d : Resources.getDependencyTable(data))
            {
                boolean ok = (d.isGUID() && guids.contains(d.getGUID())) || (d.isHash() && hashes.contains(d.getSHA1()));
                if (ok) continue;
                String text = d.isGUID() ? "g" + d.getGUID().getValue() : "hash " + d.getSHA1();
                if (allowedUnresolved != null && allowedUnresolved.contains(text)) continue;
                v.unresolved.add(row.getPath() + " -> " + text + " (" + d.getType() + ")");
            }
        }
        ModInventory inventory = mod.getInventory();
        if (inventory != null)
        {
            v.inventoryEntries = inventory.entries.size();
            for (ModInventory.Entry entry : inventory.entries)
            {
                byte[] data = mod.extract(new SHA1(entry.sha1));
                if (data == null) v.inventoryProblems.add(entry.title + ": its plan " + entry.sha1 + " isn't in the mod");
                else if (!HashFolderExport.isPlan(data)) v.inventoryProblems.add(entry.title + ": not a plan");
                if (entry.title == null || entry.title.isBlank()) v.inventoryProblems.add(entry.sha1 + ": no title");
            }
        }
        else v.inventoryProblems.add("no inventory.json");
        if (mod.getConfig().getPlatform() == ModPlatform.PS4) v.platformPs4 = 1;
        return v;
    }
}
