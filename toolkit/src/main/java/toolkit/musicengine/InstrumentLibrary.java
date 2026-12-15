package toolkit.musicengine;

import cwlib.resources.RInstrument;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import toolkit.utilities.music.InstrumentNames;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the engine finds instruments (.rinst) and samples (.smp): the song's own mod, any instrument packs the
 * user adds (eg. a .mod made with Tools > Pack Game Plans into Mod...), and, when {@link #useToolkitData} is on,
 * the Toolkit's loaded databases and archives. Sources added later win over earlier ones.
 */
public final class InstrumentLibrary
{
    private final List<FileDB> sources = new ArrayList<>();
    private final List<String> sourceNames = new ArrayList<>();
    private final Map<String, LoadedInstrument> cache = new HashMap<>();
    /** Also look in the Toolkit's loaded game data (ResourceSystem). */
    public boolean useToolkitData;

    public synchronized void addSource(FileDB db, String name)
    {
        if (db == null || this.sources.contains(db)) return;
        this.sources.add(0, db);
        this.sourceNames.add(0, name);
        this.cache.clear();
    }

    /** Adds an instrument pack (.mod, or a FileDB .map whose data is in the Toolkit's archives). */
    public FileDB addFile(File file) throws Exception
    {
        String n = file.getName().toLowerCase();
        FileDB db = n.endsWith(".map") ? new FileDB(file) : new Mod(file);
        this.addSource(db, file.getName());
        return db;
    }

    public synchronized List<String> describeSources()
    {
        List<String> list = new ArrayList<>(this.sourceNames);
        if (this.useToolkitData) list.add("Toolkit's loaded game data");
        return list;
    }

    public synchronized void clearCache() { this.cache.clear(); }

    private FileEntry find(GUID guid, SHA1 sha1, FileDB[] holder)
    {
        for (FileDB db : this.sources)
        {
            FileDBRow row = guid != null ? db.get(guid) : sha1 != null ? db.get(sha1) : null;
            if (row != null) { holder[0] = db; return row; }
        }
        if (!this.useToolkitData) return null;
        try { return guid != null ? ResourceSystem.get(guid) : sha1 != null ? ResourceSystem.get(sha1) : null; }
        catch (Throwable ex) { return null; }
    }

    private byte[] extract(FileEntry entry, FileDB from)
    {
        byte[] data = null;
        if (from != null)
        {
            try { data = from.extract(entry.getSHA1()); } catch (Throwable ignored) { }
        }
        if (data == null && this.useToolkitData)
        {
            try { data = ResourceSystem.extract(entry); } catch (Throwable ignored) { }
        }
        return data;
    }

    /** Name / path / GM program for an instrument reference, looked up in the sources. */
    public InstrumentNames.Info describe(ResourceDescriptor descriptor)
    {
        FileDB[] holder = new FileDB[1];
        GUID guid = descriptor != null && descriptor.isGUID() ? descriptor.getGUID() : null;
        SHA1 sha1 = descriptor != null && descriptor.isHash() ? descriptor.getSHA1() : null;
        find(guid, sha1, holder);
        return InstrumentNames.resolve(descriptor, holder[0]);
    }

    /** Loads (and caches) an instrument with its samples. Never null; check {@link LoadedInstrument#error}. */
    public synchronized LoadedInstrument load(ResourceDescriptor descriptor)
    {
        String key = String.valueOf(descriptor);
        LoadedInstrument cached = this.cache.get(key);
        if (cached != null) return cached;
        FileDB[] holder = new FileDB[1];
        GUID guid = descriptor != null && descriptor.isGUID() ? descriptor.getGUID() : null;
        SHA1 sha1 = descriptor != null && descriptor.isHash() ? descriptor.getSHA1() : null;
        FileEntry entry = find(guid, sha1, holder);
        InstrumentNames.Info info = InstrumentNames.resolve(descriptor, holder[0]);
        LoadedInstrument loaded;
        if (entry == null)
        {
            loaded = new LoadedInstrument(info, null);
            loaded.error = "instrument " + info.id + " isn't in the song, an added instrument pack or the loaded game data";
        }
        else
        {
            RInstrument rinst = null;
            String error = null;
            try
            {
                byte[] data = extract(entry, holder[0]);
                if (data == null) error = "couldn't extract " + entry.getPath();
                else rinst = new SerializedResource(data).loadResource(RInstrument.class);
            }
            catch (Throwable ex) { error = "couldn't read " + entry.getPath() + " (" + ex.getMessage() + ")"; }
            loaded = new LoadedInstrument(info, rinst);
            loaded.error = error;
            if (rinst != null) loadSamples(loaded);
        }
        this.cache.put(key, loaded);
        return loaded;
    }

    private void loadSamples(LoadedInstrument inst)
    {
        GUID[] guids = inst.rinst.getSampleGUIDs();
        int missing = 0;
        for (int z = 0; z < guids.length; z++)
        {
            if (guids[z] == null || guids[z].getValue() == 0) continue;
            FileDB[] holder = new FileDB[1];
            FileEntry smp = find(guids[z], null, holder);
            if (smp == null) { inst.zoneErrors[z] = "sample " + guids[z] + " not found"; missing++; continue; }
            inst.zonePaths[z] = smp.getPath();
            byte[] data = extract(smp, holder[0]);
            if (data == null) { inst.zoneErrors[z] = "couldn't extract " + smp.getPath(); missing++; continue; }
            try { inst.zones[z] = SampleData.decode(data); }
            catch (Exception ex) { inst.zoneErrors[z] = smp.getPath() + ": " + ex.getMessage(); missing++; }
        }
        if (!inst.playable() && inst.error == null)
            inst.error = "none of its samples were found (" + missing + " missing)";
    }

    /**
     * One mod holding every .rinst row (with data) and .smp row (path only) from the sources, so the MIDI export can
     * name instruments and map drum kits no matter which pack they came from.
     */
    public synchronized Mod mergedForExport()
    {
        Mod merged = new Mod();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (int i = this.sources.size() - 1; i >= 0; i--)
        {
            FileDB db = this.sources.get(i);
            for (FileDBRow row : db)
            {
                String path = row.getPath() == null ? "" : row.getPath().toLowerCase();
                boolean rinst = path.endsWith(".rinst"), smp = path.endsWith(".smp");
                if (!rinst && !smp) continue;
                String key = row.getGUID() != null ? row.getGUID().toString() : path;
                if (seen.put(key, true) != null) continue;
                byte[] data = null;
                if (rinst)
                {
                    try { data = db.extract(row.getSHA1()); } catch (Throwable ignored) { }
                }
                try { merged.add(row.getPath(), data, row.getGUID()); } catch (Throwable ignored) { }
            }
        }
        return merged;
    }

    /** Every .rinst in the sources (for the instrument picker): path to descriptor. */
    public synchronized Map<String, ResourceDescriptor> listInstruments()
    {
        Map<String, ResourceDescriptor> map = new java.util.TreeMap<>();
        for (FileDB db : this.sources)
            for (FileDBRow row : db)
            {
                String path = row.getPath();
                if (path == null || !path.toLowerCase().endsWith(".rinst")) continue;
                ResourceDescriptor d = row.getGUID() != null
                    ? new ResourceDescriptor(row.getGUID(), cwlib.enums.ResourceType.INSTRUMENT)
                    : new ResourceDescriptor(row.getSHA1(), cwlib.enums.ResourceType.INSTRUMENT);
                map.putIfAbsent(path, d);
            }
        return map;
    }
}
