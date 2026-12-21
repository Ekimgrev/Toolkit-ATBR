import configurations.Config;
import cwlib.enums.BrdfPort;
import cwlib.enums.CompressionFlags;
import cwlib.enums.ResourceType;
import cwlib.resources.RGfxMaterial;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.gmat.MaterialBox;
import cwlib.structs.gmat.MaterialWire;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import cwlib.util.Images;
import gr.zdimensions.jsquish.Squish.CompressionType;
import org.joml.Vector4f;
import toolkit.functions.GuidReferences;
import toolkit.windows.Toolkit;
import toolkit.windows.managers.SettingsManager;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/**
 * GUI test, under xvfb and with a synthetic mod (no game files), of the hash / GUID conveniences:
 * Copy Hash (SHA1) / Copy GUID on right-click menus (asset browser and Dependencies tab), the "change
 * references to a GUID?" question when a replace changes the hash of a resource that a material
 * references by hash, the setting that remembers the answer, and Convert References to GUID.
 *   java -cp toolkit.jar tests/GuiGuidReferences.java [screenshot-dir]
 */
public class GuiGuidReferences
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static byte[] tex(int argb) throws Exception
    {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) image.setRGB(x, y, argb);
        return Images.toTEX(image, CompressionType.DXT1, false, true);
    }

    /** A material that references textures 0..n by hash (and samples the first so it's a real graph). */
    static byte[] material(byte[]... textures)
    {
        RGfxMaterial gmat = new RGfxMaterial();
        for (int i = 0; i < textures.length; i++)
            gmat.textures[i] = new ResourceDescriptor(SHA1.fromBuffer(textures[i]), ResourceType.TEXTURE);
        gmat.boxes.add(new MaterialBox());
        gmat.boxes.add(new MaterialBox(new Vector4f(1, 1, 0, 0), 0, 0));
        gmat.wires.add(new MaterialWire(1, 0, 0, BrdfPort.DIFFUSE));
        gmat.shaders = new byte[16][];
        for (int i = 0; i < gmat.shaders.length; ++i) gmat.shaders[i] = new byte[0];
        return SerializedResource.compress(gmat, new Revision(Revision.LBP1_FINAL_REVISION), CompressionFlags.USE_NO_COMPRESSION);
    }

    static FileEntry entry(Mod mod, String suffix)
    {
        for (FileEntry e : mod) if (e.getPath().endsWith(suffix)) return e;
        throw new IllegalStateException("No " + suffix);
    }

    static ResourceDescriptor[] deps(Mod mod, String suffix)
    {
        return new SerializedResource(mod.extract(entry(mod, suffix).getSHA1())).getDependencies();
    }

    static boolean refersTo(ResourceDescriptor[] deps, SHA1 sha1, GUID guid)
    {
        for (ResourceDescriptor d : deps)
        {
            if (sha1 != null && d.isHash() && d.getSHA1().equals(sha1)) return true;
            if (guid != null && d.isGUID() && d.getGUID().equals(guid)) return true;
        }
        return false;
    }

    static String clipboard() throws Exception
    {
        return (String) java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
    }

    public static void main(String[] args)
    {
        try { run(args); }
        catch (Throwable ex)
        {
            ex.printStackTrace(OUT);
            OUT.println("FAIL exception: " + ex);
            System.exit(1);
        }
    }

    static void run(String[] args) throws Exception
    {
        File shots = args.length > 0 ? new File(args[0]) : null;
        if (shots != null) shots.mkdirs();
        Path work = Files.createTempDirectory("guid-references");
        System.setProperty(GuidReferences.PROPERTY, "1"); // no real dialogs, except where a step clears the hook below

        byte[] a = tex(0xFFFF0000), b = tex(0xFF00FF00), c = tex(0xFF0000FF), d = tex(0xFFFFFF00), e = tex(0xFFFF00FF);
        Mod mod = new Mod();
        mod.add("gamedata/test/body.gmat", material(a, b, c, d, e), new GUID(992000));
        mod.add("gamedata/test/a.tex", a, new GUID(992001));
        mod.add("gamedata/test/b.tex", b, new GUID(992002));
        mod.add("gamedata/test/c.tex", c, new GUID(992003));
        mod.add("gamedata/test/d.tex", d, new GUID(992004));
        mod.add("gamedata/test/e.tex", e, new GUID(992005));
        File modFile = work.resolve("guid.mod").toFile();
        mod.save(modFile);

        Config.path = work.resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        check("ask".equals(Config.instance.guidReferences), "A new config asks (guidReferences = ask)");
        ResourceSystem.GUI_MODE = true;
        toolkit.Launcher.installLookAndFeel();
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Mod[] db = { null };
        onEdt(() ->
        {
            db[0] = new Mod(modFile);
            tk.addTab(db[0]);
            tk.updateWorkspace();
        });
        Mod m = db[0];

        // ---- Copy items ----
        FileEntry aEntry = entry(m, "a.tex");
        JPopupMenu menu = rightClick(tk, m.getTree(), node(m, "gamedata/test/a.tex"));
        JMenuItem copyHash = menuItem(menu, "Copy Hash (SHA1)");
        JMenuItem copyGuid = menuItem(menu, "Copy GUID");
        JMenuItem convert = menuItem(menu, "Convert References to GUID");
        check(copyHash != null && copyGuid != null, "A texture's menu has Copy Hash (SHA1) and Copy GUID: " + names(menu));
        check(copyHash != null && copyHash.isEnabled() && copyHash.getToolTipText() != null, "...Copy Hash is enabled and has a tooltip: " + (copyHash == null ? null : copyHash.getToolTipText()));
        check(copyGuid != null && copyGuid.isEnabled() && copyGuid.getToolTipText() != null, "...Copy GUID is enabled and has a tooltip: " + (copyGuid == null ? null : copyGuid.getToolTipText()));
        check(convert != null && convert.getToolTipText() != null, "...and Convert References to GUID has a tooltip");
        if (shots != null) shot(tk, new File(shots, "guid-copy-menu.png"));
        click(menu, "Copy Hash (SHA1)");
        Thread.sleep(300);
        check(aEntry.getSHA1().toString().equals(clipboard()), "Copy Hash puts the SHA1 on the clipboard: " + clipboard());
        menu = rightClick(tk, m.getTree(), node(m, "gamedata/test/a.tex"));
        click(menu, "Copy GUID");
        Thread.sleep(300);
        check("g992001".equals(clipboard()), "Copy GUID puts g992001 on the clipboard: " + clipboard());
        check(GuidReferences.hashText(null) == null && GuidReferences.guidText(null) == null, "Nothing to copy for no entry");

        // The Dependencies tab: select the material, right-click a dependency.
        JTree tree = m.getTree();
        onEdt(() -> tree.setSelectionPath(new TreePath(node(m, "gamedata/test/body.gmat").getPath())));
        Thread.sleep(800);
        FileNode dependency = null;
        FileNode root = tk.dependencyTree.getModel() == null ? null : (FileNode) tk.dependencyTree.getModel().getRoot();
        if (root != null) for (int i = 0; i < root.getChildCount(); i++)
            if (((FileNode) root.getChildAt(i)).getName().equals("test") || true) dependency = firstFile((FileNode) root.getChildAt(i));
        check(dependency != null, "The Dependencies tab lists the material's textures");
        if (dependency != null)
        {
            JPopupMenu depMenu = rightClick(tk, tk.dependencyTree, dependency);
            check(menuItem(depMenu, "Copy Hash (SHA1)") != null && menuItem(depMenu, "Copy GUID") != null,
                "Right-clicking a dependency has Copy Hash (SHA1) and Copy GUID: " + names(depMenu));
            onEdt(() -> depMenu.setVisible(false));
        }

        // ---- Replace asks; Use GUID ----
        List<String> asked = new ArrayList<>();
        String[] answer = { "guid" };
        GuidReferences.chooser = (name, paths) -> { asked.add(name + " <- " + paths); return answer[0]; };
        SHA1 oldA = aEntry.getSHA1();
        byte[] a2 = tex(0xFFEE0000);
        onEdt(() -> ResourceSystem.replace(aEntry, a2));
        check(asked.size() == 1 && asked.get(0).contains("a.tex") && asked.get(0).contains("body.gmat"), "Replacing a.tex asks once, naming the material that references it: " + asked);
        check(aEntry.getSHA1().equals(SHA1.fromBuffer(a2)) && ((FileDBRow) aEntry).getGUID().getValue() == 992001, "...a.tex has the new data and keeps its GUID");
        ResourceDescriptor[] d1 = deps(m, "body.gmat");
        check(refersTo(d1, null, new GUID(992001)) && !refersTo(d1, oldA, null) && !refersTo(d1, aEntry.getSHA1(), null),
            "Use GUID: the material references a.tex by g992001, not by either hash");
        RGfxMaterial loaded = new SerializedResource(m.extract(entry(m, "body.gmat").getSHA1())).loadResource(RGfxMaterial.class);
        check(loaded.textures[0] != null && loaded.textures[0].isGUID() && loaded.textures[0].getGUID().getValue() == 992001 &&
              loaded.textures[1].isHash(), "...and the material loads with texture 0 a GUID and texture 1 still a hash");

        // A second replace of the same texture needs nothing: no question, the material is unchanged.
        SHA1 gmatBefore = entry(m, "body.gmat").getSHA1();
        onEdt(() -> ResourceSystem.replace(aEntry, tex(0xFFDD0000)));
        check(asked.size() == 1, "Replacing a.tex again doesn't ask: nothing references it by hash");
        check(entry(m, "body.gmat").getSHA1().equals(gmatBefore), "...and the material wasn't rewritten");

        // ---- Keep hash ----
        FileEntry bEntry = entry(m, "b.tex");
        answer[0] = "hash";
        byte[] b2 = tex(0xFF00EE00);
        onEdt(() -> ResourceSystem.replace(bEntry, b2));
        check(asked.size() == 2, "Replacing b.tex asks");
        ResourceDescriptor[] d2 = deps(m, "body.gmat");
        check(refersTo(d2, SHA1.fromBuffer(b2), null) && !refersTo(d2, null, new GUID(992002)), "Keep hash: the material references b.tex by its new hash");

        // ---- Remember: always GUID ----
        FileEntry cEntry = entry(m, "c.tex");
        answer[0] = "guid+remember";
        onEdt(() -> ResourceSystem.replace(cEntry, tex(0xFF0000EE)));
        check("guid".equals(Config.instance.guidReferences) && Files.readString(Config.path).contains("\"guidReferences\": \"guid\""),
            "Ticking Don't ask again with Use GUID saves 'always GUID' to the config");
        check(refersTo(deps(m, "body.gmat"), null, new GUID(992003)), "...and that replace used the GUID");
        FileEntry dEntry = entry(m, "d.tex");
        int before = asked.size();
        onEdt(() -> ResourceSystem.replace(dEntry, tex(0xFFEEEE00)));
        check(asked.size() == before && refersTo(deps(m, "body.gmat"), null, new GUID(992004)), "Always GUID: replacing d.tex doesn't ask and uses its GUID");

        // ---- Always hash ----
        Config.instance.guidReferences = "hash";
        FileEntry eEntry = entry(m, "e.tex");
        byte[] e2 = tex(0xFFEE00EE);
        onEdt(() -> ResourceSystem.replace(eEntry, e2));
        check(asked.size() == before && refersTo(deps(m, "body.gmat"), SHA1.fromBuffer(e2), null), "Always keep hash: replacing e.tex doesn't ask and rewrites the hash");
        Config.instance.guidReferences = "ask";

        // ---- Convert References to GUID (manual) ----
        // b.tex is referenced by hash (Keep hash above).
        check(refersTo(deps(m, "body.gmat"), bEntry.getSHA1(), null), "b.tex is referenced by hash before converting");
        SHA1 gmatBeforeConvert = entry(m, "body.gmat").getSHA1();
        menu = rightClick(tk, m.getTree(), node(m, "gamedata/test/b.tex"));
        click(menu, "Convert References to GUID");
        Thread.sleep(800);
        check(refersTo(deps(m, "body.gmat"), null, new GUID(992002)) && !refersTo(deps(m, "body.gmat"), bEntry.getSHA1(), null),
            "Convert References to GUID: the material now references b.tex by g992002");
        check(!entry(m, "body.gmat").getSHA1().equals(gmatBeforeConvert), "...and the material's hash changed, as for any edit");
        check(asked.size() == before, "...without asking");
        check(m.getHasChanges(), "...and the mod is marked as changed");

        // Every mod entry has a GUID already (a database row can't exist without one), so it's reused.
        check(GuidReferences.ensureGUID(aEntry).getValue() == 992001, "A resource that has a GUID keeps it when references are changed to it");
        check(!GuidReferences.canUseGUID(ResourceType.MUSIC_SETTINGS) && GuidReferences.canUseGUID(ResourceType.TEXTURE) &&
              GuidReferences.canUseGUID(ResourceType.GFX_MATERIAL), "Music settings can't be referenced by GUID; textures and materials can");

        // ---- The real dialog ----
        GuidReferences.chooser = null;
        System.clearProperty(GuidReferences.PROPERTY);
        Mod m2 = new Mod();
        byte[] g = tex(0xFF102030), h = tex(0xFF304050);
        m2.add("gamedata/test/wing.gmat", material(g, h), new GUID(994000));
        m2.add("gamedata/test/g.tex", g, new GUID(994001));
        m2.add("gamedata/test/h.tex", h, new GUID(994002));
        File modFile2 = work.resolve("dialog.mod").toFile();
        m2.save(modFile2);
        Mod[] db2 = { null };
        onEdt(() ->
        {
            db2[0] = new Mod(modFile2);
            tk.addTab(db2[0]);
            tk.updateWorkspace();
        });
        FileEntry gEntry = entry(db2[0], "g.tex");
        byte[] g2 = tex(0xFF112233);
        EventQueue.invokeLater(() -> ResourceSystem.replace(gEntry, g2));
        JDialog dialog = waitForDialog("guidReferences");
        check(dialog != null, "Replacing g.tex with 'ask' shows the confirm dialog");
        if (dialog != null)
        {
            String[] text = { "" };
            onEdt(() ->
            {
                for (JLabel l : find(dialog.getContentPane(), JLabel.class)) text[0] += l.getText();
                for (JList<?> l : find(dialog.getContentPane(), JList.class)) for (int i = 0; i < l.getModel().getSize(); i++) text[0] += l.getModel().getElementAt(i);
            });
            check(text[0].contains("1 resource") && text[0].contains("g.tex") && text[0].contains("wing.gmat") && text[0].contains("GUID"),
                "...it names the resource and how many reference it: " + text[0].replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim());
            JButton use = named(dialog, JButton.class, "guidUse"), keep = named(dialog, JButton.class, "guidKeep");
            JCheckBox dont = named(dialog, JCheckBox.class, "guidDontAsk");
            check(use != null && "Use GUID".equals(use.getText()) && keep != null && "Keep hash".equals(keep.getText()) &&
                  dont != null && dont.getText().contains("Don't ask again"), "...with Use GUID, Keep hash and Don't ask again");
            check(use != null && keep != null && dont != null && use.getToolTipText() != null && keep.getToolTipText() != null && dont.getToolTipText() != null,
                "...each with a tooltip");
            if (shots != null) shot(dialog, new File(shots, "guid-confirm-dialog.png"));
            onEdt(() -> { dont.setSelected(true); use.doClick(); });
            Thread.sleep(800);
            check(refersTo(deps(db2[0], "wing.gmat"), null, new GUID(994001)), "Use GUID in the dialog: the material references g.tex by g994001");
            check("guid".equals(Config.instance.guidReferences), "...and Don't ask again saved 'always GUID'");
        }
        // Closing the dialog keeps the hash.
        Config.instance.guidReferences = "ask";
        FileEntry hEntry = entry(db2[0], "h.tex");
        byte[] h2 = tex(0xFF445566);
        EventQueue.invokeLater(() -> ResourceSystem.replace(hEntry, h2));
        JDialog second = waitForDialog("guidReferences");
        check(second != null, "A later replace asks again while the setting is 'ask'");
        if (second != null)
        {
            onEdt(() -> second.dispose());
            Thread.sleep(800);
            check(refersTo(deps(db2[0], "wing.gmat"), SHA1.fromBuffer(h2), null), "Closing the dialog keeps the hash behaviour");
        }

        // ---- Settings ----
        Config.instance.guidReferences = "guid";
        EventQueue.invokeLater(() -> new SettingsManager(tk).setVisible(true));
        SettingsManager dlg = null;
        for (int i = 0; i < 50 && dlg == null; i++)
        {
            Thread.sleep(100);
            for (Window w : Window.getWindows()) if (w instanceof SettingsManager s && s.isShowing()) dlg = s;
        }
        final SettingsManager settings = dlg;
        check(settings != null, "File > Settings opens");
        JComboBox<?>[] combo = { null };
        onEdt(() -> combo[0] = named(settings.getContentPane(), JComboBox.class, "settingGuidReferences"));
        check(combo[0] != null && combo[0].getItemCount() == 3 && combo[0].getSelectedIndex() == 1 && combo[0].getToolTipText() != null,
            "Settings has the references option (ask / always GUID / always hash) showing the config's 'always GUID', with a tooltip");
        if (shots != null) shot(settings, new File(shots, "guid-settings.png"));
        onEdt(() -> { combo[0].setSelectedIndex(2); settings.dispose(); });
        check("hash".equals(Config.instance.guidReferences) && Files.readString(Config.path).contains("\"guidReferences\": \"hash\""),
            "Choosing 'Always keep hash' is saved");
        onEdt(() ->
        {
            SettingsManager again = new SettingsManager(tk);
            JComboBox<?> shown = named(again.getContentPane(), JComboBox.class, "settingGuidReferences");
            check(shown.getSelectedIndex() == 2, "Reopening Settings shows it");
            again.dispose();
        });

        OUT.println(failures == 0 ? "GUI GUID REFERENCES PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static FileNode firstFile(FileNode node)
    {
        if (node.getEntry() != null) return node;
        for (int i = 0; i < node.getChildCount(); i++)
        {
            FileNode f = firstFile((FileNode) node.getChildAt(i));
            if (f != null) return f;
        }
        return null;
    }

    static JDialog waitForDialog(String name) throws Exception
    {
        for (int i = 0; i < 100; i++)
        {
            Thread.sleep(100);
            JDialog[] found = { null };
            onEdt(() ->
            {
                for (Window w : Window.getWindows()) if (w instanceof JDialog dlg && w.isShowing() && name.equals(dlg.getName())) found[0] = dlg;
            });
            if (found[0] != null) return found[0];
        }
        return null;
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
            if (menu[0] == null)
                for (Window w : Window.getWindows())
                    if (w.isShowing() && w instanceof RootPaneContainer r)
                        for (JPopupMenu p : find(r.getRootPane().getLayeredPane(), JPopupMenu.class)) if (p.isShowing()) menu[0] = p;
            if (menu[0] == null)
                for (Window w : Window.getWindows())
                    if (w.isShowing() && w instanceof RootPaneContainer r && w != tk)
                        for (JPopupMenu p : find(r.getRootPane(), JPopupMenu.class)) if (p.isShowing()) menu[0] = p;
        });
        if (menu[0] == null) throw new IllegalStateException("No popup menu showed");
        return menu[0];
    }

    static void click(JPopupMenu menu, String text) throws Exception
    {
        JMenuItem[] item = { null };
        onEdt(() -> item[0] = menuItem(menu, text));
        onEdt(() -> menu.setVisible(false));
        EventQueue.invokeLater(item[0]::doClick);
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(500);
        Rectangle[] r = { null };
        onEdt(() -> r[0] = window.getBounds());
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", file);
        OUT.println("  screenshot " + file);
    }

    interface Action { void run() throws Exception; }

    static void onEdt(Action action) throws Exception
    {
        Exception[] error = { null };
        EventQueue.invokeAndWait(() -> { try { action.run(); } catch (Exception ex) { error[0] = ex; } });
        if (error[0] != null) throw error[0];
    }

    static <T extends Component> List<T> find(Container root, Class<T> type)
    {
        ArrayList<T> found = new ArrayList<>();
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c)) found.add(type.cast(c));
            if (c instanceof Container container) found.addAll(find(container, type));
        }
        return found;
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
