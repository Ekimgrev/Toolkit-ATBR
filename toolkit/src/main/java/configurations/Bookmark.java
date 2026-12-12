package configurations;

/** A bookmarked file or folder in a database/mod/archive tree (Bookmarks menu, saved in config.json). */
public class Bookmark
{
    /** The label shown in the Bookmarks menu (the file or folder's name unless renamed). */
    public String name = "";
    /** Path of the node in the tree, with / between folders, eg. gamedata/costumes/horn.mol. */
    public String path = "";
    public boolean isFolder = false;
    /** Absolute path of the database/mod/archive it was bookmarked in ("" if it has no file yet). */
    public String source = "";

    public Bookmark() { }

    public Bookmark(String name, String path, boolean isFolder, String source)
    {
        this.name = name;
        this.path = path;
        this.isFolder = isFolder;
        this.source = source == null ? "" : source;
    }

    public boolean matches(String path, String source)
    {
        return this.path.equals(path) && (this.source == null ? "" : this.source).equals(source == null ? "" : source);
    }

    @Override
    public String toString()
    {
        return this.name;
    }
}
