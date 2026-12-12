import configurations.Config;
import toolkit.utilities.FileChooser;
import toolkit.utilities.SafeFilenames;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Checks that export file names are made safe for Windows (SafeFilenames, FileChooser).
 *
 *   xvfb-run -a java -cp toolkit.jar tests/GuiSafeFilenames.java [work-dir]
 */
public class GuiSafeFilenames
{
    static final java.io.PrintStream OUT = System.out;
    static int failures = 0;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "  ok   " : "  FAIL ") + what);
        if (!ok) failures++;
    }

    static void eq(String actual, String expected, String what)
    {
        check(expected.equals(actual), what + " (expected [" + expected + "], got [" + actual + "])");
    }

    static String show(String s)
    {
        return s == null ? "null" : s.replace("\n", "\\n").replace("\t", "\\t").replace("\0", "\\0");
    }

    public static void main(String[] args) throws Exception
    {
        File work = args.length > 0 ? new File(args[0]).getAbsoluteFile()
            : Files.createTempDirectory("gui-safenames").toFile();
        work.mkdirs();

        OUT.println("SafeFilenames.sanitize");
        for (char c : new char[] { '<', '>', ':', '"', '/', '\\', '|', '?', '*' })
            eq(SafeFilenames.sanitize("a" + c + "b.plan"), "a_b.plan", "illegal char '" + c + "'");
        eq(SafeFilenames.sanitize("a<b>c:d\"e/f\\g|h?i*j.plan"), "a_b_c_d_e_f_g_h_i_j.plan", "all illegal chars");
        for (char c : new char[] { '\0', '\n', '\t', '\r', 0x01, 0x1F, 0x7F })
            eq(SafeFilenames.sanitize("x" + c + "y.bin"), "x_y.bin",
                "control char 0x" + Integer.toHexString(c));

        eq(SafeFilenames.sanitize("foo. . ."), "foo", "trailing dots and spaces");
        eq(SafeFilenames.sanitize("bar..plan"), "bar.plan", "dots before the extension");
        eq(SafeFilenames.sanitize("bar. .plan"), "bar.plan", "dot and space before the extension");
        eq(SafeFilenames.sanitize("Level "), "Level", "trailing space");
        eq(SafeFilenames.sanitize("my level.plan"), "my level.plan", "spaces inside are kept");
        eq(SafeFilenames.sanitize("ok_name-1.mod"), "ok_name-1.mod", "already safe name unchanged");

        eq(SafeFilenames.sanitize("CON"), "_CON", "reserved CON");
        eq(SafeFilenames.sanitize("nul.txt"), "_nul.txt", "reserved nul.txt");
        eq(SafeFilenames.sanitize("COM1.mod"), "_COM1.mod", "reserved COM1.mod");
        eq(SafeFilenames.sanitize("lpt9.json"), "_lpt9.json", "reserved lpt9.json");
        eq(SafeFilenames.sanitize("Aux"), "_Aux", "reserved Aux");
        eq(SafeFilenames.sanitize("prn.plan"), "_prn.plan", "reserved prn.plan");
        eq(SafeFilenames.sanitize("nul .txt"), "_nul.txt", "reserved name with trailing space");
        eq(SafeFilenames.sanitize("com10.txt"), "com10.txt", "COM10 is not reserved");
        eq(SafeFilenames.sanitize("console.plan"), "console.plan", "console is not reserved");

        eq(SafeFilenames.sanitize("???:*"), "unnamed", "all-illegal name");
        eq(SafeFilenames.sanitize("???.png"), "unnamed.png", "all-illegal name keeps extension");
        eq(SafeFilenames.sanitize("..."), "unnamed", "only dots");
        eq(SafeFilenames.sanitize(""), "unnamed", "empty name");
        eq(SafeFilenames.sanitize(null), "unnamed", "null name");
        eq(SafeFilenames.sanitize(".plan"), "unnamed.plan", "dot name gets a base");

        OUT.println("SafeFilenames.sanitizePath / sanitizeSuggestion");
        eq(SafeFilenames.sanitizePath("a:b/c?d/e*.png"), "a_b/c_d/e_.png", "relative path keeps / and sanitizes each segment");
        eq(SafeFilenames.sanitizePath("folder\\sub:x\\file|y.bin"), "folder/sub_x/file_y.bin", "backslash-separated relative path");
        eq(SafeFilenames.sanitizePath("../up/./x"), "up/x", ".. and . segments dropped");
        eq(SafeFilenames.sanitizePath("CON/nul.txt"), "_CON/_nul.txt", "reserved folder and file names");
        eq(SafeFilenames.sanitizeSuggestion("a:b/c?d/e*.png"), "a_b/c_d/e_.png", "relative suggestion with folders");
        eq(SafeFilenames.sanitizeSuggestion("na:me?.plan"), "na_me_.plan", "bare suggestion is one file name");
        String abs = new File(work, "Doc:s").getAbsolutePath() + File.separator + "na:me?.mod";
        String absSafe = SafeFilenames.sanitizeSuggestion(abs);
        eq(absSafe, new File(work, "Doc:s").getAbsolutePath() + File.separator + "na_me_.mod",
            "absolute suggestion keeps its directory (" + show(abs) + ")");
        check(SafeFilenames.sanitizeSuggestion(null) == null, "null suggestion stays null");
        eq(SafeFilenames.sanitizeSuggestion("C:\\Users\\me\\a?b.mod").replace('\\', '/').endsWith("C:/Users/me/a_b.mod") ? "ok" : "bad",
            "ok", "Windows absolute suggestion keeps drive and folders");

        File child = SafeFilenames.childPath(work, "ex:port/thing?1/de<cal>.png");
        eq(work.toPath().relativize(child.toPath()).toString().replace(File.separatorChar, '/'),
            "ex_port/thing_1/de_cal_.png", "childPath keeps hierarchy");

        OUT.println("FileChooser");
        File typed = FileChooser.safeSaveTargets(new File[] { new File(work, "typed:na*me?.mid") })[0];
        eq(typed.getName(), "typed_na_me_.mid", "save target typed with illegal chars");
        check(work.equals(typed.getParentFile()), "save target keeps its folder");

        File configDir = new File(work, "gui-config");
        configDir.mkdirs();
        Config.path = new File(configDir, "config.json").toPath();
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));

        // Save dialog with an entry name Windows can't save: the suggested name must already be safe.
        AtomicReference<File> result = new AtomicReference<>();
        Thread t = new Thread(() -> result.set(FileChooser.openFile("My: Level?* \"Cool\"<>|.plan", "plan", true)));
        t.start();
        JFileChooser chooser = waitChooser();
        check(chooser != null, "save dialog appeared");
        if (chooser != null)
        {
            File[] selected = new File[1];
            EventQueue.invokeAndWait(() -> selected[0] = chooser.getSelectedFile());
            eq(selected[0] == null ? "null" : selected[0].getName(), "My_ Level__ _Cool____.plan",
                "save dialog suggested name is sanitized");
            // User types a name with illegal characters and saves.
            EventQueue.invokeAndWait(() ->
            {
                chooser.setSelectedFile(new File(work, "typed?name:2.plan"));
                chooser.approveSelection();
            });
        }
        t.join(10000);
        check(result.get() != null, "save dialog returned a file");
        if (result.get() != null)
        {
            eq(result.get().getName(), "typed_name_2.plan", "chosen save name with illegal chars is sanitized");
            Files.write(result.get().toPath(), new byte[] { 1, 2, 3 });
            check(result.get().isFile(), "export written to the sanitized name");
        }

        // Direct/batch export helper: writing into a folder with an illegal entry name.
        File out = SafeFilenames.child(work, "entry:?*\"<>|.bin");
        Files.write(out.toPath(), new byte[] { 9 });
        eq(out.getName(), "entry_______.bin", "direct export file name sanitized");
        check(out.isFile(), "direct export written");
        File nested = SafeFilenames.childPath(work, "gamedata/levels:extra/CON.plan");
        nested.getParentFile().mkdirs();
        Files.write(nested.toPath(), new byte[] { 7 });
        check(nested.isFile() && nested.getName().equals("_CON.plan")
            && nested.getParentFile().getName().equals("levels_extra"),
            "folder export writes sanitized folders and reserved names (" + nested + ")");

        EventQueue.invokeAndWait(() -> Toolkit.INSTANCE.dispose());
        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static JFileChooser waitChooser() throws Exception
    {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline)
        {
            for (Window w : Window.getWindows())
            {
                if (!w.isShowing()) continue;
                List<JFileChooser> found = find(w, JFileChooser.class);
                if (!found.isEmpty()) return found.get(0);
            }
            Thread.sleep(50);
        }
        return null;
    }

    static <T> List<T> find(Container c, Class<T> type)
    {
        List<T> out = new ArrayList<>();
        if (type.isInstance(c)) out.add(type.cast(c));
        for (Component child : c.getComponents())
            if (child instanceof Container cc) out.addAll(find(cc, type));
        return out;
    }
}
