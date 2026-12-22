package cwlib.types.mods;

import cwlib.enums.DLCFileFlags;
import cwlib.enums.ResourceType;
import cwlib.resources.RDLC;
import cwlib.resources.RPlan;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.dlc.DLCFile;
import cwlib.structs.dlc.DLCGUID;
import cwlib.types.SerializedResource;
import cwlib.types.archives.Fart;
import cwlib.types.archives.Fat;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.swing.FileData;
import cwlib.types.swing.FileNode;
import cwlib.util.Resources;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * DLC Dependency Checker: finds the retail DLC GUIDs a plan or mod refers to.
 * <p>
 * The game decides whether something is DLC from the central RDLC (.dlc) manifest, which maps
 * GUIDs to PSN entitlements. {@link Index} gathers every GUID listed in one or more RDLC resources:
 * the plan GUIDs (DLCFile.guids) and asset GUIDs (DLCFile.nonPlanGuids) of each DLC pack, and the
 * flagged GUIDs (RDLC.guids). A GUID can be listed by several packs (for example a pack and a
 * bundle), so every match is kept.
 * <p>
 * A scan walks a plan's (or every entry of a mod's) dependency table recursively, following hash
 * and GUID references into whatever is loaded (the mod itself, open databases and archives), with a
 * visited set so cycles can't loop. Each flagged GUID is reported with the pack(s) it belongs to,
 * whether it was referenced directly by the root or only through another dependency, and which
 * plan(s)/entries reference it. Hash dependencies that can't be found anywhere are listed
 * separately as unresolved; they are not DLC findings.
 */
public final class DlcChecker
{
    private DlcChecker() { }

    // ------------------------------------------------------------------ index

    /** One DLC pack entry (DLCFile) of an RDLC manifest. */
    public static final class Pack
    {
        public final String source;
        public final String directory, file, contentID, inGameCommerceID, categoryID;
        public final int flags;

        Pack(String source, DLCFile f)
        {
            this.source = source;
            this.directory = nz(f.directory);
            this.file = nz(f.file);
            this.contentID = nz(f.contentID);
            this.inGameCommerceID = nz(f.inGameCommerceID);
            this.categoryID = nz(f.categoryID);
            this.flags = f.flags;
        }

        /** Short name for the pack: its content ID, or its file/directory when it has none. */
        public String label()
        {
            if (!contentID.isEmpty()) return contentID;
            if (!file.isEmpty()) return file;
            if (!directory.isEmpty()) return directory;
            return "(unnamed pack)";
        }

        /** "directory/file" as stored in the manifest. */
        public String location()
        {
            if (directory.isEmpty()) return file;
            if (file.isEmpty()) return directory;
            return directory.endsWith("/") ? directory + file : directory + "/" + file;
        }
    }

    /** What the manifests say about one GUID. */
    public static final class GuidInfo
    {
        public final long guid;
        /** Packs listing this GUID (plan or asset list). */
        public final List<Pack> packs = new ArrayList<>();
        /** Flags from RDLC.guids (DLCGUID) entries for this GUID, or null if it isn't listed there. */
        public Integer manifestFlags;
        public final List<String> manifestSources = new ArrayList<>();

        GuidInfo(long guid) { this.guid = guid; }
    }

    /** All GUIDs known to be DLC, from one or more RDLC manifests. */
    public static final class Index
    {
        private final Map<Long, GuidInfo> guids = new LinkedHashMap<>();
        public final List<String> sources = new ArrayList<>();
        public final List<Pack> packs = new ArrayList<>();
        public final List<String> problems = new ArrayList<>();

        public boolean isEmpty() { return sources.isEmpty(); }
        public int size() { return guids.size(); }
        public GuidInfo get(GUID guid) { return guid == null ? null : guids.get(guid.getValue()); }
        public GuidInfo get(long guid) { return guids.get(guid); }

        private GuidInfo info(GUID guid)
        {
            return guids.computeIfAbsent(guid.getValue(), GuidInfo::new);
        }

