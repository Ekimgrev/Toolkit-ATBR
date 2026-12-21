package toolkit.windows.utilities;

import cwlib.types.data.SHA1;
import cwlib.types.save.LittleProfile;
import cwlib.types.save.LittleProfile.Colour;
import cwlib.util.FileIO;
import toolkit.utilities.FileChooser;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.File;
import java.util.Map;

/**
 * Opens a little profile (littlefart), shows what's readable in it, and lets you edit
 * the player colours and save them back.
 */
public class LittleProfileEditor extends JDialog
{
    private static final String TITLE = "Little Profile - ";

    private LittleProfile profile;
    private final DefaultTableModel infoModel = new DefaultTableModel(new Object[] { "Field", "Value" }, 0)
    {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final ColourRow[] rows = new ColourRow[Colour.values().length];
    private final JLabel status = new JLabel(" ");

    /** One editable colour: label, swatch, hex field and picker button. */
    private final class ColourRow
    {
        final Colour colour;
        final JLabel name;
        final Swatch swatch = new Swatch();
        final JTextField hex = new JTextField(10);
        final JButton pick = new JButton("Pick...");
        final JSpinner alpha = new JSpinner(new SpinnerNumberModel(255, 0, 255, 1));
        final JLabel alphaLabel = new JLabel("Alpha:");
        private boolean updatingAlpha;

        ColourRow(Colour colour)
        {
            this.colour = colour;
            name = new JLabel(colour.label());
            name.setToolTipText(colour.description);
            hex.setToolTipText("AARRGGBB, or RRGGBB for opaque. Press Enter to apply.");
            hex.addActionListener(e -> applyHex());
            hex.addFocusListener(new FocusAdapter()
            {
                @Override public void focusLost(FocusEvent e) { applyHex(); }
            });
            pick.addActionListener(e -> pick());
            alphaLabel.setToolTipText(ALPHA_TIP);
            alpha.setToolTipText(ALPHA_TIP);
            alpha.setPreferredSize(new Dimension(64, alpha.getPreferredSize().height));
            alpha.addChangeListener(e -> applyAlpha());
        }

        JComponent[] components() { return new JComponent[] { name, swatch, hex, alphaLabel, alpha, pick }; }

        /** Applies the alpha spinner (0 = transparent, 255 = opaque), keeping the RGB. */
        void applyAlpha()
        {
            if (updatingAlpha) return;
            int a = ((Number) alpha.getValue()).intValue();
            int current = profile.getColour(colour);
            // Keep an unapplied hex edit if it is valid; otherwise start from the stored colour.
            try { current = LittleProfile.parseHex(hex.getText()); } catch (NumberFormatException ignored) {}
            int argb = (a << 24) | (current & 0x00ffffff);
            profile.setColour(colour, argb);
            show(argb);
        }

        void setVisible(boolean visible) { for (JComponent component : components()) component.setVisible(visible); }

        void show(int argb)
        {
            hex.setText(LittleProfile.hex(argb));
            swatch.setArgb(argb);
            updatingAlpha = true;
            try { alpha.setValue((argb >>> 24) & 0xff); } finally { updatingAlpha = false; }
            swatch.setToolTipText("#" + LittleProfile.hex(argb) + " (alpha " + ((argb >>> 24) & 0xff) + ")");
        }

        /**
         * Before saving: applies an alpha typed into the Alpha spinner but not yet committed, then
         * the hex field (which the spinner updates when its value changes).
         */
        boolean applyPending()
        {
            JTextField editor = ((JSpinner.DefaultEditor) alpha.getEditor()).getTextField();
            String typed = editor.getText().trim();
            if (!typed.equals(String.valueOf(((Number) alpha.getValue()).intValue())))
            {
                try { alpha.commitEdit(); }
                catch (java.text.ParseException ex)
                {
                    status.setText(colour.name + ": alpha must be a number from 0 to 255");
                    show(profile.getColour(colour));
                    return false;
                }
                applyAlpha();
            }
            return applyHex();
        }

        /** Applies the typed hex value; on bad input, restores the current one and says why. */
        boolean applyHex()
        {
            try
            {
                int argb = LittleProfile.parseHex(hex.getText());
                profile.setColour(colour, argb);
                show(argb);
                return true;
            }
            catch (NumberFormatException ex)
            {
                status.setText(colour.name + ": " + ex.getMessage());
                show(profile.getColour(colour));
                return false;
            }
        }

        void pick()
        {
            int current = profile.getColour(colour);
            Color chosen = chooseColour(colour.label(), new Color(current, true));
            if (chosen == null) return;
            // Keep the alpha picked in the chooser, so transparency chosen there is saved.
            int argb = chosen.getRGB();
            profile.setColour(colour, argb);
            show(argb);
        }
    }

    private static final String ALPHA_TIP = "Alpha / opacity: 0 = fully transparent, 255 = opaque.";

    /** Shows the ARGB colour picker and returns the chosen colour with its alpha, or null if cancelled. */
    Color chooseColour(String title, Color initial)
    {
        Integer chosen = ArgbColorPicker.showDialog(this, title, initial.getRGB());
        return chosen == null ? null : new Color(chosen, true);
    }

    /** Colour preview that shows transparency over a small light/dark checkerboard. */
    public static final class Swatch extends JComponent
    {
        private static final int CHECK = 5;
        private int argb = 0xff000000;

        Swatch()
        {
            setOpaque(true);
            setPreferredSize(new Dimension(48, 22));
            setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
        }

        void setArgb(int argb) { this.argb = argb; repaint(); }

        public int getArgb() { return argb; }

        @Override
        protected void paintComponent(Graphics g)
        {
            Insets in = getInsets();
            int w = getWidth() - in.left - in.right, h = getHeight() - in.top - in.bottom;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.translate(in.left, in.top);
            g2.clipRect(0, 0, w, h);
            for (int y = 0; y < h; y += CHECK)
                for (int x = 0; x < w; x += CHECK)
                {
                    g2.setColor(((x / CHECK) + (y / CHECK)) % 2 == 0 ? Color.WHITE : new Color(0xC0C0C0));
                    g2.fillRect(x, y, CHECK, CHECK);
                }
            g2.setColor(new Color(argb, true));
            g2.fillRect(0, 0, w, h);
            g2.dispose();
        }
    }

    public LittleProfileEditor(Frame owner, LittleProfile profile)
    {
        super(owner, TITLE + profile.getFile().getName(), false);
        this.profile = profile;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        getContentPane().setLayout(new BorderLayout(4, 4));
        getContentPane().add(createInfoTable(), BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout());
        south.add(createColourPanel(), BorderLayout.CENTER);
        south.add(createButtonBar(), BorderLayout.SOUTH);
        getContentPane().add(south, BorderLayout.SOUTH);

        refresh();
        pack();
        setLocationRelativeTo(owner);
    }

    private JComponent createInfoTable()
    {
        JTable table = new JTable(infoModel);
        table.getColumnModel().getColumn(0).setPreferredWidth(290);
        table.getColumnModel().getColumn(1).setPreferredWidth(460);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(760, 300));
        return scroll;
    }

