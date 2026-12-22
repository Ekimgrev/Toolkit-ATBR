package toolkit.windows.utilities;

import cwlib.types.databases.FileEntry;
import cwlib.types.mods.DlcChecker;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileData;
import toolkit.utilities.FileChooser;
import toolkit.windows.Toolkit;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.File;

/**
 * DLC Dependency Checker dialog: shows which retail DLC GUIDs a plan or mod refers to, using the
 * RDLC (.dlc) manifests found in the loaded game files or one loaded from disk.
 */
public final class DlcCheckerDialog extends JDialog
{
    public enum Kind { PLAN, MOD, FILE }

    /** What to check. */
    public static final class Target
    {
        public final Kind kind;
        public final String name;
        public final FileEntry entry;
        public final Mod mod;
        public final File file;

        Target(Kind kind, String name, FileEntry entry, Mod mod, File file)
        {
            this.kind = kind; this.name = name; this.entry = entry; this.mod = mod; this.file = file;
        }

        public static Target plan(FileEntry entry) { return new Target(Kind.PLAN, entry.getPath(), entry, null, null); }
        public static Target mod(Mod mod) { return new Target(Kind.MOD, mod.getName(), null, mod, null); }
        public static Target file(File file) { return new Target(Kind.FILE, file.getName(), null, null, file); }
    }

    public static DlcCheckerDialog OPEN;

    /** Manifests loaded by hand with Load .dlc..., kept for later checks in this session. */
    static final DlcChecker.Index MANUAL = new DlcChecker.Index();

    Target target;
    DlcChecker.Index index = new DlcChecker.Index();
    DlcChecker.Result result;

    public final JLabel targetLabel = new JLabel();
    public final JLabel manifestLabel = new JLabel();
    public final JLabel banner = new JLabel();
    public final JLabel notes = new JLabel();
    public final JTable table = new JTable();
    public final JButton loadDlc = new JButton("Load .dlc...");
    public final JButton copyReport = new JButton("Copy Report");
    public final JButton checkAnother = new JButton("Check Another File...");
    public final JButton close = new JButton("Close");
    String lastReport = "";

    static final String[] COLUMNS = { "Pack / Content ID", "DLC File / Directory", "GUID", "Resource Path / Type",
        "Referenced By", "Direct / Transitive", "Flags" };

    public DlcCheckerDialog(Window owner)
    {
        super(owner, "DLC Dependency Checker", ModalityType.MODELESS);
        setName("dlcChecker");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        targetLabel.setName("dlcTarget");
        manifestLabel.setName("dlcManifests");
        banner.setName("dlcBanner");
        banner.setOpaque(true);
        banner.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        notes.setName("dlcNotes");
        table.setName("dlcTable");
        loadDlc.setName("dlcLoadDlc");
        copyReport.setName("dlcCopyReport");
        checkAnother.setName("dlcCheckAnother");
        close.setName("dlcClose");

        loadDlc.setToolTipText("Pick a DLC manifest (.dlc) from disk, eg. from your game's extracted files, and check again");
        copyReport.setToolTipText("Copy this check as a plain-text report");
        checkAnother.setToolTipText("Pick another .plan or .mod from disk to check");
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);

        JPanel header = new JPanel(new GridBagLayout());
        header.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(2, 4, 2, 4);
        c.gridx = 0; c.gridy = 0;
        header.add(new JLabel("Checking:"), c);
        c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
        header.add(targetLabel, c);
        c.gridx = 0; c.gridy = 1; c.weightx = 0; c.fill = GridBagConstraints.NONE;
        header.add(new JLabel("DLC manifests:"), c);
        c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
        header.add(manifestLabel, c);
        c.gridx = 2; c.weightx = 0; c.fill = GridBagConstraints.NONE;
        header.add(loadDlc, c);
        c.gridx = 0; c.gridy = 2; c.gridwidth = 3; c.fill = GridBagConstraints.HORIZONTAL;
        header.add(banner, c);

