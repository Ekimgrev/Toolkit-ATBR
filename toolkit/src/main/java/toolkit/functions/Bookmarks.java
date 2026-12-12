package toolkit.functions;

import configurations.Bookmark;
import configurations.Config;
import cwlib.singleton.ResourceSystem;
import cwlib.types.swing.FileData;
import cwlib.types.swing.FileModel;
import cwlib.types.swing.FileNode;
import cwlib.types.swing.SearchParameters;
import cwlib.util.Nodes;
import toolkit.windows.Toolkit;

import javax.swing.*;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Bookmarks for any file or folder in a database/mod/archive tree: right-click &gt; Add Bookmark, the
 * Bookmarks menu to jump back, and Manage Bookmarks to rename, jump to or remove them. Saved in config.json.
 */
public final class Bookmarks
{
    private Bookmarks() { }

    public static final String TITLE = "Bookmarks";
    public static final String NONE_TEXT = "(No bookmarks yet)";

    private static JMenu menu;
    private static JMenuItem bookmarkSelection;

    public static List<Bookmark> all()
    {
        if (Config.instance.bookmarks == null) Config.instance.bookmarks = new ArrayList<>();
        return Config.instance.bookmarks;
    }

    // ------------------------------------------------------------------------------- nodes

    /** The path of a node in its tree, with / between folders (the root isn't part of it). */
    public static String pathOf(FileNode node)
    {
        StringBuilder path = new StringBuilder();
        for (TreeNode part : node.getPath())
        {
            if (part == node.getRoot()) continue;
            if (path.length() != 0) path.append('/');
            path.append(((FileNode) part).getName());
        }
        return path.toString();
    }

    public static boolean isFolder(FileNode node)
    {
        return node.getEntry() == null;
    }

    private static String sourceOf(FileNode node)
    {
        FileData source = node.getSource();
        return source == null || source.getFile() == null ? "" : source.getFile().getAbsolutePath();
    }

    public static Bookmark find(FileNode node)
    {
        if (node == null || node.getParent() == null) return null;
        String path = pathOf(node);
        String source = sourceOf(node);
        for (Bookmark b : all()) if (b.matches(path, source)) return b;
        return null;
    }

    public static boolean isBookmarked(FileNode node)
    {
        return find(node) != null;
    }

    /** Adds a bookmark for a file or folder node. Returns it (the existing one if it was already bookmarked). */
    public static Bookmark add(FileNode node)
    {
        if (node == null || node.getParent() == null) return null;
        Bookmark existing = find(node);
        if (existing != null) return existing;
        Bookmark bookmark = new Bookmark(node.getName(), pathOf(node), isFolder(node), sourceOf(node));
        all().add(bookmark);
        changed();
        return bookmark;
    }

    public static void remove(Bookmark bookmark)
    {
        all().remove(bookmark);
        changed();
    }

    public static void rename(Bookmark bookmark, String name)
    {
        if (name == null || name.trim().isEmpty()) return;
        bookmark.name = name.trim();
        changed();
    }

    public static void clear()
    {
        all().clear();
        changed();
    }

    private static void changed()
    {
        Config.save();
        rebuildMenu();
    }

    // ------------------------------------------------------------------------------ jumping

    /**
     * Selects and reveals a bookmarked file or folder in the open tabs: the tab it was bookmarked in first,
     * then the selected tab, then the others.
     *
     * @return Null if it was found, otherwise a message saying why not
     */
    public static String jump(Bookmark bookmark)
    {
        ArrayList<FileData> order = new ArrayList<>();
        for (FileData database : ResourceSystem.getDatabases())
            if (database.getFile() != null && database.getFile().getAbsolutePath().equals(bookmark.source)) order.add(database);
        FileData selected = ResourceSystem.getSelectedDatabase();
        if (selected != null && !order.contains(selected)) order.add(selected);
        for (FileData database : ResourceSystem.getDatabases()) if (!order.contains(database)) order.add(database);
        for (FileData database : order)
        {
            FileNode node = locate(database, bookmark.path);
            if (node == null) continue;
            GuidSearch.revealNode(database, node);
            return null;
        }
        String where = bookmark.source.isEmpty() ? "" : " (bookmarked in " + new File(bookmark.source).getName() + ")";
        if (ResourceSystem.getDatabases().isEmpty())
            return "Open the FileDB or mod that holds " + bookmark.path + where + " first.";
        return bookmark.path + " wasn't found in the open FileDBs and mods" + where + ". Open the one that holds it, then try again.";
    }