        /** Adds one manifest. Returns false (and records a problem) if the data isn't an RDLC. */
        public boolean add(String source, byte[] data)
        {
            RDLC dlc;
            try
            {
                if (data == null || Resources.getResourceType(data) != ResourceType.DOWNLOADABLE_CONTENT)
                {
                    problems.add(source + " is not a DLC manifest (.dlc)");
                    return false;
                }
                dlc = new SerializedResource(data).loadResource(RDLC.class);
            }
            catch (Throwable ex)
            {
                problems.add("Couldn't read " + source + ": " + ex.getMessage());
                return false;
            }
            if (dlc == null)
            {
                problems.add("Couldn't read " + source);
                return false;
            }
            add(source, dlc);
            return true;
        }

        public void add(String source, RDLC dlc)
        {
            if (dlc == null) return;
            sources.add(source);
            if (dlc.files != null)
            {
                for (DLCFile f : dlc.files)
                {
                    if (f == null) continue;
                    Pack pack = new Pack(source, f);
                    packs.add(pack);
                    if (f.guids != null)
                        for (GUID g : f.guids) addPack(g, pack);
                    if (f.nonPlanGuids != null)
                        for (GUID g : f.nonPlanGuids) addPack(g, pack);
                }
            }
            if (dlc.guids != null)
            {
                for (DLCGUID d : dlc.guids)
                {
                    if (d == null || d.guid == null) continue;
                    GuidInfo info = info(d.guid);
                    info.manifestFlags = info.manifestFlags == null ? d.flags : (info.manifestFlags | d.flags);
                    if (!info.manifestSources.contains(source)) info.manifestSources.add(source);
                }
            }
        }

        private void addPack(GUID g, Pack pack)
        {
            if (g == null) return;
            GuidInfo info = info(g);
            if (!info.packs.contains(pack)) info.packs.add(pack);
        }

        /** Adds everything from another index (eg. manifests loaded by hand). */
        public void merge(Index other)
        {
            if (other == null || other == this) return;
            for (String s : other.sources) if (!sources.contains(s)) sources.add(s);
            packs.addAll(other.packs);
            problems.addAll(other.problems);
            for (GuidInfo o : other.guids.values())
            {
                GuidInfo mine = guids.computeIfAbsent(o.guid, GuidInfo::new);
                for (Pack p : o.packs) if (!mine.packs.contains(p)) mine.packs.add(p);
                if (o.manifestFlags != null)
                    mine.manifestFlags = mine.manifestFlags == null ? o.manifestFlags : (mine.manifestFlags | o.manifestFlags);
                for (String s : o.manifestSources) if (!mine.manifestSources.contains(s)) mine.manifestSources.add(s);
            }
        }

        public String describeSources()
        {
            if (sources.isEmpty()) return "none loaded";
            return String.join(", ", sources);
        }
    }

    /** Readable DLCFileFlags flags, eg. "OWNED, IS_BETA". Empty when none. */
    public static String flagNames(int flags)
    {
        List<String> names = new ArrayList<>();
        if ((flags & DLCFileFlags.OWNED) != 0) names.add("OWNED");
        if ((flags & DLCFileFlags.AUTO_ADD_DISABLED) != 0) names.add("AUTO_ADD_DISABLED");
        if ((flags & DLCFileFlags.IS_GOTY_GIVEAWAY) != 0) names.add("IS_GOTY_GIVEAWAY");
        if ((flags & DLCFileFlags.IS_BETA) != 0) names.add("IS_BETA");
        int known = DLCFileFlags.OWNED | DLCFileFlags.AUTO_ADD_DISABLED | DLCFileFlags.IS_GOTY_GIVEAWAY | DLCFileFlags.IS_BETA;
        if ((flags & ~known) != 0) names.add(String.format("0x%X", flags & ~known));
        return String.join(", ", names);
    }

    // ------------------------------------------------------------------ sources

