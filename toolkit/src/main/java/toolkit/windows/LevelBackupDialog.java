package toolkit.windows;

import toolkit.functions.ArchiveCallbacks;
import toolkit.functions.LevelBackup;
import toolkit.utilities.FileChooser;
import toolkit.utilities.ProgressTask;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.util.List;

/**
 * Tools > Level Backup to Level File...: opens a level backup (a file, or a folder of fragments),
 * lists the levels in it and writes the chosen level's resource (the RLevel .bin) to a folder, with
 * optional dependencies and JSON export, and can open the result in the Toolkit. See
 * {@link LevelBackup}.
 */
public final class LevelBackupDialog extends JDialog
{
    public final JTextField backupField = new JTextField(46);
    public final JTextField outputField = new JTextField(46);
    public final JLabel status = new JLabel(" ");
    final DefaultTableModel model = new DefaultTableModel(new String[] { "Level", "Author", "Resources",
        "Chunks", "Description" }, 0)
    {
        @Override
        public boolean isCellEditable(int row, int column) { return false; }
    };
    public final JTable table = new JTable(model);
    public final JCheckBox dependencies = new JCheckBox("Also extract everything the level uses (textures, plans, chunks)");
    public final JCheckBox json = new JCheckBox("Also export the level as JSON", true);
    public final JCheckBox open = new JCheckBox("Open the level in Toolkit when done", true);
    public final JButton convert = new JButton("Convert");

    /** When set (tests), result and error messages are not shown as dialogs. */
    public boolean quiet;
    public String lastMessage = "";
    private LevelBackup.Backup backup;
    private LevelBackup.Result lastResult;

    public static void open(Window owner)
    {
        new LevelBackupDialog(owner).setVisible(true);
    }

