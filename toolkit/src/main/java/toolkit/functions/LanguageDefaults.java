package toolkit.functions;

import configurations.Config;
import configurations.LanguageRef;
import configurations.Profile;
import cwlib.resources.RTranslationTable;
import cwlib.singleton.ResourceSystem;
import cwlib.types.data.GUID;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.swing.FileData;
import cwlib.util.FileIO;
import toolkit.utilities.FileChooser;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;

/**
 * Language files (translation tables, the text the game's LAMS keys point at):
 * exporting them (File &gt; Language, or right-click a language file), and a default language per
 * profile and per database/mod/archive that is loaded automatically when it's opened.
 */
public final class LanguageDefaults
{
    private LanguageDefaults() { }

    public static final String TITLE = "Language";

    // ---------------------------------------------------------------- reading and writing files

    /** Reads a language file from disk: a game language table, or the readable JSON an export makes. */
    public static RTranslationTable readFile(File file)
    {
        if (file.getName().toLowerCase(Locale.ROOT).endsWith(".json"))
            return RTranslationTable.fromJSON(file.getAbsolutePath());
        byte[] data = FileIO.read(file.getAbsolutePath());
        if (data == null) throw new IllegalStateException("Couldn't read " + file);
        return new RTranslationTable(data);
    }

    /** Writes a table: readable key-to-text JSON for a .json name, the game's language table otherwise. */
    public static boolean writeTable(RTranslationTable table, File out)
    {
        try
        {
            if (out.getName().toLowerCase(Locale.ROOT).endsWith(".json"))
            {
                table.export(out.getAbsolutePath());
                return Files.exists(out.toPath());
            }
            return FileIO.write(table.build(), out.getAbsolutePath());
        }
        catch (Exception ex)
        {
            System.err.println("[Language] Couldn't write " + out + ": " + ex.getMessage());
            return false;
        }
    }

    /** Exports a language table entry: its exact bytes for a .trans name, readable JSON for .json. */
    public static boolean writeEntry(FileEntry entry, File out)
    {
        byte[] data = ResourceSystem.extract(entry);
        if (data == null) return false;
        if (out.getName().toLowerCase(Locale.ROOT).endsWith(".json"))
            return writeTable(new RTranslationTable(data), out);
        return FileIO.write(data, out.getAbsolutePath());
    }

