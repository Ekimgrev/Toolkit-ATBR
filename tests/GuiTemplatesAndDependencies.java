import configurations.Config;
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
 * GUI test, run under xvfb from a scratch folder:
 *   java -cp toolkit.jar GuiTemplatesAndDependencies.java <model.obj> <texture.png> <replacement.tex> <outdir> [audio.wav]
 * 0. File > New > From Template has Sticker, Model and Magic Mouth (and no standalone File item);
 *    with an audio file, Magic Mouth fills the form, saves, opens the mod and checks the clip.
 * 1. File > New > From Template > Model (object), fills the form, saves, opens the mod.
 * 2. Selects the plan, right-clicks its mesh in the Dependencies tab, checks the menu has the
 *    asset browser's actions, runs Replace > Model there, and checks the plan was repointed and
 *    the tab refreshed; then Replace > Replace on the diffuse texture, checking the cascade.
 */
public class GuiTemplatesAndDependencies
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
        File model = new File(args[0]).getAbsoluteFile(), texture = new File(args[1]).getAbsoluteFile(),
            replacement = new File(args[2]).getAbsoluteFile(), out = new File(args[3]).getAbsoluteFile();
        out.mkdirs();
        // Retail bases aren't shipped: use the user's built ones, or the fixtures (old bases kept
        // outside the repo) as the base cache; without either, skip.
        String fixtures = System.getenv("TOOLKIT_ATBR_FIXTURES");
        if (fixtures != null && new File(fixtures, "screw-decoration.mod").isFile())
            System.setProperty(toolkit.templates.TemplateBases.PROPERTY, new File(fixtures).getAbsolutePath());
        if (System.getProperty("depsOnly") == null)
            for (toolkit.templates.TemplateBases.Spec spec : toolkit.templates.TemplateCatalog.load().retailBases)
                if (toolkit.templates.TemplateBases.find(spec) == null)
                {
                    OUT.println("SKIP: retail template base " + spec.file + " isn't built (run BuildTemplateBases with your " +
                                "game files, or set TOOLKIT_ATBR_FIXTURES)");
                    System.exit(0);
                }
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.reviewTemplatePlans = false; // covered by GuiPlanReview (not saved)
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        if (System.getProperty("depsOnly") != null)
        {
            File existing = new File(System.getProperty("depsOnly"));
            onEdt(() -> { Toolkit.INSTANCE.addTab(toolkit.functions.ModCallbacks.loadMod(existing)); Toolkit.INSTANCE.updateWorkspace(); });
        }
        else
        {
        // ---- 0. File > New > From Template
            boolean standalone = false;
            for (Component c : tk.fileMenu.getMenuComponents())
                if (c instanceof JMenuItem m && String.valueOf(m.getText()).contains("from Template")) standalone = true;
            check(!standalone, "No standalone File > New Mod from Template item");
            JMenu newMenu = null, fromTemplate = null;
            for (Component c : tk.fileMenu.getMenuComponents())
                if (c instanceof JMenu m && "New".equals(m.getText())) newMenu = m;
            if (newMenu != null) for (Component c : newMenu.getMenuComponents())
                if (c instanceof JMenu m && "From Template".equals(m.getText())) fromTemplate = m;
            check(fromTemplate != null, "File > New has a From Template submenu");
            Map<String, JMenuItem> templates = new LinkedHashMap<>();
            for (Component c : fromTemplate.getMenuComponents())
                if (c instanceof JMenuItem m) templates.put(m.getText(), m);
            OUT.println("  From Template: " + templates.keySet());
            check(templates.keySet().equals(new LinkedHashSet<>(List.of("Sticker...", "Model...", "Magic Mouth...",
                    "Moon Song (Pod Sackbot Glitch)...", "Custom Shirt (LBP Loves Chile)..."))),
                "From Template has Sticker, Model, Magic Mouth, Moon Song and Custom Shirt");

            if (args.length > 4)
            {
                File audio = new File(args[4]).getAbsoluteFile();
                EventQueue.invokeLater(templates.get("Magic Mouth...")::doClick);
                chooseFile(audio);
                JDialog mouthForm = waitDialog(d -> d.getTitle().equals("New Magic Mouth"));
                onEdt(() ->
                {
                    List<JTextField> fields = find(mouthForm, JTextField.class);
                    fields.get(0).setText("GUI Mouth");            // title
                    fields.get(1).setText("grevlar");              // author
                });
                clickButton(mouthForm, "OK");
                chooseFile(new File(out, "gui-mouth.mod"));
                JDialog mouthResult = waitDialog(d -> d.getTitle().equals("New from Template"));
                onEdt(() -> check(find(mouthResult, JTextArea.class).get(0).getText().contains("DialogueLengthMs"),
                    "Magic Mouth result lists the patched clip length"));
                clickButton(mouthResult, "Yes");
                waitFor(() -> ResourceSystem.getSelectedDatabase() instanceof Mod m &&
                              "GUI Mouth".equals(m.getConfig().title), "the Magic Mouth mod tab");
                Mod mouth = ResourceSystem.getSelectedDatabase();
                check(mouth.getConfig().author.equals("grevlar"), "Opened Magic Mouth mod has the author");
            }

        // ---- 1. New > From Template > Model
            JMenuItem start = templates.get("Model...");
            EventQueue.invokeLater(start::doClick);
            chooseFile(model);
            JDialog form = waitDialog(d -> d.getTitle().equals("New Model Mod"));
            onEdt(() ->
            {
                List<JTextField> fields = find(form, JTextField.class);
                fields.get(0).setText("GUI Object");          // title
                fields.get(1).setText("grevlar");             // author
                fields.get(2).setText(texture.getPath());     // texture
                find(form, JTextArea.class).get(0).setText("Made by the GUI test");
                for (JCheckBox box : find(form, JCheckBox.class))
                    if (box.getText().startsWith("Use as a decoration")) box.doClick(); // -> object
            });
            onEdt(() -> check(find(form, JComboBox.class).stream().anyMatch(c -> String.valueOf(c.getSelectedItem())
                .startsWith("Object")), "Unticking decoration picks the object template"));
            clickButton(form, "OK");
            chooseFile(new File(out, "gui-object.mod"));
            JDialog result = waitDialog(d -> d.getTitle().equals("New from Template"));
            onEdt(() -> check(find(result, JTextArea.class).get(0).getText().contains("Collision shape fitted"),
                "Result lists the fitted collision shape"));
            clickButton(result, "Yes");
            waitFor(() -> ResourceSystem.getSelectedDatabase() instanceof Mod m && "GUI Object".equals(m.getConfig().title),
                "the new mod tab");
        }
        Mod mod = ResourceSystem.getSelectedDatabase();
        if (System.getProperty("depsOnly") == null)
            check(mod.getConfig().title.equals("GUI Object") && mod.getConfig().author.equals("grevlar"),
            "Opened mod has the title and author");

        // ---- 2. Dependencies tab context menu
        JTree tree = mod.getTree();
        FileNode planNode = node(tree, ".plan");
        OUT.println("  plan node " + planNode + " entry " + planNode.getEntry().getPath());
        onEdt(() -> { tree.setSelectionPath(new TreePath(planNode.getPath())); });
        Thread.sleep(3000);
        onEdt(() -> { OUT.println("  listeners " + tree.getTreeSelectionListeners().length + " selDB " + ResourceSystem.getSelectedDatabase() + " same tree " + (ResourceSystem.getSelectedDatabase() == null ? null : ResourceSystem.getSelectedDatabase().getTree() == tree));
            try { toolkit.utilities.TreeSelectionListener.listener(tree); } catch (Throwable t) { t.printStackTrace(OUT); } });
        Thread.sleep(2000);
        onEdt(() -> OUT.println("  selpath " + tree.getSelectionPath() + " rows " + java.util.Arrays.toString(tree.getSelectionRows()) + " tree==tab " + (tree.getParent() != null)));
        onEdt(() -> OUT.println("  selected " + ResourceSystem.getSelected() + " depModel " + tk.dependencyTree.getModel() +
            " children " + (tk.dependencyTree.getModel() == null ? -1 : tk.dependencyTree.getModel().getChildCount(tk.dependencyTree.getModel().getRoot())) +
            " info " + planNode.getEntry().getInfo()));
        waitFor(() -> tk.dependencyTree.getModel() != null && node(tk.dependencyTree, ".mol") != null,
            "the plan's dependencies");
        FileEntry planEntry = planNode.getEntry();
        String planBefore = planEntry.getSHA1().toString();
        FileNode meshDep = node(tk.dependencyTree, ".mol");
        FileEntry meshEntry = meshDep.getEntry();
        String meshBefore = meshEntry.getSHA1().toString();

        JPopupMenu menu = rightClick(tk, meshDep);
        List<String> labels = labels(menu);
        OUT.println("  menu: " + labels);
        check(labels.contains("Replace.../Model (OBJ/glTF)"), "Dependency menu has Replace > Model");
        check(labels.contains("Replace.../Replace") && labels.contains("Replace.../Decompressed"),
            "Dependency menu has Replace > Replace and Decompressed");
        check(labels.stream().anyMatch(l -> l.startsWith("Export...")), "Dependency menu has Export");
        check(labels.stream().anyMatch(l -> l.startsWith("Extract")), "Dependency menu has Extract");
        check(labels.contains("Delete"), "Dependency menu has Delete");

        // Replace > Model from the Dependencies tab.
        JMenuItem replaceModel = menuItem(menu, "Replace.../Model (OBJ/glTF)");
        EventQueue.invokeLater(replaceModel::doClick);
        chooseFile(model);
        JDialog size = waitDialog(d -> d.getTitle().equals("Model Importer"));
        clickButton(size, "OK");                                  // fit to the original mesh
        JDialog askTexture = waitDialog(d -> d.getTitle().equals("Model Importer") && d != size);
        clickButton(askTexture, "No");                            // keep the material
        JDialog done = waitDialog(d -> d.getTitle().equals("Model Importer") && d != size && d != askTexture);
        clickButton(done, "OK");
        waitFor(() -> !meshEntry.getSHA1().toString().equals(meshBefore), "the mesh to change");
        Thread.sleep(1500);
        check(!planEntry.getSHA1().toString().equals(planBefore), "Plan was rewritten after Replace > Model");
        check(dependsOn(mod, planEntry, meshEntry), "Plan references the new mesh hash");
        FileNode refreshed = node(tk.dependencyTree, ".mol");
        check(refreshed != null && refreshed.getEntry() == meshEntry, "Dependencies tab rebuilt with the mesh");
        TreePath selected = tk.dependencyTree.getSelectionPath();
        check(selected != null && ((FileNode) selected.getLastPathComponent()).getEntry() == meshEntry,
            "The replaced dependency is selected again");

        // Replace > Replace on the diffuse texture (hash-referenced by the gmat).
        FileNode texDep = node(tk.dependencyTree, "_diff.tex");
        FileEntry texEntry = texDep.getEntry();
        FileNode gmatDep = node(tk.dependencyTree, ".gmat");
        FileEntry gmatEntry = gmatDep.getEntry();
        String texBefore = texEntry.getSHA1().toString(), gmatBefore = gmatEntry.getSHA1().toString(),
            planBefore2 = planEntry.getSHA1().toString();
        JPopupMenu menu2 = rightClick(tk, texDep);
        EventQueue.invokeLater(menuItem(menu2, "Replace.../Replace")::doClick);
        chooseFile(replacement);
        waitFor(() -> !texEntry.getSHA1().toString().equals(texBefore), "the texture to change");
        Thread.sleep(1500);
        check(!gmatEntry.getSHA1().toString().equals(gmatBefore) && dependsOn(mod, gmatEntry, texEntry),
            "Material repointed at the replaced texture");
        check(!planEntry.getSHA1().toString().equals(planBefore2), "Cascade reached the plan");
        check(node(tk.dependencyTree, "_diff.tex") != null, "Dependencies tab refreshed after Replace");

        // Save the edited mod and reload it.
        File edited = new File(out, "gui-object-edited.mod");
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
        JTree tree = toolkit.dependencyTree;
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
