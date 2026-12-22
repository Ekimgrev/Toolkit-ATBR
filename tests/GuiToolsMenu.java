import configurations.Config;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * GUI test of the organised Tools menu, under xvfb:
 *   xvfb-run -a -s "-screen 0 1600x1000x24" java -cp toolkit.jar tests/GuiToolsMenu.java [work-dir] [screenshot.png]
 * Checks the sections and submenus, that every item has a tooltip, that no label repeats, and that no
 * separator is first, last or doubled (items that hide themselves never leave one dangling).
 */
public class GuiToolsMenu
{
    static final java.io.PrintStream OUT = System.out; // Toolkit redirects System.out to its console
    static int failures = 0;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "  ok   " : "  FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        File work = args.length > 0 ? new File(args[0]).getAbsoluteFile() : java.nio.file.Files.createTempDirectory("gui-tools").toFile();
        File configDir = new File(work, "gui-config");
        configDir.mkdirs();
        Config.path = new File(configDir, "config.json").toPath();
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        JMenu[] tools = { null };
        EventQueue.invokeAndWait(() ->
        {
            for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
            {
                JMenu m = tk.getJMenuBar().getMenu(i);
                if (m != null && "Tools".equals(m.getText())) tools[0] = m;
            }
        });
        check(tools[0] != null, "Tools menu is present");

        // Top level: entries in order ("-" for a separator, "> Name" for a submenu).
        List<String> top = new ArrayList<>();
        Map<String, List<String>> subs = new LinkedHashMap<>();
        List<String> all = new ArrayList<>();
        EventQueue.invokeAndWait(() ->
        {
            for (Component c : tools[0].getMenuComponents())
            {
                // Experimental items are hidden by default.
                if (!c.isVisible() && c instanceof JMenuItem hi && ("exportMusicSequencerMidi".equals(hi.getName()) || "sdfPreviewer".equals(hi.getName()))) continue;
                if (c instanceof JPopupMenu.Separator) top.add("-");
                else if (c instanceof JMenu sub)
                {
                    top.add("> " + sub.getText());
                    List<String> items = new ArrayList<>();
                    for (Component s : sub.getMenuComponents())
                        items.add(s instanceof JPopupMenu.Separator ? "-" : ((JMenuItem) s).getText());
                    subs.put(sub.getText(), items);
                    check(sub.getToolTipText() != null, "Submenu " + sub.getText() + " has a tooltip");
                }
                else if (c instanceof JMenuItem item) top.add(item.getText());
            }
            collect(tools[0], all);
        });
        OUT.println("  Tools: " + top);
        subs.forEach((k, v) -> OUT.println("    " + k + ": " + v));

        check(top.equals(List.of("Install Mod(s)", "Quick Hash Folder...", "Pack Game Plans into Mod...", "Level Backup to Level File...", "-",
                "MOL Viewer...", "Animation Viewer...", "VoIP Clip Converter...", "Import Animation to .anim File...", "Stop External Edits", "-",
                "> Archives", "> File Utilities", "> Database & Dependencies", "> Templates", "-", "> Developer")),
            "Tools has the expected sections");
        check(subs.get("Archives").equals(List.of("FARC Integrity Check...", "Merge Archives...", "Swap FAR4 Endianness (PS3/PS4)...")),
            "Archives submenu");
        check(subs.get("File Utilities").equals(List.of("PNG/JPG to TEX...", "Decompress Resource...", "Compressinator...")),
            "File Utilities submenu");
        check(subs.get("Database & Dependencies").equals(List.of("Calculate Dependency Table...", "Get FileDB Diffs...", "-",
                "List Dependencies of All Levels (RLevel)", "List Dependencies of All Plans (RPlan)", "List Dependencies by Extension...", "-",
                "Check DLC Dependencies...")),
            "Database & Dependencies submenu");
        check(subs.get("Templates").equals(List.of("Build Template Bases from My Game Files...")), "Templates submenu");
        check(subs.get("Developer").equals(List.of("Gfx Compiler...", "Export RLevel", "Export Scene Graph")), "Developer submenu");