    public LevelBackupDialog(Window owner)
    {
        super(owner, "Level Backup to Level File", ModalityType.MODELESS);
        setName("levelBackupDialog");

        JLabel intro = new JLabel("<html><body style='width: 560px'>Turns an LBP level backup into the level " +
            "resource (the RLevel .bin) so you can open it in Toolkit and use <b>Export &gt; JSON</b> on it. " +
            "Pick the backup file, or the folder that holds its fragments (0, 1, 2 ...).</body></html>");
        intro.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));

        backupField.setName("levelBackupPath");
        backupField.setToolTipText("A level backup file, or a folder with its fragments (files named 0, 1, 2 ...)");
        backupField.addActionListener(e -> loadBackup(new File(backupField.getText().trim())));
        JButton file = new JButton("File...");
        file.setName("levelBackupFile");
        file.setToolTipText("Choose a level backup file");
        file.addActionListener(e ->
        {
            File chosen = FileChooser.openFile("level backup", null, false);
            if (chosen != null) loadBackup(chosen);
        });
        JButton folder = new JButton("Folder...");
        folder.setName("levelBackupFolder");
        folder.setToolTipText("Choose a folder that holds a level backup (fragments 0, 1, 2 ...)");
        folder.addActionListener(e ->
        {
            String chosen = FileChooser.openDirectory();
            if (chosen != null) loadBackup(new File(chosen));
        });
        JPanel source = row("Backup:", backupField, file, folder);

        status.setName("levelBackupStatus");
        status.setBorder(BorderFactory.createEmptyBorder(2, 12, 2, 12));

        table.setName("levelBackupTable");
        table.setToolTipText("The levels in the backup. Select the one to convert");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(220);
        table.getColumnModel().getColumn(1).setPreferredWidth(110);
        table.getColumnModel().getColumn(2).setPreferredWidth(70);
        table.getColumnModel().getColumn(3).setPreferredWidth(110);
        table.getColumnModel().getColumn(4).setPreferredWidth(300);
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setPreferredSize(new Dimension(700, 130));
        tableScroll.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12),
            tableScroll.getBorder()));

        outputField.setName("levelBackupOutput");
        outputField.setToolTipText("The folder the level (and anything else you ticked) is written to");
        JButton browse = new JButton("Browse...");
        browse.setName("levelBackupBrowse");
        browse.setToolTipText("Choose the output folder");
        browse.addActionListener(e ->
        {
            String chosen = FileChooser.openDirectory();
            if (chosen != null) outputField.setText(chosen);
        });
        JPanel output = row("Save to:", outputField, browse);

        dependencies.setName("levelBackupDependencies");
        dependencies.setToolTipText("Writes every texture, plan and chunk the level uses, as files in a folder and " +
                                    "together with the level in a .farc, so the level's links can be followed");
        json.setName("levelBackupJson");
        json.setToolTipText("Also writes the level as a .json file (the same as right-click > Export > JSON), one .json per " +
                            "streaming chunk with its objects, and NAME (all objects).json with every thing in the level");
        open.setName("levelBackupOpen");
        open.setToolTipText("Loads the level (as a .farc archive) in Toolkit so you can right-click it > Export > JSON");
        JPanel options = new JPanel();
        options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));
        options.setBorder(BorderFactory.createEmptyBorder(4, 18, 4, 12));
        options.add(dependencies);
        options.add(json);
        options.add(open);

        convert.setName("levelBackupConvert");
        convert.setToolTipText("Write the selected level to the output folder");
        convert.setEnabled(false);
        convert.addActionListener(e -> convert());
        JButton close = new JButton("Close");
        close.setName("levelBackupClose");
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(convert);
        buttons.add(close);

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(intro);
        top.add(source);
        top.add(status);
        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.add(output);
        bottom.add(options);
        bottom.add(buttons);

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(top, BorderLayout.NORTH);
        getContentPane().add(tableScroll, BorderLayout.CENTER);
        getContentPane().add(bottom, BorderLayout.SOUTH);
        pack();
        setLocationRelativeTo(owner);
    }

    private static JPanel row(String label, JComponent field, JComponent... buttons)
    {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        panel.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
        JLabel text = new JLabel(label);
        text.setPreferredSize(new Dimension(58, text.getPreferredSize().height));
        panel.add(text);
        panel.add(field);
        for (JComponent button : buttons) panel.add(button);
        return panel;
    }

    private void updateButtons()
    {
        LevelBackup.Level level = selected();
        convert.setEnabled(level != null && level.present);
    }

    public LevelBackup.Level selected()
    {
        int row = table.getSelectedRow();
        if (backup == null || row < 0 || row >= backup.levels.size()) return null;
        return backup.levels.get(row);
    }

    public LevelBackup.Result lastResult() { return lastResult; }

    /** Reads the backup (shows a progress dialog) and fills the level list. */
    public void loadBackup(File file)
    {
        backupField.setText(file.getAbsolutePath());
        model.setRowCount(0);
        backup = null;
        updateButtons();

        LevelBackup.Backup[] loaded = { null };
        ProgressTask.Outcome outcome = ProgressTask.run(this, "Level Backup",
            "Decrypting and reading " + file.getName() + "...", false, progress ->
        {
            progress.indeterminate();
            loaded[0] = LevelBackup.open(file);
        });
        if (outcome.error != null)
        {
            setStatus("Couldn't read this backup.");
            error(outcome.error.getMessage());
            return;
        }
        backup = loaded[0];
        List<LevelBackup.Level> levels = backup.levels;
        for (LevelBackup.Level level : levels)
            model.addRow(new Object[] { level.name, level.author,
                level.present ? String.valueOf(level.dependencyCount + 1) : "missing",
                level.chunkSummary(), level.description.replace('\n', ' ') });
        if (levels.isEmpty())
            setStatus(backup.layout + ", but there's no level in it.");
        else
        {
            int missing = 0;
            for (LevelBackup.Level level : levels) missing += level.missingChunks.size();
            setStatus(backup.layout + ": " + levels.size() + " level" + (levels.size() == 1 ? "" : "s") + "." +
                      (missing == 0 ? "" : " " + missing + " streaming chunk" + (missing == 1 ? " is" : "s are") +
                                           " missing from the backup."));
            table.setRowSelectionInterval(0, 0);
        }
        if (outputField.getText().isBlank())
        {
            File parent = file.isDirectory() ? file : file.getParentFile();
            outputField.setText(new File(parent, toolkit.utilities.SafeFilenames.sanitize(file.getName() + " level")).getAbsolutePath());
        }
        updateButtons();
    }

    /** Writes the selected level. Returns what was written, or null if nothing was (error / cancelled). */
    public LevelBackup.Result convert()
    {
        LevelBackup.Level level = selected();
        if (backup == null || level == null) return null;
        String text = outputField.getText().trim();
        if (text.isEmpty())
        {
            error("Choose a folder to save to.");
            return null;
        }
        File folder = new File(text);
        boolean withDependencies = dependencies.isSelected();
        boolean withJson = json.isSelected();
        boolean withOpen = open.isSelected();
        File existing = new File(folder, level.fileName() + ".bin");
        if (existing.exists() && !quiet)
        {
            int answer = JOptionPane.showConfirmDialog(this, existing.getName() + " already exists in that folder. " +
                "Replace it?", "Level Backup", JOptionPane.YES_NO_OPTION);
            if (answer != JOptionPane.YES_OPTION) return null;
        }

        LevelBackup.Result[] result = { null };
        ProgressTask.Outcome outcome = ProgressTask.run(this, "Level Backup", "Writing " + level.name + "...",
            true, progress ->
            result[0] = LevelBackup.extract(backup, level, folder, withDependencies, withJson, withOpen || withDependencies,
                progress));
        if (outcome.cancelled) return null;
        if (outcome.error != null)
        {
            error("Couldn't convert the level: " + outcome.error.getMessage());
            return null;
        }
        lastResult = result[0];

        StringBuilder summary = new StringBuilder("Wrote " + lastResult.levelFile.getName() + " to " +
                                                  folder.getAbsolutePath());
        if (lastResult.dependencies > 0) summary.append("\n" + lastResult.dependencies + " dependencies in " +
                                                       lastResult.dependencyFolder.getName());
        if (lastResult.jsonFile != null)
        {
            summary.append("\n" + lastResult.jsonFile.getName() + " (" + lastResult.jsonFile.length() / 1024 + " KB");
            if (lastResult.things >= 0) summary.append(", " + lastResult.things + (lastResult.things == 1 ? " thing" : " things") + " in the world");
            summary.append(")");
        }
        for (LevelBackup.ChunkInfo info : lastResult.chunks)
            summary.append("\nChunk " + info.hash.toString().substring(0, 8) + ": " + (info.present ?
                info.things + " things in " + info.objects + " objects" +
                (info.failedObjects > 0 ? " (" + info.failedObjects + " objects couldn't be read)" : "") : "missing from the backup"));
        if (lastResult.allObjectsFile != null)
            summary.append("\n" + lastResult.allObjectsFile.getName() + " (" + lastResult.allObjectsFile.length() / 1024 + " KB)");
        for (String note : lastResult.notes) summary.append("\n").append(note);
        lastMessage = summary.toString();
        setStatus("Done: " + lastResult.levelFile.getName());
        if (!quiet) JOptionPane.showMessageDialog(this, lastMessage, "Level Backup", JOptionPane.INFORMATION_MESSAGE);

        if (withOpen && lastResult.archiveFile != null && Toolkit.INSTANCE != null)
            ArchiveCallbacks.loadFileArchive(lastResult.archiveFile);
        return lastResult;
    }

    private void setStatus(String text)
    {
        status.setText(text);
    }

    private void error(String message)
    {
        lastMessage = message;
        if (!quiet)
            JOptionPane.showMessageDialog(this, message, "Level Backup", JOptionPane.ERROR_MESSAGE);
    }

}
