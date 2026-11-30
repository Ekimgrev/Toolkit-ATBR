import configurations.Config;
import cwlib.singleton.ResourceSystem;
import toolkit.templates.TemplateBases;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * GUI test of Tools > Templates > Build Template Bases from My Game Files, under xvfb:
 *   java -cp toolkit.jar GuiTemplateBases.java <blurayguids.map> <data.farc> <empty cache dir>
 * Without game data it explains what to load; with it, it builds the three retail bases.
 */
public class GuiTemplateBases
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
        File map = new File(args[0]), farc = new File(args[1]), cache = new File(args[2]);
        System.setProperty(TemplateBases.PROPERTY, cache.getAbsolutePath());
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        JMenuItem[] item = { null };
        List<String> found = new ArrayList<>();
        onEdt(() ->
        {
            for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
                if (tk.getJMenuBar().getMenu(i) != null) walk(tk.getJMenuBar().getMenu(i), tk.getJMenuBar().getMenu(i).getText(), found, item);
        });
        OUT.println("  menu: " + found);
        check(item[0] != null && found.contains("Tools > Templates > Build Template Bases from My Game Files..."),
            "Tools > Templates > Build Template Bases from My Game Files");

        EventQueue.invokeLater(item[0]::doClick);
        JDialog info = waitDialog(d -> true);
        String text = String.join(" ", find(info, JLabel.class).stream().map(JLabel::getText).filter(Objects::nonNull).toList()) +
                      String.join(" ", find(info, JTextArea.class).stream().map(JTextArea::getText).toList());
        if (text.isBlank()) for (JOptionPane pane : find(info, JOptionPane.class)) text += String.valueOf(pane.getMessage());
        OUT.println("  no game data: " + text.replace("\n", " | "));
        check(text.contains("FileDB (.MAP)") && text.contains("File Archive (.FARC)"), "Without game data it says what to load");
        clickButton(info, "OK");

        onEdt(() ->
        {
            ResourceSystem.getDatabases().add(new cwlib.types.databases.FileDB(map));
            ResourceSystem.getArchives().add(new cwlib.types.archives.FileArchive(farc));
        });
        EventQueue.invokeLater(item[0]::doClick);
        JDialog done = waitDialog(d -> true);
        String log = String.join(" ", find(done, JTextArea.class).stream().map(JTextArea::getText).toList());
        OUT.println("  built: " + log.replace("\n", " | "));
        clickButton(done, "OK");
        for (String name : new String[] { "screw-decoration.mod", "sandwich-object.mod", "sticker-egg.mod" })
            check(new File(cache, name).isFile(), "Built " + name + " into the cache");
        check(!log.contains("FAILED"), "No base failed");
        OUT.println(failures == 0 ? "GUI TEMPLATE BASES PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static String want = "Templates", target = "Build Template Bases from My Game Files...";
    static void walk(JMenu menu, String path, List<String> templates, JMenuItem[] item)
    {
        for (Component c : menu.getMenuComponents())
        {
            if (c instanceof JMenu sub) walk(sub, path + " > " + sub.getText(), templates, item);
            else if (c instanceof JMenuItem mi && path.endsWith(want))
            {
                templates.add(path + " > " + mi.getText());
                if (mi.getText().equals(target)) item[0] = mi;
            }
        }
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
}
