import cwlib.types.mods.Mod;
import cwlib.types.mods.ModPlatform;
import toolkit.lsharp.*;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * GUI smoke test of the L# Logic Editor under xvfb: Tools > L# Logic Editor... opens it from the
 * Toolkit, an example compiles (no errors, preview shows the board), keywords are highlighted, a
 * broken script lists friendly errors with line numbers, Export writes a PS4 mod, and the
 * standalone launcher's --help and --examples work. Saves a screenshot of the editor.
 *
 *   xvfb-run -a -s "-screen 0 1600x1000x24" java -cp toolkit.jar tests/GuiLSharp.java [work-dir] [editor.png]
 */
public class GuiLSharp
{
    static final PrintStream OUT = System.out;
    static int failures = 0;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        Path work = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("gui-lsharp");
        Files.createDirectories(work);
        File screenshot = args.length > 1 ? new File(args[1]) : work.resolve("editor.png").toFile();

        // Standalone launcher.
        String jar = System.getProperty("java.class.path");
        Process help = new ProcessBuilder("java", "-cp", jar, "executables.LSharp", "--help").redirectErrorStream(true).start();
        String usage = new String(help.getInputStream().readAllBytes());
        help.waitFor();
        check(usage.contains("Usage: LSharp"), "executables.LSharp --help prints usage");
        File examplesMod = work.resolve("examples.mod").toFile();
        Process ex = new ProcessBuilder("java", "-Djava.awt.headless=true", "-cp", jar, "executables.LSharp", "--examples", "-o", examplesMod.getPath())
            .redirectErrorStream(true).start();
        String exOut = new String(ex.getInputStream().readAllBytes());
        check(ex.waitFor() == 0 && examplesMod.isFile(), "executables.LSharp --examples writes a mod: " + exOut.lines().reduce((a, b) -> b).orElse(""));

        // Inside the Toolkit.
        File configDir = work.resolve("gui-config").toFile();
        configDir.mkdirs();
        configurations.Config.path = new File(configDir, "config.json").toPath();
        configurations.Config.initialize();
        configurations.Config.instance.useLegacyFileDialogue = true;
        configurations.Config.instance.showWelcome = false;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        JMenuItem[] item = { null };
        onEdt(() ->
        {
            for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
            {
                JMenu m = tk.getJMenuBar().getMenu(i);
                if (m == null || !"Tools".equals(m.getText())) continue;
                for (Component c : m.getMenuComponents())
                    if (c instanceof JMenuItem mi && "L# Logic Editor...".equals(mi.getText())) item[0] = mi;
            }
        });
        check(item[0] != null, "Tools has L# Logic Editor...");
        check(item[0] != null && item[0].getToolTipText() != null && item[0].getToolTipText().contains("L#"), "...with a tooltip");
        if (item[0] == null) finish();
        EventQueue.invokeLater(item[0]::doClick);
        LSharpFrame[] frame = { null };
        waitFor(() ->
        {
            for (Window w : Window.getWindows()) if (w instanceof LSharpFrame f && w.isShowing()) frame[0] = f;
            return frame[0] != null;
        }, "the L# editor to open");
        check(frame[0].getTitle().startsWith("L# Logic Editor"), "the editor window opened from the Toolkit");
        LSharpFrame f = frame[0];
        onEdt(() -> f.setBounds(40, 40, 1400, 820));

        // Compile an example with the Compile button.
        String chipExample = Examples.ALL.get(3).source();
        onEdt(() -> f.setText(chipExample));
        JButton compile = button(f, "compileButton"), export = button(f, "exportButton");
        check(compile != null && export != null, "Compile and Export buttons are there");
        onEdt(compile::doClick);
        waitFor(() -> f.getCompiled() != null, "the example to compile");
        check(f.listedProblems().stream().noneMatch(d -> !d.warning()), "example 4 compiles without errors");
        check(f.getPreview().getShown() == f.getCompiled().circuit(), "the preview shows the compiled board");
        check(export.isEnabled(), "Export is enabled after a successful compile");

        // Phase 2 examples (analog maths, randomiser, sensors, movers) compile and preview too.
        for (int n = 6; n < Examples.ALL.size(); n++)
        {
            String src = Examples.ALL.get(n).source();
            boolean[] okc = { false };
            onEdt(() -> { f.setText(src); okc[0] = f.compile(); });
            check(okc[0] && f.getPreview().getShown() == f.getCompiled().circuit(), Examples.ALL.get(n).title() + " compiles and shows in the preview");
        }
        onEdt(() -> f.setText(chipExample));

        // Syntax highlighting.
        int chipAt = chipExample.indexOf("\nchip ") + 1;
        int commentAt = chipExample.indexOf("#");
        int builtinAt = chipExample.indexOf("latch");
        String[] styles = new String[3];
        onEdt(() -> { f.highlight(); styles[0] = f.styleAt(chipAt); styles[1] = f.styleAt(commentAt); styles[2] = f.styleAt(builtinAt); });
        check("keyword".equals(styles[0]) && "comment".equals(styles[1]) && "builtin".equals(styles[2]),
            "keywords, comments and built-ins are highlighted: " + String.join(", ", styles));

        // Errors with line numbers.
        onEdt(() -> f.setText("input a\noutput o\no = a and lamp\n"));
        boolean[] ok = { true };
        onEdt(() -> ok[0] = f.compile());
        List<Diagnostic> problems = new ArrayList<>();
        onEdt(() -> problems.addAll(f.listedProblems()));
        check(!ok[0] && problems.size() == 1 && problems.get(0).line() == 3 && problems.get(0).column() == 11 &&
              problems.get(0).message().contains("'lamp' isn't defined"), "a broken script lists a friendly error at line 3, column 11: " + problems);
        check(!export.isEnabled(), "Export is disabled while there are errors");

        // Export (no file dialog: the same code the dialog runs).
        File mod = work.resolve("gui-export.mod").toFile();
        onEdt(() -> { f.setText(Examples.ALL.get(1).source()); f.compile(); f.exportTo(mod, f.defaultItemName(), "", "grevlar"); });
        Mod written = new Mod(mod);
        check(written.getConfig().getPlatform() == ModPlatform.PS4, "exported mod is PS4");
        check(f.defaultItemName().equals("L# 2 Timer blink"), "item name comes from the script's item line");

        // Screenshot with the sequence example compiled.
        onEdt(() -> { f.setText(Examples.ALL.get(4).source()); f.compile(); });
        Thread.sleep(800);
        Rectangle[] r = { null };
        onEdt(() -> { f.toFront(); r[0] = f.getBounds(); });
        Thread.sleep(400);
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", screenshot);
        OUT.println("  screenshot " + screenshot);
        finish();
    }

    static void finish()
    {
        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static JButton button(Container root, String name)
    {
        for (Component c : root.getComponents())
        {
            if (c instanceof JButton b && name.equals(b.getName())) return b;
            if (c instanceof Container k)
            {
                JButton found = button(k, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    static void waitFor(java.util.function.BooleanSupplier condition, String what) throws Exception
    {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end)
        {
            boolean[] ok = { false };
            EventQueue.invokeAndWait(() -> ok[0] = condition.getAsBoolean());
            if (ok[0]) return;
            Thread.sleep(100);
        }
        throw new IllegalStateException("Timed out waiting for " + what);
    }

    interface Action { void run() throws Exception; }

    static void onEdt(Action action) throws Exception
    {
        Exception[] error = { null };
        EventQueue.invokeAndWait(() -> { try { action.run(); } catch (Exception e) { error[0] = e; } });
        if (error[0] != null) throw error[0];
    }
}
