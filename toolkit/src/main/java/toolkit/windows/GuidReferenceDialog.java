package toolkit.windows;

import javax.swing.*;
import java.awt.*;
import java.util.List;

/**
 * Asked when replacing a resource in a mod changes its hash while other resources in the mod
 * reference it by hash: switch those references to the resource's GUID (so later replaces don't
 * have to rewrite them) or keep rewriting the hash. GUI only; see
 * {@link toolkit.functions.GuidReferences}.
 */
public final class GuidReferenceDialog extends JDialog
{
    public static final String USE_GUID = "guid";
    public static final String KEEP_HASH = "hash";

    final JCheckBox dontAsk = new JCheckBox("Don't ask again (change in File > Settings)");
    private String choice = KEEP_HASH;

    /**
     * @param owner Parent window (may be null)
     * @param name  Name of the resource that was replaced
     * @param paths Paths of the resources that reference it by hash
     * @return {@link #USE_GUID} or {@link #KEEP_HASH}; the string is suffixed with "+remember" if
     * the "Don't ask again" box was ticked
     */
    public static String ask(Window owner, String name, List<String> paths)
    {
        GuidReferenceDialog dialog = new GuidReferenceDialog(owner, name, paths);
        dialog.setVisible(true);
        return dialog.choice + (dialog.dontAsk.isSelected() ? "+remember" : "");
    }

    GuidReferenceDialog(Window owner, String name, List<String> paths)
    {
        super(owner, "Change References to GUID?", ModalityType.APPLICATION_MODAL);
        setName("guidReferences");

        int n = paths.size();
        JLabel intro = new JLabel("<html><body style='width: 460px'><b>" + n + " resource" + (n == 1 ? "" : "s") +
            " reference" + (n == 1 ? "s" : "") + " " + escape(name) + " by hash.</b><br><br>" +
            "Change " + (n == 1 ? "this reference" : "these references") + " to a GUID so future replaces " +
            "don't need to update " + (n == 1 ? "it" : "them") + " every time? Choose <b>Keep hash</b> to " +
            "rewrite the hash like before.</body></html>");
        intro.setBorder(BorderFactory.createEmptyBorder(10, 12, 8, 12));

        DefaultListModel<String> model = new DefaultListModel<>();
        for (String path : paths) model.addElement(path);
        JList<String> list = new JList<>(model);
        list.setName("guidReferenceList");
        list.setVisibleRowCount(Math.min(Math.max(n, 2), 6));
        list.setEnabled(false);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12),
            scroll.getBorder()));

        JButton useGuid = new JButton("Use GUID");
        useGuid.setName("guidUse");
        useGuid.setToolTipText("Point the references at this resource's GUID. It stays valid when the resource changes");
        useGuid.addActionListener(e -> { choice = USE_GUID; dispose(); });
        JButton keepHash = new JButton("Keep hash");
        keepHash.setName("guidKeep");
        keepHash.setToolTipText("Rewrite the references to the resource's new hash");
        keepHash.addActionListener(e -> { choice = KEEP_HASH; dispose(); });
        dontAsk.setName("guidDontAsk");
        dontAsk.setToolTipText("Use the button you pick every time. You can change this under File > Settings");

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT));
        left.add(dontAsk);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        right.add(useGuid);
        right.add(keepHash);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        bottom.add(left, BorderLayout.WEST);
        bottom.add(right, BorderLayout.EAST);

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(intro, BorderLayout.NORTH);
        getContentPane().add(scroll, BorderLayout.CENTER);
        getContentPane().add(bottom, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(useGuid);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE); // closing the window keeps the hash
        pack();
        setLocationRelativeTo(owner);
    }

    private static String escape(String text)
    {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;");
    }
}
