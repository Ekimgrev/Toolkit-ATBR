import configurations.Config;
import cwlib.singleton.ResourceSystem;
import toolkit.utilities.ProgressTask;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * GUI test of toolkit.utilities.ProgressTask under xvfb: the dialog shows and updates, Cancel
 * stops between items, and the main window stays responsive.
 *   java -cp toolkit.jar tests/GuiProgress.java [screenshot-dir]
 */
public class GuiProgress
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        File shots = args.length > 0 ? new File(args[0]) : null;
        if (shots != null) shots.mkdirs();

        Config.path = Files.createTempDirectory("progress").resolve("config.json");
        Config.initialize();
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        AtomicInteger processed = new AtomicInteger();
        ProgressTask.Outcome[] outcome = { null };
        EventQueue.invokeLater(() -> outcome[0] = ProgressTask.run(tk, "Progress test",
            "Starting...", true, progress ->
        {
            for (int i = 1; i <= 12; i++)
            {
                if (progress.cancelled()) return;
                progress.item(i, 12, "Exporting plan " + i + " of 12");
                processed.set(i);
                Thread.sleep(250);
            }
        }));

        JDialog dialog = waitDialog("Progress test");
        check(dialog.isShowing(), "Progress dialog is showing");
        JProgressBar bar = find(dialog, JProgressBar.class).stream().findFirst().orElse(null);
        JLabel status = find(dialog, JLabel.class).stream().findFirst().orElse(null);
        waitFor(() -> processed.get() >= 2, "at least two items to be processed");
        String[] shown = { null };
        onEdt(() -> shown[0] = status == null ? null : status.getText());
        check(shown[0] != null && shown[0].contains(" of 12"), "Status updates: " + shown[0]);
        boolean[] determinate = { false };
        onEdt(() -> determinate[0] = bar != null && !bar.isIndeterminate());
        check(bar != null && determinate[0], "Bar is determinate once the item count is known");
        if (shots != null) shot(dialog, new File(shots, "progress-dialog.png"));

        long start = System.currentTimeMillis();
        boolean[] ping = { false };
        EventQueue.invokeAndWait(() -> ping[0] = true);
        long waited = System.currentTimeMillis() - start;
        check(ping[0] && waited < 2000, "Main window stayed responsive (EDT ping in " + waited + " ms)");

        JButton cancel = button(dialog, "Cancel");
        check(cancel != null && cancel.getToolTipText() != null && cancel.getToolTipText().toLowerCase().contains("stop"),
            "Cancel button has a tooltip: " + (cancel == null ? null : cancel.getToolTipText()));
        int atCancel = processed.get();
        onEdt(cancel::doClick);
        waitFor(() -> outcome[0] != null && !dialog.isShowing(), "the dialog to close after Cancel");
        check(outcome[0] != null && outcome[0].cancelled, "Outcome is cancelled");
        int after = processed.get();
        Thread.sleep(600);
        check(processed.get() == after && after < 12,
            "Cancel stopped between items (processed " + after + " of 12, " + atCancel + " when clicked)");
        check(outcome[0].error == null, "Cancel is not reported as an error");

        // A short run with no cancel finishes all items.
        AtomicInteger finished = new AtomicInteger();
        ProgressTask.Outcome[] done = { null };
        EventQueue.invokeLater(() -> done[0] = ProgressTask.run(tk, "Progress test 2",
            "Starting...", true, progress ->
        {
            for (int i = 1; i <= 4; i++)
            {
                progress.item(i, 4, "Item " + i + " of 4");
                finished.set(i);
                Thread.sleep(50);
            }
        }));
        waitFor(() -> done[0] != null, "the second run to finish");
        check(done[0].ok() && finished.get() == 4, "A run without cancel finishes all 4 items");

        OUT.println(failures == 0 ? "GUI PROGRESS PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static JButton button(Container root, String text)
    {
        for (JButton b : find(root, JButton.class))
            if (text.equals(b.getText())) return b;
        return null;
    }

    static JDialog waitDialog(String title) throws Exception
    {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end)
        {
            JDialog[] found = { null };
            onEdt(() ->
            {
                for (Window w : Window.getWindows())
                    if (w instanceof JDialog d && d.isShowing() && title.equals(d.getTitle()))
                        found[0] = d;
            });
            if (found[0] != null)
            {
                Thread.sleep(200);
                return found[0];
            }
            Thread.sleep(50);
        }
        throw new IllegalStateException("Timed out waiting for dialog: " + title);
    }

    static void waitFor(java.util.function.BooleanSupplier condition, String what) throws Exception
    {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end)
        {
            if (condition.getAsBoolean()) return;
            Thread.sleep(50);
        }
        throw new IllegalStateException("Timed out waiting for " + what);
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(200);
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
}
