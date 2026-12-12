package toolkit.utilities;

import java.io.File;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Makes names safe to use as file names on Windows (and everywhere else).
 *
 * Rules for one file name ({@link #sanitize(String)}):
 * <ul>
 *   <li>{@code < > : " / \ | ? *}, ASCII control characters (0x00-0x1F, 0x7F) and unpaired surrogates become {@code _};</li>
 *   <li>trailing spaces and dots are removed, including a space or dot right before the extension
 *       ({@code "foo. . ."} becomes {@code "foo"}, {@code "bar. .plan"} becomes {@code "bar.plan"});</li>
 *   <li>Windows reserved device names ({@code CON PRN AUX NUL COM1-COM9 LPT1-LPT9}, any case, with or
 *       without extension) get a {@code _} in front ({@code "CON.plan"} becomes {@code "_CON.plan"});</li>
 *   <li>if nothing usable is left, the name becomes {@code "unnamed"} (keeping a usable extension).</li>
 * </ul>
 * {@link #sanitizePath(String)} applies the same rules to every segment of a relative path and keeps
 * the {@code /} separators. {@link #sanitizeSuggestion(String)} is for suggested dialog paths: a bare
 * name is sanitized as one file name, while a path that has a directory part keeps its directories
 * (only its own segments are sanitized when it is relative).
 */
public final class SafeFilenames
{
    public static final String FALLBACK = "unnamed";

    private static final Set<String> RESERVED = Set.of(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private static final Pattern DRIVE = Pattern.compile("^[A-Za-z]:([/\\\\].*)?$");

    private SafeFilenames()
    {
    }

    private static boolean illegal(char c)
    {
        return c < 0x20 || c == 0x7F || "<>:\"/\\|?*".indexOf(c) >= 0
            || Character.isSurrogate(c);
    }

    private static String replaceIllegal(String s)
    {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ++i)
        {
            char c = s.charAt(i);
            sb.append(illegal(c) ? '_' : c);
        }
        return sb.toString();
    }

    private static String stripTrailing(String s)
    {
        int end = s.length();
        while (end > 0 && (s.charAt(end - 1) == ' ' || s.charAt(end - 1) == '.')) end--;
        return s.substring(0, end);
    }

    private static boolean usable(String s)
    {
        for (int i = 0; i < s.length(); ++i)
        {
            char c = s.charAt(i);
            if (c != '_' && c != ' ' && c != '.') return true;
        }
        return false;
    }

    /** Windows reserved device name (the part before the first dot, ignoring trailing spaces). */
    public static boolean isReserved(String name)
    {
        if (name == null) return false;
        int dot = name.indexOf('.');
        String base = (dot < 0 ? name : name.substring(0, dot)).stripTrailing().toUpperCase(Locale.ROOT);
        return RESERVED.contains(base);
    }

    /** One file name (no directories) made safe for Windows. Never returns null or an empty string. */
    public static String sanitize(String name)
    {
        if (name == null) return FALLBACK;
        String s = stripTrailing(replaceIllegal(name));
        if (s.isEmpty()) return FALLBACK;
        // Dot names (".plan") are hidden files on Unix; Windows accepts them, but give them a base.
        if (s.startsWith(".")) s = FALLBACK + s;

        // Split off the extension (last dot that isn't the first character).
        int dot = s.lastIndexOf('.');
        String base = dot > 0 ? s.substring(0, dot) : s;
        String ext = dot > 0 ? s.substring(dot) : "";
        base = stripTrailing(base);

        if (!usable(base))
        {
            // e.g. "???", "???.png", ".plan": keep a usable extension if there is one.
            String tail = ext.startsWith(".") ? ext.substring(1) : "";
            if (!usable(tail) && dot <= 0 && s.startsWith("."))
            {
                tail = s.substring(1);
                if (!usable(tail)) tail = "";
            }
            return tail.isEmpty() ? FALLBACK : FALLBACK + "." + tail;
        }

        if (isReserved(base)) base = "_" + base;
        return base + ext;
    }

    /**
     * A relative path (separated by {@code /} or {@code \}) with every segment sanitized and the
     * separators kept as {@code /}. Empty, {@code .} and {@code ..} segments are dropped so the
     * result can never escape its folder.
     */
    public static String sanitizePath(String path)
    {
        if (path == null) return FALLBACK;
        StringBuilder out = new StringBuilder();
        for (String segment : path.split("[/\\\\]"))
        {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) continue;
            if (out.length() > 0) out.append('/');
            out.append(sanitize(segment));
        }
        return out.length() == 0 ? FALLBACK : out.toString();
    }

    /**
     * Suggested name/path for a file dialog. Null stays null (no suggestion). A bare name is
     * sanitized as one file name. An absolute path keeps its directory and sanitizes only the
     * file name; a relative path with directories has every segment sanitized.
     */
    public static String sanitizeSuggestion(String name)
    {
        if (name == null || name.isEmpty()) return name;
        boolean absolute = new File(name).isAbsolute() || DRIVE.matcher(name).find()
            || name.startsWith("/") || name.startsWith("\\\\");
        int cut = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (cut < 0)
        {
            if (absolute && DRIVE.matcher(name).find())
                return name.substring(0, 2) + sanitize(name.substring(2));
            return sanitize(name);
        }
        String dir = name.substring(0, cut + 1);
        String leaf = name.substring(cut + 1);
        String safeLeaf = leaf.isEmpty() ? leaf : sanitize(leaf);
        if (absolute) return dir + safeLeaf;
        String safeDir = sanitizePath(dir);
        if (safeDir.equals(FALLBACK) && dir.replaceAll("[/\\\\]", "").isEmpty()) safeDir = "";
        return (safeDir.isEmpty() ? "" : safeDir + "/") + safeLeaf;
    }

    /** The file with its own name sanitized (its directory is kept). */
    public static File sanitizeFile(File file)
    {
        if (file == null) return null;
        String name = file.getName();
        String safe = sanitize(name);
        if (safe.equals(name)) return file;
        File parent = file.getParentFile();
        return parent == null ? new File(safe) : new File(parent, safe);
    }

    /** A file inside {@code dir} named by the sanitized {@code name}. */
    public static File child(File dir, String name)
    {
        return new File(dir, sanitize(name));
    }

    /** A file inside {@code dir} at the sanitized relative {@code path} (folder hierarchy kept). */
    public static File childPath(File dir, String relativePath)
    {
        File result = dir;
        for (String segment : sanitizePath(relativePath).split("/"))
            result = new File(result, segment);
        return result;
    }
}
