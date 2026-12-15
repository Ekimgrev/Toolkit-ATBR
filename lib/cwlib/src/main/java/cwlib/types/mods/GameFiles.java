package cwlib.types.mods;

import cwlib.resources.RTranslationTable;
import cwlib.types.archives.FileArchive;
import cwlib.types.archives.Fart;
import cwlib.types.data.GUID;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.util.FileIO;

import java.io.File;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A game's files as the Toolkit sees them, without any GUI or global state: one or more
 * file databases (.map) that give every resource a path, GUID and SHA1, plus the archives
 * (.farc) that hold the data by SHA1, plus optional "loose" folders where the files are
 * extracted on disk under their game path. Read only.
 * <p>
 * Used by {@link GamePlanPack} to pull plans and everything they depend on out of a game.
 */
public class GameFiles
{
    /** One row of a game database. */
    public static final class Row
    {
        public final String path;
        public final GUID guid;
        public final SHA1 sha1;
        public final long size;

        public Row(String path, GUID guid, SHA1 sha1, long size)
        {
            this.path = path;
            this.guid = guid;
            this.sha1 = sha1;
            this.size = size;
        }

        /** File name without folders. */
        public String name()
        {
            int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
            return slash < 0 ? path : path.substring(slash + 1);
        }

        @Override
        public String toString() { return path + " (" + guid + ")"; }
    }

    private final Map<GUID, Row> byGuid = new LinkedHashMap<>();
    private final Map<String, Row> byPath = new HashMap<>();
    private final Map<String, List<Row>> byName = new HashMap<>();
    private final List<Fart> archives = new ArrayList<>();
    private final List<File> looseRoots = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private RTranslationTable translations;

    /** Warnings and things skipped while loading (unreadable maps or archives). */
    public List<String> notes() { return notes; }

    public int rowCount() { return byGuid.size(); }

    public int archiveCount() { return archives.size(); }

    public Iterable<Row> rows() { return byGuid.values(); }

    public RTranslationTable translations() { return translations; }

    public void setTranslations(RTranslationTable table) { this.translations = table; }

