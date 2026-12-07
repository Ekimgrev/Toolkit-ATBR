package toolkit.molviewer;

import cwlib.enums.DatabaseType;
import cwlib.singleton.ResourceSystem;
import cwlib.types.archives.Fart;
import cwlib.types.archives.FileArchive;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileData;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * Where the viewer looks up materials (.gmat) and textures that a mesh references.
 */
public interface TextureSource
{
    /** Returns the raw resource for a descriptor, or null when it can't be found. */
    byte[] extract(ResourceDescriptor descriptor);

    /** Short human description, shown in the side panel. */
    String describe();

    /** Resolves through whatever the Toolkit has loaded (databases, mods, archives). */
    static TextureSource toolkit()
    {
        return new TextureSource()
        {
            @Override
            public byte[] extract(ResourceDescriptor descriptor)
            {
                if (descriptor == null) return null;
                try { return ResourceSystem.extract(descriptor); }
                catch (Exception ex) { return null; }
            }

            @Override
            public String describe()
            {
                return "Toolkit's loaded databases/archives";
            }
        };
    }

    /**
     * Standalone lookup: any number of folders (files named by SHA1 / g&lt;GUID&gt; or simply
     * hashed), FileDB maps (.map), mods (.mod) and archives (.farc).
     */
    class Local implements TextureSource
    {
        private final List<FileData> databases = new ArrayList<>();
        private final List<Fart> archives = new ArrayList<>();
        private final List<File> folders = new ArrayList<>();
        private final HashMap<SHA1, File> byHash = new HashMap<>();
        private final HashMap<Long, File> byGuid = new HashMap<>();
        private final List<String> names = new ArrayList<>();
        /** Files larger than this are never hashed while indexing folders. */
        static final long MAX_HASHED_FILE = 32L * 1024 * 1024;
        static final int MAX_FOLDER_FILES = 20000;

        public boolean isEmpty() { return this.names.isEmpty(); }

        public List<String> getNames() { return this.names; }

        /**
         * Adds a folder, .map, .mod or .farc.
         *
         * @throws IllegalArgumentException with a user-facing message when it can't be used
         */
        public void add(File file) { this.add(file, true); }

        /** Like {@link #add(File)}; a non-recursive folder only looks at its own files. */
        public void add(File file, boolean recursive)
        {
            if (file == null || !file.exists())
                throw new IllegalArgumentException("Not found: " + file);
            String lower = file.getName().toLowerCase(Locale.ROOT);
            try
            {
                if (file.isDirectory()) this.addFolder(file, recursive);
                else if (lower.endsWith(".farc")) this.archives.add(new FileArchive(file));
                else if (lower.endsWith(".mod") || (!lower.endsWith(".map") && !lower.endsWith(".farc") && isMod(file)))
                    this.databases.add(new Mod(file));
                else if (lower.endsWith(".map")) this.databases.add(new FileDB(file));
                else throw new IllegalArgumentException(file.getName() + " isn't a folder, .map, .mod or .farc (a Toolkit .mod is recognised by its contents, whatever the extension).");
            }
            catch (IllegalArgumentException ex) { throw ex; }
            catch (Exception ex)
            {
                throw new IllegalArgumentException("Couldn't open " + file.getName() + ": " +
                                                   MolModel.describe(ex), ex);
            }
            if (!this.names.contains(file.getAbsolutePath())) this.names.add(file.getAbsolutePath());
        }

