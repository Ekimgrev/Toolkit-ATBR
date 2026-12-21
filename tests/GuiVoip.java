import configurations.Config;
import cwlib.io.audio.AudioIO;
import cwlib.io.audio.VoipRecording;
import cwlib.io.audio.VoipReplace;
import cwlib.resources.RPlan;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import toolkit.windows.Toolkit;

import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * GUI test of VoIP Export and Replace, run under xvfb:
 *   java -cp toolkit.jar GuiVoip.java <mouth.mod> <replacement audio> <outdir>
 * Opens the mod, right-clicks its .vop: Export > WAV writes the clip; Replace > VoIP from audio
 * re-encodes the audio in the clip's format and repoints the Magic Mouth plan (hash and
 * DialogueLengthMs); the edited mod is saved and reloaded.
 */
public class GuiVoip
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

    static void test(String[] args) throws Exception
    {
        File modFile = new File(args[0]).getAbsoluteFile(), audio = new File(args[1]).getAbsoluteFile(),
            out = new File(args[2]).getAbsoluteFile();
        out.mkdirs();
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        onEdt(() -> { tk.addTab(toolkit.functions.ModCallbacks.loadMod(modFile)); tk.updateWorkspace(); });
        waitFor(() -> ResourceSystem.getSelectedDatabase() instanceof Mod, "the mod tab");
        Mod mod = ResourceSystem.getSelectedDatabase();
        JTree tree = mod.getTree();
        FileNode vop = node(tree, ".vop");
        FileEntry vopEntry = vop.getEntry();
        FileEntry planEntry = node(tree, ".plan").getEntry();
        int frames = VoipRecording.inspect(VoipRecording.payloadOf(mod.extract(vopEntry.getSHA1()))).frames();

        JPopupMenu menu = rightClick(tk, vop, tree);
        List<String> labels = labels(menu);
        OUT.println("  menu: " + labels);
        check(labels.contains("Export.../WAV"), "VoIP context menu has Export > WAV");
        check(labels.stream().anyMatch(l -> l.endsWith("Replace.../VoIP from audio (WAV/OGG/MP3...)")), "VoIP context menu has Replace > VoIP from audio");

        File wav = new File(out, "gui-export.wav");
        wav.delete();
        EventQueue.invokeLater(menuItem(menu, "Export.../WAV")::doClick);
        chooseFile(wav);
        waitFor(() -> wav.length() > 44, "the exported WAV");
        Thread.sleep(500);
        AudioIO.Clip clip = AudioIO.read(wav);
        check(clip.sampleRate() == 8000 && clip.samples().length == frames * 160,
            "Exported WAV is 8 kHz with the clip's " + frames + " frames");

        String planBefore = planEntry.getSHA1().toString();
        JPopupMenu menu2 = rightClick(tk, node(tree, ".vop"), tree);
        EventQueue.invokeLater(menuItem(menu2, "Replace.../VoIP from audio (WAV/OGG/MP3...)")::doClick);
        chooseFile(audio);
        JDialog done = waitDialog(d -> d.getTitle().equals("VoIP Recording"));
        onEdt(() -> OUT.println("  " + find(done, JLabel.class).stream().map(JLabel::getText).filter(Objects::nonNull).toList()));
        clickButton(done, "OK");
        Thread.sleep(500);
        check(!planEntry.getSHA1().toString().equals(planBefore), "Plan was updated after Replace");
        byte[] newClip = mod.extract(vopEntry.getSHA1());
        int newFrames = VoipRecording.inspect(VoipRecording.payloadOf(newClip)).frames();
        RPlan plan = new SerializedResource(mod.extract(planEntry.getSHA1())).loadResource(RPlan.class);
        boolean speaks;
        try { VoipReplace.verify(plan, vopEntry.getSHA1(), newFrames * 20); speaks = true; }
        catch (Exception ex) { OUT.println("  " + ex.getMessage()); speaks = false; }
        check(speaks, "Magic Mouth speaks the new clip with DialogueLengthMs " + newFrames * 20);
        check(cwlib.util.PlanCheck.problems(plan).isEmpty(), "Plan keeps its mesh (no null render mesh)");

        File edited = new File(out, "gui-voip-edited.mod");
        onEdt(() -> mod.save(edited));
        Mod reloaded = new Mod(edited);
        int missing = 0;
        for (var row : reloaded) if (reloaded.extract(row.getSHA1()) == null) missing++;
        check(missing == 0, "Edited mod reloads with every row's data");
        OUT.println(failures == 0 ? "GUI TEST PASSED" : failures + " GUI CHECK(S) FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static boolean dependsOn(Mod mod, FileEntry from, FileEntry to)
    {
        byte[] data = mod.extract(from.getSHA1());
        for (ResourceDescriptor d : new SerializedResource(data).getDependencies())
            if (d.isHash() && d.getSHA1().equals(to.getSHA1())) return true;
        return false;
    }

    static JPopupMenu rightClick(Toolkit toolkit, FileNode node) throws Exception
    {
        return rightClick(toolkit, node, toolkit.dependencyTree);
    }

    static JPopupMenu rightClick(Toolkit toolkit, FileNode node, JTree tree) throws Exception
    {
        onEdt(() ->
        {
            // The user opens the Dependencies tab.
            int tab = toolkit.entryModifiers.indexOfTab("Dependencies");
            toolkit.entryModifiers.setEnabledAt(tab, true);
            toolkit.entryModifiers.setSelectedIndex(tab);
            TreePath path = new TreePath(node.getPath());
            tree.expandPath(path.getParentPath());
            tree.scrollPathToVisible(path);
            tree.setSelectionPath(path);
        });
        Thread.sleep(1500); // let the selection listener load the resource
        onEdt(() -> { StringBuilder b = new StringBuilder("  showing:"); for (Component c = tree; c != null; c = c.getParent()) b.append(" ").append(c.getClass().getSimpleName()).append("=").append(c.isShowing()).append("/").append(c.isVisible()).append(c.getSize().width).append("x").append(c.getSize().height); OUT.println(b); });
        onEdt(() ->
        {
            Rectangle bounds = tree.getPathBounds(new TreePath(node.getPath()));
            MouseEvent press = new MouseEvent(tree, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                MouseEvent.BUTTON3_DOWN_MASK, bounds.x + 5, bounds.y + bounds.height / 2, 1, true, MouseEvent.BUTTON3);
            for (var l : tree.getMouseListeners()) l.mousePressed(press);
        });
        var field = Toolkit.class.getDeclaredField("entryContext");
        field.setAccessible(true);
        JPopupMenu menu = (JPopupMenu) field.get(toolkit);
        waitFor(menu::isVisible, "the context menu");
        return menu;
    }

    static List<String> labels(JPopupMenu menu)
    {
        ArrayList<String> labels = new ArrayList<>();
        for (Component c : menu.getComponents()) collect(c, "", labels);
        return labels;
    }

    static void collect(Component c, String prefix, List<String> labels)
    {
        if (!(c instanceof JMenuItem item) || !item.isVisible()) return;
        if (item instanceof JMenu m)
        {
            labels.add(prefix + m.getText());
            for (Component child : m.getMenuComponents()) collect(child, prefix + m.getText() + "/", labels);
        }
        else labels.add(prefix + item.getText());
    }

    static JMenuItem menuItem(JPopupMenu menu, String path)
    {
        String[] parts = path.split("/", 2);
        Component[] level = menu.getComponents();
        JMenuItem found = null;
        boolean first = true;
        for (String part : parts)
        {
            found = first ? findVisible(level, part) : null;
            if (!first)
                for (Component c : level)
                    if (c instanceof JMenuItem m && part.equals(m.getText()) && m.isVisible()) found = m;
            first = false;
            if (found == null) throw new IllegalStateException("No menu item " + path);
            if (found instanceof JMenu m) level = m.getMenuComponents();
        }
        menu.setVisible(false);
        return found;
    }

    static FileNode node(JTree tree, String suffix)
    {
        if (tree.getModel() == null) return null;
        return search((FileNode) tree.getModel().getRoot(), suffix);
    }

    static FileNode search(FileNode node, String suffix)
    {
        if (node.getEntry() != null && node.getEntry().getPath().endsWith(suffix)) return node;
        for (Enumeration<?> e = node.children(); e.hasMoreElements(); )
        {
            FileNode found = search((FileNode) e.nextElement(), suffix);
            if (found != null) return found;
        }
        return null;
    }

    static void chooseFile(File file) throws Exception
    {
        JDialog dialog = waitDialog(d -> !find(d, JFileChooser.class).isEmpty());
        onEdt(() ->
        {
            JFileChooser chooser = find(dialog, JFileChooser.class).get(0);
            chooser.setSelectedFile(file);
            chooser.approveSelection();
        });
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

    static void waitFor(java.util.function.BooleanSupplier condition, String what) throws Exception
    {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end)
        {
            boolean[] ok = { false };
            onEdt(() -> ok[0] = condition.getAsBoolean());
            if (ok[0]) return;
            Thread.sleep(200);
        }
        throw new IllegalStateException("Timed out waiting for " + what);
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

    static JMenuItem findVisible(Component[] cs, String text)
    {
        for (Component c : cs)
            if (c instanceof JMenuItem m && m.isVisible())
            {
                if (text.equals(m.getText())) return m;
                if (m instanceof JMenu sub) { JMenuItem f = findVisible(sub.getMenuComponents(), text); if (f != null) return f; }
            }
        return null;
    }
}
