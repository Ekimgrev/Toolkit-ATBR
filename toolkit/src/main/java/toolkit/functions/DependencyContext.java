package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.singleton.ResourceSystem;
import cwlib.types.data.ResourceInfo;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import cwlib.util.Resources;
import toolkit.windows.Toolkit;

import javax.swing.*;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;
import java.awt.Component;
import java.awt.event.ActionListener;
import java.util.Enumeration;
import java.util.List;

/**
 * Lets the Dependencies tab use the asset browser's right-click menu. The dependency tree's
 * nodes hold the same FileEntry objects as the asset browser, so the existing menu items and
 * callbacks (which act on ResourceSystem.getSelected()) work unchanged; this class only
 * <ul>
 *   <li>runs something after any menu action started from the Dependencies tab: the tab is
 *   rebuilt from the resource selected in the asset browser, and the dependency that was acted
 *   on is selected again;</li>
 *   <li>after a dependency is replaced in a mod, points every resource that referenced its old
 *   SHA1 (eg. a plan or material) at the new data, like Replace &gt; Model already did, since a
 *   reference to the old hash would keep loading the old data in game.</li>
 * </ul>
 */
public final class DependencyContext
{
    private static final String WRAPPED = "toolkit.dependencyContext.wrapped";

    /** Whether the menu being shown was opened on the Dependencies tab. */
    private static boolean fromDependencies;
    /** The dependency the menu was opened on. */
    private static FileEntry target;
    private static boolean updating;

    private DependencyContext() { }

    /**
     * Called each time the entry menu is built, with whether it's for the dependency tree.
     * Wraps every item once so the after-action hook runs.
     */
    public static void prepare(JPopupMenu menu, boolean isDependencyTree)
    {
        fromDependencies = isDependencyTree;
        FileNode node = ResourceSystem.getSelected();
        target = isDependencyTree && node != null ? node.getEntry() : null;
        for (Component component : menu.getComponents()) wrap(component);
    }

    private static void wrap(Component component)
    {
        if (component instanceof JMenu menu)
        {
            for (Component child : menu.getMenuComponents()) wrap(child);
            return;
        }
        if (!(component instanceof JMenuItem item)) return;
        if (item.getClientProperty(WRAPPED) != null) return;
        ActionListener[] listeners = item.getActionListeners();
        for (ActionListener listener : listeners) item.removeActionListener(listener);
        item.addActionListener(event ->
        {
            boolean dependencies = fromDependencies;
            try
            {
                // Swing notifies the most recently added listener first; keep that order.
                for (int i = listeners.length - 1; i >= 0; --i)
                    listeners[i].actionPerformed(event);
            }
            finally
            {
                if (dependencies) SwingUtilities.invokeLater(DependencyContext::refresh);
            }
        });
        item.putClientProperty(WRAPPED, Boolean.TRUE);
    }

    /** {@link ResourceSystem#TriggerEntryReplaced} hook. */
    public static void entryReplaced(FileEntry entry, SHA1 oldSHA1, ResourceType oldType)
    {
        // Any replace inside a mod (asset browser, Dependencies tab, External Edit re-import)
        // re-points the resources that referenced the old SHA1. Only the Dependencies tab used to
        // do this, so a texture replaced elsewhere stayed unused: materials kept the old hash.
        if (updating) return;
        if (!(entry.getSource() instanceof Mod mod)) return;
        SHA1 newSHA1 = entry.getSHA1();
        if (oldSHA1 == null || oldSHA1.equals(newSHA1)) return;
        ResourceType type = oldType;
        if (type == null || type == ResourceType.INVALID)
        {
            byte[] data = mod.extract(newSHA1);
            type = data == null ? ResourceType.INVALID : Resources.getResourceType(data);
        }
        if (type == null || type == ResourceType.INVALID) return;
        updating = true;
        try
        {
            // Hash references follow the new hash, or become GUID references if asked / set up so
            // (File > Settings > Replacing Resources).
            List<String> updated = GuidReferences.rewriteReferences(mod, entry, oldSHA1, newSHA1, type);
            for (String path : updated)
                ResourceSystem.println("Dependencies", "Updated reference to " + entry.getPath() + " in " + path);
        }
        finally { updating = false; }
    }

    /** Runs something that replaces resources without it counting as a replace by the user. */
    public static void quietly(Runnable action)
    {
        boolean before = updating;
        updating = true;
        try { action.run(); }
        finally { updating = before; }
    }

    /**
     * Rebuilds the Dependencies tab from the resource selected in the asset browser and
     * re-selects the dependency the menu was used on.
     */
    public static void refresh()
    {
        Toolkit toolkit = Toolkit.INSTANCE;
        if (toolkit == null || ResourceSystem.getSelectedDatabase() == null) return;
        JTree main = ResourceSystem.getSelectedDatabase().getTree();
        TreePath path = main == null ? null : main.getSelectionPath();
        FileNode parent = path == null ? null : (FileNode) path.getLastPathComponent();
        FileEntry entry = parent == null ? null : parent.getEntry();
        if (entry == null)
        {
            toolkit.dependencyTree.setModel(null);
            return;
        }
        ResourceInfo info = entry.getInfo();
        if (info == null)
        {
            byte[] data = ResourceSystem.extract(entry);
            if (data == null)
            {
                toolkit.dependencyTree.setModel(null);
                return;
            }
            info = new ResourceInfo(parent.getName(), data);
            entry.setInfo(info);
            ResourceSystem.addCache(parent);
        }
        TreeModel model = info.getModel();
        toolkit.dependencyTree.setModel(model);
        if (model != null && target != null)
        {
            FileNode found = find((FileNode) model.getRoot(), target);
            if (found != null)
            {
                TreePath selection = new TreePath(found.getPath());
                toolkit.dependencyTree.expandPath(selection.getParentPath());
                toolkit.dependencyTree.setSelectionPath(selection);
                toolkit.dependencyTree.scrollPathToVisible(selection);
            }
        }
        toolkit.updateWorkspace();
    }

    private static FileNode find(FileNode node, FileEntry entry)
    {
        if (node.getEntry() == entry) return node;
        Enumeration<?> children = node.children();
        while (children.hasMoreElements())
        {
            FileNode found = find((FileNode) children.nextElement(), entry);
            if (found != null) return found;
        }
        return null;
    }
}