    /** Walks a tree by path, or null. */
    public static FileNode locate(FileData database, String path)
    {
        FileNode node = database.getRoot();
        for (String part : path.split("/"))
        {
            if (part.isEmpty()) continue;
            FileNode next = null;
            for (int i = 0; i < node.getChildCount(); i++)
            {
                FileNode child = (FileNode) node.getChildAt(i);
                if (part.equals(child.getName())) { next = child; break; }
            }
            if (next == null) return null;
            node = next;
        }
        return node == database.getRoot() ? null : node;
    }

    /** Jump from the UI: shows a friendly message when the path isn't in an open tab. */
    public static void jumpWithMessage(Bookmark bookmark)
    {
        String message = jump(bookmark);
        if (message != null) JOptionPane.showMessageDialog(Toolkit.INSTANCE, message, TITLE, JOptionPane.INFORMATION_MESSAGE);
    }

    // ------------------------------------------------------------------------------ menus

    /** The right-click item for a node: Add Bookmark, or Remove Bookmark if it's already bookmarked. */
    public static JMenuItem contextItem(FileNode node)
    {
        Bookmark existing = find(node);
        JMenuItem item = new JMenuItem(existing == null ? "Add Bookmark" : "Remove Bookmark");
        item.setName("bookmarkContext");
        item.setToolTipText(existing == null
            ? "Bookmark this " + (isFolder(node) ? "folder" : "file") + " so you can jump back to it from the Bookmarks menu"
            : "Take this " + (isFolder(node) ? "folder" : "file") + " out of the Bookmarks menu");
        item.addActionListener(e -> { if (existing == null) add(node); else remove(existing); });
        return item;
    }

    /** Builds the top-level Bookmarks menu. */
    public static JMenu createMenu()
    {
        menu = new JMenu(TITLE);
        menu.setName("bookmarksMenu");
        menu.setMnemonic('B');
        menu.addMenuListener(new MenuListener()
        {
            public void menuSelected(MenuEvent e) { refreshSelectionItem(); }
            public void menuDeselected(MenuEvent e) { }
            public void menuCanceled(MenuEvent e) { }
        });
        rebuildMenu();
        return menu;
    }

    private static void refreshSelectionItem()
    {
        if (bookmarkSelection == null) return;
        FileNode selected = ResourceSystem.getSelected();
        boolean ok = selected != null && selected.getParent() != null;
        bookmarkSelection.setEnabled(ok && !isBookmarked(selected));
        bookmarkSelection.setToolTipText(!ok ? "Select a file or folder in a tree first"
            : isBookmarked(selected) ? "Already bookmarked" : "Bookmark the file or folder that's selected in the tree");
    }

    public static void rebuildMenu()
    {
        if (menu == null) return;
        menu.removeAll();
        bookmarkSelection = new JMenuItem("Bookmark Current Selection");
        bookmarkSelection.setName("bookmarkSelection");
        bookmarkSelection.addActionListener(e ->
        {
            FileNode selected = ResourceSystem.getSelected();
            if (selected != null) add(selected);
        });
        menu.add(bookmarkSelection);
        JMenuItem manage = new JMenuItem("Manage Bookmarks...");
        manage.setName("manageBookmarks");
        manage.setToolTipText("Rename, jump to or remove your bookmarks");
        manage.addActionListener(e -> showManager());
        menu.add(manage);
        menu.addSeparator();
        if (all().isEmpty())
        {
            JMenuItem none = new JMenuItem(NONE_TEXT);
            none.setEnabled(false);
            menu.add(none);
        }
        for (Bookmark bookmark : all())
        {
            JMenuItem item = new JMenuItem(bookmark.name);
            item.setIcon(UIManager.getIcon(bookmark.isFolder ? "FileView.directoryIcon" : "FileView.fileIcon"));
            item.setToolTipText(describe(bookmark));
            item.addActionListener(e -> jumpWithMessage(bookmark));
            menu.add(item);
        }
        refreshSelectionItem();
    }