    private static File chooseExport(String name)
    {
        File file = FileChooser.openFile(name, "trans,json", true);
        if (file == null) return null;
        String lower = file.getName().toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".trans") && !lower.endsWith(".json"))
            file = new File(file.getParentFile(), file.getName() + ".trans");
        return file;
    }

    /** Right-click a language file &gt; Export Language File...: .trans (game format) or .json (readable). */
    public static void exportSelected()
    {
        if (ResourceSystem.getSelected() == null) return;
        FileEntry entry = ResourceSystem.getSelected().getEntry();
        if (entry == null) return;
        String name = entry.getName();
        if (name.contains(".")) name = name.substring(0, name.lastIndexOf('.'));
        File out = chooseExport(name + ".trans");
        if (out == null) return;
        if (writeEntry(entry, out))
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Saved " + out.getName() + ".", TITLE, JOptionPane.INFORMATION_MESSAGE);
        else
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Couldn't export " + entry.getName() + ".", TITLE, JOptionPane.ERROR_MESSAGE);
    }

    /** File &gt; Language &gt; Export Loaded Language...: the language table that's loaded now. */
    public static void exportLoaded()
    {
        RTranslationTable table = ResourceSystem.getLAMS();
        if (table == null)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "No language is loaded. Right-click a language file and pick Load, " +
                "or use File > Language > Load Language File...", TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        File out = chooseExport("language.trans");
        if (out == null) return;
        if (writeTable(table, out))
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Saved " + out.getName() + ".", TITLE, JOptionPane.INFORMATION_MESSAGE);
        else
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Couldn't write " + out.getName() + ".", TITLE, JOptionPane.ERROR_MESSAGE);
    }

    /** File &gt; Language &gt; Load Language File...: loads a .trans or .json from disk. */
    public static void loadFromDisk()
    {
        File file = FileChooser.openFile(null, "trans,json", false);
        if (file == null) return;
        try
        {
            ResourceSystem.setLAMS(readFile(file));
            System.out.println("[Language] Loaded " + file.getName());
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Couldn't load " + file.getName() + " as a language file.", TITLE,
                JOptionPane.ERROR_MESSAGE);
        }
    }

    // ------------------------------------------------------------------------------- defaults

    private static String key(File file) { return file.getAbsolutePath(); }

    /** The language that opens with the active profile, or null. */
    public static LanguageRef profileDefault()
    {
        Profile profile = activeProfile();
        return profile == null ? null : profile.defaultLanguage;
    }

    private static Profile activeProfile()
    {
        try { return Config.instance.getCurrentProfile(); }
        catch (RuntimeException ex) { return null; }
    }

    /** The language that opens with this database/mod/archive file, or null. */
    public static LanguageRef archiveDefault(File file)
    {
        if (file == null) return null;
        return Config.instance.archiveLanguages.get(key(file));
    }

    /** What File &gt; Language shows as the current default. */
    public static String describeDefault()
    {
        LanguageRef ref = profileDefault();
        Profile profile = activeProfile();
        if (ref == null) return "Default language: none";
        return "Default language" + (profile == null ? "" : " (" + profile.name + ")") + ": " + ref.describe();
    }

    public static LanguageRef refOf(FileEntry entry)
    {
        LanguageRef ref = new LanguageRef();
        FileData source = entry.getSource();
        if (source != null && source.getFile() != null) ref.source = source.getFile().getAbsolutePath();
        ref.path = entry.getPath() == null ? "" : entry.getPath();
        if (entry instanceof FileDBRow row && row.getGUID() != null) ref.guid = row.getGUID().getValue();
        if (entry.getSHA1() != null) ref.sha1 = entry.getSHA1().toString();
        return ref;
    }

    /**
     * Right-click a language file &gt; Set as Default Language for This Profile/Archive: saves it as the
     * active profile's default and as the default of the database/mod/archive that holds it, then loads it now.
     *
     * @return A message for the user saying what happened
     */
    public static String setDefaultFromEntry(FileEntry entry)
    {
        if (entry == null) return "Select a language file first.";
        FileData source = entry.getSource();
        if (source == null || source.getFile() == null)
            return "Save this " + (source == null ? "file" : source.getName()) + " to disk first; a default language is " +
                   "remembered by the file it lives in.";
        byte[] data = ResourceSystem.extract(entry);
        if (data == null)
            return "Couldn't read " + entry.getName() + ". If its data is in a game archive, load that archive too.";
        RTranslationTable table;
        try { table = new RTranslationTable(data); }
        catch (Exception ex) { return entry.getName() + " isn't a readable language file."; }

        LanguageRef ref = refOf(entry);
        Config.instance.archiveLanguages.put(key(source.getFile()), ref);
        Profile profile = activeProfile();
        if (profile != null) profile.defaultLanguage = ref;
        Config.save();
        ResourceSystem.setLAMS(table);
        seen.add(source);
        System.out.println("[Language] Default language set to " + ref.describe());
        return entry.getName() + " is now the default language for " +
               (profile == null ? "" : "the profile \"" + profile.name + "\" and ") + source.getName() +
               ", and it's loaded now.";
    }

    /** Sets a .trans/.json on disk as the active profile's default language and loads it. */
    public static String setDefaultFromFile(File file)
    {
        RTranslationTable table;
        try { table = readFile(file); }
        catch (Exception ex) { return file.getName() + " isn't a readable language file."; }
        Profile profile = activeProfile();
        if (profile == null) return "There's no active profile to save it to.";
        profile.defaultLanguage = LanguageRef.ofFile(file);
        Config.save();
        ResourceSystem.setLAMS(table);
        System.out.println("[Language] Default language set to " + file.getName());
        return file.getName() + " is now the default language for the profile \"" + profile.name + "\", and it's loaded now.";
    }

    /** Forgets the default language of the active profile and of the selected database/mod/archive. */
    public static String clearDefault()
    {
        Profile profile = activeProfile();
        boolean had = profile != null && profile.defaultLanguage != null;
        if (profile != null) profile.defaultLanguage = null;
        FileData selected = ResourceSystem.getSelectedDatabase();
        if (selected != null && selected.getFile() != null && Config.instance.archiveLanguages.remove(key(selected.getFile())) != null)
            had = true;
        Config.save();
        return had ? "Default language cleared." : "There was no default language set.";
    }

    /** Settings and File &gt; Language: pick a language file on disk as the profile's default. */
    public static void chooseDefaultFile()
    {
        File file = FileChooser.openFile(null, "trans,json", false);
        if (file == null) return;
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, setDefaultFromFile(file), TITLE, JOptionPane.INFORMATION_MESSAGE);
    }

    public static void setDefaultFromSelected()
    {
        if (ResourceSystem.getSelected() == null) return;
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, setDefaultFromEntry(ResourceSystem.getSelected().getEntry()), TITLE,
            JOptionPane.INFORMATION_MESSAGE);
    }

    // ------------------------------------------------------------------------ auto-loading

    private static final Set<FileData> seen = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<FileData, LanguageRef> pending = new WeakHashMap<>();
    private static final Map<FileData, Integer> pendingArchives = new WeakHashMap<>();
    private static boolean startupDone = false;

    /** Forget what has been loaded (a fresh Toolkit window). */
    public static void reset()
    {
        seen.clear();
        pending.clear();
        pendingArchives.clear();
        startupDone = false;
    }

    /**
     * Resolves a saved reference into a table, or null (with a short warning in the console) if the file
     * or entry isn't there, so a missing language never stops anything from opening.
     */
    public static RTranslationTable resolve(LanguageRef ref)
    {
        try
        {
            if (ref == null) return null;
            if (ref.isFile())
            {
                File file = new File(ref.file);
                if (!file.exists())
                {
                    System.out.println("[Language] Default language file " + file.getName() + " isn't there any more; skipped.");
                    return null;
                }
                return readFile(file);
            }
            FileData database = null;
            for (FileData candidate : ResourceSystem.getDatabases())
                if (candidate.getFile() != null && key(candidate.getFile()).equals(ref.source)) database = candidate;
            if (database == null) return null;
            FileEntry entry = find(database, ref);
            if (entry == null)
            {
                System.out.println("[Language] Default language " + ref.describe() + " wasn't found; skipped.");
                return null;
            }
            byte[] data = ResourceSystem.extract(entry);
            return data == null ? null : new RTranslationTable(data);
        }
        catch (Exception ex)
        {
            System.out.println("[Language] Couldn't load the default language: " + ex.getMessage());
            return null;
        }
    }

    private static FileEntry find(FileData database, LanguageRef ref)
    {
        FileEntry entry = null;
        if (ref.guid > 0)
        {
            try { entry = database.get(new GUID(ref.guid)); }
            catch (RuntimeException ignored) { }
        }
        if (entry == null && ref.path != null && !ref.path.isEmpty())
        {
            if (database instanceof Iterable<?> rows)
                for (Object row : rows)
                    if (row instanceof FileEntry e && ref.path.equals(e.getPath())) { entry = e; break; }
        }
        if (entry == null && ref.sha1 != null && !ref.sha1.isEmpty())
        {
            try { entry = database.get(new SHA1(ref.sha1)); }
            catch (RuntimeException ignored) { }
        }
        return entry;
    }

    /** Called once Toolkit has built its window: loads the active profile's default if it's a file on disk. */
    public static void applyStartup()
    {
        startupDone = true;
        LanguageRef ref = profileDefault();
        if (ref == null || !ref.isFile()) return;
        RTranslationTable table = resolve(ref);
        if (table != null)
        {
            ResourceSystem.setLAMS(table);
            System.out.println("[Language] Loaded default language " + ref.describe());
        }
    }

    /** Called whenever the workspace changes: loads the default for any database/mod/archive that just opened. */
    public static void onWorkspaceUpdate()
    {
        if (!startupDone || Config.instance == null) return;
        int archives = ResourceSystem.getArchives().size();
        for (FileData database : new ArrayList<>(ResourceSystem.getDatabases()))
        {
            if (database.getFile() == null) continue;
            if (seen.add(database))
            {
                LanguageRef ref = archiveDefault(database.getFile());
                LanguageRef profileRef = profileDefault();
                if (ref == null && profileRef != null && !profileRef.isFile() && key(database.getFile()).equals(profileRef.source))
                    ref = profileRef;
                if (ref == null) continue;
                if (!tryApply(database, ref))
                {
                    pending.put(database, ref);
                    pendingArchives.put(database, archives);
                }
            }
            else if (pending.containsKey(database) && !Objects.equals(pendingArchives.get(database), archives))
            {
                pendingArchives.put(database, archives);
                if (tryApply(database, pending.get(database))) pending.remove(database);
            }
        }
    }

    private static boolean tryApply(FileData database, LanguageRef ref)
    {
        RTranslationTable table = resolve(ref);
        if (table == null) return false;
        ResourceSystem.setLAMS(table);
        System.out.println("[Language] Loaded default language " + ref.describe() + " for " + database.getName());
        return true;
    }
}
