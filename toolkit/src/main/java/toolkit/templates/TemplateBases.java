package toolkit.templates;

import cwlib.enums.ResourceType;
import cwlib.singleton.ResourceSystem;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.data.GatherData;
import cwlib.util.Resources;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Template bases that are retail game items (the screw decoration, the sandwich object, the egg
 * sticker) aren't shipped: they're Sony / Media Molecule files. They're ripped at run time from
 * the user's own LBP3 PS4 game data (a .map FileDB plus the .farc archives, loaded with
 * File &gt; Load &gt; Gamedata), exactly like Export &gt; Mod would: the item's
 * plan and every resource it depends on, with their GUIDs and paths. The built mods are kept in
 * a per-user cache folder ({@link #folder()}), never in the jar or the repository.
 */
public final class TemplateBases
{
    /** Env var / system property naming the cache folder (default ~/.toolkit-atbr/template-bases). */
    public static final String ENV = "TOOLKIT_ATBR_BASES", PROPERTY = "toolkit.bases";

    private TemplateBases() { }

    /** A retail base: built from the item plan with this GUID (templates.json "retailBases"). */
    public static final class Spec
    {
        public String file, name, title;
        public long plan;
        /** GUIDs the templates use from the base (mesh, gmat...): all must be ripped. */
        public long[] requires = new long[0];

        @Override public String toString() { return name + " (" + file + ", plan g" + plan + ")"; }
    }

    /** Thrown when a template needs a retail base that hasn't been built and can't be built now. */
    public static final class MissingBaseException extends IOException
    {
        public final Spec spec;

        public MissingBaseException(Spec spec, String detail)
        {
            super("The template base " + spec.file + " (" + spec.name + ") is a retail game item, so it isn't " +
                  "shipped with Toolkit-ATBR; it's built from your own LBP3 PS4 game files. " + detail + "\n\n" +
                  "Load your game data (File > Load > Gamedata > FileDB (.MAP), then File Archive (.FARC) for each " +
                  "archive), then use Tools > Templates > Build Template Bases from My Game Files (CLI: " +
                  "BuildTemplateBases --map <blurayguids.map> --farc <data.farc>...). Bases are kept in " + folder() + ".");
            this.spec = spec;
        }
    }

    public record Result(Spec spec, File file, int rows, List<String> log) { }

    /** The per-user folder built bases are kept in. */
    public static File folder()
    {
        String path = System.getProperty(PROPERTY);
        if (path == null || path.isBlank()) path = System.getenv(ENV);
        if (path != null && !path.isBlank()) return new File(path);
        return new File(new File(System.getProperty("user.home"), ".toolkit-atbr"), "template-bases");
    }

    /** The built base, or null. */
    public static File find(Spec spec)
    {
        File file = new File(folder(), spec.file);
        return file.isFile() ? file : null;
    }

    /** True if game data with GUIDs (a .map) is loaded. */
    public static boolean gameDataLoaded()
    {
        for (var database : ResourceSystem.getDatabases())
            if (database instanceof FileDB && !(database instanceof Mod) && database.getType().hasGUIDs()) return true;
        return false;
    }

    /**
     * The built base; if it isn't built yet and the loaded game data has the item, builds it now.
     */
    public static File locate(Spec spec) throws IOException
    {
        File file = find(spec);
        if (file != null) return file;
        if (!gameDataLoaded()) throw new MissingBaseException(spec, "No game data is loaded.");
        return build(spec).file();
    }

    /** Builds one base from the loaded game data into {@link #folder()}. */
    public static Result build(Spec spec) throws IOException
    {
        ArrayList<String> log = new ArrayList<>();
        GUID planGUID = new GUID(spec.plan);
        FileEntry planEntry = ResourceSystem.get(planGUID);
        byte[] plan = planEntry == null ? null : ResourceSystem.extract(planEntry);
        if (planEntry == null)
            throw new MissingBaseException(spec, "The loaded game data has no g" + spec.plan + " (" + spec.name + "); " +
                                                 "load the LBP3 PS4 blurayguids.map.");
        if (plan == null)
            throw new MissingBaseException(spec, "g" + spec.plan + " (" + planEntry.getPath() + ") is in the map, " +
                                                 "but its data isn't in any loaded .farc.");

        // Export > Mod (ExportCallbacks.exportMod(true): dependencies hashinated, rows keep their
        // GUIDs and paths), in memory. That's how the PS4-tested bases were made.
        Mod mod = new Mod();
        for (GatherData gathered : Resources.hashinate(plan, new ResourceDescriptor(planGUID, ResourceType.PLAN)))
        {
            if (gathered.getGUID() == null) { log.add("skipped a hash-only dependency " + gathered.getPath()); continue; }
            if (mod.get(gathered.getGUID()) == null) mod.add(gathered.getPath(), gathered.getData(), gathered.getGUID());
        }
        ArrayList<String> missing = new ArrayList<>();
        for (long guid : spec.requires) if (mod.get(new GUID(guid)) == null) missing.add("g" + guid);
        if (mod.get(planGUID) == null) missing.add("g" + spec.plan);
        if (!missing.isEmpty())
            throw new MissingBaseException(spec, "These resources it needs aren't in the loaded .farc archives: " +
                                                 String.join(", ", missing) + ".");
        String name = planEntry.getPath().replaceFirst("^.*/", "").replaceFirst("\\.[^.]*$", "");
        mod.getConfig().title = spec.title != null ? spec.title : name;

        File folder = folder();
        Files.createDirectories(folder.toPath());
        File target = new File(folder, spec.file), temp = new File(folder, spec.file + ".tmp");
        if (!mod.save(temp)) throw new IOException("Couldn't write " + temp);
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        int rows = 0;
        for (FileDBRow ignored : mod) rows++;
        log.add(String.format("%s: %d resources from your game data -> %s", spec.name, rows, target));
        return new Result(spec, target, rows, log);
    }

    /** Builds every retail base the catalog lists; failures are collected, not thrown. */
    public static List<String> buildAll(TemplateCatalog catalog)
    {
        return buildAll(catalog, null);
    }

    public static List<String> buildAll(TemplateCatalog catalog, toolkit.utilities.ProgressTask.Progress progress)
    {
        ArrayList<String> log = new ArrayList<>();
        if (!gameDataLoaded())
        {
            log.add("No game data is loaded: load your LBP3 PS4 blurayguids.map and .farc archives first.");
            return log;
        }
        int total = catalog.retailBases.size(), index = 0;
        for (Spec spec : catalog.retailBases)
        {
            if (progress != null && progress.cancelled())
            {
                log.add("Cancelled before " + spec.name + ".");
                return log;
            }
            index++;
            if (progress != null)
                progress.item(index, total, "Building base " + index + " of " + total + ": " + spec.name);
            try { log.addAll(build(spec).log()); }
            catch (IOException ex) { log.add("FAILED " + spec.name + ": " + ex.getMessage().replaceFirst("\n[\\s\\S]*$", "")); }
        }
        return log;
    }
}
