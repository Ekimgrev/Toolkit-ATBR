import configurations.Config;
import cwlib.singleton.ResourceSystem;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Files;
import java.util.*;
import java.util.List;

/**
 * Light check that the less obvious items have tooltips ("Tooltips for the less obvious"), under xvfb:
 *   java -cp toolkit.jar tests/GuiTooltips.java
 */
public class GuiTooltips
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
        Config.path = Files.createTempDirectory("tooltips").resolve("config.json");
        Config.initialize();
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Map<String, String> tips = new LinkedHashMap<>();
        int[] counts = { 0, 0 };
        EventQueue.invokeAndWait(() ->
        {
            for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
                if (tk.getJMenuBar().getMenu(i) != null) walk(tk.getJMenuBar().getMenu(i), tips, counts);
        });
        OUT.println("  menu items with tooltips: " + counts[0] + " of " + counts[1]);
        for (String item : List.of("FileDB (.MAP)", "File Archive (.FARC)", "Big Profile", "Little Profile (.toot / littlefart)...",
                                   "Install Mod(s)", "Quick Hash Folder...", "Find by GUID...", "Build Template Bases from My Game Files...",
                                   "Review Plans Before Saving", "Custom Shirt (LBP Loves Chile)...", "Moon Song (Pod Sackbot Glitch)...",
                                   "Read Only", "Mod"))
            check(tips.get(item) != null && !tips.get(item).isBlank(), "Tooltip on \"" + item + "\": " + tips.get(item));
        String[] rows = new String[8];
        EventQueue.invokeAndWait(() -> { for (int r = 0; r < 8; r++) rows[r] = tk.metadataTooltip(r); });
        check(Arrays.stream(rows).allMatch(t -> t != null && !t.isBlank()), "Every inspector row has a tooltip (GUID, Hex, 7-bit, Revision...)");
        check(rows[6] != null && rows[6].contains("7-bit"), "GUID (7-bit): " + rows[6]);
        String[] dep = { null };
        EventQueue.invokeAndWait(() ->
        {
            for (int i = 0; i < tk.entryModifiers.getTabCount(); i++)
                if ("Dependencies".equals(tk.entryModifiers.getTitleAt(i))) dep[0] = tk.entryModifiers.getToolTipTextAt(i);
        });
        check(dep[0] != null, "Dependencies tab tooltip: " + dep[0]);
        OUT.println(failures == 0 ? "GUI TOOLTIPS PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static void walk(JMenu menu, Map<String, String> tips, int[] counts)
    {
        for (Component c : menu.getMenuComponents())
        {
            if (c instanceof JMenu sub) { tips.putIfAbsent(sub.getText(), sub.getToolTipText()); walk(sub, tips, counts); }
            else if (c instanceof JMenuItem item)
            {
                counts[1]++;
                if (item.getToolTipText() != null) counts[0]++;
                if (tips.get(item.getText()) == null) tips.put(item.getText(), item.getToolTipText());
            }
        }
    }
}
