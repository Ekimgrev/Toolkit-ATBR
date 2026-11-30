import configurations.Config;
import cwlib.singleton.ResourceSystem;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * GUI test of File > New > From Template > Custom Shirt (LBP Loves Chile), run under xvfb with the
 * stand-in game data (tests/MakeChileShirtFixture.java):
 *   java -cp toolkit.jar tests/GuiCustomShirt.java <fixture-dir> <out-dir>
 */
public class GuiCustomShirt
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
        File fixtures = new File(args[0]).getAbsoluteFile(), out = new File(args[1]).getAbsoluteFile();
        out.mkdirs();
        File baseFile = new File(out, "base.png"), logoFile = new File(out, "logo.png"), output = new File(out, "gui-shirt.mod");
        output.delete();
        BufferedImage base = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), logo = new BufferedImage(200, 200, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = base.createGraphics(); g.setColor(new Color(0, 120, 60)); g.fillRect(0, 0, 400, 300); g.dispose();
        g = logo.createGraphics(); g.setColor(Color.YELLOW); g.fillOval(10, 10, 180, 180); g.dispose();
        javax.imageio.ImageIO.write(base, "png", baseFile);
        javax.imageio.ImageIO.write(logo, "png", logoFile);

        Config.path = Files.createTempDirectory("custom-shirt").resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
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
        check(item[0] != null, "File > New > From Template > Custom Shirt (LBP Loves Chile)...");

        // No game data loaded: a clear error, nothing else.
        EventQueue.invokeLater(item[0]::doClick);
        JDialog error = waitDialog(d -> "New from Template".equals(d.getTitle()));
        String[] message = { "" };
        onEdt(() -> { for (JLabel l : find(error, JLabel.class)) message[0] += l.getText(); for (JTextArea a : find(error, JTextArea.class)) message[0] += a.getText(); });
        check(message[0].contains("Load your LBP3 PS4 game data"), "Without game data: explains what to load");
        clickButton(error, "OK");

        // With the stand-in game data.
        executables.BuildTemplateBases.loadGameData(List.of(new File(fixtures, "blurayguids.map")), List.of(new File(fixtures, "data.farc")));
        onEdt(() -> {});
        EventQueue.invokeLater(item[0]::doClick);
        JDialog found = waitDialog(d -> "New from Template".equals(d.getTitle()));
        clickButton(found, "OK");
        chooseFile(baseFile);
        chooseFile(logoFile);
        JDialog form = waitDialog(d -> "New Custom Shirt (LBP Loves Chile)".equals(d.getTitle()));
        onEdt(() ->
        {
            find(form, JTextField.class).get(0).setText("GUI Shirt");
            JComboBox<?> baseCombo = null, logoCombo = null;
            for (JComboBox<?> c : find(form, JComboBox.class))
            {
                if ("shirtBaseTexture".equals(c.getName())) baseCombo = c;
                if ("shirtLogoTexture".equals(c.getName())) logoCombo = c;
            }
            check(baseCombo != null && String.valueOf(baseCombo.getSelectedItem()).contains("1024x1024"), "Base texture picker defaults to the 1024 diffuse: " + (baseCombo == null ? null : baseCombo.getSelectedItem()));
            check(logoCombo != null && logoCombo.getSelectedItem() != baseCombo.getSelectedItem() && logoCombo.getSelectedItem() instanceof toolkit.templates.ChileShirt.Texture && logoCombo.getItemCount() == 5,
                "Logo picker defaults to the print, with (leave as it is): " + (logoCombo == null ? null : logoCombo.getSelectedItem()));
        });
        clickButton(form, "OK");
        chooseFile(output);
        JDialog review = waitDialog(d -> "planReview".equals(d.getName()));
        JTable table = find(review, JTable.class).get(0);
        onEdt(() -> check(table.getRowCount() == 5 && String.valueOf(table.getValueAt(0, 1)).equals("GUI Shirt"),
            "Plan review lists the 5 shirts (" + table.getRowCount() + " rows)"));
        clickButton(review, "Continue");
        JDialog result = waitDialog(d -> "New from Template".equals(d.getTitle()));
        String[] text = { "" };
        onEdt(() -> { for (JTextArea a : find(result, JTextArea.class)) text[0] += a.getText(); });
        OUT.println("  result: " + text[0].replace("\n", " | "));
        clickButton(result, "No");
        check(output.isFile(), "Wrote " + output.getName());
        Mod mod = new Mod(output);
        int plans = 0;
        boolean textures = false;
        for (FileDBRow row : mod)
        {
            if (row.getPath().endsWith(".plan")) plans++;
            textures |= row.getPath().endsWith("gui_shirt_logo.tex");
        }
        check(plans == 5 && textures, "Mod has the 5 shirts and the new logo texture");
        OUT.println(failures == 0 ? "GUI CUSTOM SHIRT PASSED" : "FAILURES: " + failures);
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
                if (mi.getText().equals("Custom Shirt (LBP Loves Chile)...")) item[0] = mi;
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
