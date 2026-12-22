package toolkit.functions;

import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import java.awt.Component;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tidies the tree's right-click menu ({@code Toolkit.generateEntryContext2}) after it has been built for the
 * current selection. The menu builder adds its items as before; this moves some of them into submenus and
 * cleans up, without recreating any item, so every action, listener, tooltip and visibility rule stays as it was.
 * <ul>
 *   <li><b>Copy / Info</b>: Copy Hash (SHA1), Copy GUID, Convert References to GUID, Duplicate, Copy To...</li>
 *   <li><b>Edit</b>: Edit..., Change Revision..., Edit in External Editor, Edit Text..., Advanced Plan Editor..., Replace...,
 *   Dependencies...</li>
 * </ul>
 * Items that aren't listed (type-specific actions such as View Model or Preview as SDF..., Extract..., Export...,
 * New..., bookmarks, Zero, Delete) stay where they are at the top level. A group is placed where its first item
 * was. A group with one item shows that item directly; a group with no visible item is left out.
 * Separators are then tidied: none at the start or end, none doubled, and none next to a hidden item.
 */
public final class ContextMenuOrganizer
{
    public static final String COPY_GROUP = "Copy / Info";
    public static final String EDIT_GROUP = "Edit";

    private static final Set<String> COPY_ITEMS = new HashSet<>(Arrays.asList(
        "Copy Hash (SHA1)", "Copy GUID", "Convert References to GUID", "Duplicate", "Copy To...",
        "Check DLC Dependencies..."));
    private static final Set<String> EDIT_ITEMS = new HashSet<>(Arrays.asList(
        "Edit...", "Change Revision...", "Edit in External Editor", "Edit Text...", "Advanced Plan Editor...", "Replace...",
        "Dependencies..."));

    /** Groups built for the menu being organized, reused so wrapped listeners (Dependencies tab) survive. */
    private static final Map<String, JMenu> groups = new LinkedHashMap<>();

    private ContextMenuOrganizer() { }

    /** Regroups and tidies a freshly built entry context menu. */
    public static void organize(JPopupMenu menu)
    {
        if (menu == null) return;
        List<Component> items = new ArrayList<>(Arrays.asList(menu.getComponents()));
        menu.removeAll();

        List<Component> copy = new ArrayList<>(), edit = new ArrayList<>();
        for (Component c : items)
        {
            String group = groupOf(c);
            if (group == COPY_GROUP) copy.add(c);
            else if (group == EDIT_GROUP) edit.add(c);
        }

        boolean copyPlaced = false, editPlaced = false;
        for (Component c : items)
        {
            String group = groupOf(c);
            if (group == COPY_GROUP)
            {
                if (!copyPlaced) { addGroup(menu, COPY_GROUP, "Copy this entry's hash or GUID, duplicate it, or copy it to another database", copy); copyPlaced = true; }
            }
            else if (group == EDIT_GROUP)
            {
                if (!editPlaced) { addGroup(menu, EDIT_GROUP, "Change this entry's path, hash, GUID or revision, edit or replace its data, and manage its dependencies", edit); editPlaced = true; }
            }
            else menu.add(c);
        }
        cleanup(menu);
    }

    private static String groupOf(Component c)
    {
        if (!(c instanceof JMenuItem item) || c instanceof JSeparator) return null;
        String text = item.getText();
        if (text == null) return null;
        if (COPY_ITEMS.contains(text)) return COPY_GROUP;
        if (EDIT_ITEMS.contains(text)) return EDIT_GROUP;
        return null;
    }

    private static void addGroup(JPopupMenu menu, String name, String tooltip, List<Component> members)
    {
        List<Component> visible = new ArrayList<>();
        for (Component c : members) if (isShown(c)) visible.add(c);
        if (visible.isEmpty())
        {
            // Nothing to show: keep the (hidden) items in the menu so nothing is lost.
            for (Component c : members) menu.add(c);
            return;
        }
        if (visible.size() == 1 && members.size() == 1)
        {
            menu.add(members.get(0));
            return;
        }
        JMenu group = groups.get(name);
        if (group == null)
        {
            group = new JMenu(name);
            group.setName(name.equals(COPY_GROUP) ? "copyInfoGroup" : "editActionsGroup");
            group.setToolTipText(tooltip);
            groups.put(name, group);
        }
        group.removeAll();
        for (Component c : members) group.add(c);
        updateGroupVisibility(group);
        menu.add(group);
    }

    /** A component counts as shown unless it is hidden itself. */
    private static boolean isShown(Component c)
    {
        if (!c.isVisible()) return false;
        if (c instanceof JMenu m) return hasVisibleItem(m.getMenuComponents());
        return true;
    }

    private static boolean hasVisibleItem(Component[] components)
    {
        for (Component c : components)
            if (!(c instanceof JSeparator) && isShown(c)) return true;
        return false;
    }

    private static void updateGroupVisibility(JMenu menu)
    {
        for (Component c : menu.getMenuComponents())
            if (c instanceof JMenu sub) updateGroupVisibility(sub);
        menu.setVisible(hasVisibleItem(menu.getMenuComponents()));
    }

    /**
     * Hides submenus whose items are all hidden, then removes leading, trailing and doubled separators
     * (separators next to hidden components count as adjacent).
     */
    public static void cleanup(JComponent menu)
    {
        Component[] components = menu instanceof JMenu m ? m.getMenuComponents() : menu.getComponents();
        for (Component c : components)
            if (c instanceof JMenu sub) cleanup(sub);
        // A submenu with nothing visible in it is hidden (never show an empty submenu).
        if (menu instanceof JMenu self && self.getMenuComponentCount() > 0 && !hasVisibleItem(components))
            self.setVisible(false);

        List<Component> keep = new ArrayList<>();
        boolean pendingSeparator = false;
        boolean any = false;
        for (Component c : components)
        {
            if (c instanceof JSeparator)
            {
                if (any) pendingSeparator = true;
                continue;
            }
            if (!isShown(c))
            {
                keep.add(c);
                continue;
            }
            if (pendingSeparator)
            {
                keep.add(new JPopupMenu.Separator());
                pendingSeparator = false;
            }
            keep.add(c);
            any = true;
        }
        // Hidden trailing components are kept after the last visible item; they don't show.
        menu.removeAll();
        for (Component c : keep) menu.add(c);
    }
}
