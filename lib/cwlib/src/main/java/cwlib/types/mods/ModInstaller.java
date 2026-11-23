package cwlib.types.mods;

import cwlib.io.Serializable;
import cwlib.io.serializer.Serializer;
import cwlib.structs.profile.InventoryItem;
import cwlib.structs.slot.Slot;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.save.BigSave;

import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;

/**
 * Installs a .mod into a Big Profile. Mods with an inventory.json (see {@link ModInventory})
 * restore their items and moon slots with the original profile metadata; their other rows
 * are added as plain data. Mods without one fall back to {@link BigSave#add(byte[])} for
 * every row (each plan becomes an item, each level a slot).
 */
public class ModInstaller
{
    public static class Result
    {
        public int items, slots, resources, missingRoots;
    }

    public static String pack(Serializable value, Revision revision, byte compressionFlags)
    {
        Serializer serializer = new Serializer(0x1000, revision, compressionFlags);
        serializer.struct(value, (Class<Serializable>) value.getClass());
        return Base64.getEncoder().encodeToString(serializer.getBuffer());
    }

    public static <T extends Serializable> T unpack(String data, Class<T> clazz,
                                                     ModInventory inventory)
    {
        Revision revision = new Revision(inventory.head, inventory.branchID,
            inventory.branchRevision);
        Serializer serializer = new Serializer(Base64.getDecoder().decode(data), revision,
            (byte) inventory.compressionFlags);
        return serializer.struct(null, clazz);
    }

    public static Result install(BigSave save, Mod mod)
    {
        Result result = new Result();
        ModInventory inventory = mod.getInventory();
        if (inventory == null)
        {
            for (FileDBRow row : mod)
            {
                byte[] data = mod.extract(row.getSHA1());
                if (data == null) continue;
                save.add(data);
                result.resources++;
            }
            return result;
        }

        HashSet<SHA1> roots = new HashSet<>();
        for (ModInventory.Entry entry : inventory.entries)
            roots.add(new SHA1(entry.sha1));

        HashMap<SHA1, byte[]> rootData = new HashMap<>();
        for (FileDBRow row : mod)
        {
            byte[] data = mod.extract(row.getSHA1());
            if (data == null) continue;
            if (roots.contains(row.getSHA1()))
            {
                rootData.put(row.getSHA1(), data);
                continue;
            }
            save.addData(data);
            result.resources++;
        }

        for (ModInventory.Entry entry : inventory.entries)
        {
            byte[] data = rootData.get(new SHA1(entry.sha1));
            if (data == null) data = mod.extract(new SHA1(entry.sha1));
            if (data == null)
            {
                result.missingRoots++;
                continue;
            }
            if ("item".equals(entry.kind))
            {
                InventoryItem item = unpack(entry.data, InventoryItem.class, inventory);
                save.installItem(data, item, entry.category, entry.categoryKey,
                    entry.location, entry.locationKey);
                result.items++;
            }
            else
            {
                Slot slot = unpack(entry.data, Slot.class, inventory);
                save.installSlot(data, slot);
                result.slots++;
            }
        }
        return result;
    }
}
