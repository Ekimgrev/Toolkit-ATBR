package toolkit.windows.utilities;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import cwlib.enums.Part;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.Revision;
import cwlib.types.data.WrappedResource;
import cwlib.types.databases.FileEntry;
import cwlib.util.GsonUtils;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * "Advanced Plan Editor": every field of a resource (a plan, a mesh, a material...) in an expandable tree, so values can
 * be edited, list entries added or removed and optional parts added to a plan's objects without exporting the
 * resource as JSON and importing it again. The resource is shown the way Export > JSON writes it and saved the way
 * Replace > JSON rebuilds it, so what can be edited here is exactly what JSON can hold. Known parts and fields have
 * plain-English descriptions ({@link FieldDescriptions}) in tooltips, in the description panel and in the Add Part picker.
 */
public class FieldTreeDialog extends JDialog
{
    /** Receives the rebuilt resource; returns whether it was stored. */
    public interface Saver
    {
        boolean save(byte[] data) throws Exception;
    }

    /** How many items of a long list are shown at first (and are added by each "Show more"). */
    public static final int PAGE = 200;

    private static final String[] TYPES = { "Text", "Number", "True/False", "Empty (null)", "Object { }", "List [ ]" };

    /** What a tree row stands for. */
    static final class FieldNode
    {
        final String key;             // field name, "[3]" for list items, or "..." for the more row
        final String descKey;         // key used to look up a description ("costumePieces[]" for list items)
        final String parentKey;
        final int index;              // item index in a list, otherwise -1
        JsonElement value;
        final JsonElement container;  // the object or list that holds value (null for the root)
        boolean loaded;
        int shown = PAGE;
        final FieldNode listOwner;    // for the "more" row: the list it extends
        final int remaining;

        FieldNode(String key, String descKey, String parentKey, int index, JsonElement value, JsonElement container)
        {
            this.key = key;
            this.descKey = descKey;
            this.parentKey = parentKey;
            this.index = index;
            this.value = value;
            this.container = container;
            this.listOwner = null;
            this.remaining = 0;
        }

        FieldNode(FieldNode listOwner, int remaining)
        {
            this.key = "...";
            this.descKey = null;
            this.parentKey = null;
            this.index = -1;
            this.listOwner = listOwner;
            this.remaining = remaining;
            this.value = null;
            this.container = null;
        }

        boolean isMore() { return listOwner != null; }

        boolean isContainer() { return value != null && (value.isJsonObject() || value.isJsonArray()); }

        int size()
        {
            if (value == null) return 0;
            if (value.isJsonObject()) return value.getAsJsonObject().size();
            if (value.isJsonArray()) return value.getAsJsonArray().size();
            return 0;
        }

        String kind()
        {
            if (value == null) return "";
            if (value.isJsonObject()) return "Object";
            if (value.isJsonArray()) return "List";
            if (value.isJsonNull()) return "Empty (null)";
            JsonPrimitive p = value.getAsJsonPrimitive();
            return p.isBoolean() ? "True/False" : p.isNumber() ? "Number" : "Text";
        }

        @Override
        public String toString()
        {
            if (isMore()) return "... (" + remaining + " more item" + (remaining == 1 ? "" : "s") + ")";
            if (value == null) return key;
            if (value.isJsonObject()) return key + " {" + size() + " field" + (size() == 1 ? "" : "s") + "}";
            if (value.isJsonArray()) return key + " [" + size() + " item" + (size() == 1 ? "" : "s") + "]";
            if (value.isJsonNull()) return key + ": null";
            JsonPrimitive p = value.getAsJsonPrimitive();
            if (p.isString())
            {
                String s = p.getAsString().replace("\n", "\\n");
                if (s.length() > 90) s = s.substring(0, 90) + "...";
                return key + ": \"" + s + "\"";
            }
            return key + ": " + p.getAsString();
        }
    }

    private final Saver saver;
    private final Revision revision;
    private JsonElement root;
    private boolean modified;
    private boolean saved;

    private final DefaultMutableTreeNode rootNode;
    private final DefaultTreeModel model;
    private final JTree tree;

    private final JTextField searchField = new JTextField(24);
    private final JLabel searchStatus = new JLabel(" ");
    private final List<List<Object>> matches = new ArrayList<>();
    private int matchIndex = -1;

    private final JLabel descTitle = new JLabel(" ");
    private final JLabel descType = new JLabel(" ");
    private final JTextArea descText = new JTextArea(5, 30);