        JScrollPane scroll = new JScrollPane(table);

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(4, 8, 8, 8));
        notes.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
        bottom.add(notes, BorderLayout.NORTH);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(checkAnother);
        buttons.add(copyReport);
        buttons.add(close);
        bottom.add(buttons, BorderLayout.SOUTH);

        setLayout(new BorderLayout());
        add(header, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);

        loadDlc.addActionListener(e -> chooseManifest());
        copyReport.addActionListener(e -> copyReport());
        checkAnother.addActionListener(e -> chooseTarget());
        close.addActionListener(e -> dispose());

        setSize(980, 520);
        setLocationRelativeTo(owner);
    }

    /** Opens (or reuses) the dialog for a target. */
    public static DlcCheckerDialog show(Target target)
    {
        Window owner = Toolkit.INSTANCE;
        if (OPEN == null || !OPEN.isDisplayable()) OPEN = new DlcCheckerDialog(owner);
        OPEN.setTarget(target);
        OPEN.setVisible(true);
        OPEN.toFront();
        return OPEN;
    }

    public void setTarget(Target target)
    {
        this.target = target;
        refresh();
    }

    public Target getTarget() { return target; }
    public DlcChecker.Result getResult() { return result; }
    public DlcChecker.Index getIndex() { return index; }
    public String getReport() { return lastReport; }

    /** Reloads the manifests (loaded game files + manually loaded ones) and checks the target again. */
    public void refresh()
    {
        index = new DlcChecker.Index();
        try { index.merge(DlcChecker.loadedManifests()); }
        catch (Throwable ex) { index.problems.add("Couldn't look for .dlc files in the loaded files: " + ex.getMessage()); }
        index.merge(MANUAL);

        targetLabel.setText(target == null ? "(nothing)" : target.name + (target.kind == Kind.MOD ? "  (mod)" : target.kind == Kind.PLAN ? "  (plan)" : ""));
        manifestLabel.setText(index.describeSources());
        manifestLabel.setToolTipText(index.describeSources());

        result = null;
        DefaultTableModel model = new DefaultTableModel(COLUMNS, 0)
        {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        table.setModel(model);

        if (target == null)
        {
            setBanner("Pick a .plan or .mod to check.", new Color(0xE8E8E8), Color.DARK_GRAY);
            notes.setText(" ");
            lastReport = "";
            return;
        }

        if (index.isEmpty())
        {
            setBanner("No DLC manifest (.dlc) found. Open your game's file database (.map) and archives, or click Load .dlc... to pick one.",
                new Color(0xFFF3CD), new Color(0x6B4F00));
            notes.setText(" ");
            lastReport = "DLC Dependency Check: " + target.name + "\nNo DLC manifest (.dlc) loaded.\n";
            return;
        }

        try
        {
            DlcChecker.Databases loaded = DlcChecker.Databases.loaded();
            switch (target.kind)
            {
                case PLAN ->
                {
                    DlcChecker.Databases src = new DlcChecker.Databases();
                    FileData owner = target.entry.getSource();
                    src.add(owner);
                    for (FileData db : loaded.databases) src.add(db);
                    src.archives.addAll(loaded.archives);
                    result = DlcChecker.scanPlanEntry(target.entry, index, src);
                }
                case MOD -> result = DlcChecker.scanMod(target.name, target.mod, index, loaded);
                case FILE -> result = DlcChecker.scanFile(target.file, index, loaded);
            }
        }
        catch (Throwable ex)
        {
            setBanner("Couldn't check " + target.name + ": " + ex.getMessage(), new Color(0xF8D7DA), new Color(0x721C24));
            notes.setText(" ");
            lastReport = "DLC Dependency Check: " + target.name + "\nCouldn't check: " + ex + "\n";
            return;
        }

        for (DlcChecker.Hit h : result.hits)
        {
            String path = h.path == null ? "" : h.path;
            if (!h.type.isEmpty()) path = path.isEmpty() ? h.type : path + "  (" + h.type + ")";
            String refs = String.join(", ", h.referencedBy);
            if (!h.via.isEmpty()) refs += "  (through " + String.join(", ", h.via) + ")";
            model.addRow(new Object[] { h.packs(), h.locations(), h.guid.toString(), path, refs, h.reference(), h.flags() });
        }
        int[] widths = { 230, 170, 70, 210, 220, 110, 120 };
        for (int i = 0; i < widths.length && i < table.getColumnCount(); i++)
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);

        if (result.clean()) setBanner(result.summary(), new Color(0xD4EDDA), new Color(0x155724));
        else setBanner(result.summary(), new Color(0xFFF3CD), new Color(0x6B4F00));

        StringBuilder n = new StringBuilder("<html>");
        if (!result.unresolved.isEmpty())
            n.append(result.unresolved.size()).append(" hash dependenc").append(result.unresolved.size() == 1 ? "y" : "ies")
                .append(" couldn't be found in the mod or loaded files, so anything inside them couldn't be checked (not a DLC finding).<br>");
        for (String note : result.notes) n.append(escape(note)).append("<br>");
        for (String p : index.problems) n.append(escape(p)).append("<br>");
        n.append("</html>");
        notes.setText(n.toString());
        lastReport = result.report(index);
    }

    void setBanner(String text, Color bg, Color fg)
    {
        banner.setText(text);
        banner.setBackground(bg);
        banner.setForeground(fg);
    }

    public void addManifest(File file)
    {
        if (file == null) return;
        if (DlcChecker.loadManifestFile(MANUAL, file)) refresh();
        else
        {
            String problem = MANUAL.problems.isEmpty() ? file.getName() + " isn't a DLC manifest" : MANUAL.problems.get(MANUAL.problems.size() - 1);
            JOptionPane.showMessageDialog(this, problem, "Load .dlc...", JOptionPane.WARNING_MESSAGE);
            refresh();
        }
    }

    void chooseManifest()
    {
        File file = FileChooser.openFile(null, "dlc", false);
        if (file != null) addManifest(file);
    }

    public void checkFile(File file)
    {
        if (file != null) setTarget(Target.file(file));
    }

    void chooseTarget()
    {
        File[] files = FileChooser.openFileLegacy(null, new String[] { "plan", "mod" }, false, false);
        if (files != null && files.length > 0) checkFile(files[0]);
    }

    public String copyReport()
    {
        try
        {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(lastReport), null);
        }
        catch (Throwable ignored) { }
        return lastReport;
    }

    static String escape(String s)
    {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
