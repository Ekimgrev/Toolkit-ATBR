import configurations.Config;
import toolkit.windows.Toolkit;
import toolkit.windows.WelcomeDialog;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * GUI test of the first-run welcome popup and Help > Welcome / Quickstart, under xvfb:
 *   java -cp toolkit.jar GuiWelcome.java [screenshot.png]
 * Uses a temporary config.json; starts the app through the real Launcher.
 */
public class GuiWelcome
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out; // the Toolkit window takes over System.out

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        try { test(args); }
        catch (Throwable t) { t.printStackTrace(OUT); OUT.println("GUI TEST ERROR"); System.exit(2); }
    }

    static void test(String[] args) throws Exception
    {
        Path dir = Files.createTempDirectory("welcome-test");
        Config.path = dir.resolve("config.json");
        System.setProperty("toolkit.welcome.noBrowser", "1");

        Config.initialize();
        check(Config.instance.showWelcome, "A new config shows the welcome popup");
        System.setProperty(WelcomeDialog.PROPERTY, "1");
        check(!WelcomeDialog.shouldShowOnStartup(), "-D" + WelcomeDialog.PROPERTY + " skips it (CLI / tests)");
        System.clearProperty(WelcomeDialog.PROPERTY);
        check(WelcomeDialog.shouldShowOnStartup(), "First launch shows it");

        toolkit.Launcher.main(new String[0]);
        JDialog dialog = waitDialog(d -> "welcome".equals(d.getName()));
        check(dialog != null && dialog.isModal(), "Launcher shows the welcome popup on first launch");
        String text = find(dialog, JLabel.class).stream().map(JLabel::getText).filter(t -> t != null && t.contains("<li>"))
            .findFirst().orElse("");
        int steps = text.split("<li>").length - 1;
        check(steps >= 3 && steps <= 5, "It lists " + steps + " numbered first steps");
        check(text.contains("File &gt; Load &gt; Gamedata &gt; FileDB (.MAP)") || text.contains("File > Load > Gamedata > FileDB (.MAP)"),
            "Steps name File > Load > Gamedata");
        List<String> buttons = find(dialog, JButton.class).stream().map(JButton::getText).toList();
        check(buttons.contains("Open Quickstart") && buttons.contains("Close"), "Buttons: " + buttons);
        JCheckBox dontShow = find(dialog, JCheckBox.class).stream().filter(c -> c.getText().equals("Don't show this again"))
            .findFirst().orElse(null);
        check(dontShow != null && !dontShow.isSelected(), "Has an unticked \"Don't show this again\"");

        Thread.sleep(800);
        if (args.length > 0)
        {
            Rectangle r = onEdtGet(() -> dialog.getBounds());
            BufferedImage shot = new Robot().createScreenCapture(r);
            ImageIO.write(shot, "png", new File(args[0]));
            OUT.println("  screenshot " + args[0] + " (" + r.width + "x" + r.height + ")");
        }

        // Open Quickstart with no browser falls back to the text.
        EventQueue.invokeLater(() -> button(dialog, "Open Quickstart").doClick());
        JDialog fallback = waitDialog(d -> d != dialog && d.isShowing() && !find(d, JTextArea.class).isEmpty());
        String fb = fallback == null ? "" : find(fallback, JTextArea.class).get(0).getText();
        check(fb.contains(WelcomeDialog.QUICKSTART_URL) && fb.contains("1. "), "Without a browser it shows the Quickstart URL and steps");
        if (fallback != null) onEdt(fallback::dispose);

        onEdt(() -> { dontShow.setSelected(true); button(dialog, "Close").doClick(); });
        Thread.sleep(300);
        check(!Config.instance.showWelcome, "\"Don't show this again\" + Close turns it off");
        String json = Files.readString(Config.path);
        check(json.contains("\"showWelcome\": false"), "Saved in config.json");
        check(!WelcomeDialog.shouldShowOnStartup(), "Next launch won't show it");

        // Help > Welcome / Quickstart reopens it.
        Toolkit tk = Toolkit.INSTANCE;
        JMenuItem[] item = { null };
        String[] order = { "" };
        onEdt(() ->
        {
            JMenuBar bar = tk.getJMenuBar();
            for (int i = 0; i < bar.getMenuCount(); i++)
            {
                JMenu m = bar.getMenu(i);
                order[0] += m.getText() + " ";
                if ("Help".equals(m.getText()))
                    for (Component c : m.getMenuComponents())
                        if (c instanceof JMenuItem mi && "Welcome / Quickstart".equals(mi.getText())) item[0] = mi;
            }
        });
        OUT.println("  menu bar: " + order[0].trim());
        check(item[0] != null, "Help > Welcome / Quickstart exists");
        EventQueue.invokeLater(item[0]::doClick);
        JDialog again = waitDialog(d -> "welcome".equals(d.getName()) && d != dialog);
        check(again != null, "Help > Welcome / Quickstart reopens the popup");
        JCheckBox ticked = find(again, JCheckBox.class).get(0);
        check(ticked.isSelected(), "It remembers \"Don't show this again\"");
        onEdt(() -> { ticked.setSelected(false); button(again, "Close").doClick(); });
        Thread.sleep(300);
        check(Config.instance.showWelcome, "Unticking it turns the popup back on");

        OUT.println(failures == 0 ? "GUI WELCOME PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static JButton button(Container c, String text)
    {
        return find(c, JButton.class).stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
    }

    static JDialog waitDialog(Predicate<JDialog> p) throws Exception
    {
        for (int i = 0; i < 100; i++)
        {
            for (Window w : Window.getWindows())
                if (w instanceof JDialog d && d.isShowing() && p.test(d)) return d;
            Thread.sleep(100);
        }
        return null;
    }

    static <T extends Component> List<T> find(Container root, Class<T> type)
    {
        List<T> out = new ArrayList<>();
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c)) out.add(type.cast(c));
            if (c instanceof Container k) out.addAll(find(k, type));
        }
        return out;
    }

    static void onEdt(Runnable r) throws Exception { EventQueue.invokeAndWait(r); }

    static <T> T onEdtGet(java.util.concurrent.Callable<T> c) throws Exception
    {
        Object[] box = { null };
        EventQueue.invokeAndWait(() -> { try { box[0] = c.call(); } catch (Exception e) { throw new RuntimeException(e); } });
        @SuppressWarnings("unchecked") T t = (T) box[0];
        return t;
    }
}
