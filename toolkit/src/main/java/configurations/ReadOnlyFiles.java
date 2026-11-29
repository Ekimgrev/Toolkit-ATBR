package configurations;

import cwlib.singleton.ResourceSystem;
import cwlib.util.FileProtection;
import toolkit.windows.Toolkit;

import javax.swing.JOptionPane;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Toolkit-side read-only list, persisted in config.json by absolute path. Marks a loaded
 * FARC, FileDB or Big Profile so Save / Save As over that path, Install Mod(s) into it,
 * and any other in-place write are blocked. Save As to a different path is allowed.
 */
public final class ReadOnlyFiles
{
    private ReadOnlyFiles() { }

    public static void install()
    {
        if (Config.instance != null)
        {
            if (Config.instance.readOnlyPaths == null)
                Config.instance.readOnlyPaths = new ArrayList<>();
            if (Config.instance.readOnlyPromptedPaths == null)
                Config.instance.readOnlyPromptedPaths = new ArrayList<>();
        }
        FileProtection.isProtected = ReadOnlyFiles::isReadOnly;
        FileProtection.notify = ReadOnlyFiles::notifyBlocked;
    }

    public static boolean isReadOnly(File file)
    {
        String key = FileProtection.key(file);
        if (key == null || Config.instance == null || Config.instance.readOnlyPaths == null)
            return false;
        for (String path : Config.instance.readOnlyPaths)
        {
            if (key.equals(FileProtection.key(new File(path))))
                return true;
        }
        return false;
    }

    public static void setReadOnly(File file, boolean readOnly)
    {
        if (file == null || Config.instance == null) return;
        install();
        String key = FileProtection.key(file);
        List<String> paths = Config.instance.readOnlyPaths;
        paths.removeIf(path -> key.equals(FileProtection.key(new File(path))));
        if (readOnly) paths.add(key);
        rememberPrompt(file);
        Config.save();
    }

    public static void toggle(File file)
    {
        setReadOnly(file, !isReadOnly(file));
    }

    /**
     * True for files that look like a copy of the game's own data (data.farc, a FileDB
     * sitting in a gamedata folder, ...). Used only to offer read-only, never forced.
     */
    public static boolean looksLikeGameData(File file)
    {
        if (file == null) return false;
        File canonical = FileProtection.canonical(file);
        String name = canonical.getName().toLowerCase(Locale.ROOT);
        if (name.equals("data.farc") || name.equals("patch.farc"))
            return true;
        if (name.startsWith("blurayguids") && name.endsWith(".map"))
            return true;
        if (name.contains("gamedata") && (name.endsWith(".farc") || name.endsWith(".map")))
            return true;
        File parent = canonical.getParentFile();
        if (parent != null)
        {
            String folder = parent.getName().toLowerCase(Locale.ROOT);
            if (folder.equals("gamedata") || folder.equals("gamedata_orbis") ||
                folder.equals("gamedata_ps3") || folder.startsWith("gamedata"))
                return name.endsWith(".farc") || name.endsWith(".map");
        }
        return false;
    }

    /**
     * After loading a file that looks like game data, offer to mark it read-only unless
     * we've already asked (or the user already toggled it).
     */
    public static void maybePrompt(File file)
    {
        if (file == null || !looksLikeGameData(file)) return;
        if (isReadOnly(file) || alreadyPrompted(file)) return;
        rememberPrompt(file);
        Config.save();
        if (!ResourceSystem.GUI_MODE || Toolkit.INSTANCE == null)
            return;
        int result = JOptionPane.showConfirmDialog(Toolkit.INSTANCE,
            "This looks like a copy of the game's files:\n" +
                FileProtection.canonical(file).getAbsolutePath() +
                "\n\nMark it read-only so you don't accidentally overwrite it?\n" +
                "(You can change this later from File > Read Only, or by right-clicking the tab.)",
            "Mark as read-only?",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE);
        if (result == JOptionPane.YES_OPTION)
            setReadOnly(file, true);
    }

    public static String lockPrefix(File file)
    {
        return isReadOnly(file) ? "🔒 " : "";
    }

    public static String tabTitle(String name, File file, boolean unsaved)
    {
        String title = lockPrefix(file) + name;
        if (unsaved) title += " *";
        return title;
    }

    private static boolean alreadyPrompted(File file)
    {
        String key = FileProtection.key(file);
        if (key == null || Config.instance.readOnlyPromptedPaths == null) return false;
        for (String path : Config.instance.readOnlyPromptedPaths)
            if (key.equals(FileProtection.key(new File(path))))
                return true;
        return false;
    }

    private static void rememberPrompt(File file)
    {
        String key = FileProtection.key(file);
        if (key == null) return;
        List<String> prompted = Config.instance.readOnlyPromptedPaths;
        for (String path : prompted)
            if (key.equals(FileProtection.key(new File(path))))
                return;
        prompted.add(key);
    }

    private static void notifyBlocked(String message)
    {
        System.err.println(message);
        if (ResourceSystem.GUI_MODE && Toolkit.INSTANCE != null)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, message, "Read Only",
                JOptionPane.WARNING_MESSAGE);
        }
    }
}