    /** Where the scanner finds the data and paths behind GUIDs and hashes. */
    public interface Source
    {
        byte[] byGuid(GUID guid);
        byte[] byHash(SHA1 sha1);
        /** Path of the GUID in a loaded database, or null. */
        String pathOfGuid(GUID guid);
        /** Path of the hash in a loaded database, or null. */
        String pathOfHash(SHA1 sha1);
        /** GUID stored for a hash in a loaded database, or null. */
        GUID guidOfHash(SHA1 sha1);
    }

    /** Looks resources up in the given databases (mods, FileDBs, profiles) and archives, in order. */
    public static final class Databases implements Source
    {
        public final List<FileData> databases = new ArrayList<>();
        public final List<Fart> archives = new ArrayList<>();

        public Databases add(FileData db) { if (db != null && !databases.contains(db)) databases.add(db); return this; }
        public Databases add(Fart a) { if (a != null && !archives.contains(a)) archives.add(a); return this; }

        /** Everything currently open in Toolkit. */
        public static Databases loaded()
        {
            Databases d = new Databases();
            try
            {
                for (FileData db : ResourceSystem.getDatabases()) d.add(db);
                for (Fart a : ResourceSystem.getArchives()) d.add(a);
            }
            catch (Throwable ignored) { }
            return d;
        }

        private FileEntry entry(GUID guid)
        {
            if (guid == null) return null;
            for (FileData db : databases)
                try { FileEntry e = db.get(guid); if (e != null) return e; } catch (Throwable ignored) { }
            return null;
        }

        private FileEntry entry(SHA1 sha1)
        {
            if (sha1 == null) return null;
            for (FileData db : databases)
                try { FileEntry e = db.get(sha1); if (e != null) return e; } catch (Throwable ignored) { }
            return null;
        }

        private byte[] extract(FileEntry e)
        {
            if (e == null) return null;
            try
            {
                byte[] data = e.getSource() != null ? e.getSource().extract(e.getSHA1()) : null;
                if (data != null) return data;
            }
            catch (Throwable ignored) { }
            try { return ResourceSystem.extract(e); } catch (Throwable ignored) { }
            return null;
        }

        @Override public byte[] byGuid(GUID guid) { return extract(entry(guid)); }

        @Override public byte[] byHash(SHA1 sha1)
        {
            if (sha1 == null) return null;
            for (FileData db : databases)
                try { byte[] d = db.extract(sha1); if (d != null) return d; } catch (Throwable ignored) { }
            for (Fart a : archives)
                try { byte[] d = a.extract(sha1); if (d != null) return d; } catch (Throwable ignored) { }
            return extract(entry(sha1));
        }

        @Override public String pathOfGuid(GUID guid) { FileEntry e = entry(guid); return e == null ? null : e.getPath(); }
        @Override public String pathOfHash(SHA1 sha1) { FileEntry e = entry(sha1); return e == null ? null : e.getPath(); }

        @Override public GUID guidOfHash(SHA1 sha1)
        {
            FileEntry e = entry(sha1);
            return e instanceof FileDBRow row ? row.getGUID() : null;
        }
    }

    // ------------------------------------------------------------------ manifests

    /** Loads every RDLC (.dlc) found in the databases and archives currently open in Toolkit. */
    public static Index loadedManifests()
    {
        return findManifests(Databases.loaded());
    }

