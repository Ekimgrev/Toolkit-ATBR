package toolkit.windows.utilities;

import cwlib.resources.RTextResource;
import cwlib.singleton.ResourceSystem;
import cwlib.types.databases.FileEntry;
import cwlib.util.FileIO;
import toolkit.utilities.FileChooser;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * Viewer / editor for text-based resources (header magic + 't', such as .gsub GUID substitution tables and
 * .sph soft physics settings). Shows the text after the 4-byte header. Saving writes the original header back
 * and stores the result like Replace does; unchanged text gives back the exact original file.
 */
public class TextResourceEditor extends JDialog
{
    /** Receives the rebuilt resource; returns whether it was stored. */
    public interface Saver { boolean save(byte[] data) throws Exception; }

    /** The text resource of an entry, or null if it isn't one. */
    public static RTextResource of(FileEntry entry)
    {
        if (entry == null || entry.getInfo() == null) return null;
        Object resource = entry.getInfo().getResource();
        return resource instanceof RTextResource ? (RTextResource) resource : null;
    }

    private final RTextResource resource;
    private final Saver saver;
    private final String name;
    private final JTextArea area = new JTextArea();
    private final JLabel status = new JLabel(" ");
    private final JButton saveButton = new JButton("Save");
    private final JButton revertButton = new JButton("Revert");
    private final JButton exportButton = new JButton("Save Text As...");
    private final JButton closeButton = new JButton("Close");
    private String shown;
    private boolean saved;
    /** The line break right after the header ("\n" or "\r\n"), shown as the start of the first line and kept on save. */
    private final String prefix;

    private static String leadingBreak(String text)
    {
        if (text.startsWith("\r\n")) return "\r\n";
        if (text.startsWith("\n")) return "\n";
        return "";
    }

