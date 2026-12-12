package toolkit.windows.utilities;

import cwlib.enums.Part;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The Add Part list: every part that can be added, with a plain-English explanation of each and a search box. */
public final class PartPicker extends JDialog
{
    private final List<Part> all;
    private final DefaultListModel<Part> listModel = new DefaultListModel<>();
    private final JList<Part> list = new JList<>(listModel);
    private final JTextField search = new JTextField(24);
    private final JTextArea description = new JTextArea(6, 36);
    private Part chosen;

    private PartPicker(Component owner, List<Part> parts)
    {
        super(SwingUtilities.getWindowAncestor(owner), "Add Part", ModalityType.APPLICATION_MODAL);
        this.all = parts;
        setName("partPicker");

        search.setName("partSearch");
        search.setToolTipText("Search by part name or by what it does (eg. light, camera, music, costume)");
        list.setName("partList");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer()
        {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus)
            {
                Part part = (Part) value;
                String[] info = FieldDescriptions.part(part);
                super.getListCellRendererComponent(l, part.getNameForReflection() + "  -  " + info[0], index, sel, focus);
                setToolTipText("<html><div style='width:320px'>" + info[1].replace("&", "&amp;").replace("<", "&lt;") + "</div></html>");
                return this;
            }
        });
        description.setName("partDescription");
        description.setEditable(false);
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        list.addListSelectionListener(e ->
        {
            Part part = list.getSelectedValue();
            description.setText(part == null ? "" : FieldDescriptions.part(part)[0] + " (" + part.getNameForReflection() + ")\n\n" + FieldDescriptions.part(part)[1]);
            description.setCaretPosition(0);
        });
        list.addMouseListener(new java.awt.event.MouseAdapter()
        {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e)
            {
                if (e.getClickCount() == 2) accept();
            }
        });
        search.getDocument().addDocumentListener(new DocumentListener()
        {
            public void insertUpdate(DocumentEvent e) { filter(); }
            public void removeUpdate(DocumentEvent e) { filter(); }
            public void changedUpdate(DocumentEvent e) { }
        });

        JButton add = new JButton("Add Part");
        add.setName("partAdd");
        add.setToolTipText("Add the selected part with default values to the object");
        JButton cancel = new JButton("Cancel");
        add.addActionListener(e -> accept());
        cancel.addActionListener(e -> dispose());

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(new JLabel("Search:"));
        top.add(search);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(add);
        buttons.add(cancel);
        JScrollPane listScroll = new JScrollPane(list);
        listScroll.setPreferredSize(new Dimension(420, 300));
        JPanel center = new JPanel(new BorderLayout(6, 6));
        center.add(listScroll, BorderLayout.CENTER);
        center.add(new JScrollPane(description), BorderLayout.SOUTH);
        JPanel content = new JPanel(new BorderLayout(6, 6));
        content.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        content.add(top, BorderLayout.NORTH);
        content.add(center, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        pack();
        setLocationRelativeTo(owner);
        filter();
    }

    /** Parts whose name, title or explanation contains the text (all of them for an empty text). */
    public static List<Part> filter(List<Part> parts, String text)
    {
        String q = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        List<Part> result = new ArrayList<>();
        for (Part part : parts)
        {
            String[] info = FieldDescriptions.part(part);
            if (q.isEmpty() || part.getNameForReflection().toLowerCase(Locale.ROOT).contains(q)
                || info[0].toLowerCase(Locale.ROOT).contains(q) || info[1].toLowerCase(Locale.ROOT).contains(q))
                result.add(part);
        }
        return result;
    }

    private void filter()
    {
        listModel.clear();
        for (Part part : filter(all, search.getText())) listModel.addElement(part);
        if (!listModel.isEmpty()) list.setSelectedIndex(0);
        else description.setText("No part matches.");
    }

    private void accept()
    {
        chosen = list.getSelectedValue();
        if (chosen != null) dispose();
    }

    /** Shows the picker; returns the chosen part or null. */
    public static Part choose(Component owner, List<Part> parts)
    {
        PartPicker picker = new PartPicker(owner, parts);
        picker.setVisible(true);
        return picker.chosen;
    }
}
