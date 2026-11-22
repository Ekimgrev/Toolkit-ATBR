package cwlib.io.imports;

import cwlib.enums.ResourceType;
import cwlib.types.SerializedResource;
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
        ArrayList<String> updated = new ArrayList<>();
        if (oldSHA1 == null || oldSHA1.equals(newSHA1)) return updated;
        record Change(SHA1 from, SHA1 to, ResourceType type) { }
        ArrayDeque<Change> queue = new ArrayDeque<>();
        queue.add(new Change(oldSHA1, newSHA1, type));
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 256)
        {
            Change change = queue.poll();
            ResourceDescriptor oldDescriptor = new ResourceDescriptor(change.from(), change.type());
            ResourceDescriptor newDescriptor = new ResourceDescriptor(change.to(), change.type());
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
                        if (oldDescriptor.equals(dependency)) depends = true;
                if (!depends) continue;
                resource.replaceDependency(oldDescriptor, newDescriptor);
                byte[] rebuilt = resource.compress();
                SHA1 before = row.getSHA1();
                replacer.accept(row, rebuilt);
                updated.add(row.getPath());
                queue.add(new Change(before, row.getSHA1(), resource.getResourceType()));
            }
        }
        return updated;
    }
}