    /** Loads every RDLC (.dlc) found in the given databases and archives. */
    public static Index findManifests(Databases from)
    {
        Index index = new Index();
        Set<String> seen = new HashSet<>();
        for (FileData db : from.databases)
        {
            List<FileEntry> entries = new ArrayList<>();
            if (db instanceof FileDB fileDB)
            {
                for (FileDBRow row : fileDB) entries.add(row);
            }
            else collectEntries(db.getRoot(), entries, Collections.newSetFromMap(new IdentityHashMap<>()));
            for (FileEntry e : entries)
            {
                String path = e.getPath() == null ? "" : e.getPath().toLowerCase();
                boolean named = path.endsWith(".dlc");
                byte[] data = null;
                if (!named)
                {
                    // Profiles and saves don't always keep paths; look at the resource type.
                    try { data = db.extract(e.getSHA1()); } catch (Throwable ignored) { }
                    if (data == null || Resources.getResourceType(data) != ResourceType.DOWNLOADABLE_CONTENT) continue;
                }
                if (data == null) try { data = db.extract(e.getSHA1()); } catch (Throwable ignored) { }
                if (data == null) try { data = ResourceSystem.extract(e); } catch (Throwable ignored) { }
                String key = e.getSHA1() != null ? e.getSHA1().toString() : path;
                if (!seen.add(key)) continue;
                String label = (e.getPath() != null ? e.getPath() : key) + " (" + db.getName() + ")";
                if (data == null) { index.problems.add("Couldn't extract " + label); continue; }
                index.add(label, data);
            }
        }
        for (Fart a : from.archives)
        {
            String archiveName = a.getFile() != null ? a.getFile().getName() : "archive";
            try
            {
                for (Fat fat : a)
                {
                    byte[] data;
                    try { data = fat.extract(); } catch (Throwable ex) { continue; }
                    if (data == null || Resources.getResourceType(data) != ResourceType.DOWNLOADABLE_CONTENT) continue;
                    if (!seen.add(fat.getSHA1().toString())) continue;
                    index.add(fat.getSHA1() + ".dlc (" + archiveName + ")", data);
                }
            }
            catch (Throwable ignored) { }
        }
        return index;
    }

    private static void collectEntries(FileNode node, List<FileEntry> out, Set<FileNode> seen)
    {
        if (node == null || !seen.add(node)) return;
        if (node.getEntry() != null) out.add(node.getEntry());
        for (int i = 0; i < node.getChildCount(); i++)
            collectEntries((FileNode) node.getChildAt(i), out, seen);
    }

    /** Reads an RDLC (.dlc) file from disk into the index. Returns false if it isn't a manifest. */
    public static boolean loadManifestFile(Index index, File file)
    {
        try
        {
            return index.add(file.getName(), Files.readAllBytes(file.toPath()));
        }
        catch (Throwable ex)
        {
            index.problems.add("Couldn't read " + file.getName() + ": " + ex.getMessage());
            return false;
        }
    }

    // ------------------------------------------------------------------ results

    /** One DLC GUID found while scanning. */
    public static final class Hit
    {
        public final GUID guid;
        public final GuidInfo info;
        public String path;
        public String type = "";
        public boolean direct;
        public boolean transitive;
        public final LinkedHashSet<String> referencedBy = new LinkedHashSet<>();
        /** Resources the GUID was referenced from, when not the root itself. */
        public final LinkedHashSet<String> via = new LinkedHashSet<>();

        Hit(GUID guid, GuidInfo info) { this.guid = guid; this.info = info; }

        public String reference() { return direct && transitive ? "Direct + transitive" : direct ? "Direct" : "Transitive"; }

        public String packs()
        {
            List<String> out = new ArrayList<>();
            for (Pack p : info.packs) if (!out.contains(p.label())) out.add(p.label());
            if (out.isEmpty() && info.manifestFlags != null) out.add("(DLC GUID list)");
            return String.join("; ", out);
        }

        public String locations()
        {
            List<String> out = new ArrayList<>();
            for (Pack p : info.packs) if (!p.location().isEmpty() && !out.contains(p.location())) out.add(p.location());
            return String.join("; ", out);
        }

        public String flags()
        {
            LinkedHashSet<String> out = new LinkedHashSet<>();
            for (Pack p : info.packs) { String f = flagNames(p.flags); if (!f.isEmpty()) out.add(f); }
            if (info.manifestFlags != null) { String f = flagNames(info.manifestFlags); out.add(f.isEmpty() ? "listed" : f); }
            return String.join("; ", out);
        }
    }