    public static String normalize(String path)
    {
        return path == null ? "" : path.replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    public Row get(GUID guid) { return guid == null ? null : byGuid.get(guid); }

    /** Exact (case and slash insensitive) path lookup. */
    public Row get(String path) { return byPath.get(normalize(path)); }

    /** Every row with this file name (case insensitive). */
    public List<Row> byFileName(String name)
    {
        List<Row> rows = byName.get(name.toLowerCase(Locale.ROOT));
        return rows == null ? List.of() : rows;
    }

    /** Adds a row. The first row seen for a GUID or a path wins, like the game's own database order. */
    public boolean addRow(Row row)
    {
        if (row == null || row.guid == null || byGuid.containsKey(row.guid)) return false;
        byGuid.put(row.guid, row);
        byPath.putIfAbsent(normalize(row.path), row);
        byName.computeIfAbsent(row.name().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(row);
        return true;
    }

    public void addArchive(Fart archive) { archives.add(archive); }

    /** A folder where files are stored on disk under their game path (eg. folder/gamedata/lbp2/x.plan). */
    public void addLooseRoot(File root)
    {
        if (root != null && root.isDirectory() && !looseRoots.contains(root)) looseRoots.add(root);
    }

    /** Loads a .map. Returns the rows added, or -1 when it isn't a readable game database. */
    public int addMap(File file)
    {
        try
        {
            FileDB db = new FileDB(file);
            int added = 0;
            for (FileDBRow row : db)
                if (addRow(new Row(row.getPath(), row.getGUID(), row.getSHA1(), row.getSize()))) added++;
            File base = db.getBase();
            if (base != null) addLooseRoot(base);
            return added;
        }
        catch (Throwable ex)
        {
            notes.add("Skipped " + file.getPath() + " (not a readable file database: " + ex.getMessage() + ")");
            return -1;
        }
    }

    public boolean addFarc(File file)
    {
        try
        {
            archives.add(new FileArchive(file));
            return true;
        }
        catch (Throwable ex)
        {
            notes.add("Skipped " + file.getPath() + " (not a readable FARC: " + ex.getMessage() + ")");
            return false;
        }
    }

    /**
     * Loads whatever the given files and folders hold: .map files are databases, .farc files are
     * archives, folders are searched (recursively) for both and are also used as loose-file roots.
     */
    public static GameFiles open(List<File> inputs, PrintStream log)
    {
        GameFiles game = new GameFiles();
        game.addInputs(inputs, log);
        return game;
    }

    /** What the Toolkit has loaded: every file database (not mods) and archive, as one game. */
    public static GameFiles fromLoaded()
    {
        GameFiles game = new GameFiles();
        game.addLoaded();
        return game;
    }

    /** Adds the file databases and archives the Toolkit has loaded. Returns the rows added. */
    public int addLoaded()
    {
        int added = 0;
        for (cwlib.types.swing.FileData database : cwlib.singleton.ResourceSystem.getDatabases())
        {
            if (!(database instanceof FileDB db) || db.getType() != cwlib.enums.DatabaseType.FILE_DATABASE) continue;
            for (FileDBRow row : db)
                if (addRow(new Row(row.getPath(), row.getGUID(), row.getSHA1(), row.getSize()))) added++;
            if (db.getBase() != null) addLooseRoot(db.getBase());
        }
        for (Fart archive : cwlib.singleton.ResourceSystem.getArchives()) addArchive(archive);
        return added;
    }

    /** Row and archive counts of what the Toolkit has loaded: {rows, archives}. */
    public static int[] loadedCounts()
    {
        int rows = 0;
        for (cwlib.types.swing.FileData database : cwlib.singleton.ResourceSystem.getDatabases())
            if (database instanceof FileDB db && db.getType() == cwlib.enums.DatabaseType.FILE_DATABASE)
                rows += db.getEntryCount();
        return new int[] { rows, cwlib.singleton.ResourceSystem.getArchives().size() };
    }

    /** See {@link #open}; adds to this game. */
    public void addInputs(List<File> inputs, PrintStream log)
    {
        GameFiles game = this;
        List<File> maps = new ArrayList<>(), farcs = new ArrayList<>();
        for (File input : inputs)
        {
            if (input.isDirectory())
            {
                game.addLooseRoot(input);
                scan(input, maps, farcs);
            }
            else if (input.isFile())
            {
                String name = input.getName().toLowerCase(Locale.ROOT);
                if (name.endsWith(".map")) maps.add(input);
                else if (name.endsWith(".farc")) farcs.add(input);
                else game.notes.add("Ignored " + input.getPath() + " (not a .map, .farc or folder)");
            }
            else game.notes.add("Not found: " + input.getPath());
        }
        maps.sort(null);
        farcs.sort(null);
        for (File map : maps)
        {
            int added = game.addMap(map);
            if (log != null && added >= 0) log.println("Loaded " + map.getPath() + ": " + added + " rows");
        }
        for (File farc : farcs)
        {
            boolean ok = game.addFarc(farc);
            if (log != null && ok) log.println("Loaded " + farc.getPath());
        }
    }

    private static void scan(File folder, List<File> maps, List<File> farcs)
    {
        File[] children = folder.listFiles();
        if (children == null) return;
        for (File child : children)
        {
            if (child.isDirectory()) { scan(child, maps, farcs); continue; }
            String name = child.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".map")) maps.add(child);
            else if (name.endsWith(".farc")) farcs.add(child);
        }
    }

    /** Data by hash, from the archives. */
    public byte[] extract(SHA1 sha1)
    {
        if (sha1 == null) return null;
        for (Fart archive : archives)
        {
            byte[] data = archive.extract(sha1);
            if (data != null) return data;
        }
        return null;
    }

    /** Data of a row: from the archives by hash, else from a loose file under its game path. */
    public byte[] extract(Row row)
    {
        if (row == null) return null;
        byte[] data = extract(row.sha1);
        if (data != null) return data;
        for (File root : looseRoots)
        {
            File file = new File(root, row.path);
            if (file.isFile())
            {
                byte[] loose = FileIO.read(file.getAbsolutePath());
                if (loose != null) return loose;
            }
        }
        return null;
    }
}
