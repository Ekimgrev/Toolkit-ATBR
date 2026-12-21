import toolkit.functions.ContextMenuOrganizer;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;

/**
 * Headless checks of the right-click menu organizer: items move into Copy / Info and Edit without losing
 * listeners or tooltips, every item is kept, single-item groups stay direct, and cleanup leaves no empty
 * submenu, no leading/trailing/doubled separators and no separator next to hidden items.
 *   java -Djava.awt.headless=true -cp toolkit.jar tests/ContextMenuOrganizerTest.java
 */
public class ContextMenuOrganizerTest
{
    static int failures = 0;
    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        if (!ok) failures++;
    }

    static JMenuItem item(String text, int[] clicks)
    {
        JMenuItem i = new JMenuItem(text);
        i.setToolTipText("tip: " + text);
        i.addActionListener(e -> clicks[0]++);
        return i;
    }

    static JMenu menu(String text, JMenuItem... children)
    {
        JMenu m = new JMenu(text);
        for (JMenuItem c : children) m.add(c);
        return m;
    }

    static List<String> top(JPopupMenu p)
    {
        List<String> out = new ArrayList<>();
        for (Component c : p.getComponents())
        {
            if (!c.isVisible()) continue;
            if (c instanceof JSeparator) out.add("-");
            else if (c instanceof JMenuItem m) out.add(m.getText());
        }
        return out;
    }

    static void collect(Component[] cs, List<JMenuItem> out)
    {
        for (Component c : cs)
            if (c instanceof JMenu m) { out.add(m); collect(m.getMenuComponents(), out); }
            else if (c instanceof JMenuItem i) out.add(i);
    }

    static JMenuItem find(Component[] cs, String text)
    {
        List<JMenuItem> all = new ArrayList<>();
        collect(cs, all);
        for (JMenuItem i : all) if (text.equals(i.getText())) return i;
        return null;
    }

    /** No visible separator first, last or doubled, and no visible submenu without visible items. */
    static boolean tidy(Component[] cs)
    {
        boolean lastSep = true, any = false;
        for (Component c : cs)
        {
            if (!c.isVisible()) continue;
            if (c instanceof JSeparator) { if (lastSep) return false; lastSep = true; continue; }
            if (c instanceof JMenu m)
            {
                boolean child = false;
                for (Component k : m.getMenuComponents()) if (k.isVisible() && !(k instanceof JSeparator)) child = true;
                if (!child) return false;
                if (!tidy(m.getMenuComponents())) return false;
            }
            lastSep = false; any = true;
        }
        return !(lastSep && any);
    }

    public static void main(String[] args)
    {
        int[] clicks = { 0 };

        // A texture-like menu.
        JPopupMenu p = new JPopupMenu();
        JMenuItem sdf = item("Preview as SDF...", clicks);
        JMenu extract = menu("Extract...", item("Extract", clicks));
        JMenu export = menu("Export...", item("JSON", clicks));
        JMenuItem bookmark = item("Add Bookmark", clicks);
        JMenuItem copyHash = item("Copy Hash (SHA1)", clicks);
        JMenuItem copyGuid = item("Copy GUID", clicks);
        JMenuItem convert = item("Convert References to GUID", clicks);
        JMenu editIds = menu("Edit...", item("Path", clicks), item("Hash", clicks), item("GUID", clicks));
        JMenuItem external = item("Edit in External Editor", clicks);
        JMenu replace = menu("Replace...", item("Replace", clicks), item("Image", clicks));
        JMenuItem duplicate = item("Duplicate", clicks);
        JMenuItem zero = item("Zero", clicks);
        JMenuItem delete = item("Delete", clicks);
        for (Component c : new Component[] { sdf, new JPopupMenu.Separator(), extract, export, new JPopupMenu.Separator(),
            bookmark, new JPopupMenu.Separator(), copyHash, copyGuid, convert, editIds, external, replace,
            new JPopupMenu.Separator(), duplicate, new JPopupMenu.Separator(), zero, delete }) p.add(c);

        ContextMenuOrganizer.organize(p);
        List<String> t = top(p);
        check(t.equals(List.of("Preview as SDF...", "-", "Extract...", "Export...", "-", "Add Bookmark", "-",
            "Copy / Info", "Edit", "-", "Zero", "Delete")), "texture menu regrouped: " + t);
        JMenuItem copyGroup = find(p.getComponents(), "Copy / Info");
        JMenuItem editGroup = find(p.getComponents(), "Edit");
        check(copyGroup instanceof JMenu && editGroup instanceof JMenu, "Copy / Info and Edit are submenus");
        check(find(((JMenu) copyGroup).getMenuComponents(), "Duplicate") == duplicate, "Duplicate moved into Copy / Info (same item)");
        check(find(((JMenu) editGroup).getMenuComponents(), "Edit in External Editor") == external, "Edit in External Editor moved into Edit");
        check(find(((JMenu) editGroup).getMenuComponents(), "Path") != null, "Edit... keeps its Path/Hash/GUID children");
        List<JMenuItem> all = new ArrayList<>();
        collect(p.getComponents(), all);
        boolean kept = true;
        for (JMenuItem i : new JMenuItem[] { sdf, extract, export, bookmark, copyHash, copyGuid, convert, editIds, external,
            replace, duplicate, zero, delete }) if (!all.contains(i)) kept = false;
        check(kept, "every original item is still in the menu");
        check("tip: Copy GUID".equals(copyGuid.getToolTipText()), "tooltips kept");
        for (ActionListener l : copyGuid.getActionListeners()) l.actionPerformed(null);
        check(clicks[0] == 1, "listeners kept");
        check(tidy(p.getComponents()), "no bad separators or empty submenus");

        // Organizing again (menu rebuilt for another selection) gives the same result.
        ContextMenuOrganizer.organize(p);
        check(top(p).equals(t), "organizing an organized menu changes nothing: " + top(p));

        // A menu without copy/edit items (a folder) keeps its layout.
        JPopupMenu folder = new JPopupMenu();
        folder.add(menu("Extract...", item("Extract", clicks)));
        folder.addSeparator();
        folder.add(item("New Folder", clicks));
        folder.add(item("Rename Folder", clicks));
        folder.addSeparator();
        folder.add(item("Zero", clicks));
        folder.add(item("Delete", clicks));
        ContextMenuOrganizer.organize(folder);
        check(top(folder).equals(List.of("Extract...", "-", "New Folder", "Rename Folder", "-", "Zero", "Delete")),
            "folder menu unchanged: " + top(folder));

        // Only one copy item visible: shown directly, no submenu.
        JPopupMenu one = new JPopupMenu();
        one.add(item("Copy GUID", clicks));
        one.addSeparator();
        one.add(item("Delete", clicks));
        ContextMenuOrganizer.organize(one);
        check(top(one).equals(List.of("Copy GUID", "-", "Delete")), "a single grouped item stays at the top level: " + top(one));

        // Hidden items: separator cleanup skips them, empty submenu hidden.
        JPopupMenu hidden = new JPopupMenu();
        hidden.add(item("View Model", clicks));
        hidden.addSeparator();
        JMenuItem invisible = item("Upload", clicks);
        invisible.setVisible(false);
        hidden.add(invisible);
        hidden.addSeparator();
        JMenu emptySub = menu("Export...", item("PNG", clicks));
        emptySub.getItem(0).setVisible(false);
        hidden.add(emptySub);
        JMenuItem lead = item("Delete", clicks);
        hidden.add(lead);
        hidden.addSeparator();
        ContextMenuOrganizer.cleanup(hidden);
        check(!emptySub.isVisible(), "submenu whose items are all hidden is hidden");
        check(top(hidden).equals(List.of("View Model", "-", "Delete")), "separators around hidden items tidied: " + top(hidden));
        check(tidy(hidden.getComponents()), "tidy after cleanup");

        JPopupMenu edges = new JPopupMenu();
        edges.addSeparator();
        edges.add(item("A", clicks));
        edges.addSeparator();
        edges.addSeparator();
        edges.add(item("B", clicks));
        edges.addSeparator();
        ContextMenuOrganizer.cleanup(edges);
        check(top(edges).equals(List.of("A", "-", "B")), "leading, doubled and trailing separators removed: " + top(edges));

        System.out.println(failures == 0 ? "CONTEXT MENU ORGANIZER TEST PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
