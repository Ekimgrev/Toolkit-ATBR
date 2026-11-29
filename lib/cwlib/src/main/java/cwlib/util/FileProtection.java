package cwlib.util;

import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Blocks in-place writes to files the toolkit has marked read-only (typically a copy of
 * the game's FARCs or a profile you don't want to overwrite). The toolkit wires
 * {@link #isProtected} from its config; Save As to a different path is allowed as long
 * as that path isn't itself marked read-only.
 */
public final class FileProtection
{
    private FileProtection() { }

    /** Returns true if writes to this file should be refused. */
    public static Predicate<File> isProtected = file -> false;

    /** Called with a message when a write is blocked. Defaults to stderr. */
    public static Consumer<String> notify = System.err::println;

    public static File canonical(File file)
    {
        if (file == null) return null;
        try { return file.getAbsoluteFile().getCanonicalFile(); }
        catch (IOException ex) { return file.getAbsoluteFile(); }
    }

    public static String key(File file)
    {
        File canonical = canonical(file);
        return canonical == null ? null : canonical.getPath();
    }

    public static String message(File file)
    {
        String path = file == null ? "(unknown)" : canonical(file).getAbsolutePath();
        return "This file is marked read-only, so it wasn't saved:\n" + path +
            "\n\nUse Save As… to write a copy somewhere else, or turn off Read Only " +
            "if you really want to overwrite it.";
    }

    /**
     * @return true if the write may proceed
     */
    public static boolean allowWrite(File file)
    {
        if (file == null) return true;
        try
        {
            if (isProtected == null || !isProtected.test(file))
                return true;
        }
        catch (Exception ex)
        {
            return true;
        }
        String text = message(file);
        if (notify != null) notify.accept(text);
        else System.err.println(text);
        return false;
    }
}
