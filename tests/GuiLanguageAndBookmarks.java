import configurations.Bookmark;
import configurations.Config;
import configurations.LanguageRef;
import cwlib.resources.RTranslationTable;
import cwlib.singleton.ResourceSystem;
import cwlib.types.data.GUID;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import toolkit.functions.Bookmarks;
import toolkit.functions.LanguageDefaults;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * GUI test of language export / default language per profile and archive, and the Bookmarks menu, under xvfb:
 *   xvfb-run -a -s "-screen 0 1600x1000x24" java -cp toolkit.jar tests/GuiLanguageAndBookmarks.java [screenshot-dir]
 */
public class GuiLanguageAndBookmarks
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
        catch (Throwable t) { t.printStackTrace(OUT); OUT.println("GUI TEST ERROR"); System.exit(2); }
    }

    static byte[] translations(String text)
    {
        RTranslationTable table = new RTranslationTable();
        table.add("TEST_KEY", text);
        table.add("OTHER_KEY", "Other");
        return table.build();
    }

    static String translate(String key)
    {
        RTranslationTable lams = ResourceSystem.getLAMS();
        return lams == null ? null : lams.translate(key);
    }

    static void test(String[] args) throws Exception
    {
        File shots = args.length > 0 ? new File(args[0]) : null;
        if (shots != null) shots.mkdirs();
        Path work = Files.createTempDirectory("lang-bookmarks");
        Config.path = work.resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        Config.instance.checkForUpdates = false;
        ResourceSystem.GUI_MODE = true;

        byte[] english = translations("Hello");
        Mod modA = new Mod();
        modA.add("gamedata/lang/english.trans", english, new GUID(993100));
        modA.add("gamedata/costumes/horn.trans", english, new GUID(993101));
        modA.add("gamedata/costumes/crown.trans", english, new GUID(993102));
        File fileA = work.resolve("a.mod").toFile();
        modA.save(fileA);
        Mod modB = new Mod();
        modB.add("gamedata/other/thing.trans", english, new GUID(993200));
        File fileB = work.resolve("b.mod").toFile();
        modB.save(fileB);

        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        JMenuBar bar = tk.getJMenuBar();

        // ---- menus ----
        List<String> menus = new ArrayList<>();
        for (int i = 0; i < bar.getMenuCount(); i++) menus.add(bar.getMenu(i).getText());
        OUT.println("  menu bar: " + menus);
        int bm = menus.indexOf("Bookmarks");
        check(bm > 0 && menus.indexOf("Help") == bm + 1, "A Bookmarks menu sits right before Help");
        JMenu bookmarksMenu = bar.getMenu(bm);
        check(menuTexts(bookmarksMenu).contains(Bookmarks.NONE_TEXT) && !item(bookmarksMenu, Bookmarks.NONE_TEXT).isEnabled(),
            "With no bookmarks the menu shows a disabled " + Bookmarks.NONE_TEXT);
        check(item(bookmarksMenu, "Manage Bookmarks...") != null && item(bookmarksMenu, "Bookmark Current Selection") != null,
            "...next to Bookmark Current Selection and Manage Bookmarks...");
        JMenu file = null;
        for (int i = 0; i < bar.getMenuCount(); i++) if ("File".equals(bar.getMenu(i).getText())) file = bar.getMenu(i);
        JMenu language = null;
        for (Component c : file.getMenuComponents()) if (c instanceof JMenu m && "Language".equals(m.getText())) language = m;
        check(language != null, "File has a Language submenu");
        List<String> languageItems = menuTexts(language);
        OUT.println("  File > Language: " + languageItems);
        check(languageItems.containsAll(List.of("Load Language File...", "Export Loaded Language...", "Set Default Language File...",
            "Clear Default Language")), "File > Language has load, export, set default and clear");
        check(!item(language, "Export Loaded Language...").isEnabled() || ResourceSystem.getLAMS() != null,
            "Export Loaded Language is off while no language is loaded");

        Mod[] db = { null };
        onEdt(() -> { db[0] = new Mod(fileA); tk.addTab(db[0]); tk.updateWorkspace(); });
        Mod a = db[0];

        // ---- exporting a language file ----
        FileEntry trans = entry(a, "gamedata/lang/english.trans");
        File outTrans = work.resolve("exported.trans").toFile();
        File outJson = work.resolve("exported.json").toFile();
        check(LanguageDefaults.writeEntry(trans, outTrans), "Exporting a language entry as .trans succeeds");
        check(Arrays.equals(Files.readAllBytes(outTrans.toPath()), english), "...and writes the entry's exact bytes");
        check(new RTranslationTable(Files.readAllBytes(outTrans.toPath())).translate("TEST_KEY").equals("Hello"),
            "...which reads back as a language table");
        check(LanguageDefaults.writeEntry(trans, outJson), "Exporting it as .json succeeds");
        String json = Files.readString(outJson.toPath());
        check(json.contains("\"Hello\"") && json.contains("\"Other\"") && json.trim().startsWith("{"), "...as readable key to text JSON");
        check(LanguageDefaults.readFile(outJson).translate("TEST_KEY").equals("Hello"), "...which loads back from disk");

        // ---- right-click a language file ----
        JPopupMenu menu = rightClick(tk, a.getTree(), node(a, "gamedata/lang/english.trans"));
        List<String> names = names(menu);
        OUT.println("  language file menu: " + names);
        JMenuItem load = menuItem(menu, "Load");
        JMenuItem setDefault = menuItem(menu, "Set as Default Language for This Profile/Archive");
        JMenuItem export = menuItem(menu, "Export Language File...");
        check(load != null && setDefault != null && export != null, "A language file's right-click menu has Load, Set as Default and Export Language File");
        check(setDefault != null && setDefault.getToolTipText() != null && export != null && export.getToolTipText() != null, "...with tooltips");
        check(menuItem(menu, "Add Bookmark") != null, "...and Add Bookmark");
        check(ResourceSystem.getLAMS() == null, "No language is loaded yet");
        EventQueue.invokeLater(setDefault::doClick);
        JDialog said = waitDialog(d -> d.getTitle().equals(LanguageDefaults.TITLE));
        String message = String.valueOf(find(said, JOptionPane.class).get(0).getMessage());
        OUT.println("  " + message);
        clickButton(said, "OK");
        onEdt(() -> menu.setVisible(false));
        check("Hello".equals(translate("TEST_KEY")), "Set as Default loads the language right away");
        LanguageRef archiveRef = Config.instance.archiveLanguages.get(fileA.getAbsolutePath());
        check(archiveRef != null && archiveRef.guid == 993100 && archiveRef.path.equals("gamedata/lang/english.trans") && !archiveRef.sha1.isEmpty(),
            "It's saved for the archive (GUID, path and hash)");
        check(Config.instance.getCurrentProfile().defaultLanguage != null
              && Config.instance.getCurrentProfile().defaultLanguage.source.equals(fileA.getAbsolutePath()),
            "...and for the active profile");
        String saved = Files.readString(Config.path);
        check(saved.contains("archiveLanguages") && saved.contains("defaultLanguage") && saved.contains("gamedata/lang/english.trans"),
            "...in config.json");
        check(item(language, "Export Loaded Language...") != null, "Export Loaded Language is there");
        File outLoaded = work.resolve("loaded.trans").toFile();
        check(LanguageDefaults.writeTable(ResourceSystem.getLAMS(), outLoaded)
              && new RTranslationTable(Files.readAllBytes(outLoaded.toPath())).translate("OTHER_KEY").equals("Other"),
            "Exporting the loaded language writes a good .trans");
        File outLoadedJson = work.resolve("loaded.json").toFile();
        check(LanguageDefaults.writeTable(ResourceSystem.getLAMS(), outLoadedJson) && Files.readString(outLoadedJson.toPath()).contains("Hello"),
            "...and a readable .json");
        check(LanguageDefaults.describeDefault().contains("english.trans"), "File > Language shows the default: " + LanguageDefaults.describeDefault());

        // ---- reopening: config reloaded, language gone, mod opened again ----
        onEdt(() ->
        {
            Config.initialize();
            Config.instance.useLegacyFileDialogue = true;
            ResourceSystem.setLAMS(null);
            LanguageDefaults.reset();
            LanguageDefaults.applyStartup();
        });
        check(translate("TEST_KEY") == null, "(Before reopening there's no language loaded)");
        check(Config.instance.archiveLanguages.containsKey(fileA.getAbsolutePath()), "The default was read back from config.json");
        onEdt(() -> { db[0] = new Mod(fileA); tk.addTab(db[0]); tk.updateWorkspace(); });
        check("Hello".equals(translate("TEST_KEY")), "Opening that mod again loads its default language by itself");

        // Archive default wins when only the archive (not the profile) has one.
        onEdt(() ->
        {
            Config.instance.getCurrentProfile().defaultLanguage = null;
            ResourceSystem.setLAMS(null);
            LanguageDefaults.reset();
            LanguageDefaults.applyStartup();
            db[0] = new Mod(fileA); tk.addTab(db[0]); tk.updateWorkspace();
        });
        check("Hello".equals(translate("TEST_KEY")), "An archive's own default loads even if the profile has none");
        onEdt(() ->
        {
            Config.instance.archiveLanguages.clear();
            Config.instance.getCurrentProfile().defaultLanguage = archiveRef;
            ResourceSystem.setLAMS(null);
            LanguageDefaults.reset();
            LanguageDefaults.applyStartup();
            db[0] = new Mod(fileA); tk.addTab(db[0]); tk.updateWorkspace();
        });
        check("Hello".equals(translate("TEST_KEY")), "A profile's default loads when its archive opens");

        // A default that's missing is skipped, not a crash.
        onEdt(() ->
        {
            LanguageRef gone = new LanguageRef();
            gone.source = fileB.getAbsolutePath();
            gone.guid = 4242;
            gone.path = "gamedata/nope.trans";
            Config.instance.archiveLanguages.put(fileB.getAbsolutePath(), gone);
            LanguageRef missingFile = LanguageRef.ofFile(new File(work.toFile(), "not-here.trans"));
            Config.instance.getCurrentProfile().defaultLanguage = missingFile;
            ResourceSystem.setLAMS(null);
            LanguageDefaults.reset();
            LanguageDefaults.applyStartup();
        });
        check(translate("TEST_KEY") == null, "A default language file that's gone is skipped");
        onEdt(() -> { Mod b = new Mod(fileB); tk.addTab(b); tk.updateWorkspace(); });
        check(translate("TEST_KEY") == null, "A default entry that's gone from its archive is skipped too (no crash)");

        // A language file on disk as the profile's default.
        String result = LanguageDefaults.setDefaultFromFile(outJson);
        OUT.println("  " + result);
        check("Hello".equals(translate("TEST_KEY")) && Config.instance.getCurrentProfile().defaultLanguage.file.equals(outJson.getAbsolutePath()),
            "Setting a .json/.trans on disk as the default loads it and saves it for the profile");
        onEdt(() -> { ResourceSystem.setLAMS(null); Config.initialize(); LanguageDefaults.reset(); LanguageDefaults.applyStartup(); });
        check("Hello".equals(translate("TEST_KEY")), "...and it loads at startup");
        LanguageDefaults.clearDefault();
        check(Config.instance.getCurrentProfile().defaultLanguage == null, "Clear Default Language forgets the profile's default");

        // ---- bookmarks ----
        Config.instance.archiveLanguages.clear();
        onEdt(() ->
        {
            ResourceSystem.getDatabases().clear();
            tk.fileDataTabs.removeAll();
            db[0] = new Mod(fileA); tk.addTab(db[0]); tk.updateWorkspace();
        });
        Mod m = db[0];
        JPopupMenu fileMenu = rightClick(tk, m.getTree(), node(m, "gamedata/costumes/horn.trans"));
        JMenuItem add = menuItem(fileMenu, "Add Bookmark");
        check(add != null && add.getToolTipText() != null, "Right-click a file > Add Bookmark");
        onEdt(() -> add.doClick());
        onEdt(() -> fileMenu.setVisible(false));
        JPopupMenu folderMenu = rightClick(tk, m.getTree(), node(m, "gamedata/costumes"));
        JMenuItem addFolder = menuItem(folderMenu, "Add Bookmark");
        check(addFolder != null, "Right-click a folder > Add Bookmark");
        onEdt(() -> addFolder.doClick());
        onEdt(() -> folderMenu.setVisible(false));
        check(Config.instance.bookmarks.size() == 2, "Two bookmarks saved");
        Bookmark fileMark = Config.instance.bookmarks.get(0);
        Bookmark folderMark = Config.instance.bookmarks.get(1);
        check(fileMark.name.equals("horn.trans") && !fileMark.isFolder && fileMark.path.equals("gamedata/costumes/horn.trans")
              && fileMark.source.equals(fileA.getAbsolutePath()), "The file bookmark: " + fileMark.path);
        check(folderMark.name.equals("costumes") && folderMark.isFolder && folderMark.path.equals("gamedata/costumes"),
            "The folder bookmark: " + folderMark.path);
        String cfg = Files.readString(Config.path);
        check(cfg.contains("\"bookmarks\"") && cfg.contains("gamedata/costumes/horn.trans") && cfg.contains("\"isFolder\": true"),
            "...in config.json as name/path/isFolder");
        check(item(bookmarksMenu, "horn.trans") != null && item(bookmarksMenu, "costumes") != null
              && item(bookmarksMenu, Bookmarks.NONE_TEXT) == null, "Both are in the Bookmarks menu");
        check(item(bookmarksMenu, "horn.trans").getToolTipText().contains("gamedata/costumes/horn.trans"), "...with the path as the tooltip");
        JPopupMenu again = rightClick(tk, m.getTree(), node(m, "gamedata/costumes/horn.trans"));
        check(menuItem(again, "Remove Bookmark") != null && menuItem(again, "Add Bookmark") == null, "A bookmarked file's menu says Remove Bookmark");
        onEdt(() -> again.setVisible(false));

        // Bookmark Current Selection.
        onEdt(() -> m.getTree().setSelectionPath(new TreePath(node(m, "gamedata/costumes/crown.trans").getPath())));
        onEdt(() -> ((JMenu) bookmarksMenu).doClick(0));
        onEdt(() -> MenuSelectionManager.defaultManager().clearSelectedPath());
        check(item(bookmarksMenu, "Bookmark Current Selection").isEnabled(), "Bookmark Current Selection is on for an un-bookmarked selection");
        onEdt(() -> item(bookmarksMenu, "Bookmark Current Selection").doClick());
        check(Config.instance.bookmarks.size() == 3 && item(bookmarksMenu, "crown.trans") != null, "...and bookmarks it");

        // Jumping.
        onEdt(() ->
        {
            m.getTree().clearSelection();
            m.getTree().collapseRow(0);
            for (int i = m.getTree().getRowCount() - 1; i >= 0; i--) m.getTree().collapseRow(i);
        });
        onEdt(() -> item(bookmarksMenu, "horn.trans").doClick());
        TreePath[] path = { null };
        onEdt(() -> path[0] = m.getTree().getSelectionPath());
        check(path[0] != null && Bookmarks.pathOf((FileNode) path[0].getLastPathComponent()).equals("gamedata/costumes/horn.trans"),
            "Clicking a bookmark selects the file in the tree");
        boolean[] shown = { false };
        onEdt(() -> { Rectangle r = m.getTree().getPathBounds(path[0]); shown[0] = r != null && m.getTree().getVisibleRect().intersects(r); });
        check(shown[0], "...expanded and scrolled into view");
        onEdt(() -> item(bookmarksMenu, "costumes").doClick());
        onEdt(() -> path[0] = m.getTree().getSelectionPath());
        check(path[0] != null && Bookmarks.pathOf((FileNode) path[0].getLastPathComponent()).equals("gamedata/costumes"),
            "Clicking a folder bookmark selects the folder");

        // Another tab is selected: the bookmark finds the tab it lives in.
        onEdt(() -> { Mod b = new Mod(fileB); tk.addTab(b); tk.updateWorkspace(); });
        check(ResourceSystem.getSelectedDatabase() != m, "(Another mod's tab is selected)");
        onEdt(() -> item(bookmarksMenu, "horn.trans").doClick());
        check(ResourceSystem.getSelectedDatabase() == m && m.getTree().getSelectionPath() != null, "A bookmark switches to the tab that has it");

        // Not found.
        Bookmark lost = new Bookmark("Lost", "gamedata/gone/file.mol", false, work.resolve("not-open.mod").toString());
        String why = Bookmarks.jump(lost);
        OUT.println("  " + why);
        check(why != null && why.contains("gamedata/gone/file.mol") && why.contains("not-open.mod") && why.contains("wasn't found"),
            "A bookmark that isn't in an open tab says so and names the file");
        Config.instance.bookmarks.add(lost);
        Bookmarks.rebuildMenu();
        EventQueue.invokeLater(() -> item(bookmarksMenu, "Lost").doClick());
        JDialog notFound = waitDialog(d -> d.getTitle().equals(Bookmarks.TITLE));
        clickButton(notFound, "OK");
        check(true, "...and shows a friendly message when clicked");

        // ---- Manage Bookmarks ----
        EventQueue.invokeLater(() -> item(bookmarksMenu, "Manage Bookmarks...").doClick());
        JDialog manage = waitDialog(d -> d.getTitle().equals("Manage Bookmarks"));
        @SuppressWarnings("unchecked")
        JList<Bookmark> list = (JList<Bookmark>) named(manage, JList.class, "bookmarkList");
        check(list.getModel().getSize() == 4, "Manage Bookmarks lists them all");
        if (shots != null) shot(manage, new File(shots, "bookmarks.png"));
        onEdt(() -> list.setSelectedIndex(2));
        EventQueue.invokeLater(() -> click(manage, "bookmarkRename"));
        JDialog rename = waitDialog(d -> d.getTitle().equals("Rename Bookmark"));
        onEdt(() -> find(rename, JTextField.class).get(0).setText("My Crown"));
        clickButton(rename, "OK");
        Thread.sleep(300);
        check(Config.instance.bookmarks.get(2).name.equals("My Crown") && item(bookmarksMenu, "My Crown") != null
              && item(bookmarksMenu, "crown.trans") == null, "Rename changes the bookmark and the menu");
        check(Files.readString(Config.path).contains("My Crown"), "...and config.json");
        onEdt(() -> list.setSelectedIndex(3));
        onEdt(() -> click(manage, "bookmarkRemove"));
        check(Config.instance.bookmarks.size() == 3 && item(bookmarksMenu, "Lost") == null, "Remove takes one out of the config and the menu");
        onEdt(() -> list.setSelectedIndex(0));
        onEdt(() -> click(manage, "bookmarkGoTo"));
        check(m.getTree().getSelectionPath() != null && ((FileNode) m.getTree().getSelectionPath().getLastPathComponent()).getName().equals("horn.trans"),
            "Go To jumps to the selected bookmark");
        EventQueue.invokeLater(() -> click(manage, "bookmarkClear"));
        JDialog confirm = waitDialog(d -> d.getTitle().equals("Clear Bookmarks"));
        clickButton(confirm, "OK");
        Thread.sleep(300);
        check(Config.instance.bookmarks.isEmpty() && item(bookmarksMenu, Bookmarks.NONE_TEXT) != null, "Clear All empties them and shows the placeholder");
        check(Files.readString(Config.path).contains("\"bookmarks\": []"), "...in config.json");
        onEdt(() -> click(manage, "bookmarkClose"));

        // Persisting: a new Config read from the file has what was saved.
        Bookmarks.add(node(m, "gamedata/lang/english.trans"));
        Config.initialize();
        check(Config.instance.bookmarks.size() == 1 && Config.instance.bookmarks.get(0).path.equals("gamedata/lang/english.trans"),
            "Bookmarks survive a restart (read back from config.json)");

        OUT.println(failures == 0 ? "GUI LANGUAGE AND BOOKMARKS PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static FileEntry entry(Mod mod, String path)
    {
        for (FileEntry e : mod) if (e.getPath().equals(path)) return e;
        throw new IllegalStateException("No " + path);
    }

    static FileNode node(cwlib.types.databases.FileDB db, String path)
    {
        FileNode node = (FileNode) db.getTree().getModel().getRoot();
        for (String part : path.split("/"))
        {
            FileNode next = null;
            for (int i = 0; i < node.getChildCount(); i++)
                if (((FileNode) node.getChildAt(i)).getName().equals(part)) next = (FileNode) node.getChildAt(i);
            if (next == null) throw new IllegalStateException("No " + part + " in " + path);
            node = next;
        }
        return node;
    }

    static List<String> menuTexts(JMenu menu)
    {
        List<String> out = new ArrayList<>();
        for (Component c : menu.getMenuComponents()) if (c instanceof JMenuItem m && m.getText() != null) out.add(m.getText());
        return out;
    }

    static JMenuItem item(JMenu menu, String text)
    {
        for (Component c : menu.getMenuComponents()) if (c instanceof JMenuItem m && text.equals(m.getText())) return m;
        return null;
    }

    static List<String> names(JPopupMenu menu)
    {
        List<String> items = new ArrayList<>();
        collectNames(menu.getComponents(), items);
        return items;
    }

    static JMenuItem menuItem(JPopupMenu menu, String text)
    {
        return findItem(menu.getComponents(), text);
    }

    static JPopupMenu rightClick(Toolkit tk, JTree tree, FileNode node) throws Exception
    {
        Rectangle[] bounds = { null };
        onEdt(() ->
        {
            TreePath path = new TreePath(node.getPath());
            tree.expandPath(path.getParentPath());
            tree.scrollPathToVisible(path);
            bounds[0] = tree.getPathBounds(path);
        });
        Thread.sleep(300);
        onEdt(() ->
        {
            MouseEvent ev = new MouseEvent(tree, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), MouseEvent.BUTTON3_DOWN_MASK,
                bounds[0].x + 10, bounds[0].y + bounds[0].height / 2, 1, true, MouseEvent.BUTTON3);
            for (var l : tree.getMouseListeners()) l.mousePressed(ev);
        });
        Thread.sleep(500);
        JPopupMenu[] menu = { null };
        onEdt(() ->
        {
            for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
                if (element instanceof JPopupMenu p) menu[0] = p;
        });
        if (menu[0] == null) throw new IllegalStateException("No popup menu appeared");
        return menu[0];
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(500);
        Rectangle[] r = { null };
        onEdt(() -> r[0] = window.getBounds());
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", file);
        OUT.println("  screenshot " + file);
    }

    static void click(Container root, String name)
    {
        JButton button = named(root, JButton.class, name);
        if (button == null) throw new IllegalStateException("No button " + name);
        button.doClick();
    }

    static void clickButton(JDialog dialog, String text) throws Exception
    {
        onEdt(() ->
        {
            for (JButton button : find(dialog, JButton.class))
                if (text.equals(button.getText())) { button.doClick(); return; }
            throw new IllegalStateException("No button " + text + " in " + dialog.getTitle() + ": " +
                                            find(dialog, JButton.class).stream().map(AbstractButton::getText).toList());
        });
    }

    static <T extends Component> T named(Container root, Class<T> type, String name)
    {
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c) && name.equals(c.getName())) return type.cast(c);
            if (c instanceof Container container)
            {
                T found = named(container, type, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    static <T extends Component> List<T> find(Container root, Class<T> type)
    {
        List<T> found = new ArrayList<>();
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c)) found.add(type.cast(c));
            if (c instanceof Container container) found.addAll(find(container, type));
        }
        return found;
    }

    static final Set<JDialog> handled = Collections.newSetFromMap(new IdentityHashMap<>());

    static JDialog waitDialog(Predicate<JDialog> match) throws Exception
    {
        long end = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < end)
        {
            for (Window w : Window.getWindows())
                if (w instanceof JDialog d && d.isShowing() && !handled.contains(d) && match.test(d))
                {
                    Thread.sleep(300);
                    handled.add(d);
                    return d;
                }
            Thread.sleep(100);
        }
        StringBuilder open = new StringBuilder();
        for (Window w : Window.getWindows()) if (w.isShowing() && w instanceof Dialog d) open.append(d.getTitle()).append("; ");
        throw new IllegalStateException("Timed out waiting for a dialog; open: " + open);
    }

    interface Action { void run() throws Exception; }

    static void onEdt(Action action) throws Exception
    {
        Exception[] error = { null };
        EventQueue.invokeAndWait(() -> { try { action.run(); } catch (Exception ex) { error[0] = ex; } });
        if (error[0] != null) throw error[0];
    }

    static void collectNames(Component[] cs, List<String> items)
    {
        for (Component c : cs)
            if (c instanceof JMenuItem m) { items.add(m.getText()); if (m instanceof JMenu sub) collectNames(sub.getMenuComponents(), items); }
    }

    static JMenuItem findItem(Component[] cs, String text)
    {
        for (Component c : cs)
            if (c instanceof JMenuItem m)
            {
                if (text.equals(m.getText())) return m;
                if (m instanceof JMenu sub) { JMenuItem f = findItem(sub.getMenuComponents(), text); if (f != null) return f; }
            }
        return null;
    }
}
