package cwlib.types.mods;

import java.util.ArrayList;

/**
 * Optional inventory.json inside a .mod: the profile-side metadata of the inventory items
 * and moon slots the mod carries, so installing it into a Big Profile restores them the way
 * they were (titles, categories, creator/location, flags, slot names and icons) instead of
 * turning every plan in the mod into a new item.
 * <p>
 * Each entry points at its root resource by SHA1 (a plan, a level or an adventure). Every
 * other row in the mod is a dependency and is added to the profile as plain data.
 */
public class ModInventory
{
    public static final String FILE_NAME = "inventory.json";

    /** Profile resource revision the structs below were serialized with. */
    public int head, branchID, branchRevision;
    public int compressionFlags;

    public ArrayList<Entry> entries = new ArrayList<>();

    public static class Entry
    {
        /** "item" (an InventoryItem), "level" or "adventure" (a moon Slot). */
        public String kind;
        /** SHA1 of the plan / level / adventure root in this mod. */
        public String sha1;
        public String title;
        /** Profile string table entries the item pointed at (category and location). */
        public String category;
        public int categoryKey;
        public String location;
        public int locationKey;
        /** Base64 of the serialized InventoryItem or Slot from the source profile. */
        public String data;
    }
}