        /** A Toolkit mod is a zip holding config.json and data.map, whatever its extension (.bin too). */
        static boolean isMod(File file)
        {
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file))
            {
                return zip.getEntry("config.json") != null && zip.getEntry("data.map") != null;
            }
            catch (Exception ex) { return false; }
        }

        private void addFolder(File folder, boolean recursive)
        {
            this.folders.add(folder);
            ArrayList<File> stack = new ArrayList<>();
            stack.add(folder);
            int seen = 0;
            while (!stack.isEmpty() && seen < MAX_FOLDER_FILES)
            {
                File dir = stack.remove(stack.size() - 1);
                File[] children = dir.listFiles();
                if (children == null) continue;
                for (File child : children)
                {
                    if (child.isDirectory()) { if (recursive) stack.add(child); continue; }
                    if (++seen > MAX_FOLDER_FILES) break;
                    this.indexFile(child);
                }
            }
        }

        private void indexFile(File file)
        {
            String base = file.getName().replaceFirst("[.][^.]+$", "").toLowerCase(Locale.ROOT);
            if (base.matches("[0-9a-f]{40}")) { this.byHash.putIfAbsent(new SHA1(base), file); return; }
            if (base.matches("g[0-9]+"))
            {
                try { this.byGuid.putIfAbsent(Long.parseLong(base.substring(1)), file); return; }
                catch (NumberFormatException ignored) { }
            }
            String lower = file.getName().toLowerCase(Locale.ROOT);
            if (!(lower.endsWith(".tex") || lower.endsWith(".gtf") || lower.endsWith(".gmat") ||
                  lower.endsWith(".dds") || lower.endsWith(".bin") || !lower.contains(".")))
                return;
            if (file.length() > MAX_HASHED_FILE) return;
            try { this.byHash.putIfAbsent(SHA1.fromBuffer(Files.readAllBytes(file.toPath())), file); }
            catch (Exception ignored) { }
        }

        @Override
        public byte[] extract(ResourceDescriptor descriptor)
        {
            if (descriptor == null) return null;
            SHA1 sha1 = descriptor.isHash() ? descriptor.getSHA1() : null;
            if (descriptor.isGUID())
            {
                GUID guid = descriptor.getGUID();
                File file = this.byGuid.get(guid.getValue());
                if (file != null) { byte[] data = read(file); if (data != null) return data; }
                for (FileData database : this.databases)
                {
                    FileEntry entry;
                    try { entry = database.get(guid); }
                    catch (Exception ex) { continue; }
                    if (entry == null) continue;
                    if (sha1 == null) sha1 = entry.getSHA1();
                    byte[] data = this.fromDatabase(database, entry);
                    if (data != null) return data;
                }
            }
            if (sha1 == null) return null;
            File file = this.byHash.get(sha1);
            if (file != null) { byte[] data = read(file); if (data != null) return data; }
            for (Fart archive : this.archives)
            {
                try
                {
                    byte[] data = archive.extract(sha1);
                    if (data != null) return data;
                }
                catch (Exception ignored) { }
            }
            for (FileData database : this.databases)
            {
                if (database.getType() == DatabaseType.FILE_DATABASE) continue;
                try
                {
                    byte[] data = database.extract(sha1);
                    if (data != null) return data;
                }
                catch (Exception ignored) { }
            }
            return null;
        }

        private byte[] fromDatabase(FileData database, FileEntry entry)
        {
            if (database.getType() != DatabaseType.FILE_DATABASE)
            {
                try { return database.extract(entry.getSHA1()); }
                catch (Exception ex) { return null; }
            }
            // A .map only knows paths and hashes: try the archives/folders by hash, then the
            // path relative to the map's folder and its parents (game/output/blurayguids.map).
            SHA1 sha1 = entry.getSHA1();
            if (sha1 != null)
            {
                File file = this.byHash.get(sha1);
                if (file != null) return read(file);
                for (Fart archive : this.archives)
                {
                    try { byte[] data = archive.extract(sha1); if (data != null) return data; }
                    catch (Exception ignored) { }
                }
            }
            File base = database.getFile() == null ? null : database.getFile().getAbsoluteFile().getParentFile();
            for (int depth = 0; base != null && depth < 4; ++depth, base = base.getParentFile())
            {
                File candidate = new File(base, entry.getPath());
                if (candidate.isFile()) return read(candidate);
            }
            return null;
        }

        private static byte[] read(File file)
        {
            try { return Files.readAllBytes(file.toPath()); }
            catch (Exception ex) { return null; }
        }

        @Override
        public String describe()
        {
            if (this.names.isEmpty()) return "none";
            ArrayList<String> shortNames = new ArrayList<>();
            for (String name : this.names) shortNames.add(new File(name).getName() + (new File(name).isDirectory() ? "/" : ""));
            return String.join(", ", shortNames);
        }
    }

    /** Tries each source in order. */
    static TextureSource chain(TextureSource... sources)
    {
        return new TextureSource()
        {
            @Override
            public byte[] extract(ResourceDescriptor descriptor)
            {
                for (TextureSource source : sources)
                {
                    if (source == null) continue;
                    byte[] data = source.extract(descriptor);
                    if (data != null) return data;
                }
                return null;
            }

            @Override
            public String describe()
            {
                ArrayList<String> parts = new ArrayList<>();
                for (TextureSource source : sources)
                {
                    if (source == null) continue;
                    String text = source.describe();
                    if (!text.equals("none")) parts.add(text);
                }
                return parts.isEmpty() ? "none (add a folder, .map, .farc or .mod from the File menu)" : String.join("; ", parts);
            }
        };
    }
}
