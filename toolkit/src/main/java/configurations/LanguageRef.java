package configurations;

import java.io.File;

/**
 * Where a default language table (translation table) comes from: either a file on disk
 * ({@link #file}, a .trans or .json), or an entry inside a loaded database/mod/archive
 * ({@link #source} is that database's file, found again by GUID, then path, then hash).
 */
public class LanguageRef
{
    /** A language file on disk, or "" when the table is an entry in {@link #source}. */
    public String file = "";
    /** Absolute path of the database/mod/archive that holds the entry. */
    public String source = "";
    /** Entry path inside the source ("" if unknown). */
    public String path = "";
    /** Entry GUID in the source (0 if it has none). */
    public long guid = 0;
    /** Entry SHA-1 hash in the source, as hex ("" if unknown). */
    public String sha1 = "";

    public LanguageRef() { }

    public static LanguageRef ofFile(File file)
    {
        LanguageRef ref = new LanguageRef();
        ref.file = file.getAbsolutePath();
        return ref;
    }

    public boolean isFile()
    {
        return this.file != null && !this.file.isEmpty();
    }

    /** A short description for menus and messages. */
    public String describe()
    {
        if (this.isFile()) return new File(this.file).getName();
        String name = this.path == null || this.path.isEmpty() ? (this.guid != 0 ? "g" + this.guid : this.sha1) : this.path;
        if (name.contains("/")) name = name.substring(name.lastIndexOf('/') + 1);
        String from = this.source == null || this.source.isEmpty() ? "" : " in " + new File(this.source).getName();
        return name + from;
    }
}
