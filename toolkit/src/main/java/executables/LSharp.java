package executables;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import toolkit.lsharp.Compiler;
import toolkit.lsharp.Diagnostic;
import toolkit.lsharp.Examples;
import toolkit.lsharp.LSharpException;
import toolkit.lsharp.LSharpFrame;
import toolkit.lsharp.PlanWriter;

/**
 * L#: a small scripting language that compiles to LittleBigPlanet 3 logic (gates, timers,
 * counters, selectors, microchips and wires) and saves it as a PS4 plan mod.
 * <pre>
 *   java -cp toolkit-atbr-windows-amd64.jar executables.LSharp                 (opens the editor)
 *   java -cp ... executables.LSharp script.lsharp                             (opens it in the editor)
 *   java -cp ... executables.LSharp --compile a.lsharp [b.lsharp...] -o out.mod [--title T] [--author PSN]
 *   java -cp ... executables.LSharp --examples -o lsharp-tests.mod [--author PSN]
 * </pre>
 * Toolkit opens the same editor from Tools &gt; L# Logic Editor...
 */
public class LSharp
{
    public static void main(String[] args) throws Exception
    {
        List<File> scripts = new ArrayList<>();
        File output = null;
        String title = null, author = "";
        boolean compileOnly = false, examples = false;
        int fromExample = 1, toExample = Integer.MAX_VALUE;
        for (int i = 0; i < args.length; i++)
        {
            switch (args[i])
            {
                case "-h", "--help" ->
                {
                    System.out.println("Usage: LSharp [script.lsharp]                     open the L# Logic Editor");
                    System.out.println("       LSharp --compile <scripts...> -o out.mod [--title T] [--author PSN]");
                    System.out.println("       LSharp --examples [N-M] -o out.mod [--author PSN]   one item per built-in example (all, or numbers N to M)");
                    return;
                }
                case "--compile" -> compileOnly = true;
                case "--examples" ->
                {
                    examples = true;
                    if (i + 1 < args.length && args[i + 1].matches("\\d+(-\\d*)?"))
                    {
                        String[] range = args[++i].split("-", -1);
                        fromExample = Integer.parseInt(range[0]);
                        toExample = range.length == 1 ? fromExample : range[1].isEmpty() ? Integer.MAX_VALUE : Integer.parseInt(range[1]);
                    }
                }
                case "-o", "--output" -> output = new File(args[++i]);
                case "--title" -> title = args[++i];
                case "--author" -> author = args[++i];
                default -> scripts.add(new File(args[i]));
            }
        }
        if (compileOnly || examples)
        {
            System.exit(batch(scripts, examples, fromExample, toExample, output, title, author));
            return;
        }
        if (GraphicsEnvironment.isHeadless())
        {
            System.err.println("No display: use --compile <script> -o out.mod");
            System.exit(2);
        }
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
        SwingUtilities.invokeLater(() ->
        {
            LSharpFrame frame = new LSharpFrame();
            frame.setDefaultCloseOperation(javax.swing.JFrame.EXIT_ON_CLOSE);
            frame.setVisible(true);
            if (!scripts.isEmpty()) frame.openFile(scripts.get(0));
        });
    }

    private static int batch(List<File> scripts, boolean examples, int from, int to, File output, String title, String author) throws Exception
    {
        if (output == null) { System.err.println("Give the output mod with -o out.mod"); return 2; }
        List<PlanWriter.Item> items = new ArrayList<>();
        List<String[]> sources = new ArrayList<>();
        if (examples)
            for (int k = Math.max(1, from); k <= Math.min(to, Examples.ALL.size()); k++)
                sources.add(new String[] { Examples.ALL.get(k - 1).title(), Examples.ALL.get(k - 1).source() });
        for (File f : scripts) sources.add(new String[] { f.getName().replaceFirst("\\.[^.]*$", ""), Files.readString(f.toPath(), StandardCharsets.UTF_8) });
        if (sources.isEmpty()) { System.err.println("No scripts given."); return 2; }
        int errors = 0;
        for (String[] s : sources)
        {
            try
            {
                Compiler.Result r = Compiler.compile(s[1]);
                String name = r.itemName() != null && !r.itemName().isBlank() ? r.itemName() : s[0];
                for (Diagnostic d : r.warnings()) System.out.println(name + ": " + d);
                items.add(new PlanWriter.Item(name, "Made with L# (Toolkit: Alternate Branch)", r.circuit()));
                System.out.println(name + ": " + r.circuit().totalParts() + " parts, " + r.circuit().totalWires() + " wires");
            }
            catch (LSharpException ex)
            {
                errors++;
                for (Diagnostic d : ex.getDiagnostics()) System.err.println(s[0] + ": " + d);
            }
        }
        if (errors > 0) { System.err.println(errors + " script(s) have errors; nothing written."); return 1; }
        PlanWriter.Options options = new PlanWriter.Options();
        options.title = title != null ? title : items.size() == 1 ? items.get(0).name() : "L# Tests";
        options.author = author;
        PlanWriter.export(items, options, output);
        System.out.println("Wrote " + output + " (" + items.size() + " item(s), PS4)");
        return 0;
    }
}
