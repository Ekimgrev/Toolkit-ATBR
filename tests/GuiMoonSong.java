import configurations.Config;
import cwlib.singleton.ResourceSystem;
import toolkit.templates.MoonSong;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * GUI test of File > New > From Template > Moon Song (Pod Sackbot Glitch), run under xvfb:
 *   java -cp toolkit.jar GuiMoonSong.java <audio> <out.mod>
 */
public class GuiMoonSong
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
        File audio = new File(args[0]).getAbsoluteFile(), output = new File(args[1]).getAbsoluteFile();
        output.delete();
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        JMenuItem[] item = { null };
        List<String> templates = new ArrayList<>();
        onEdt(() ->
        {
            for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
                if (tk.getJMenuBar().getMenu(i) != null) walk(tk.getJMenuBar().getMenu(i), tk.getJMenuBar().getMenu(i).getText(), templates, item);
        });
        OUT.println("  menu: " + templates);
        check(item[0] != null, "File > New > From Template has Moon Song (Pod Sackbot Glitch)");
        EventQueue.invokeLater(item[0]::doClick);
        chooseFile(audio);
        JDialog form = waitDialog(d -> "New Moon Song".equals(d.getTitle()));
        onEdt(() ->
        {
            JTextField title = find(form, JTextField.class).get(0);
            title.setText("Moon Song GUI Test");
        });
        clickButton(form, "OK");
        chooseFile(output);
        JDialog result = waitDialog(d -> "New from Template".equals(d.getTitle()));
        String[] text = { "" };
        onEdt(() -> { for (JTextArea a : find(result, JTextArea.class)) text[0] += a.getText(); });
        OUT.println("  result: " + text[0].replace("\n", " | "));
        clickButton(result, "OK");
        check(output.isFile() && output.length() > 0, "Wrote " + output.getName());
        byte[][] made = MoonSong.planAndClip(Files.readAllBytes(output.toPath()));
        var plan = new cwlib.types.SerializedResource(made[0]).loadResource(cwlib.resources.RPlan.class);
        check("Moon Song GUI Test".equals(plan.inventoryData.userCreatedDetails.name), "Item is named from the form");
        check(cwlib.io.audio.VoipRecording.isTerminated(cwlib.io.audio.VoipRecording.payloadOf(made[1])),
            "Clip frames have the terminator padding");
        check(text[0].contains("recording 5411 ->"), "Result lists the recording length change");
        OUT.println(failures == 0 ? "GUI MOON SONG PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static void walk(JMenu menu, String path, List<String> templates, JMenuItem[] item)
    {
        for (Component c : menu.getMenuComponents())
        {
            if (c instanceof JMenu sub) walk(sub, path + " > " + sub.getText(), templates, item);
            else if (c instanceof JMenuItem mi && path.endsWith("From Template"))
            {
                templates.add(path + " > " + mi.getText());
                if (mi.getText().equals("Moon Song (Pod Sackbot Glitch)...")) item[0] = mi;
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