    private final JComboBox<String> typeBox = new JComboBox<>(new String[] { "Text", "Number", "True/False", "Empty (null)" });
    private final JTextField valueField = new JTextField(24);
    private final JCheckBox trueBox = new JCheckBox("true");
    private final JButton applyButton = new JButton("Apply");
    private final JButton addItemButton = new JButton("Add Item...");
    private final JButton removeItemButton = new JButton("Remove Selected Item");
    private final JButton clearListButton = new JButton("Clear List");
    private final JButton addFieldButton = new JButton("Add Field...");
    private final JButton removeFieldButton = new JButton("Remove Field");
    private final JButton addPartButton = new JButton("Add Part...");
    private final JButton moreButton = new JButton("Show More Items");
    private final JButton saveButton = new JButton("Save");
    private final JButton cancelButton = new JButton("Cancel");
    private final JLabel status = new JLabel(" ");

    /**
     * Opens the editor for an entry. Saving replaces the entry's data (so references to it are updated exactly as
     * in Replace > JSON).
     */
    public static void open(Window owner, FileEntry entry)
    {
        byte[] data = ResourceSystem.extract(entry);
        if (data == null)
        {
            JOptionPane.showMessageDialog(owner, "Could not read this resource.", "Advanced Plan Editor", JOptionPane.ERROR_MESSAGE);
            return;
        }
        FieldTreeDialog dialog;
        try
        {
            dialog = new FieldTreeDialog(owner, entry.getName(), data, bytes -> ResourceSystem.replace(entry, bytes));
        }
        catch (Throwable ex)
        {
            JOptionPane.showMessageDialog(owner, "This kind of resource can't be shown as fields (" + ex.getMessage() + ").",
                "Advanced Plan Editor", JOptionPane.ERROR_MESSAGE);
            return;
        }
        dialog.setVisible(true);
    }

    /**
     * @param data  the resource's file data (as stored in the database)
     * @param saver receives the rebuilt data when Save is pressed
     */
    public FieldTreeDialog(Window owner, String name, byte[] data, Saver saver)
    {
        super(owner, "Advanced Plan Editor — " + name, ModalityType.MODELESS);
        this.saver = saver;
        setName("fieldTreeDialog");

        WrappedResource wrapped = new WrappedResource(new SerializedResource(data));
        this.revision = wrapped.revision;
        this.root = JsonParser.parseString(new String(wrapped.toJSON(), StandardCharsets.UTF_8));

        this.rootNode = new DefaultMutableTreeNode(new FieldNode(name, null, null, -1, root, null));
        addPlaceholder(rootNode);
        this.model = new DefaultTreeModel(rootNode);
        this.tree = new JTree(model)
        {
            @Override
            public String getToolTipText(MouseEvent event)
            {
                TreePath path = getPathForLocation(event.getX(), event.getY());
                return path == null ? null : tooltipFor(path);
            }
        };
        tree.setName("fieldTree");
        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        ToolTipManager.sharedInstance().registerComponent(tree);
        tree.setCellRenderer(new DefaultTreeCellRenderer()
        {
            @Override
            public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean exp, boolean leaf, int row, boolean focus)
            {
                Component c = super.getTreeCellRendererComponent(t, value, sel, exp, leaf, row, focus);
                FieldNode node = nodeOf(value);
                Font base = t.getFont();
                if (node != null && node.isMore()) c.setFont(base.deriveFont(Font.ITALIC));
                else if (node != null && FieldDescriptions.partByKey(node.key) != null) c.setFont(base.deriveFont(Font.BOLD));
                else c.setFont(base);
                return c;
            }
        });
        tree.addTreeWillExpandListener(new TreeWillExpandListener()
        {
            @Override
            public void treeWillExpand(TreeExpansionEvent event)
            {
                load((DefaultMutableTreeNode) event.getPath().getLastPathComponent());
            }

            @Override
            public void treeWillCollapse(TreeExpansionEvent event) { }
        });
        tree.addTreeSelectionListener(e -> selectionChanged());

