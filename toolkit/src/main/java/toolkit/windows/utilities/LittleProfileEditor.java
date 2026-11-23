package toolkit.windows.utilities;

import cwlib.types.data.SHA1;
import cwlib.types.save.LittleProfile;
import toolkit.utilities.FileChooser;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/**
 * Opens a little profile (littlefart / .toot), shows what's readable in it and lets you edit
 * the player colours (primary, secondary, tertiary, emphasis) and save them back.
 */
public class LittleProfileEditor extends JDialog
{
    private LittleProfile profile;
    private final DefaultTableModel infoModel = new DefaultTableModel(new Object[] { "Field", "Value" }, 0)
    {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTextField[] hexFields = new JTextField[4];
    private final JLabel[] swatches = new JLabel[4];
    private final JComponent[][] rows = new JComponent[4][];
    private final JLabel status = new JLabel(" ");

    public LittleProfileEditor(Frame owner, LittleProfile profile)
    {
        super(owner, "Little Profile - " + profile.getFile().getName(), false);
        this.profile = profile;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JTable table = new JTable(infoModel);
        table.getColumnModel().getColumn(0).setPreferredWidth(140);
        table.getColumnModel().getColumn(1).setPreferredWidth(460);
        JScrollPane infoScroll = new JScrollPane(table);
        infoScroll.setPreferredSize(new Dimension(620, 300));

        JPanel colourPanel = new JPanel(new GridBagLayout());
        colourPanel.setBorder(BorderFactory.createTitledBorder("Player colours (AARRGGBB)"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        for (int i = 0; i < 4; ++i)
        {
            final int index = i;
            JLabel name = new JLabel(LittleProfile.COLOUR_NAMES[i]);
            JLabel swatch = new JLabel();
            swatch.setOpaque(true);
            swatch.setPreferredSize(new Dimension(48, 22));
            swatch.setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
            JTextField hex = new JTextField(10);
            hex.addActionListener(e -> applyHex(index));
            hex.addFocusListener(new java.awt.event.FocusAdapter()
            {
                @Override public void focusLost(java.awt.event.FocusEvent e) { applyHex(index); }
            });
            JButton pick = new JButton("Pick...");
            pick.addActionListener(e -> pickColour(index));
            swatches[i] = swatch;
            hexFields[i] = hex;
            rows[i] = new JComponent[] { name, swatch, hex, pick };
            c.gridy = i;
            for (int x = 0; x < 4; ++x) { c.gridx = x; colourPanel.add(rows[i][x], c); }
        }

        JButton revert = new JButton("Revert");
        revert.addActionListener(e -> reload(this.profile.getFile()));
        JButton saveAs = new JButton("Save As...");
        saveAs.addActionListener(e -> save(false));
        JButton save = new JButton("Save (keeps .bak)");
        save.addActionListener(e -> save(true));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(revert);
        buttons.add(saveAs);
        buttons.add(save);

        JPanel south = new JPanel(new BorderLayout());
        south.add(colourPanel, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(status, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);
        south.add(bottom, BorderLayout.SOUTH);

        getContentPane().setLayout(new BorderLayout(4, 4));
        getContentPane().add(infoScroll, BorderLayout.CENTER);
        getContentPane().add(south, BorderLayout.SOUTH);

        refresh();
        pack();
        setLocationRelativeTo(owner);
    }

    private void refresh()
    {
        infoModel.setRowCount(0);
        for (Map.Entry<String, String> entry : profile.describe().entrySet())
            infoModel.addRow(new Object[] { entry.getKey(), entry.getValue() });
        int[] colours = profile.getColours();
        boolean emphasis = profile.hasEmphasis();
        for (int i = 0; i < 4; ++i)
        {
            boolean visible = i < 3 || emphasis;
            for (JComponent component : rows[i]) component.setVisible(visible);
            showColour(i, colours[i]);
        }
        setTitle("Little Profile - " + profile.getFile().getName());
    }

    private void showColour(int index, int argb)
    {
        hexFields[index].setText(LittleProfile.hex(argb));
        swatches[index].setBackground(new Color(argb, false));
        swatches[index].setToolTipText("#" + LittleProfile.hex(argb) + " (alpha " + ((argb >>> 24) & 0xff) + ")");
    }

    private boolean applyHex(int index)
    {
        try
        {
            int argb = LittleProfile.parseHex(hexFields[index].getText());
            profile.setColour(index, argb);
            showColour(index, argb);
            return true;
        }
        catch (NumberFormatException ex)
        {
            status.setText(ex.getMessage());
            showColour(index, profile.getColours()[index]);
            return false;
        }
    }

    private void pickColour(int index)
    {
        int current = profile.getColours()[index];
        Color chosen = JColorChooser.showDialog(this, LittleProfile.COLOUR_NAMES[index] + " colour",
            new Color(current, true));
        if (chosen == null) return;
        // JColorChooser's alpha is easy to drag to 0 by accident; keep the original alpha byte.
        int argb = (current & 0xff000000) | (chosen.getRGB() & 0x00ffffff);
        profile.setColour(index, argb);
        showColour(index, argb);
    }

    private void reload(File file)
    {
        try
        {
            profile = new LittleProfile(file);
            refresh();
            status.setText("Loaded " + file.getName());
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Couldn't open little profile", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void save(boolean overwrite)
    {
        for (int i = 0; i < 4; ++i) if (!applyHex(i)) return;
        File source = profile.getFile();
        File target;
        if (overwrite) target = source;
        else
        {
            String name = source.getName();
            int dot = name.lastIndexOf('.');
            String suggested = (dot > 0 ? name.substring(0, dot) : name) + "_edited" + (dot > 0 ? name.substring(dot) : ".toot");
            target = FileChooser.openFile(new File(source.getParentFile(), suggested).getAbsolutePath(), null, true);
            if (target == null) return;
        }
        try
        {
            if (target.exists())
            {
                File backup = new File(target.getAbsolutePath() + ".bak");
                Files.copy(target.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            SHA1 hash = profile.save(target);
            reload(target);
            status.setText("Saved " + target.getName() + " (synced profile " + hash.toString().substring(0, 12) + "...)");
        }
        catch (Exception ex)
        {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Couldn't save little profile", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** File chooser + open, used by the Toolkit menu. */
    public static void open(Frame owner)
    {
        File file = FileChooser.openFile("littlefart.toot", null, false);
        if (file == null) return;
        open(owner, file);
    }

    public static void open(Frame owner, File file)
    {
        try
        {
            new LittleProfileEditor(owner, new LittleProfile(file)).setVisible(true);
        }
        catch (Exception ex)
        {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(owner, "Couldn't open " + file.getName() + " as a little profile:\n" + ex.getMessage(),
                "Little Profile", JOptionPane.ERROR_MESSAGE);
        }
    }
}
