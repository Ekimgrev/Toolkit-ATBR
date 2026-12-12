package toolkit.functions;

import cwlib.singleton.ResourceSystem;
import cwlib.types.data.GUID;
import cwlib.types.swing.FileData;
import cwlib.types.swing.FileNode;
import cwlib.types.swing.FileModel;
import cwlib.types.swing.SearchParameters;
import cwlib.types.databases.FileEntry;
import cwlib.util.Nodes;
import toolkit.windows.Toolkit;

import javax.swing.*;
import javax.swing.tree.TreePath;
import java.util.Locale;

/** Edit &gt; Find by GUID (Ctrl+G): selects and reveals an entry in the loaded FileDBs / mods. */
public final class GuidSearch
{
    private GuidSearch() { }

    public static final String TITLE = "Find by GUID";
    private static String last = "";

    /**
     * Parses a GUID written as decimal (1022588), g-prefixed (g1022588), hex (0xF9A7C, or
     * hex digits with a letter in them) or the 7-bit encoded bytes it's stored as in resources
     * ("7bit: fc f4 3e": each byte carries 7 bits, low first, top bit set on all but the last).
     *
     * @return The GUID, or -1 if the text isn't one
     */
    public static long parse(String text)
    {
        if (text == null) return -1;
        String s = text.trim().toLowerCase(Locale.ROOT);
        try
        {
            if (s.startsWith("7bit:") || s.startsWith("varint:"))
                return sevenBit(s.substring(s.indexOf(':') + 1));
            if (s.matches("([0-9a-f]{2}\\s+)+[0-9a-f]{2}")) return sevenBit(s);
            if (s.startsWith("g")) s = s.substring(1).trim();
            if (s.startsWith("0x")) return positive(Long.parseLong(s.substring(2), 16));
            if (s.matches("\\d+")) return positive(Long.parseLong(s));
            if (s.matches("[0-9a-f]+") && s.matches(".*[a-f].*")) return positive(Long.parseLong(s, 16));
        }
        catch (NumberFormatException ignored) { }
        return -1;
    }

    private static long positive(long value) { return value > 0 && value <= 0xFFFFFFFFL ? value : -1; }

    private static long sevenBit(String hex)
    {
        String[] parts = hex.trim().split("[\\s,]+");
        long value = 0;
        int shift = 0;
        for (int i = 0; i < parts.length; i++)
        {
            int b = Integer.parseInt(parts[i], 16);
            if (b < 0 || b > 0xff || shift > 35) return -1;
            boolean last = i == parts.length - 1;
            if (((b & 0x80) != 0) == last) return -1; // continuation bits must be set on all but the last
            value |= (long) (b & 0x7f) << shift;
            shift += 7;
        }
        return positive(value);
    }

    /** The menu action: asks for a GUID, then finds it. */
    public static void prompt()
    {
        Object answer = JOptionPane.showInputDialog(Toolkit.INSTANCE,
            "GUID to find in the loaded FileDBs and mods\n(1022588, g1022588, 0xF9A7C, or 7bit: fc f4 3e):",
            TITLE, JOptionPane.QUESTION_MESSAGE, null, null, last);
        if (answer == null) return;
        last = answer.toString().trim();
        String message = find(last);
        if (message != null)
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, message, TITLE, JOptionPane.INFORMATION_MESSAGE);
    }

    /**
     * Selects and reveals the entry with this GUID, in the selected database first.
     *
     * @return Null if it was found, otherwise a message saying why not
     */
    public static String find(String text)
    {
        long guid = parse(text);
        if (guid < 0)
            return "\"" + text + "\" isn't a GUID. Use 1022588, g1022588, 0xF9A7C or 7bit: fc f4 3e.";
        String name = "g" + guid + " (0x" + Long.toHexString(guid).toUpperCase(Locale.ROOT) + ")";
        if (ResourceSystem.getDatabases().isEmpty())
            return "Nothing to search: load a FileDB (File > Load > Gamedata > FileDB (.MAP)) or a mod first. " +
                   "FARC archives alone have no GUIDs.";

        FileData selected = ResourceSystem.getSelectedDatabase();
        java.util.ArrayList<FileData> order = new java.util.ArrayList<>();
        if (selected != null) order.add(selected);
        for (FileData database : ResourceSystem.getDatabases()) if (database != selected) order.add(database);
        int searched = 0;
        for (FileData database : order)
        {
            FileEntry entry;
            try { entry = database.get(new GUID(guid)); }
            catch (UnsupportedOperationException ex) { continue; } // eg. profiles: no GUID rows
            searched++;
            if (entry == null) continue;
            reveal(database, entry);
            return null;
        }
        if (searched == 0) return "None of the open tabs can be searched by GUID (they have no GUID rows).";
        return "No entry with GUID " + name + " in the " + searched + " open FileDB/mod tab" +
               (searched == 1 ? "" : "s") + ".";
    }

    private static void reveal(FileData database, FileEntry entry)
    {
        revealNode(database, entry.getNode());
    }

    /** Switches to the database's tab and selects and scrolls to a node (clearing a search that hides it). */
    public static void revealNode(FileData database, FileNode node)
    {
        Toolkit toolkit = Toolkit.INSTANCE;
        int index = ResourceSystem.getDatabases().indexOf(database);
        if (index >= 0 && toolkit.fileDataTabs.getSelectedIndex() != index) toolkit.fileDataTabs.setSelectedIndex(index);

        JTree tree = database.getTree();
        if (node != null && !node.isVisible())
        {
            // A search filter hides it: clear the filter.
            database.setLastSearch("Search...");
            Nodes.filter((FileNode) tree.getModel().getRoot(), new SearchParameters(""));
            ((FileModel) tree.getModel()).reload();
            toolkit.search.setText("Search...");
        }
        if (node == null) return;
        TreePath path = new TreePath(node.getPath());
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
        ResourceSystem.refreshEditor(); // the inspector follows the selection
        tree.requestFocusInWindow();
    }
}
