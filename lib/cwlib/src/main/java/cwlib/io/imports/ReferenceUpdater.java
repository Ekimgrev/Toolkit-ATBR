package cwlib.io.imports;

import cwlib.enums.ResourceType;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Mods usually reference their resources by SHA1 (eg. a plan's decoration points at the mesh's
 * hash), so replacing a resource's data leaves those references on the old copy, which stays in
 * the archive: the game keeps loading the old one. This rewrites every resource in a database
 * that depends on the old hash, and cascades to the resources referencing those.
 * <p>
 * The references can instead be switched to the resource's GUID ({@link #update(FileDB, SHA1, SHA1,
 * ResourceType, GUID, BiConsumer)}, {@link #convertToGUID}): a GUID reference doesn't change when
 * the resource's data does, so later replaces don't need to rewrite anything.
 */
public final class ReferenceUpdater
{
    private ReferenceUpdater() { }

    /**
     * Replaces a row's data in a database that holds its own data (eg. a mod).
     */
    public static void replaceRow(FileDB database, FileDBRow row, byte[] data)
    {
        database.add(data);
        row.setSHA1(SHA1.fromBuffer(data));
        row.setSize(data.length);
    }

    /**
     * @param database Database to search, it must hold its resources' data (eg. a mod)
     * @param replacer Stores new data for a row (eg. {@link #replaceRow} bound to the database)
     * @return Paths of the rows that were updated
     */
    public static List<String> update(FileDB database, SHA1 oldSHA1, SHA1 newSHA1, ResourceType type,
                                      BiConsumer<FileDBRow, byte[]> replacer)
    {
        return update(database, oldSHA1, newSHA1, type, null, replacer);
    }

    /**
     * Like {@link #update(FileDB, SHA1, SHA1, ResourceType, BiConsumer)}, but when a GUID is given
     * the direct references to the old hash become references to that GUID rather than to the new
     * hash. The resources that held them still change hash, so what references <i>those</i> by
     * hash is re-pointed as usual.
     *
     * @param guid GUID the resource has in the database (it must be registered there), or null to
     *             keep using the hash
     */
    public static List<String> update(FileDB database, SHA1 oldSHA1, SHA1 newSHA1, ResourceType type,
                                      GUID guid, BiConsumer<FileDBRow, byte[]> replacer)
    {
        ArrayList<String> updated = new ArrayList<>();
        if (oldSHA1 == null || (guid == null && oldSHA1.equals(newSHA1))) return updated;
        ResourceDescriptor target = guid != null ? new ResourceDescriptor(guid, type) :
            new ResourceDescriptor(newSHA1, type);
        rewrite(database, new ResourceDescriptor(oldSHA1, type), target, replacer, updated);
        return updated;
    }

    /**
     * Changes every reference to a resource by its (current) hash into a reference by GUID.
     *
     * @return Paths of the rows that were updated
     */
    public static List<String> convertToGUID(FileDB database, SHA1 sha1, GUID guid, ResourceType type,
                                             BiConsumer<FileDBRow, byte[]> replacer)
    {
        ArrayList<String> updated = new ArrayList<>();
        if (sha1 == null || guid == null) return updated;
        rewrite(database, new ResourceDescriptor(sha1, type), new ResourceDescriptor(guid, type),
            replacer, updated);
        return updated;
    }

    /**
     * Counts the resources in a database that reference a hash directly.
     */
    public static int countReferences(FileDB database, SHA1 sha1, ResourceType type)
    {
        return referencing(database, new ResourceDescriptor(sha1, type)).size();
    }

    /**
     * Paths of the resources in a database that reference a hash directly.
     */
    public static List<String> referencing(FileDB database, ResourceDescriptor descriptor)
    {
        ArrayList<String> paths = new ArrayList<>();
        if (database == null || descriptor == null) return paths;
        for (FileDBRow row : database)
        {
            if (dependsOn(database, row, descriptor)) paths.add(row.getPath());
        }
        return paths;
    }

    private static boolean dependsOn(FileDB database, FileDBRow row, ResourceDescriptor descriptor)
    {
        byte[] data = database.extract(row.getSHA1());
        if (data == null || data.length < 4) return false;
        try
        {
            ResourceDescriptor[] dependencies = new SerializedResource(data).getDependencies();
            if (dependencies != null)
                for (ResourceDescriptor dependency : dependencies)
                    if (descriptor.equals(dependency)) return true;
        }
        catch (Exception ex) { } // Not a resource (eg. raw texture data)
        return false;
    }

    private static void rewrite(FileDB database, ResourceDescriptor from, ResourceDescriptor to,
                                BiConsumer<FileDBRow, byte[]> replacer, List<String> updated)
    {
        record Change(ResourceDescriptor from, ResourceDescriptor to) { }
        ArrayDeque<Change> queue = new ArrayDeque<>();
        queue.add(new Change(from, to));
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 256)
        {
            Change change = queue.poll();
            ArrayList<FileDBRow> rows = new ArrayList<>();
            for (FileDBRow row : database) rows.add(row);
            for (FileDBRow row : rows)
            {
                byte[] data = database.extract(row.getSHA1());
                if (data == null || data.length < 4) continue;
                SerializedResource resource;
                try { resource = new SerializedResource(data); }
                catch (Exception ex) { continue; } // Not a resource (eg. raw texture data)
                ResourceDescriptor[] dependencies = resource.getDependencies();
                boolean depends = false;
                if (dependencies != null)
                    for (ResourceDescriptor dependency : dependencies)
                        if (change.from().equals(dependency)) depends = true;
                if (!depends) continue;
                resource.replaceDependency(change.from(), change.to());
                // Some references can't be switched (eg. a hash to a GUID in a script's music
                // table): leave those resources as they are.
                if (java.util.Arrays.asList(resource.getDependencies()).contains(change.from())) continue;
                byte[] rebuilt = resource.compress();
                SHA1 before = row.getSHA1();
                replacer.accept(row, rebuilt);
                updated.add(row.getPath());
                // Whatever references this resource by hash follows its new hash.
                if (!before.equals(row.getSHA1()))
                    queue.add(new Change(new ResourceDescriptor(before, resource.getResourceType()),
                    new ResourceDescriptor(row.getSHA1(), resource.getResourceType())));
            }
        }
    }
}
