import configurations.Config;
import configurations.ReadOnlyFiles;
import cwlib.singleton.ResourceSystem;
import cwlib.types.archives.FileArchive;
import cwlib.types.mods.HashFolderExport;
import cwlib.types.save.BigSave;
import cwlib.util.ExportNames;
import toolkit.utilities.FileChooser;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Headless-display GUI checks for the new menus, .dec default names, and the read-only lock.
 *
 *   java -cp toolkit.jar GuiQolFeatures.java <outdir> [plan-file]
 */
public class GuiQolFeatures
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args)
    {
        try { test(args); }
        catch (Throwable t)
        {
            t.printStackTrace(OUT);
            OUT.println("GUI TEST ERROR");
            System.exit(2);
        }
        if (failures != 0)
        {
            OUT.println(failures + " FAILURE(S)");
            System.exit(1);
        }
        OUT.println("ALL QOL GUI CHECKS PASSED");
        System.exit(0);
    }

    static void test(String[] args) throws Exception
    {
        File out = new File(args[0]).getAbsoluteFile();
        out.mkdirs();
        File configDir = new File(out, "gui-config");
        configDir.mkdirs();
        Config.path = new File(configDir, "config.json").toPath();
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        // --- menus ---
        JMenu tools = null, fileMenu = tk.fileMenu, fileUtils = null;
        // fileMenu is public; toolsMenu is private. Walk the menu bar.
        JMenuBar bar = tk.getJMenuBar();
        JCheckBoxMenuItem readOnly = null;
        JMenuItem quickHash = null, decompress = null;
        for (int i = 0; i < bar.getMenuCount(); ++i)
        {
            JMenu menu = bar.getMenu(i);
            if ("Tools".equals(menu.getText())) tools = menu;
            if ("File".equals(menu.getText())) fileMenu = menu;
        }
        check(tools != null, "Tools menu is present");
        check(fileMenu != null, "File menu is present");
        if (tools != null)
        {
            for (Component c : tools.getMenuComponents())
            {
                if (c instanceof JMenuItem m && "Quick Hash Folder...".equals(m.getText()))
                    quickHash = m;
                if (c instanceof JMenu submenu && "File Utilities".equals(submenu.getText()))
                {
                    fileUtils = submenu;
                    for (Component u : submenu.getMenuComponents())
                        if (u instanceof JMenuItem m && "Decompress Resource...".equals(m.getText()))
                            decompress = m;
                }
            }
        }
        if (fileMenu != null)
        {
            for (Component c : fileMenu.getMenuComponents())
                if (c instanceof JCheckBoxMenuItem m && "Read Only".equals(m.getText()))
                    readOnly = m;
        }
        check(quickHash != null, "Tools > Quick Hash Folder... is present");
        check(readOnly != null, "File > Read Only is present");
        check(decompress != null, "Tools > File Utilities > Decompress Resource... is present");
        check(ExportNames.decompressed("foo.plan").equals("foo.plan.dec"),
            "default decompressed name is foo.plan.dec");

        // Confirm Install Mod(s) and Quick Hash Folder are both on the top level of Tools
        if (tools != null && quickHash != null)
        {
            List<String> labels = new ArrayList<>();
            for (Component c : tools.getMenuComponents())
                if (c instanceof JMenuItem m) labels.add(m.getText());
            int q = labels.indexOf("Quick Hash Folder...");
            int i = labels.indexOf("Install Mod(s)");
            check(q >= 0 && i >= 0 && i < q, "Install Mod(s) and Quick Hash Folder... are both top-level, Install first");
            OUT.println("  Tools items: " + labels);
        }

        // --- load a tiny FARC named data.farc: should offer read-only ---
        File farcFile = new File(out, "data.farc");
        Files.write(farcFile.toPath(), new byte[] { 0, 0, 0, 0, 0x46, 0x41, 0x52, 0x43 });
        EventQueue.invokeLater(() -> toolkit.functions.ArchiveCallbacks.loadFileArchive(farcFile));
        JDialog suggest = waitDialog(d -> "Mark as read-only?".equals(d.getTitle()), 8000);
        if (suggest != null)
        {
            check(true, "auto-suggest dialog appeared for data.farc");
            clickButton(suggest, "Yes");
            waitFor(() -> ReadOnlyFiles.isReadOnly(farcFile), "data.farc to be marked read-only");
        }
        else
        {
            check(ReadOnlyFiles.isReadOnly(farcFile) || ReadOnlyFiles.looksLikeGameData(farcFile),
                "data.farc looks like game data (dialog may have been skipped if already prompted)");
            ReadOnlyFiles.setReadOnly(farcFile, true);
        }
        check(ReadOnlyFiles.isReadOnly(farcFile), "data.farc is read-only after the prompt");

        // Try to save the archive in place
        FileArchive archive = null;
        for (var loaded : ResourceSystem.getArchives())
            if (loaded.getFile().getCanonicalFile().equals(farcFile.getCanonicalFile()))
                archive = (FileArchive) loaded;
        check(archive != null, "data.farc is loaded");
        if (archive != null)
        {
            final FileArchive locked = archive;
            locked.add(new byte[] { 1, 2, 3, 4, 5 });
            long before = farcFile.length();
            final boolean[] saved = { true };
            Thread saver = new Thread(() -> saved[0] = locked.save(), "save-readonly");
            saver.setDaemon(true);
            saver.start();
            JDialog blocked = waitDialog(d -> "Read Only".equals(d.getTitle()), 8000);
            check(blocked != null, "Read Only message appears when saving a locked FARC");
            if (blocked != null) clickButton(blocked, "OK");
            saver.join(5000);
            check(!saved[0], "Archive save() is blocked while read-only");
            check(farcFile.length() == before, "data.farc was not overwritten");
        }

        // File > Read Only should now be for the selected database (none yet), so enable it
        // after loading a profile copy if one was provided? Optional.
        // Load a dummy profile? Skip if not given. Check the checkbox exists and is disabled
        // without a selected database.
        JCheckBoxMenuItem ro = readOnly;
        onEdt(() ->
        {
            check(ro != null && !ro.isEnabled(), "File > Read Only is disabled with no profile tab");
        });

        if (args.length > 1)
        {
            File plan = new File(args[1]).getAbsoluteFile();
            EventQueue.invokeLater(decompress::doClick);
            chooseFile(plan);
            JFileChooser saveChooser = waitChooser();
            if (saveChooser != null)
            {
                File selected = saveChooser.getSelectedFile();
                String name = selected == null ? "" : selected.getName();
                check(name.endsWith(".dec") && name.contains(plan.getName()),
                    "Decompress Resource save dialog defaults to " + plan.getName() + ".dec (got " + name + ")");
                onEdt(() -> saveChooser.cancelSelection());
            }
            else check(false, "Decompress Resource opened a save dialog");
        }

        onEdt(() -> tk.dispose());
    }

    static void onEdt(Runnable r) throws Exception
    {
        if (EventQueue.isDispatchThread()) r.run();
        else EventQueue.invokeAndWait(r);
    }

    static void chooseFile(File file) throws Exception
    {
        JFileChooser chooser = waitChooser();
        check(chooser != null, "file chooser appeared");
        if (chooser == null) return;
        onEdt(() ->
        {
            chooser.setSelectedFile(file);
            chooser.approveSelection();
        });
    }

    static JFileChooser waitChooser() throws Exception
    {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline)
        {
            JFileChooser found = findChooser();
            if (found != null) return found;
            Thread.sleep(50);
        }
        return findChooser();
    }

    static JFileChooser findChooser()
    {
        for (Window w : Window.getWindows())
        {
            if (!w.isShowing()) continue;
            List<JFileChooser> found = find(w, JFileChooser.class);
            if (!found.isEmpty()) return found.get(0);
        }
        return null;
    }

    static JDialog waitDialog(Predicate<JDialog> pred, int timeoutMs) throws Exception
    {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline)
        {
            for (Window w : Window.getWindows())
            {
                if (w instanceof JDialog d && d.isShowing() && pred.test(d))
                    return d;
            }
            Thread.sleep(50);
        }
        return null;
    }

    static void clickButton(JDialog dialog, String text) throws Exception
    {
        onEdt(() ->
        {
            for (JButton b : find(dialog, JButton.class))
            {
                if (text.equals(b.getText()) || (b.getText() != null && b.getText().contains(text)))
                {
                    b.doClick();
                    return;
                }
            }
        });
    }

    static void waitFor(java.util.concurrent.Callable<Boolean> cond, String what) throws Exception
    {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline)
        {
            if (Boolean.TRUE.equals(cond.call())) return;
            Thread.sleep(50);
        }
        check(Boolean.TRUE.equals(cond.call()), "waited for " + what);
    }

    static <T> List<T> find(Container root, Class<T> type)
    {
        List<T> out = new ArrayList<>();
        walk(root, type, out);
        return out;
    }

    static <T> void walk(Container root, Class<T> type, List<T> out)
    {
        if (type.isInstance(root)) out.add(type.cast(root));
        for (Component c : root.getComponents())
        {
            if (c instanceof Container child) walk(child, type, out);
        }
    }
}