        buildLayout();
        wireActions();
        load(rootNode);
        tree.expandPath(new TreePath(rootNode.getPath()));
        tree.setSelectionPath(new TreePath(rootNode.getPath()));
        selectionChanged();

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter()
        {
            @Override
            public void windowClosing(WindowEvent e) { cancel(); }
        });
        setSize(1060, 700);
        setLocationRelativeTo(owner);
    }

    // ------------------------------------------------------------------ layout

    private void buildLayout()
    {
        JPanel searchBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        searchBar.add(new JLabel("Search:"));
        searchField.setName("fieldSearch");
        searchField.setToolTipText("Type part of a field name, a value or a part name (eg. region, costume, 256) to jump to it. Enter = next match");
        searchBar.add(searchField);
        JButton prev = new JButton("Previous");
        JButton next = new JButton("Next");
        JButton clear = new JButton("Clear");
        prev.setName("fieldSearchPrev");
        next.setName("fieldSearchNext");
        clear.setName("fieldSearchClear");
        prev.addActionListener(e -> step(-1));
        next.addActionListener(e -> step(1));
        clear.addActionListener(e -> { searchField.setText(""); search(""); });
        searchField.addActionListener(e -> step(1));
        searchField.getDocument().addDocumentListener(new DocumentListener()
        {
            public void insertUpdate(DocumentEvent e) { search(searchField.getText()); }
            public void removeUpdate(DocumentEvent e) { search(searchField.getText()); }
            public void changedUpdate(DocumentEvent e) { }
        });
        searchBar.add(prev);
        searchBar.add(next);
        searchBar.add(clear);
        searchStatus.setName("fieldSearchStatus");
        searchBar.add(searchStatus);

        descTitle.setName("fieldDescriptionTitle");
        descTitle.setFont(descTitle.getFont().deriveFont(Font.BOLD, 14f));
        descType.setName("fieldDescriptionType");
        descType.setForeground(Color.GRAY);
        descText.setName("fieldDescription");
        descText.setEditable(false);
        descText.setLineWrap(true);
        descText.setWrapStyleWord(true);
        descText.setOpaque(false);
        JPanel desc = new JPanel(new BorderLayout(4, 4));
        desc.setBorder(BorderFactory.createTitledBorder("What this is"));
        JPanel head = new JPanel(new GridLayout(2, 1));
        head.add(descTitle);
        head.add(descType);
        desc.add(head, BorderLayout.NORTH);
        desc.add(new JScrollPane(descText), BorderLayout.CENTER);

        typeBox.setName("fieldValueType");
        valueField.setName("fieldValue");
        trueBox.setName("fieldValueBool");
        applyButton.setName("fieldApply");
        applyButton.setToolTipText("Store the value shown here in the selected field");
        typeBox.setToolTipText("What kind of value the field holds. Change it to turn a number into text, switch a field off with Empty, and so on");
        JPanel value = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        value.setBorder(BorderFactory.createTitledBorder("Value"));
        value.add(typeBox);
        value.add(valueField);
        value.add(trueBox);
        value.add(applyButton);

        addItemButton.setName("fieldAddItem");
        removeItemButton.setName("fieldRemoveItem");
        clearListButton.setName("fieldClearList");
        addFieldButton.setName("fieldAddField");
        removeFieldButton.setName("fieldRemoveField");
        addPartButton.setName("fieldAddPart");
        moreButton.setName("fieldShowMore");
        addItemButton.setToolTipText("Add an entry (a number, text, True/False, an object or a list) to the selected list");
        removeItemButton.setToolTipText("Remove the selected entry from the list it is in");
        clearListButton.setToolTipText("Remove every entry of the selected list (eg. empty regionIDsToHide so a helmet no longer hides the head)");
        addFieldButton.setToolTipText("Add a new field to the selected object");
        removeFieldButton.setToolTipText("Remove the selected field from the object it is in");
        addPartButton.setToolTipText("Add an optional part (eg. costume, shape, emitter) to the selected object (Thing) of a plan or level, with a description of each");
        moreButton.setToolTipText("Show more of this long list");
        JPanel actions = new JPanel(new GridLayout(0, 2, 6, 6));
        actions.setBorder(BorderFactory.createTitledBorder("Lists, fields and parts"));
        actions.add(addItemButton);
        actions.add(removeItemButton);
        actions.add(clearListButton);
        actions.add(addFieldButton);
        actions.add(removeFieldButton);
        actions.add(addPartButton);
        actions.add(moreButton);

        JPanel editor = new JPanel();
        editor.setLayout(new BoxLayout(editor, BoxLayout.Y_AXIS));
        editor.add(value);
        editor.add(actions);

        JPanel right = new JPanel(new BorderLayout(6, 6));
        right.add(desc, BorderLayout.CENTER);
        right.add(editor, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(tree), right);
        split.setResizeWeight(0.55);
        split.setDividerLocation(560);

        saveButton.setName("fieldSave");
        cancelButton.setName("fieldCancel");
        saveButton.setToolTipText("Check the edited resource and store it, updating references like Replace > JSON does. An invalid value is reported and nothing is lost");
        cancelButton.setToolTipText("Close without saving");
        status.setName("fieldStatus");
        JPanel bottom = new JPanel(new BorderLayout());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        buttons.add(saveButton);
        buttons.add(cancelButton);
        bottom.add(status, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);
        bottom.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));

        JPanel content = new JPanel(new BorderLayout(4, 4));
        content.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        content.add(searchBar, BorderLayout.NORTH);
        content.add(split, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        setContentPane(content);
    }

    private void wireActions()
    {
        typeBox.addActionListener(e -> updateValueControls());
        applyButton.addActionListener(e -> applyEditorValue());
        valueField.addActionListener(e -> applyEditorValue());
        addItemButton.addActionListener(e -> promptAddItem());
        removeItemButton.addActionListener(e -> removeSelected());
        clearListButton.addActionListener(e -> clearSelectedList());
        addFieldButton.addActionListener(e -> promptAddField());
        removeFieldButton.addActionListener(e -> removeSelected());
        addPartButton.addActionListener(e -> promptAddPart());
        moreButton.addActionListener(e -> showMore());
        saveButton.addActionListener(e -> save());
        cancelButton.addActionListener(e -> cancel());
    }

    // ------------------------------------------------------------------ tree

    static FieldNode nodeOf(Object treeNode)
    {
        if (treeNode instanceof DefaultMutableTreeNode)
        {
            Object user = ((DefaultMutableTreeNode) treeNode).getUserObject();
            if (user instanceof FieldNode) return (FieldNode) user;
        }
        return null;
    }

    private static void addPlaceholder(DefaultMutableTreeNode node)
    {
        FieldNode field = nodeOf(node);
        if (field != null && field.size() > 0) node.add(new DefaultMutableTreeNode("..."));
    }

    /** Fills a node's children the first time it is opened (long lists only show the first {@link #PAGE}). */
    private void load(DefaultMutableTreeNode node)
    {
        FieldNode field = nodeOf(node);
        if (field == null || field.loaded || field.isMore() || !field.isContainer()) return;
        field.loaded = true;
        node.removeAllChildren();
        if (field.value.isJsonObject())
        {
            for (var entry : field.value.getAsJsonObject().entrySet())
            {
                FieldNode child = new FieldNode(entry.getKey(), entry.getKey(), field.key, -1, entry.getValue(), field.value);
                DefaultMutableTreeNode childNode = new DefaultMutableTreeNode(child);
                addPlaceholder(childNode);
                node.add(childNode);
            }
        }
        else
        {
            JsonArray array = field.value.getAsJsonArray();
            int count = Math.min(array.size(), field.shown);
            for (int i = 0; i < count; i++)
            {
                FieldNode child = new FieldNode("[" + i + "]", field.key + "[]", field.key, i, array.get(i), array);
                DefaultMutableTreeNode childNode = new DefaultMutableTreeNode(child);
                addPlaceholder(childNode);
                node.add(childNode);
            }
            if (array.size() > count) node.add(new DefaultMutableTreeNode(new FieldNode(field, array.size() - count)));
        }
        model.nodeStructureChanged(node);
    }

    /** Rebuilds a node's children after the JSON under it changed. */
    private void refresh(DefaultMutableTreeNode node)
    {
        FieldNode field = nodeOf(node);
        field.loaded = false;
        node.removeAllChildren();
        addPlaceholder(node);
        model.nodeStructureChanged(node);
        if (field.size() > 0) load(node);
        // The counts in the labels of this node and everything above it changed.
        for (DefaultMutableTreeNode n = node; n != null; n = (DefaultMutableTreeNode) n.getParent())
            model.nodeChanged(n);
        tree.expandPath(new TreePath(node.getPath()));
    }

    private DefaultMutableTreeNode selectedNode()
    {
        TreePath path = tree.getSelectionPath();
        return path == null ? null : (DefaultMutableTreeNode) path.getLastPathComponent();
    }

    private FieldNode selected()
    {
        return nodeOf(selectedNode());
    }

    /** The tooltip of a tree row: its plain-English description when known. */
    public String tooltipFor(TreePath path)
    {
        FieldNode node = nodeOf(path.getLastPathComponent());
        if (node == null) return null;
        if (node.isMore()) return "Select this row and press Show More Items to see the rest of the list";
        String text = describe(node);
        String[] part = FieldDescriptions.partByKey(node.key);
        String title = part != null ? part[0] + " (" + node.key + ")" : node.key;
        String body = text == null ? "No description yet. " + node.kind() + (node.isContainer() ? " with " + node.size() + " entries" : "") : text;
        return "<html><div style='width:340px'><b>" + escape(title) + "</b><br>" + escape(body) + "</div></html>";
    }

    private static String escape(String s)
    {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private String describe(FieldNode node)
    {
        if (node.descKey == null) return null;
        return FieldDescriptions.describe(node.parentKey, node.descKey, node.index);
    }

    private void selectionChanged()
    {
        FieldNode node = selected();
        if (node == null)
        {
            descTitle.setText(" ");
            descType.setText(" ");
            descText.setText("");
            updateButtons(null);
            return;
        }
        if (node.isMore())
        {
            descTitle.setText(node.toString());
            descType.setText("Long list: only the first " + PAGE + " items are loaded at a time");
            descText.setText("This list has more items than are shown. Press Show More Items to load the next " + PAGE + ".");
            updateButtons(node);
            return;
        }
        String[] part = FieldDescriptions.partByKey(node.key);
        descTitle.setText(part != null ? part[0] + "  (" + node.key + ")" : node.key);
        descType.setText(node.kind() + (node.isContainer() ? " - " + node.size() + (node.value.isJsonArray() ? " items" : " fields") : "") + "     Path: " + pathText(selectedNode()));
        String text = describe(node);
        descText.setText(text != null ? text : "No description for this field yet.");
        descText.setCaretPosition(0);

        if (node.value != null && node.value.isJsonPrimitive())
        {
            JsonPrimitive p = node.value.getAsJsonPrimitive();
            typeBox.setSelectedItem(p.isBoolean() ? "True/False" : p.isNumber() ? "Number" : "Text");
            valueField.setText(p.isBoolean() ? "" : p.getAsString());
            trueBox.setSelected(p.isBoolean() && p.getAsBoolean());
        }
        else if (node.value != null && node.value.isJsonNull())
        {
            typeBox.setSelectedItem("Empty (null)");
            valueField.setText("");
        }
        updateValueControls();
        updateButtons(node);
    }

    private void updateValueControls()
    {
        String type = (String) typeBox.getSelectedItem();
        valueField.setVisible("Text".equals(type) || "Number".equals(type));
        trueBox.setVisible("True/False".equals(type));
    }

    private void updateButtons(FieldNode node)
    {
        boolean primitive = node != null && !node.isMore() && node.value != null && !node.isContainer() && node.container != null;
        boolean isList = node != null && !node.isMore() && node.value != null && node.value.isJsonArray();
        boolean isObject = node != null && !node.isMore() && node.value != null && node.value.isJsonObject();
        typeBox.setEnabled(primitive);
        valueField.setEnabled(primitive);
        trueBox.setEnabled(primitive);
        applyButton.setEnabled(primitive);
        addItemButton.setEnabled(isList);
        clearListButton.setEnabled(isList && node.size() > 0);
        removeItemButton.setEnabled(node != null && !node.isMore() && node.container != null && node.container.isJsonArray());
        addFieldButton.setEnabled(isObject);
        removeFieldButton.setEnabled(node != null && !node.isMore() && node.container != null && node.container.isJsonObject());
        moreButton.setEnabled(node != null && node.isMore());
        DefaultMutableTreeNode thing = nearestThing(selectedNode());
        addPartButton.setEnabled(thing != null);
        addPartButton.setToolTipText(thing != null
            ? "Add an optional part (eg. costume, shape, emitter) to this object, with a description of each"
            : "Select an object (Thing) under \"things\" in a plan or level first, then add a part to it");
        updateValueControls();
    }

    private static String pathText(DefaultMutableTreeNode node)
    {
        StringBuilder sb = new StringBuilder();
        Object[] path = node.getUserObjectPath();
        for (int i = 1; i < path.length; i++)
        {
            FieldNode n = path[i] instanceof FieldNode ? (FieldNode) path[i] : null;
            if (n == null) continue;
            sb.append(i == 1 ? "" : n.key.startsWith("[") ? "" : ".").append(n.key);
        }
        return sb.length() == 0 ? "(top)" : sb.toString();
    }

    // ------------------------------------------------------------------ public API (also used by tests)

    public JTree getTree() { return tree; }

    public boolean isModified() { return modified; }

    public boolean isSaved() { return saved; }

    public String getDescriptionText() { return descText.getText(); }

    public String getDescriptionTitle() { return descTitle.getText(); }

    public String getStatusText() { return status.getText(); }

    /** The edited JSON as it would be saved. */
    public String toJsonText() { return new GsonBuilder().serializeNulls().serializeSpecialFloatingPointValues().create().toJson(root); }

    /**
     * Opens and selects the node reached by a path of field names / list positions (eg. "resource", "regionIDsToHide",
     * or "resource", "things", "0", "PCostume"). Returns whether it was found.
     */
    public boolean selectPath(String... keys)
    {
        DefaultMutableTreeNode node = rootNode;
        for (String key : keys)
        {
            load(node);
            DefaultMutableTreeNode found = null;
            for (Enumeration<?> e = node.children(); e.hasMoreElements(); )
            {
                DefaultMutableTreeNode child = (DefaultMutableTreeNode) e.nextElement();
                FieldNode f = nodeOf(child);
                if (f != null && !f.isMore() && (f.key.equals(key) || f.key.equals("[" + key + "]")))
                {
                    found = child;
                    break;
                }
            }
            if (found == null) return false;
            node = found;
        }
        TreePath path = new TreePath(node.getPath());
        tree.expandPath(path);
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
        return true;
    }

    /** Looks for a field name, value or part name; selects the first match. Returns how many were found. */
    public int search(String query)
    {
        matches.clear();
        matchIndex = -1;
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (!q.isEmpty())
            collect(root, new ArrayList<>(), q, null);
        if (matches.isEmpty())
            searchStatus.setText(q.isEmpty() ? " " : "No matches");
        else
            step(1);
        return matches.size();
    }

    private void collect(JsonElement element, List<Object> path, String q, String key)
    {
        if (matches.size() >= 1000) return;
        if (key != null && matchesKey(key, q)) matches.add(new ArrayList<>(path));
        else if (element.isJsonPrimitive() && element.getAsString().toLowerCase(Locale.ROOT).contains(q)) matches.add(new ArrayList<>(path));
        if (element.isJsonObject())
        {
            for (var entry : element.getAsJsonObject().entrySet())
            {
                path.add(entry.getKey());
                collect(entry.getValue(), path, q, entry.getKey());
                path.remove(path.size() - 1);
            }
        }
        else if (element.isJsonArray())
        {
            JsonArray array = element.getAsJsonArray();
            for (int i = 0; i < Math.min(array.size(), PAGE); i++)
            {
                path.add(i);
                collect(array.get(i), path, q, null);
                path.remove(path.size() - 1);
            }
        }
    }

    private static boolean matchesKey(String key, String q)
    {
        if (key.toLowerCase(Locale.ROOT).contains(q)) return true;
        String[] part = FieldDescriptions.partByKey(key);
        return part != null && part[0].toLowerCase(Locale.ROOT).contains(q);
    }

    public int getMatchCount() { return matches.size(); }

    /** The path of the currently selected search match, as text. */
    public String selectedPathText()
    {
        DefaultMutableTreeNode n = selectedNode();
        return n == null ? "" : pathText(n);
    }

    private void step(int direction)
    {
        if (matches.isEmpty()) return;
        matchIndex = (matchIndex + direction + matches.size()) % matches.size();
        List<Object> path = matches.get(matchIndex);
        String[] keys = new String[path.size()];
        for (int i = 0; i < keys.length; i++) keys[i] = String.valueOf(path.get(i));
        selectPath(keys);
        searchStatus.setText((matchIndex + 1) + " of " + matches.size() + (matches.size() >= 1000 ? "+" : ""));
    }

    // ------------------------------------------------------------------ editing

    private void markModified()
    {
        modified = true;
        status.setForeground(Color.DARK_GRAY);
        status.setText("Edited - press Save to keep the changes");
    }

    private void error(String text)
    {
        status.setForeground(new Color(0xB00020));
        status.setText(text);
    }

    private static JsonElement parseValue(String type, String text, boolean bool)
    {
        switch (type)
        {
            case "Text": return new JsonPrimitive(text);
            case "True/False": return new JsonPrimitive(bool);
            case "Empty (null)": return JsonNull.INSTANCE;
            case "Object { }": return new JsonObject();
            case "List [ ]": return new JsonArray();
            default:
            {
                String t = text.trim();
                if (t.isEmpty()) throw new NumberFormatException("Type a number");
                if (t.matches("[-+]?\\d+"))
                {
                    BigInteger big = new BigInteger(t.startsWith("+") ? t.substring(1) : t);
                    if (big.bitLength() < 64) return new JsonPrimitive(big.longValue());
                    return new JsonPrimitive(big);
                }
                double d = Double.parseDouble(t);
                if (Double.isNaN(d) || Double.isInfinite(d)) return new JsonPrimitive(d);
                return new JsonPrimitive(new BigDecimal(t).doubleValue());
            }
        }
    }

    private void applyEditorValue()
    {
        applyValue((String) typeBox.getSelectedItem(), valueField.getText(), trueBox.isSelected());
    }

    /** Stores a value in the selected field. Returns false (and says why) if the value is not valid. */
    public boolean applyValue(String type, String text, boolean bool)
    {
        DefaultMutableTreeNode treeNode = selectedNode();
        FieldNode node = nodeOf(treeNode);
        if (node == null || node.isMore() || node.container == null || node.isContainer()) return false;
        JsonElement value;
        try { value = parseValue(type, text, bool); }
        catch (NumberFormatException ex)
        {
            error("\"" + text + "\" is not a valid number");
            return false;
        }
        replaceValue(treeNode, node, value);
        return true;
    }

    private void replaceValue(DefaultMutableTreeNode treeNode, FieldNode node, JsonElement value)
    {
        if (node.container.isJsonObject()) node.container.getAsJsonObject().add(node.key, value);
        else node.container.getAsJsonArray().set(node.index, value);
        node.value = value;
        markModified();
        model.nodeChanged(treeNode);
        selectionChanged();
    }

    /** Sets the selected field to a whole-number/decimal/text/boolean written the way a user would type it. */
    public boolean setSelectedValue(String text)
    {
        FieldNode node = selected();
        if (node == null || node.value == null || !node.value.isJsonPrimitive()) return false;
        JsonPrimitive p = node.value.getAsJsonPrimitive();
        return applyValue(p.isBoolean() ? "True/False" : p.isNumber() ? "Number" : "Text", text, p.isBoolean() && Boolean.parseBoolean(text));
    }

    /** Empties the selected list. */
    public boolean clearSelectedList()
    {
        DefaultMutableTreeNode treeNode = selectedNode();
        FieldNode node = nodeOf(treeNode);
        if (node == null || node.value == null || !node.value.isJsonArray()) return false;
        JsonArray array = node.value.getAsJsonArray();
        while (array.size() > 0) array.remove(array.size() - 1);
        node.shown = PAGE;
        markModified();
        refresh(treeNode);
        selectionChanged();
        return true;
    }

    /** Adds an entry to the selected list. */
    public boolean addItem(JsonElement item)
    {
        DefaultMutableTreeNode treeNode = selectedNode();
        FieldNode node = nodeOf(treeNode);
        if (node == null || node.value == null || !node.value.isJsonArray()) return false;
        JsonArray array = node.value.getAsJsonArray();
        array.add(item);
        node.shown = Math.max(node.shown, array.size());
        markModified();
        refresh(treeNode);
        selectChild(treeNode, array.size() - 1);
        return true;
    }

    /** Adds a field to the selected object (replacing a field of the same name). */
    public boolean addField(String name, JsonElement value)
    {
        DefaultMutableTreeNode treeNode = selectedNode();
        FieldNode node = nodeOf(treeNode);
        if (node == null || node.value == null || !node.value.isJsonObject() || name == null || name.isBlank()) return false;
        node.value.getAsJsonObject().add(name.trim(), value);
        markModified();
        refresh(treeNode);
        selectPathBelow(treeNode, name.trim());
        return true;
    }

    private void selectChild(DefaultMutableTreeNode parent, int index)
    {
        if (index < parent.getChildCount())
        {
            TreePath path = new TreePath(((DefaultMutableTreeNode) parent.getChildAt(index)).getPath());
            tree.setSelectionPath(path);
            tree.scrollPathToVisible(path);
        }
    }

    private void selectPathBelow(DefaultMutableTreeNode parent, String key)
    {
        for (Enumeration<?> e = parent.children(); e.hasMoreElements(); )
        {
            DefaultMutableTreeNode child = (DefaultMutableTreeNode) e.nextElement();
            FieldNode f = nodeOf(child);
            if (f != null && key.equals(f.key))
            {
                TreePath path = new TreePath(child.getPath());
                tree.setSelectionPath(path);
                tree.scrollPathToVisible(path);
                return;
            }
        }
    }

    /** Removes the selected list item or object field. */
    public boolean removeSelected()
    {
        DefaultMutableTreeNode treeNode = selectedNode();
        FieldNode node = nodeOf(treeNode);
        if (node == null || node.isMore() || node.container == null) return false;
        DefaultMutableTreeNode parent = (DefaultMutableTreeNode) treeNode.getParent();
        if (node.container.isJsonObject()) node.container.getAsJsonObject().remove(node.key);
        else node.container.getAsJsonArray().remove(node.index);
        markModified();
        refresh(parent);
        tree.setSelectionPath(new TreePath(parent.getPath()));
        return true;
    }

    /** Loads the next page of a long list (the selected "... more items" row). */
    public void showMore()
    {
        FieldNode more = selected();
        if (more == null || !more.isMore()) return;
        DefaultMutableTreeNode moreNode = selectedNode();
        DefaultMutableTreeNode parent = (DefaultMutableTreeNode) moreNode.getParent();
        FieldNode owner = nodeOf(parent);
        owner.shown += PAGE;
        owner.loaded = false;
        load(parent);
        tree.expandPath(new TreePath(parent.getPath()));
        tree.setSelectionPath(new TreePath(parent.getPath()));
    }

    private void promptAddItem()
    {
        JComboBox<String> type = new JComboBox<>(TYPES);
        JTextField value = new JTextField(20);
        JCheckBox bool = new JCheckBox("true");
        JPanel panel = new JPanel(new GridLayout(0, 1, 4, 4));
        panel.add(new JLabel("Kind of item:"));
        panel.add(type);
        panel.add(new JLabel("Value (for Text and Number):"));
        panel.add(value);
        panel.add(bool);
        if (JOptionPane.showConfirmDialog(this, panel, "Add Item", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try { addItem(parseValue((String) type.getSelectedItem(), value.getText(), bool.isSelected())); }
        catch (NumberFormatException ex) { error("\"" + value.getText() + "\" is not a valid number"); }
    }

    private void promptAddField()
    {
        JTextField name = new JTextField(20);
        JComboBox<String> type = new JComboBox<>(TYPES);
        JTextField value = new JTextField(20);
        JCheckBox bool = new JCheckBox("true");
        JPanel panel = new JPanel(new GridLayout(0, 1, 4, 4));
        panel.add(new JLabel("Field name:"));
        panel.add(name);
        panel.add(new JLabel("Kind of value:"));
        panel.add(type);
        panel.add(new JLabel("Value (for Text and Number):"));
        panel.add(value);
        panel.add(bool);
        if (JOptionPane.showConfirmDialog(this, panel, "Add Field", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try { addField(name.getText(), parseValue((String) type.getSelectedItem(), value.getText(), bool.isSelected())); }
        catch (NumberFormatException ex) { error("\"" + value.getText() + "\" is not a valid number"); }
    }

    // ------------------------------------------------------------------ parts

    /** The object (Thing) the selection is in or on: the nearest ancestor-or-self that has a UID. */
    private DefaultMutableTreeNode nearestThing(DefaultMutableTreeNode node)
    {
        for (; node != null; node = (DefaultMutableTreeNode) node.getParent())
        {
            FieldNode f = nodeOf(node);
            if (f != null && !f.isMore() && f.value != null && f.value.isJsonObject() && f.value.getAsJsonObject().has("UID")
                && !FieldDescriptions.isPartKey(f.key))
                return node;
        }
        return null;
    }

    /** The parts a Thing could still get: every part this revision supports that it does not have yet. */
    public List<Part> addableParts(JsonObject thing)
    {
        List<Part> list = new ArrayList<>();
        Set<String> present = new HashSet<>(thing.keySet());
        int version = revision.getVersion();
        for (Part part : Part.values())
            if (part.getSerializable() != null && FieldDescriptions.part(part) != null
                && !present.contains(part.getNameForReflection()) && version >= part.getVersion())
                list.add(part);
        return list;
    }

    private void promptAddPart()
    {
        DefaultMutableTreeNode thingNode = nearestThing(selectedNode());
        if (thingNode == null) return;
        JsonObject thing = nodeOf(thingNode).value.getAsJsonObject();
        Part part = PartPicker.choose(this, addableParts(thing));
        if (part != null) addPart(part.getNameForReflection());
    }

    /** Adds a part (by its JSON key, eg. PCostume) with default values to the object the selection is in. */
    public boolean addPart(String key)
    {
        DefaultMutableTreeNode thingNode = nearestThing(selectedNode());
        if (thingNode == null) return false;
        JsonObject thing = nodeOf(thingNode).value.getAsJsonObject();
        for (Part part : Part.values())
        {
            if (part.getSerializable() == null || !part.getNameForReflection().equals(key) || thing.has(key)) continue;
            thing.add(key, defaultPart(part, revision));
            markModified();
            refresh(thingNode);
            selectPathBelow(thingNode, key);
            return true;
        }
        return false;
    }

    /** A freshly constructed part, written the way JSON export writes it. */
    public static JsonElement defaultPart(Part part, Revision revision)
    {
        try
        {
            Constructor<?> constructor = part.getSerializable().getDeclaredConstructor();
            constructor.setAccessible(true);
            Object instance = constructor.newInstance();
            return JsonParser.parseString(GsonUtils.toJSON(instance, revision));
        }
        catch (Throwable ex)
        {
            return new JsonObject();
        }
    }

    // ------------------------------------------------------------------ save / cancel

    /** Rebuilds the resource from the edited fields. Throws if the cwlib can't make a resource of them. */
    public byte[] build() throws Exception
    {
        WrappedResource wrapped = GsonUtils.fromJSON(toJsonText(), WrappedResource.class);
        byte[] data = wrapped.build();
        new SerializedResource(data); // makes sure it reads back
        return data;
    }

    /** Checks and stores the edited resource. Returns whether it was stored (an invalid edit is reported and kept). */
    public boolean save()
    {
        byte[] data;
        try
        {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            data = build();
        }
        catch (Throwable ex)
        {
            String why = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            error("Not saved: this value can't be written (" + why + ")");
            if (isShowing())
                JOptionPane.showMessageDialog(this, "The resource could not be rebuilt from these fields, so nothing was saved.\n"
                                                    + "Your edits are still here: fix the value and try again.\n\n" + why,
                    "Can't save", JOptionPane.ERROR_MESSAGE);
            return false;
        }
        finally { setCursor(Cursor.getDefaultCursor()); }

        try
        {
            if (saver == null || !saver.save(data))
            {
                error("Not saved: the entry could not be replaced");
                return false;
            }
        }
        catch (Throwable ex)
        {
            error("Not saved: " + ex.getMessage());
            return false;
        }
        saved = true;
        modified = false;
        dispose();
        return true;
    }

    private void cancel()
    {
        if (modified && isShowing()
            && JOptionPane.showConfirmDialog(this, "Close without saving your changes?", "Advanced Plan Editor", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION)
            return;
        dispose();
    }

    /** Closes without asking (for tests). */
    public void discard() { modified = false; dispose(); }
}
