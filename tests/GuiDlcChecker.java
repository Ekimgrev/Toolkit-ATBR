import configurations.Config;
import cwlib.enums.CompressionFlags;
import cwlib.enums.DLCFileFlags;
import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.io.serializer.SerializationData;
import cwlib.resources.RDLC;
import cwlib.resources.RPlan;
import cwlib.structs.dlc.DLCFile;
import cwlib.structs.dlc.DLCGUID;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.things.Thing;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import toolkit.windows.Toolkit;
import toolkit.windows.utilities.DlcCheckerDialog;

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
 * GUI test of the DLC Dependency Checker, under xvfb, with synthetic data:
 *   xvfb-run -a java -cp toolkit.jar tests/GuiDlcChecker.java [screenshot-dir]
 */
public class GuiDlcChecker
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;
    static File shots;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static void onEdt(Runnable r) throws Exception { EventQueue.invokeAndWait(r); }

    static final Revision REV = new Revision(0x027203f9);

    static byte[] dlc()
    {
        RDLC dlc = new RDLC();
        DLCFile pack = new DLCFile();
        pack.directory = "dlc/pack_a";
        pack.file = "pack_a.edat";
        pack.contentID = "EP0000-TEST_00-PACKAAAA00000000";
        pack.flags = DLCFileFlags.OWNED;
        pack.guids.add(new GUID(5001));
        pack.nonPlanGuids.add(new GUID(5002));
        dlc.files.add(pack);
        DLCGUID listed = new DLCGUID();
        listed.guid = new GUID(5003);
        listed.flags = DLCFileFlags.IS_BETA;
        dlc.guids.add(listed);
        return SerializedResource.compress(dlc.build(REV, CompressionFlags.USE_NO_COMPRESSION));
    }

    static byte[] plan(ResourceDescriptor... deps)
    {
        RPlan plan = new RPlan(REV, CompressionFlags.USE_NO_COMPRESSION, new Thing(1), new InventoryItemDetails());
        byte[] data = SerializedResource.compress(plan.build());
        if (deps.length == 0) return data;
        List<ResourceDescriptor> all = new ArrayList<>(Arrays.asList(new SerializedResource(data).getDependencies()));
        all.addAll(Arrays.asList(deps));
        return SerializedResource.compress(new SerializationData(plan.build(REV, CompressionFlags.USE_NO_COMPRESSION).getBuffer(), REV,
            CompressionFlags.USE_NO_COMPRESSION, ResourceType.PLAN, SerializationType.BINARY, all.toArray(ResourceDescriptor[]::new)));
    }

    static Component find(Container root, String name)
    {
        for (Component c : root.getComponents())
        {
            if (name.equals(c.getName())) return c;
            if (c instanceof JMenu m) { Component f = find(m.getPopupMenu(), name); if (f != null) return f; }
            if (c instanceof Container cc) { Component f = find(cc, name); if (f != null) return f; }
        }
        return null;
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

    static JMenu menu(Toolkit tk, String text)
    {
        for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
        {
            JMenu m = tk.getJMenuBar().getMenu(i);
            if (m != null && text.equals(m.getText())) return m;
        }
        return null;
    }

    static FileNode node(Mod db, String path)
    {
        for (FileNode n : all(db.getRoot(), new ArrayList<>()))
            if (n.getEntry() != null && path.equals(n.getEntry().getPath())) return n;
        return null;
    }

    static List<FileNode> all(FileNode n, List<FileNode> out)
    {
        out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) all((FileNode) n.getChildAt(i), out);
        return out;
    }

    static JPopupMenu rightClick(JTree tree, FileNode node) throws Exception
    {
        Rectangle[] b = { null };
        onEdt(() ->
        {
            TreePath p = new TreePath(node.getPath());
            tree.expandPath(p.getParentPath());
            tree.scrollPathToVisible(p);
            b[0] = tree.getPathBounds(p);
        });
        Thread.sleep(300);
        onEdt(() ->
        {
            MouseEvent e = new MouseEvent(tree, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), MouseEvent.BUTTON3_DOWN_MASK,
                b[0].x + 10, b[0].y + b[0].height / 2, 1, true, MouseEvent.BUTTON3);
            for (var l : tree.getMouseListeners()) l.mousePressed(e);
        });
        Thread.sleep(500);
        JPopupMenu[] m = { null };
        onEdt(() ->
        {
            try
            {
                var f = Toolkit.class.getDeclaredField("entryContext");
                f.setAccessible(true);
                m[0] = (JPopupMenu) f.get(Toolkit.INSTANCE);
            }
            catch (Exception ex) { throw new RuntimeException(ex); }
        });
        return m[0];
    }

    static void select(JTree tree, FileNode node) throws Exception
    {
        onEdt(() -> tree.setSelectionPath(new TreePath(node.getPath())));
        Thread.sleep(400);
    }

    static void shot(Window w, String name) throws Exception
    {
        if (shots == null || w == null) return;
        BufferedImage img = new BufferedImage(Math.max(1, w.getWidth()), Math.max(1, w.getHeight()), BufferedImage.TYPE_INT_ARGB);
        onEdt(() -> w.paint(img.getGraphics()));
        ImageIO.write(img, "png", new File(shots, name));
    }

    static DlcCheckerDialog dialog() throws Exception
    {
        Thread.sleep(600);
        DlcCheckerDialog[] d = { null };
        onEdt(() -> d[0] = DlcCheckerDialog.OPEN);
        return d[0];
    }

    public static void main(String[] args) throws Exception
    {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { OUT.println("UNCAUGHT in " + t); e.printStackTrace(OUT); });
        if (args.length > 0) { shots = new File(args[0]); shots.mkdirs(); }
        Path work = Files.createTempDirectory("dlc-gui");

        // Game database with the manifest.
        Mod game = new Mod();
        game.add("gamedata/dlc/test.dlc", dlc(), new GUID(9000));
        game.add("gamedata/dlc/pack_a/hat.mol", plan(), new GUID(5002));
        File gameFile = work.resolve("game.mod").toFile();
        game.save(gameFile);

        // A mod with a clean plan and a plan using a DLC asset.
        Mod mod = new Mod();
        mod.add("plans/clean.plan", plan(new ResourceDescriptor(new GUID(777), ResourceType.MESH)), new GUID(8001));
        mod.add("plans/dlc.plan", plan(new ResourceDescriptor(new GUID(5002), ResourceType.MESH),
            new ResourceDescriptor(new GUID(5003), ResourceType.GFX_MATERIAL)), new GUID(8002));
        mod.add("misc/notes.bin", "notes".getBytes(), new GUID(8003));
        File modFile = work.resolve("test.mod").toFile();
        mod.save(modFile);

        Config.path = work.resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        cwlib.singleton.ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        // Menu items exist.
        boolean[] toolsItem = { false }, modItem = { false };
        onEdt(() ->
        {
            JMenu tools = menu(tk, "Tools");
            toolsItem[0] = tools != null && find(tools.getPopupMenu(), "dlcCheckerTools") != null;
            JMenu mm = menu(tk, "Mod");
            modItem[0] = mm != null && find(mm.getPopupMenu(), "dlcCheckerMod") != null;
        });
        check(toolsItem[0], "Tools > ... > Check DLC Dependencies... exists");
        check(modItem[0], "Mod > Check DLC Dependencies... exists");

        Mod[] db = { null }, gdb = { null };
        onEdt(() -> { db[0] = new Mod(modFile); tk.addTab(db[0]); gdb[0] = new Mod(gameFile); tk.addTab(gdb[0]); tk.updateWorkspace(); });
        Thread.sleep(800);
        // Select the mod tab again so it's the current mod.
        onEdt(() -> cwlib.singleton.ResourceSystem.setSelectedDatabase(cwlib.singleton.ResourceSystem.getDatabases().indexOf(db[0])));
        Thread.sleep(300);

        JTree tree = db[0].getTree();
        onEdt(() ->
        {
            for (java.awt.Container c = tree.getParent(); c != null; c = c.getParent())
                if (c instanceof JTabbedPane tabs)
                {
                    for (int i = 0; i < tabs.getTabCount(); i++)
                        if (SwingUtilities.isDescendingFrom(tree, tabs.getComponentAt(i))) tabs.setSelectedIndex(i);
                }
        });
        Thread.sleep(400);

        // Right-click the clean plan.
        JPopupMenu[] pmh = { null }; pmh[0] = rightClick(tree, node(db[0], "plans/clean.plan"));
        JMenuItem[] item = { null };
        boolean[] inCopy = { false }, top = { false };
        onEdt(() ->
        {
            item[0] = findItem(pmh[0].getComponents(), "Check DLC Dependencies...");
            for (Component c : pmh[0].getComponents())
            {
                if (c instanceof JMenu m && "Copy / Info".equals(m.getText()) && findItem(m.getMenuComponents(), "Check DLC Dependencies...") != null) inCopy[0] = true;
                if (c instanceof JMenuItem mi && "Check DLC Dependencies...".equals(mi.getText())) top[0] = true;
            }
            pmh[0].setVisible(false);
        });
        check(item[0] != null, "Right-click a plan offers Check DLC Dependencies...");
        check(inCopy[0] && !top[0], "...inside Copy / Info, not at the top level");

        // Right-click a non-plan: not offered.
        JPopupMenu pm2 = rightClick(tree, node(db[0], "misc/notes.bin"));
        boolean[] other = { true };
        onEdt(() -> { other[0] = findItem(pm2.getComponents(), "Check DLC Dependencies...") != null; pm2.setVisible(false); });
        check(!other[0], "Right-click a non-plan doesn't offer Check DLC Dependencies...");

        for (int tries = 0; tries < 4; tries++)
        {
            pmh[0] = rightClick(tree, node(db[0], "plans/clean.plan"));
            onEdt(() -> item[0] = findItem(pmh[0].getComponents(), "Check DLC Dependencies..."));
            if (item[0] != null) break;
        }
        onEdt(() -> { pmh[0].setVisible(false); item[0].doClick(); });
        DlcCheckerDialog d = dialog();
        check(d != null && d.isVisible(), "Check DLC Dependencies... opens the dialog");
        if (d == null) { OUT.println("FAILURES: " + (failures + 1)); System.exit(1); }
        String[] banner = { "" }, target = { "" }, manifests = { "" };
        int[] rows = { -1 };
        onEdt(() -> { banner[0] = d.banner.getText(); target[0] = d.targetLabel.getText(); manifests[0] = d.manifestLabel.getText(); rows[0] = d.table.getRowCount(); });
        OUT.println("  clean banner: " + banner[0] + " | manifests: " + manifests[0]);
        check(target[0].contains("plans/clean.plan"), "Dialog names the plan: " + target[0]);
        check(manifests[0].contains("test.dlc"), "Dialog shows the .dlc found in the loaded files");
        check(banner[0].startsWith("No DLC dependencies found across 1 plan"), "Clean plan shows the clean banner");
        check(rows[0] == 0, "Clean plan lists no rows");
        Color[] bg = { null };
        onEdt(() -> bg[0] = d.banner.getBackground());
        check(bg[0] != null && bg[0].getGreen() > bg[0].getRed(), "Clean banner is green");
        shot(d, "dlc-clean.png");

        // Flagged plan.
        pmh[0] = rightClick(tree, node(db[0], "plans/dlc.plan"));
        onEdt(() -> { item[0] = findItem(pmh[0].getComponents(), "Check DLC Dependencies..."); pmh[0].setVisible(false); item[0].doClick(); });
        Thread.sleep(600);
        List<String> guids = new ArrayList<>();
        onEdt(() ->
        {
            banner[0] = d.banner.getText();
            rows[0] = d.table.getRowCount();
            for (int i = 0; i < d.table.getRowCount(); i++) guids.add(String.valueOf(d.table.getValueAt(i, 2)) + "/" + d.table.getValueAt(i, 5) + "/" + d.table.getValueAt(i, 0));
            bg[0] = d.banner.getBackground();
        });
        OUT.println("  flagged banner: " + banner[0] + " rows " + guids);
        check(banner[0].startsWith("Found 2 DLC GUIDs across 1 pack"), "Flagged plan shows the warning banner: " + banner[0]);
        check(rows[0] == 2 && guids.stream().anyMatch(g -> g.startsWith("g5002/Direct")) && guids.stream().anyMatch(g -> g.startsWith("g5003/Direct")),
            "Table lists both DLC GUIDs as direct");
        check(guids.stream().anyMatch(g -> g.contains("PACKAAAA")), "Table names the pack");
        check(bg[0].getRed() > bg[0].getGreen() || bg[0].getRed() > 0xE0, "Warning banner is not green");
        shot(d, "dlc-flagged.png");

        // Copy Report.
        String[] clip = { "" }, rep = { "" };
        onEdt(() ->
        {
            rep[0] = d.copyReport();
            try { clip[0] = String.valueOf(java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor)); }
            catch (Exception ex) { clip[0] = "(clipboard unavailable: " + ex + ")"; }
        });
        check(rep[0].contains("g5002") && rep[0].contains("Referenced by: plans/dlc.plan"), "Report lists the DLC GUID and the plan");
        check(clip[0].equals(rep[0]) || clip[0].startsWith("(clipboard unavailable"), "Copy Report puts the report on the clipboard");

        // Mod menu checks the whole mod.
        JMenuItem[] modMenuItem = { null };
        onEdt(() -> modMenuItem[0] = (JMenuItem) find(menu(tk, "Mod").getPopupMenu(), "dlcCheckerMod"));
        onEdt(() -> modMenuItem[0].doClick());
        Thread.sleep(600);
        onEdt(() -> { banner[0] = d.banner.getText(); target[0] = d.targetLabel.getText(); });
        OUT.println("  mod banner: " + banner[0] + " target " + target[0]);
        check(target[0].contains("(mod)"), "Mod > Check DLC Dependencies... checks the open mod: " + target[0]);
        check(banner[0].startsWith("Found 2 DLC GUIDs"), "Mod check finds the DLC GUIDs: " + banner[0]);
        shot(d, "dlc-mod.png");

        // Tools menu.
        JMenuItem[] toolsMenuItem = { null };
        onEdt(() -> toolsMenuItem[0] = (JMenuItem) find(menu(tk, "Tools").getPopupMenu(), "dlcCheckerTools"));
        select(tree, node(db[0], "plans/clean.plan"));
        onEdt(() -> toolsMenuItem[0].doClick());
        Thread.sleep(600);
        onEdt(() -> { banner[0] = d.banner.getText(); target[0] = d.targetLabel.getText(); });
        check(target[0].contains("plans/clean.plan") && banner[0].startsWith("No DLC dependencies found"), "Tools > Check DLC Dependencies... checks the selected plan: " + target[0]);

        // Check Another File... path via API: a clean plan file from disk.
        File cleanFile = work.resolve("clean.plan").toFile();
        Files.write(cleanFile.toPath(), plan());
        onEdt(() -> d.checkFile(cleanFile));
        onEdt(() -> { banner[0] = d.banner.getText(); target[0] = d.targetLabel.getText(); });
        check(target[0].contains("clean.plan") && banner[0].startsWith("No DLC dependencies found"), "Checking a .plan from disk works");
        boolean[] buttons = { false };
        onEdt(() -> buttons[0] = d.checkAnother.isVisible() && d.copyReport.isVisible() && d.loadDlc.isVisible());
        check(buttons[0], "Load .dlc..., Copy Report and Check Another File... are shown");

        OUT.println(failures == 0 ? "GUI DLC CHECKER PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