    private JComponent createColourPanel()
    {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder("Player colours (AARRGGBB) - hover a name for details"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        for (Colour colour : Colour.values())
        {
            ColourRow row = rows[colour.ordinal()] = new ColourRow(colour);
            c.gridy = colour.ordinal();
            c.gridx = 0;
            for (JComponent component : row.components()) { panel.add(component, c); c.gridx++; }
        }
        return panel;
    }

    private JComponent createButtonBar()
    {
        JButton revert = new JButton("Revert");
        revert.addActionListener(e -> reload(profile.getFile()));
        JButton saveAs = new JButton("Save As...");
        saveAs.addActionListener(e -> save(false));
        JButton save = new JButton("Save (keeps .bak)");
        save.addActionListener(e -> save(true));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(revert);
        buttons.add(saveAs);
        buttons.add(save);
        JPanel bar = new JPanel(new BorderLayout());
        bar.add(status, BorderLayout.CENTER);
        bar.add(buttons, BorderLayout.EAST);
        return bar;
    }

    /** Re-reads everything shown from {@link #profile}. */
    private void refresh()
    {
        infoModel.setRowCount(0);
        for (Map.Entry<String, String> entry : profile.describe().entrySet())
            infoModel.addRow(new Object[] { entry.getKey(), entry.getValue() });
        for (ColourRow row : rows)
        {
            row.setVisible(row.colour != Colour.EMPHASIS || profile.hasEmphasis());
            row.show(profile.getColour(row.colour));
        }
        setTitle(TITLE + profile.getFile().getName());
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

    /** Saves over the source ({@code overwrite}) or to a chosen file; an existing non-empty
     *  target is copied to a timestamped {@code name.yyyyMMdd-HHmmss.bak}. */
    private void save(boolean overwrite)
    {
        for (Colour colour : profile.storedColours())
            if (!rows[colour.ordinal()].applyPending()) return;
        File target = overwrite ? profile.getFile() : chooseSaveTarget();
        if (target == null) return;
        try
        {
            FileIO.timestampedBackup(target);
            SHA1 hash = profile.save(target);
            LittleProfile.verifySaved(target);
            reload(target);
            status.setText("Saved " + target.getName() + " (synced profile " + hash.toString().substring(0, 12) + "...)");
        }
        catch (Exception ex)
        {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(this, saveErrorMessage(target, ex),
                "Couldn't save little profile", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** A clear, user-facing reason — never a bare "null" or raw NPE wording. */
    static String saveErrorMessage(File target, Exception ex)
    {
        String name = target != null ? target.getName() : "the file";
        String detail = ex.getMessage();
        if (detail == null || detail.isBlank() || ex instanceof NullPointerException)
        {
            String kind = ex.getClass().getSimpleName();
            detail = "The save failed (" + kind +
                (detail != null && !detail.isBlank() ? ": " + detail : "") +
                "). The destination was not overwritten with empty data.";
        }
        return "Couldn't save " + name + ":\n" + detail;
    }

    /** Save As dialog, suggesting {@code <name>_edited.<ext>} next to the source. */
    private File chooseSaveTarget()
    {
        File source = profile.getFile();
        String name = source.getName();
        int dot = name.lastIndexOf('.');
        String suggested = dot > 0
            ? name.substring(0, dot) + "_edited" + name.substring(dot)
            : name + "_edited";
        return FileChooser.openFile(new File(source.getParentFile(), suggested).getAbsolutePath(), null, true);
    }

    /** File chooser + open, used by the Toolkit menu. Any file name is accepted. */
    public static void open(Frame owner)
    {
        File file = FileChooser.openFile("littlefart", null, false);
        if (file != null) open(owner, file);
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
            JOptionPane.showMessageDialog(owner, "Couldn't open " + file.getName() + " as a little profile:\n" +
                ex.getMessage(), "Little Profile", JOptionPane.ERROR_MESSAGE);
        }
    }
}
