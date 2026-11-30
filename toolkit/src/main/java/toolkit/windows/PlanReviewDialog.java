package toolkit.windows;

import configurations.Config;
import cwlib.types.mods.Mod;
import toolkit.templates.PlanEdits;
import toolkit.windows.managers.ItemManager;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.util.List;

/**
 * Template mods: lists the plans in the mod before it's saved, so the user can change their item
 * details (title, description, creator, category/location, icon...) with the plan editor.
 * GUI only; skipped headless, with -Dtoolkit.noPlanReview, or when turned off.
 */
public final class PlanReviewDialog extends JDialog
{
    public static final String PROPERTY = "toolkit.noPlanReview";

    private final List<PlanEdits.Entry> plans;
    private final PlanTable model = new PlanTable();
    final JTable table = new JTable(model);
    final JCheckBox dontAsk = new JCheckBox("Don't ask again (turn back on in Tools > Templates)");
    private boolean confirmed;

    public static boolean enabled()
    {
        if (GraphicsEnvironment.isHeadless() || System.getProperty(PROPERTY) != null) return false;
        return Config.instance == null || Config.instance.reviewTemplatePlans;
    }

    /**
     * Shows the review if it's turned on and the mod has plans.
     *
     * @return The plan edits to apply, or null if the user cancelled
     */
    public static List<PlanEdits.Entry> review(Window owner, Mod mod, String output)
    {
        List<PlanEdits.Entry> plans = PlanEdits.plans(mod);
        if (!enabled() || plans.isEmpty()) return plans;
        PlanReviewDialog dialog = new PlanReviewDialog(owner, plans, output);
        dialog.setVisible(true);
        return dialog.confirmed ? plans : null;
    }

    PlanReviewDialog(Window owner, List<PlanEdits.Entry> plans, String output)
    {
        super(owner, "Review Plans Before Saving", ModalityType.APPLICATION_MODAL);
        setName("planReview");
        this.plans = plans;

        JLabel intro = new JLabel("<html><body style='width: 560px'><b>" + plans.size() + " plan" +
            (plans.size() == 1 ? "" : "s") + " in this mod</b> (to be saved as " + escape(output) + ").<br>" +
            "Select a plan and use <b>Edit Details...</b> to change its title, description, creator, " +
            "category, location or icon. Only edited plans are re-saved; the rest stay byte for byte.</body></html>");
        intro.setBorder(BorderFactory.createEmptyBorder(10, 12, 8, 12));

        table.setName("plans");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setRowHeight(22);
        table.getColumnModel().getColumn(0).setPreferredWidth(230);
        table.getColumnModel().getColumn(1).setPreferredWidth(140);
        table.getColumnModel().getColumn(2).setPreferredWidth(200);
        table.getColumnModel().getColumn(3).setPreferredWidth(90);
        table.getColumnModel().getColumn(4).setPreferredWidth(60);
        if (!plans.isEmpty()) table.setRowSelectionInterval(0, 0);
        table.addMouseListener(new java.awt.event.MouseAdapter()
        {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) { if (e.getClickCount() == 2) edit(); }
        });
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(720, Math.min(60 + 22 * plans.size(), 240)));
        scroll.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12),
            scroll.getBorder()));

        JButton edit = new JButton("Edit Details...");
        edit.addActionListener(e -> edit());
        JButton cont = new JButton("Continue");
        cont.addActionListener(e -> { confirmed = true; close(); });
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> close());

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT));
        left.add(edit);
        left.add(dontAsk);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        right.add(cont);
        right.add(cancel);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        bottom.add(left, BorderLayout.WEST);
        bottom.add(right, BorderLayout.EAST);

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(intro, BorderLayout.NORTH);
        getContentPane().add(scroll, BorderLayout.CENTER);
        getContentPane().add(bottom, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(cont);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter()
        {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) { close(); }
        });
        pack();
        setLocationRelativeTo(owner);
    }

    private static String escape(String text)
    {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;");
    }

    void edit()
    {
        int row = table.getSelectedRow();
        if (row < 0) return;
        ItemManager.editPlan(this, plans.get(row).plan);
        model.fireTableRowsUpdated(row, row);
    }

    private void close()
    {
        if (dontAsk.isSelected() && Config.instance != null && Config.instance.reviewTemplatePlans)
        {
            Config.instance.reviewTemplatePlans = false;
            Config.save();
        }
        dispose();
    }

    private final class PlanTable extends AbstractTableModel
    {
        private final String[] columns = { "Plan", "Title", "Description", "Creator", "Edited" };

        @Override public int getRowCount() { return plans.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int column) { return columns[column]; }

        @Override
        public Object getValueAt(int row, int column)
        {
            PlanEdits.Entry plan = plans.get(row);
            return switch (column)
            {
                case 0 -> plan.row.getPath() + " (g" + plan.row.getGUID().getValue() + ")";
                case 1 -> plan.title();
                case 2 -> plan.description();
                case 3 -> plan.creator();
                default -> plan.changed() ? "yes" : "";
            };
        }
    }
}