    public static final class Result
    {
        public String target = "";
        /** "plan", "mod" or "file". */
        public String kind = "file";
        public final List<Hit> hits = new ArrayList<>();
        /** Roots scanned: plan names / mod entry paths. */
        public final List<String> roots = new ArrayList<>();
        public int plans;
        public int entries;
        /** Distinct GUIDs checked against the manifests. */
        public int guidsChecked;
        /** Distinct resources whose dependency tables were read. */
        public int resourcesRead;
        public final LinkedHashSet<String> unresolved = new LinkedHashSet<>();
        public final List<String> notes = new ArrayList<>();

        public boolean clean() { return hits.isEmpty(); }

        public int packCount()
        {
            Set<Pack> set = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Hit h : hits) set.addAll(h.info.packs);
            return set.size();
        }

        public String summary()
        {
            int others = entries - plans;
            String scope = kind.equals("mod")
                ? plans + " plan" + (plans == 1 ? "" : "s") + " and " + others + " other entr" + (others == 1 ? "y" : "ies")
                : kind.equals("plan") ? plans + " plan" + (plans == 1 ? "" : "s") : "1 file";
            if (hits.isEmpty())
                return "No DLC dependencies found across " + scope + " (" + guidsChecked + " GUID" + (guidsChecked == 1 ? "" : "s") + " checked)";
            int packs = packCount();
            return "Found " + hits.size() + " DLC GUID" + (hits.size() == 1 ? "" : "s") + " across " + packs + " pack" + (packs == 1 ? "" : "s")
                + " in " + scope;
        }