    public static String describe(Bookmark bookmark)
    {
        return bookmark.path + (bookmark.source.isEmpty() ? "" : "  [" + new File(bookmark.source).getName() + "]");
    }

    // --------------------------------------------------------------------------- manager

    public static JDialog showManager()
    {
        JDialog dialog = new JDialog(Toolkit.INSTANCE, "Manage Bookmarks", false);
        dialog.setName("manageBookmarksDialog");
        DefaultListModel<Bookmark> model = new DefaultListModel<>();
        all().forEach(model::addElement);
        JList<Bookmark> list = new JList<>(model);
        list.setName("bookmarkList");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer()
        {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus)
            {
                super.getListCellRendererComponent(l, value, index, selected, focus);
                Bookmark b = (Bookmark) value;
                setText(b.name + "    \u2014 " + describe(b));
                setIcon(UIManager.getIcon(b.isFolder ? "FileView.directoryIcon" : "FileView.fileIcon"));
                return this;
            }
        });

        JButton go = new JButton("Go To");
        go.setName("bookmarkGoTo");
        JButton rename = new JButton("Rename...");
        rename.setName("bookmarkRename");
        JButton remove = new JButton("Remove");
        remove.setName("bookmarkRemove");
        JButton clear = new JButton("Clear All");
        clear.setName("bookmarkClear");
        JButton close = new JButton("Close");
        close.setName("bookmarkClose");
        Runnable refresh = () ->
        {
            model.clear();
            all().forEach(model::addElement);
            boolean any = !all().isEmpty();
            clear.setEnabled(any);
            boolean one = list.getSelectedValue() != null;
            go.setEnabled(one);
            rename.setEnabled(one);
            remove.setEnabled(one);
        };
        list.addListSelectionListener(e ->
        {
            boolean one = list.getSelectedValue() != null;
            go.setEnabled(one);
            rename.setEnabled(one);
            remove.setEnabled(one);
        });
        go.addActionListener(e -> { Bookmark b = list.getSelectedValue(); if (b != null) jumpWithMessage(b); });
        list.addMouseListener(new java.awt.event.MouseAdapter()
        {
            public void mouseClicked(java.awt.event.MouseEvent e)
            {
                if (e.getClickCount() == 2 && list.getSelectedValue() != null) jumpWithMessage(list.getSelectedValue());
            }
        });
        rename.addActionListener(e ->
        {
            Bookmark b = list.getSelectedValue();
            if (b == null) return;
            Object name = JOptionPane.showInputDialog(dialog, "Name for this bookmark:", "Rename Bookmark",
                JOptionPane.QUESTION_MESSAGE, null, null, b.name);
            if (name == null) return;
            rename(b, name.toString());
            refresh.run();
        });
        remove.addActionListener(e ->
        {
            Bookmark b = list.getSelectedValue();
            if (b == null) return;
            remove(b);
            refresh.run();
        });
        clear.addActionListener(e ->
        {
            if (JOptionPane.showConfirmDialog(dialog, "Remove all " + all().size() + " bookmarks?", "Clear Bookmarks",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
            clear();
            refresh.run();
        });
        close.addActionListener(e -> dialog.dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        for (JButton b : new JButton[] { go, rename, remove, clear, close }) buttons.add(b);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(560, 260));
        JLabel hint = new JLabel("Double-click a bookmark to jump to it. Bookmark files and folders by right-clicking them.");
        hint.setBorder(BorderFactory.createEmptyBorder(8, 10, 4, 10));
        dialog.add(hint, BorderLayout.NORTH);
        dialog.add(scroll, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        refresh.run();
        dialog.pack();
        dialog.setLocationRelativeTo(Toolkit.INSTANCE);
        dialog.setVisible(true);
        return dialog;
    }
}