    public TextResourceEditor(Window owner, String name, RTextResource resource, Saver saver)
    {
        super(owner, "Text Resource: " + name, ModalityType.MODELESS);
        this.resource = resource;
        this.saver = saver;
        this.name = name;

        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        area.setTabSize(4);
        area.setEditable(saver != null);
        prefix = leadingBreak(resource.getText());
        setShownText(resource.getText().substring(prefix.length()));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JLabel info = new JLabel("Header " + resource.getHeader() + "  |  " + resource.getType().name()
                                 + "  |  " + resource.getCharset().name()
                                 + (saver == null ? "  |  read only (nowhere to save)" : ""));
        top.add(info);

        saveButton.setName("textResourceSave");
        revertButton.setName("textResourceRevert");
        exportButton.setName("textResourceExport");
        closeButton.setName("textResourceClose");
        saveButton.setToolTipText("Writes the text back into this entry, keeping the original " + resource.getHeader() + " header");
        revertButton.setToolTipText("Puts back the text as it was when this window opened");
        exportButton.setToolTipText("Saves the text shown here to a .txt file on your computer");
        saveButton.setEnabled(false);
        revertButton.setEnabled(false);
        saveButton.setVisible(saver != null);
        revertButton.setVisible(saver != null);

        saveButton.addActionListener(e -> save());
        revertButton.addActionListener(e -> { setShownText(this.shown); updateButtons(); });
        exportButton.addActionListener(e -> exportText());
        closeButton.addActionListener(e -> close());
        area.getDocument().addDocumentListener(new DocumentListener()
        {
            public void insertUpdate(DocumentEvent e) { updateButtons(); }
            public void removeUpdate(DocumentEvent e) { updateButtons(); }
            public void changedUpdate(DocumentEvent e) { updateButtons(); }
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(status);
        buttons.add(exportButton);
        buttons.add(revertButton);
        buttons.add(saveButton);
        buttons.add(closeButton);

        setLayout(new BorderLayout());
        add(top, BorderLayout.NORTH);
        add(new JScrollPane(area), BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter()
        {
            public void windowClosing(java.awt.event.WindowEvent e) { close(); }
        });
        setSize(760, 560);
        setLocationRelativeTo(owner);
    }

    /** A read-only view of an entry's text resource, for the left side of the Overview tab. */
    public static JComponent overviewView(FileEntry entry)
    {
        RTextResource resource = of(entry);
        JPanel panel = new JPanel(new BorderLayout());
        panel.setName("textResourceOverview");
        JLabel info = new JLabel("  Text resource " + resource.getHeader() + " (" + resource.getType().name() + ")");
        JTextArea text = new JTextArea(resource.getText().substring(leadingBreak(resource.getText()).length()));
        text.setName("textResourceOverviewText");
        text.setEditable(false);
        text.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        text.setTabSize(4);
        text.setCaretPosition(0);
        JButton edit = new JButton("Edit Text...");
        edit.setName("textResourceOverviewEdit");
        edit.setToolTipText("Opens this text resource in a window where you can change and save it");
        edit.addActionListener(e -> open(toolkit.windows.Toolkit.INSTANCE, entry));
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        bar.add(edit);
        panel.add(info, BorderLayout.NORTH);
        panel.add(new JScrollPane(text), BorderLayout.CENTER);
        panel.add(bar, BorderLayout.SOUTH);
        return panel;
    }

    /** Opens the editor for an entry's text resource. */
    public static TextResourceEditor open(Window owner, FileEntry entry)
    {
        RTextResource resource = of(entry);
        if (resource == null)
        {
            byte[] data = entry == null ? null : ResourceSystem.extract(entry);
            resource = RTextResource.parse(data);
        }
        if (resource == null)
        {
            JOptionPane.showMessageDialog(owner, "This entry isn't a text-based resource.", "Text Resource", JOptionPane.ERROR_MESSAGE);
            return null;
        }
        final FileEntry target = entry;
        TextResourceEditor dialog = new TextResourceEditor(owner, entry.getName(), resource,
            bytes -> ResourceSystem.replace(target, bytes));
        dialog.setVisible(true);
        return dialog;
    }

    private void setShownText(String text)
    {
        this.shown = text;
        area.setText(text);
        area.setCaretPosition(0);
    }

    /** The text as it would be saved: the shown text, with the editor's line breaks turned back into the original style. */
    public String getEditedText()
    {
        String text = area.getText();
        if (text.equals(normalize(this.shown))) return prefix + this.shown;
        if (this.shown.contains("\r\n") && !text.contains("\r"))
            text = text.replace("\n", "\r\n");
        return prefix + text;
    }

    private static String normalize(String s) { return s.replace("\r\n", "\n").replace('\r', '\n'); }

    public boolean isModified() { return !getEditedText().equals(prefix + this.shown); }

    private void updateButtons()
    {
        boolean modified = isModified();
        saveButton.setEnabled(modified);
        revertButton.setEnabled(modified);
        status.setText(modified ? "Edited" : " ");
    }

    /** Builds the resource bytes for the current text. */
    public byte[] build() { return resource.build(getEditedText()); }

    public boolean save()
    {
        if (saver == null) return false;
        if (!isModified()) return true;
        String edited = getEditedText();
        byte[] data = resource.build(edited);
        try
        {
            if (!saver.save(data))
            {
                status.setText("Not saved: the entry could not be replaced");
                return false;
            }
        }
        catch (Throwable ex)
        {
            status.setText("Not saved: " + ex.getMessage());
            return false;
        }
        this.shown = edited;
        saved = true;
        updateButtons();
        status.setText("Saved");
        return true;
    }

    private void exportText()
    {
        String base = name;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        File file = FileChooser.openFile(base + ".txt", "txt", true);
        if (file == null) return;
        FileIO.write(getEditedText().getBytes(resource.getCharset() == StandardCharsets.UTF_8 ? StandardCharsets.UTF_8 : resource.getCharset()),
            file.getAbsolutePath());
    }

    private void close()
    {
        if (isModified() && saver != null && isShowing()
            && JOptionPane.showConfirmDialog(this, "Close without saving your changes?", "Text Resource",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION)
            return;
        dispose();
    }

    public JTextArea getArea() { return area; }
    public JButton getSaveButton() { return saveButton; }
    public boolean wasSaved() { return saved; }
}
