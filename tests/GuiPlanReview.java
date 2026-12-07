import configurations.Config;
import cwlib.resources.RPlan;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import toolkit.windows.Toolkit;
import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * GUI test of the template plan review (Review Plans Before Saving), under xvfb:
 *   java -cp toolkit.jar GuiPlanReview.java <audio> <outdir> [screenshot-dir]
 * Uses the bundled Magic Mouth template and a temporary config.json.
 */
public class GuiPlanReview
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

    static File audio, out, shots;
    static Map<String, JMenuItem> templates = new LinkedHashMap<>();

    static void test(String[] args) throws Exception
    {
        audio = new File(args[0]).getAbsoluteFile();
        out = new File(args[1]).getAbsoluteFile();
        shots = args.length > 2 ? new File(args[2]).getAbsoluteFile() : null;
        out.mkdirs();
        Config.path = Files.createTempDirectory("plan-review").resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        ResourceSystem.GUI_MODE = true;
        check(Config.instance.reviewTemplatePlans, "Plan review is on by default");
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        onEdt(() ->
        {
            for (Component c : tk.fileMenu.getMenuComponents())
                if (c instanceof JMenu m && "New".equals(m.getText()))
                    for (Component d : m.getMenuComponents())
                        if (d instanceof JMenu f && "From Template".equals(f.getText()))
                            for (Component e : f.getMenuComponents()) if (e instanceof JMenuItem i) templates.put(i.getText(), i);
        });

        // ---- A. Cancel: nothing is written.
        File cancelled = new File(out, "review-cancelled.mod");
        cancelled.delete();
        JDialog review = startMouth(cancelled);
        JTable table = find(review, JTable.class).get(0);
        onEdt(() -> check(table.getRowCount() == 1 && String.valueOf(table.getValueAt(0, 1)).equals("GUI Mouth"),
            "Review lists the mod's plan with its title (" + table.getRowCount() + " row)"));
        List<String> buttons = find(review, JButton.class).stream().map(AbstractButton::getText).toList();
        check(buttons.containsAll(List.of("Edit Details...", "Continue", "Cancel")), "Buttons: " + buttons);
        check(find(review, JCheckBox.class).stream().anyMatch(b -> b.getText().startsWith("Don't ask again")),
            "Has \"Don't ask again\"");
        clickButton(review, "Cancel");
        JDialog cancelMessage = waitDialog(d -> d.getTitle().equals("New from Template"));
        check(find(cancelMessage, JLabel.class).stream().anyMatch(l -> String.valueOf(l.getText()).contains("wasn't saved"))
              || String.valueOf(find(cancelMessage, JOptionPane.class).get(0).getMessage()).contains("wasn't saved"),
            "Cancel says the mod wasn't saved");
        clickButton(cancelMessage, "OK");
        Thread.sleep(500);
        check(!cancelled.exists(), "Cancel writes nothing");

        // ---- B. Continue without edits.
        File plain = new File(out, "review-plain.mod");
        review = startMouth(plain);
        clickButton(review, "Continue");
        JDialog result = waitDialog(d -> d.getTitle().equals("New from Template"));
        clickButton(result, "No");
        check(plain.isFile(), "Continue saves the mod");

        // ---- C. Edit the plan's details, then Continue (and tick "Don't ask again").
        File edited = new File(out, "review-edited.mod");
        JDialog review2 = startMouth(edited);
        JTable table2 = find(review2, JTable.class).get(0);
        if (shots != null) shot(review2, new File(shots, "plan-review-dialog.png"));
        onEdt(() -> table2.setRowSelectionInterval(0, 0));
        clickButtonLater(review2, "Edit Details...");
        JDialog editor = waitDialog(d -> "editPlanDetails".equals(d.getName()));
        check(editor != null, "Edit Details... opens the plan editor");
        onEdt(() ->
        {
            for (JTextField field : find(editor, JTextField.class))
            {
                if ("GUI Mouth".equals(field.getText())) field.setText("Reviewed Mouth");
                else if ("grevlar".equals(field.getText())) field.setText("reviewer");
            }
            for (JTextArea area : find(editor, JTextArea.class))
                if (area.isEditable() && area.getText().startsWith("Review test")) area.setText("Edited in the review");
        });
        if (shots != null) shot(editor, new File(shots, "plan-review-edit-details.png"));
        clickButton(editor, "OK");
        Thread.sleep(500);
        onEdt(() -> check("Reviewed Mouth".equals(table2.getValueAt(0, 1)) && "yes".equals(table2.getValueAt(0, 4)),
            "The table shows the new title, marked edited"));
        onEdt(() -> check("reviewer".equals(String.valueOf(table2.getValueAt(0, 3))), "The table shows the new creator"));
        onEdt(() -> find(review2, JCheckBox.class).get(0).setSelected(true));
        clickButton(review2, "Continue");
        JDialog result2 = waitDialog(d -> d.getTitle().equals("New from Template"));
        String text = find(result2, JTextArea.class).get(0).getText();
        check(text.contains("Plan details edited"), "The result lists the edited plan");
        clickButton(result2, "No");
        check(!Config.instance.reviewTemplatePlans, "\"Don't ask again\" turns the review off");
        check(Files.readString(Config.path).contains("\"reviewTemplatePlans\": false"), "Saved in config.json");

        // The edited plan: new details, same Thing data and dependency order as the unedited one.
        RPlan a = plan(plain), b = plan(edited);
        check("Reviewed Mouth".equals(b.inventoryData.userCreatedDetails.name), "Saved plan has the new title");
        check(b.inventoryData.creator != null && b.inventoryData.creator.toString().contains("reviewer"),
            "Saved plan has the new creator");
        check(Arrays.equals(a.thingData, b.thingData), "Thing data is byte for byte the same");
        check(Arrays.equals(deps(plain), deps(edited)), "Dependency table keeps its order");
        check(cwlib.util.PlanCheck.problems(b).isEmpty(), "PlanCheck finds no problems");

        // ---- D. With the review off, a template saves straight away; the Tools menu shows it off.
        File direct = new File(out, "review-off.mod");
        EventQueue.invokeLater(templates.get("Magic Mouth...")::doClick);
        chooseFile(audio);
        fillMouth(waitDialog(d -> d.getTitle().equals("New Magic Mouth")));
        chooseFile(direct);
        JDialog result3 = waitDialog(d -> d.getTitle().equals("New from Template") || "planReview".equals(d.getName()));
        check(!"planReview".equals(result3.getName()), "With the review off, no review dialog");
        // The option moved from Tools > Templates to File > Settings > Templates.
        JCheckBox[] reviewBox = { null };
        toolkit.windows.managers.SettingsManager[] settings = { null };
        EventQueue.invokeLater(() -> { settings[0] = new toolkit.windows.managers.SettingsManager(tk); settings[0].setVisible(true); });
        waitFor(() -> { for (Window w : Window.getWindows()) if (w instanceof toolkit.windows.managers.SettingsManager && w.isShowing()) return true; return false; }, "Settings");
        onEdt(() ->
        {
            reviewBox[0] = find(settings[0].getContentPane(), JCheckBox.class).stream()
                .filter(cb -> "Review Plans Before Saving".equals(cb.getText())).findFirst().orElse(null);
        });
        check(reviewBox[0] != null && !reviewBox[0].isSelected(), "File > Settings > Templates > Review Plans Before Saving shows it's off");
        onEdt(() -> settings[0].dispose());
        if (!"planReview".equals(result3.getName()))
            for (String label : new String[] { "No", "Cancel" })
                if (hasButton(result3, label)) { clickButton(result3, label); break; }

        OUT.println(failures == 0 ? "GUI PLAN REVIEW PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static JDialog startMouth(File output) throws Exception
    {
        EventQueue.invokeLater(templates.get("Magic Mouth...")::doClick);
        chooseFile(audio);
        fillMouth(waitDialog(d -> d.getTitle().equals("New Magic Mouth")));
        chooseFile(output);
        return waitDialog(d -> "planReview".equals(d.getName()));
    }

    static void fillMouth(JDialog form) throws Exception
    {
        onEdt(() ->
        {
            List<JTextField> fields = find(form, JTextField.class);
            fields.get(0).setText("GUI Mouth");
            fields.get(1).setText("grevlar");
            find(form, JTextArea.class).get(0).setText("Review test");
        });
        clickButton(form, "OK");
    }

    static RPlan plan(File file) throws Exception
    {
        Mod mod = new Mod(file);
        for (FileDBRow row : mod)
        {
            byte[] data = mod.extract(row.getSHA1());
            if (data != null && data[0] == 'P' && data[1] == 'L' && data[2] == 'N')
                return new SerializedResource(data).loadResource(RPlan.class);
        }
        throw new IllegalStateException("No plan in " + file);
    }

    static Object[] deps(File file) throws Exception
    {
        Mod mod = new Mod(file);
        for (FileDBRow row : mod)
        {
            byte[] data = mod.extract(row.getSHA1());
            if (data != null && data[0] == 'P' && data[1] == 'L' && data[2] == 'N')
                return Arrays.stream(new SerializedResource(data).getDependencies()).map(String::valueOf).toArray();
        }
        return new Object[0];
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(500);
        Rectangle[] r = { null };
        onEdt(() -> r[0] = window.getBounds());
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", file);
        OUT.println("  screenshot " + file);
    }

    static void clickButtonLater(JDialog dialog, String text)
    {
        EventQueue.invokeLater(() ->
        {
            for (JButton button : find(dialog, JButton.class))
                if (text.equals(button.getText())) { button.doClick(); return; }
        });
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

    static boolean hasButton(JDialog dialog, String text)
    {
        for (JButton button : find(dialog, JButton.class)) if (text.equals(button.getText())) return true;
        return false;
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
