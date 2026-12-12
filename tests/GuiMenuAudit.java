import configurations.Config;
import toolkit.windows.Toolkit;

import cwlib.enums.Part;
import cwlib.resources.RPlan;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PSequencer;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.Revision;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;

import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * Menu audit under xvfb:
 *   java -cp toolkit.jar tests/GuiMenuAudit.java [work-dir]
 * Walks every menu in the menu bar (with Experimental Features off and on) and checks the visible items:
 * no separator first, last or doubled, no empty label, no label repeated within a menu. Prints the tree.
 */
public class GuiMenuAudit
{
    static final java.io.PrintStream OUT = System.out;
    static int failures = 0;
    static boolean verbose;

    static void check(boolean ok, String what)
    {
        if (!ok || verbose) OUT.println((ok ? "  ok   " : "  FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        verbose = args.length > 1;
        java.io.File work = args.length > 0 ? new java.io.File(args[0]).getAbsoluteFile() : java.nio.file.Files.createTempDirectory("gui-menu").toFile();
        java.io.File configDir = new java.io.File(work, "gui-config");
        configDir.mkdirs();
        Config.path = new java.io.File(configDir, "config.json").toPath();
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        cwlib.singleton.ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        for (boolean experimental : new boolean[] { false, true })
        {
            EventQueue.invokeAndWait(() -> { Config.instance.enableExperimentalFeatures = experimental; tk.updateExperimentalVisibility(); });
            OUT.println("== Experimental Features " + (experimental ? "ON" : "OFF"));
            EventQueue.invokeAndWait(() ->
            {
                JMenuBar bar = tk.getJMenuBar();
                for (int i = 0; i < bar.getMenuCount(); i++)
                    if (bar.getMenu(i) != null) audit(bar.getMenu(i), bar.getMenu(i).getText(), 0);
            });
        }
        // ---- right-click menus of a plain plan and a music sequencer plan, experimental off and on
        Thing plain = new Thing(1);
        Thing seq = new Thing(1);
        PSequencer ps = new PSequencer(); ps.tempo = 120; ps.musicSequencer = true;
        seq.setPart(Part.SEQUENCER, ps);
        Mod mod = new Mod();
        mod.add("plain.plan", planBytes(plain), new GUID(5001));
        mod.add("music.plan", planBytes(seq), new GUID(5002));
        java.io.File modFile = new java.io.File(work, "audit.mod");
        mod.save(modFile);
        Mod[] loaded = new Mod[1];
        EventQueue.invokeAndWait(() -> { loaded[0] = toolkit.functions.ModCallbacks.loadMod(modFile); tk.addTab(loaded[0]); tk.updateWorkspace(); });
        Thread.sleep(500);
        for (boolean experimental : new boolean[] { false, true })
            for (String name : new String[] { "plain.plan", "music.plan" })
            {
                EventQueue.invokeAndWait(() -> { Config.instance.enableExperimentalFeatures = experimental; tk.updateExperimentalVisibility(); });
                FileNode node = find(loaded[0].getRoot(), name);
                JTree tree = node.getSource().getTree();
                EventQueue.invokeAndWait(() ->
                {
                    TreePath path = new TreePath(node.getPath());
                    tree.expandPath(path.getParentPath());
                    tree.setSelectionPath(path);
                });
                Thread.sleep(500);
                OUT.println("== right-click " + name + ", Experimental Features " + (experimental ? "ON" : "OFF"));
                EventQueue.invokeAndWait(() ->
                {
                    try
                    {
                        var sel = Toolkit.class.getDeclaredField("isTreeRowSelected");
                        sel.setAccessible(true);
                        sel.setBoolean(tk, true);
                        tk.generateEntryContext2(tree);
                        var f = Toolkit.class.getDeclaredField("entryContext");
                        f.setAccessible(true);
                        JPopupMenu menu = (JPopupMenu) f.get(tk);
                        audit(menu.getComponents(), name + " context menu", 0);
                        if (name.startsWith("music"))
                        {
                            boolean has = hasItem(menu.getComponents(), "Music Sequencer to MIDI (.mid)...");
                            check(has == experimental, "Music Sequencer to MIDI appears only with experimental features on (" + has + ")");
                        }
                        else check(!hasItem(menu.getComponents(), "Music Sequencer to MIDI (.mid)..."), "a plain plan never has Music Sequencer to MIDI");
                    }
                    catch (Exception e) { throw new RuntimeException(e); }
                });
            }
        OUT.println(failures == 0 ? "MENU AUDIT PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static byte[] planBytes(Thing... things) throws Exception
    {
        RPlan plan = new RPlan(new Revision(0x021803f9, 0x4d5a, 0x000c), (byte) 0, things, (cwlib.structs.inventory.InventoryItemDetails) null);
        return SerializedResource.compress(plan.build(new Revision(0x021803f9, 0x4d5a, 0x000c), (byte) 0));
    }

    static FileNode find(FileNode n, String name)
    {
        if (n.getEntry() != null && name.equals(n.getEntry().getName())) return n;
        for (int i = 0; i < n.getChildCount(); i++) { FileNode f = find((FileNode) n.getChildAt(i), name); if (f != null) return f; }
        return null;
    }

    static boolean hasItem(Component[] cs, String text)
    {
        for (Component c : cs)
        {
            if (!c.isVisible()) continue;
            if (c instanceof JMenu m) { if (hasItem(m.getMenuComponents(), text)) return true; }
            else if (c instanceof JMenuItem i && text.equals(i.getText())) return true;
        }
        return false;
    }

    static void audit(JMenu menu, String path, int depth)
    {
        OUT.println("  ".repeat(depth + 1) + "[" + menu.getText() + "]" + (menu.isVisible() ? "" : " (hidden)"));
        audit(menu.getMenuComponents(), path, depth);
    }

    static void audit(Component[] components, String path, int depth)
    {
        List<String> shown = new ArrayList<>();
        boolean lastSep = true;
        boolean any = false;
        Set<String> seen = new HashSet<>();
        String indent = "  ".repeat(depth + 1);
        for (Component c : components)
        {
            if (!c.isVisible()) continue;
            if (c instanceof JPopupMenu.Separator)
            {
                check(!lastSep || !any, path + ": separator " + (any ? "doubled" : "first"));
                lastSep = true;
                OUT.println(indent + "  ----");
                continue;
            }
            if (c instanceof JMenuItem item)
            {
                String t = item.getText();
                check(t != null && !t.isBlank(), path + ": an item has no label");
                if (t != null) check(seen.add(t), path + ": label repeated: " + t);
                if (item instanceof JMenu sub)
                {
                    audit(sub, path + " > " + t, depth + 1);
                }
                else
                {
                    OUT.println(indent + "  " + t + (item.getToolTipText() == null ? "   <no tooltip>" : ""));
                }
                lastSep = false;
                any = true;
            }
        }
        check(!(lastSep && any), path + ": ends with a separator");
    }
}