        public String report(Index index)
        {
            StringBuilder sb = new StringBuilder();
            sb.append("DLC Dependency Check: ").append(target).append('\n');
            sb.append("DLC manifests: ").append(index == null ? "none" : index.describeSources()).append('\n');
            sb.append(summary()).append('\n');
            if (!hits.isEmpty())
            {
                sb.append('\n');
                for (Hit h : hits)
                {
                    sb.append(h.guid).append("  ").append(h.reference()).append('\n');
                    for (Pack p : h.info.packs)
                    {
                        sb.append("    Pack: ").append(p.label());
                        if (!p.location().isEmpty()) sb.append("  [").append(p.location()).append(']');
                        if (!p.inGameCommerceID.isEmpty()) sb.append("  commerce ID ").append(p.inGameCommerceID);
                        String f = flagNames(p.flags);
                        if (!f.isEmpty()) sb.append("  flags ").append(f);
                        sb.append('\n');
                    }
                    if (h.info.manifestFlags != null)
                        sb.append("    DLC GUID list flags: ").append(flagNames(h.info.manifestFlags).isEmpty() ? "(none)" : flagNames(h.info.manifestFlags)).append('\n');
                    sb.append("    Resource: ").append(h.path == null ? "(path unknown)" : h.path)
                        .append(h.type.isEmpty() ? "" : "  (" + h.type + ")").append('\n');
                    sb.append("    Referenced by: ").append(String.join(", ", h.referencedBy)).append('\n');
                    if (!h.via.isEmpty()) sb.append("    Through: ").append(String.join(", ", h.via)).append('\n');
                }
            }
            if (!unresolved.isEmpty())
            {
                sb.append('\n').append("Unresolved hash dependencies (not found in the mod or loaded files; not DLC findings): ")
                    .append(unresolved.size()).append('\n');
                for (String u : unresolved) sb.append("    ").append(u).append('\n');
            }
            for (String n : notes) sb.append("Note: ").append(n).append('\n');
            return sb.toString();
        }
    }

    // ------------------------------------------------------------------ scanning

    /** Scans one plan (its own GUID, if known, plus everything it depends on). */
    public static Result scanPlan(String name, GUID ownGuid, byte[] data, Index index, Source source)
    {
        Result r = new Result();
        r.target = name;
        r.kind = "plan";
        Scan s = new Scan(index, source, r);
        r.plans = 1;
        r.entries = 1;
        r.roots.add(name);
        s.root(name, ownGuid, null, data, ResourceType.PLAN);
        s.finish();
        return r;
    }

    /** Scans a plan entry that lives in a database (uses the entry's GUID and data). */
    public static Result scanPlanEntry(FileEntry entry, Index index, Source source)
    {
        GUID guid = entry instanceof FileDBRow row ? row.getGUID() : null;
        byte[] data = null;
        try { data = entry.getSource() != null ? entry.getSource().extract(entry.getSHA1()) : null; } catch (Throwable ignored) { }
        if (data == null) try { data = ResourceSystem.extract(entry); } catch (Throwable ignored) { }
        return scanPlan(entry.getPath(), guid, data, index, source);
    }

    /** Scans every entry in a mod: each plan and every other resource, with their dependencies. */
    public static Result scanMod(String name, Mod mod, Index index, Databases loaded)
    {
        Result r = new Result();
        r.target = name;
        r.kind = "mod";
        Databases all = new Databases().add(mod);
        if (loaded != null)
        {
            for (FileData db : loaded.databases) all.add(db);
            for (Fart a : loaded.archives) all.add(a);
        }
        Scan s = new Scan(index, all, r);
        for (FileDBRow row : mod)
        {
            byte[] data = null;
            try { data = mod.extract(row.getSHA1()); } catch (Throwable ignored) { }
            ResourceType type = data == null ? ResourceType.INVALID : Resources.getResourceType(data);
            String label = row.getPath();
            if (type == ResourceType.PLAN)
            {
                r.plans++;
                String title = planTitle(data);
                if (title != null && !title.isEmpty()) label = row.getPath() + " (\"" + title + "\")";
            }
            r.entries++;
            r.roots.add(label);
            s.root(label, row.getGUID(), row.getSHA1(), data, type);
        }
        s.finish();
        return r;
    }

    /** Scans a .plan or .mod file from disk. Other resources are scanned like a plan. */
    public static Result scanFile(File file, Index index, Databases loaded) throws Exception
    {
        String lower = file.getName().toLowerCase();
        if (lower.endsWith(".mod"))
        {
            Mod mod = openMod(file);
            return scanMod(file.getName(), mod, index, loaded);
        }
        byte[] data = Files.readAllBytes(file.toPath());
        Databases src = loaded != null ? loaded : Databases.loaded();
        Result r = scanPlan(file.getName(), null, data, index, src);
        ResourceType type = Resources.getResourceType(data);
        if (type != ResourceType.PLAN)
        {
            r.kind = "file";
            r.plans = 0;
            r.notes.add("This file is " + (type == ResourceType.INVALID ? "not a recognized resource" : "a " + type + " resource") + ", not a .plan; its dependencies were still checked.");
        }
        return r;
    }

    /** Opens a .mod (zip, legacy or encrypted legacy). */
    public static Mod openMod(File file) throws Exception
    {
        byte[] head = new byte[4];
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) { raf.readFully(head); }
        int magic = ((head[0] & 0xff) << 24) | ((head[1] & 0xff) << 16) | ((head[2] & 0xff) << 8) | (head[3] & 0xff);
        if (magic == 1347093252) return new Mod(file); // zip
        Mod legacy = Mod.fromLegacyMod(file);
        if (legacy == null) throw new java.io.IOException(file.getName() + " isn't a mod Toolkit can read");
        return legacy;
    }

    static String planTitle(byte[] data)
    {
        try
        {
            RPlan plan = new SerializedResource(data).loadResource(RPlan.class);
            if (plan != null && plan.inventoryData != null && plan.inventoryData.userCreatedDetails != null)
                return plan.inventoryData.userCreatedDetails.name;
        }
        catch (Throwable ignored) { }
        return null;
    }

    private static final class Scan
    {
        final Index index;
        final Source source;
        final Result result;
        final Map<Long, Hit> hits = new LinkedHashMap<>();
        final Set<Long> checked = new HashSet<>();
        final Set<String> read = new HashSet<>();

        Scan(Index index, Source source, Result result)
        {
            this.index = index;
            this.source = source;
            this.result = result;
        }

        void finish()
        {
            result.hits.addAll(hits.values());
            result.guidsChecked = checked.size();
            result.resourcesRead = read.size();
        }

        static String key(GUID g, SHA1 h)
        {
            return (g != null ? g.toString() : "-") + "/" + (h != null ? h.toString() : "-");
        }

        void root(String label, GUID ownGuid, SHA1 ownHash, byte[] data, ResourceType type)
        {
            Set<String> visited = new HashSet<>();
            visited.add(key(ownGuid, ownHash));
            if (ownHash != null) visited.add(key(null, ownHash));
            if (data != null) visited.add(SHA1.fromBuffer(data).toString());
            if (ownGuid != null) check(ownGuid, true, label, null, label, typeName(type));
            if (data == null)
            {
                if (ownHash != null) result.unresolved.add(ownHash + " (" + label + ")");
                return;
            }
            read.add(SHA1.fromBuffer(data).toString());
            walk(label, data, true, label, visited, 0);
        }

        void walk(String rootLabel, byte[] data, boolean direct, String from, Set<String> visited, int depth)
        {
            if (depth > 256) return;
            Collection<ResourceDescriptor> deps;
            try { deps = Resources.getDependencyTable(data); }
            catch (Throwable ex) { return; }
            if (deps == null) return;
            for (ResourceDescriptor d : deps)
            {
                if (d == null) continue;
                GUID guid = d.isGUID() ? d.getGUID() : null;
                SHA1 hash = d.isHash() ? d.getSHA1() : null;
                String type = typeName(d.getType());

                byte[] child = null;
                if (hash != null)
                {
                    try { child = source.byHash(hash); } catch (Throwable ignored) { }
                    if (guid == null) try { guid = source.guidOfHash(hash); } catch (Throwable ignored) { }
                }
                if (child == null && guid != null)
                    try { child = source.byGuid(guid); } catch (Throwable ignored) { }

                String path = null;
                if (guid != null) try { path = source.pathOfGuid(guid); } catch (Throwable ignored) { }
                if (path == null && hash != null) try { path = source.pathOfHash(hash); } catch (Throwable ignored) { }

                if (guid != null) check(guid, direct, rootLabel, direct ? null : from, path, type);

                if (hash != null && child == null)
                    result.unresolved.add(hash + (path != null ? " (" + path + ")" : "") + ", referenced by " + rootLabel);

                boolean seen = !visited.add(key(guid, hash));
                if (hash != null) seen |= !visited.add(key(null, hash));
                if (child != null)
                {
                    String ck = SHA1.fromBuffer(child).toString();
                    if (!visited.add(ck)) seen = true;
                    if (!seen && d.getType() != ResourceType.SCRIPT)
                    {
                        read.add(ck);
                        String childLabel = path != null ? path : (guid != null ? guid.toString() : String.valueOf(hash));
                        walk(rootLabel, child, false, childLabel, visited, depth + 1);
                    }
                }
            }
        }

        void check(GUID guid, boolean direct, String rootLabel, String via, String path, String type)
        {
            checked.add(guid.getValue());
            GuidInfo info = index == null ? null : index.get(guid);
            if (info == null) return;
            Hit hit = hits.get(guid.getValue());
            if (hit == null)
            {
                hit = new Hit(guid, info);
                hits.put(guid.getValue(), hit);
            }
            if (direct) hit.direct = true; else hit.transitive = true;
            hit.referencedBy.add(rootLabel);
            if (via != null) hit.via.add(via);
            if (hit.path == null && path != null) hit.path = path;
            if (hit.type.isEmpty() && type != null) hit.type = type;
        }
    }

    static String typeName(ResourceType t)
    {
        if (t == null || t == ResourceType.INVALID) return "";
        String ext = t.getExtension();
        return t.name() + (ext == null || ext.isEmpty() ? "" : " " + ext);
    }

    static String nz(String s) { return s == null ? "" : s; }
}