        check(!top.get(0).equals("-") && !top.get(top.size() - 1).equals("-"), "No separator first or last");
        boolean doubled = false;
        for (int i = 1; i < top.size(); i++) doubled |= top.get(i).equals("-") && top.get(i - 1).equals("-");
        check(!doubled, "No doubled separator");
        check(new HashSet<>(all).size() == all.size(), "No label appears twice in Tools");
        check(top.stream().filter(t -> !t.equals("-")).count() <= 15, "Tools has at most 14 top-level entries");
        check(!top.contains("Export Music Sequencer to MIDI..."), "Experimental Music Sequencer MIDI export is hidden by default");
        boolean[] sdfShown = new boolean[1];
        EventQueue.invokeAndWait(() -> sdfShown[0] = visibleNamed(tools[0], "sdfPreviewer"));
        check(!sdfShown[0], "Experimental SDF Texture Previewer is hidden by default");
        EventQueue.invokeAndWait(() -> { Config.instance.enableExperimentalFeatures = true; tk.updateExperimentalVisibility(); });
        boolean[] shown = new boolean[1];
        EventQueue.invokeAndWait(() ->
        {
            for (Component c : tools[0].getMenuComponents())
                if (c instanceof JMenuItem it && "Export Music Sequencer to MIDI...".equals(it.getText())) shown[0] = it.isVisible();
        });
        check(shown[0], "Experimental Music Sequencer MIDI export shows when Enable Experimental Features is on");
        EventQueue.invokeAndWait(() -> sdfShown[0] = visibleNamed(tools[0], "sdfPreviewer"));
        check(sdfShown[0], "Experimental SDF Texture Previewer shows when Enable Experimental Features is on");
        EventQueue.invokeAndWait(() -> { Config.instance.enableExperimentalFeatures = false; tk.updateExperimentalVisibility(); });
        List<String> noTip = new ArrayList<>();
        EventQueue.invokeAndWait(() -> missingTips(tools[0], noTip));
        check(noTip.isEmpty(), "Every Tools item has a tooltip" + (noTip.isEmpty() ? "" : ": missing " + noTip));
        // No setting-only toggles here: they live in File > Settings.
        EventQueue.invokeAndWait(() ->
        {
            for (Component c : tools[0].getMenuComponents())
                if (c instanceof JCheckBoxMenuItem || c instanceof JRadioButtonMenuItem) check(false, "Tools has a toggle: " + ((JMenuItem) c).getText());
        });

        if (args.length > 1)
        {
            EventQueue.invokeAndWait(tools[0]::doClick);
            Thread.sleep(1000);
            Rectangle[] r = { null };
            EventQueue.invokeAndWait(() ->
            {
                JPopupMenu p = tools[0].getPopupMenu();
                Point l = p.getLocationOnScreen();
                r[0] = new Rectangle(l.x - 80, l.y - 40, p.getWidth() + 160, p.getHeight() + 80);
            });
            BufferedImage img = new Robot().createScreenCapture(r[0]);
            ImageIO.write(img, "png", new File(args[1]));
            OUT.println("  screenshot " + args[1]);
        }

        OUT.println(failures == 0 ? "GUI TOOLS MENU PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static void collect(JMenu menu, List<String> out)
    {
        for (Component c : menu.getMenuComponents())
        {
            if (c instanceof JMenu sub) collect(sub, out);
            else if (c instanceof JMenuItem item) out.add(item.getText());
        }
    }

    static void missingTips(JMenu menu, List<String> out)
    {
        for (Component c : menu.getMenuComponents())
        {
            if (c instanceof JMenu sub) { if (sub.getToolTipText() == null) out.add(sub.getText()); missingTips(sub, out); }
            else if (c instanceof JMenuItem item && (item.getToolTipText() == null || item.getToolTipText().isBlank())) out.add(item.getText());
        }
    }

    static boolean visibleNamed(JMenu menu, String name)
    {
        for (Component c : menu.getMenuComponents())
            if (c instanceof JMenuItem it && name.equals(it.getName())) return it.isVisible();
        return false;
    }
}
