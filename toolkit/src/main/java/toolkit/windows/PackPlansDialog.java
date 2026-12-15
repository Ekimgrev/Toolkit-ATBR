package toolkit.windows;

import cwlib.types.mods.GameFiles;
import cwlib.types.mods.GamePlanPack;
import cwlib.types.mods.ModPlatform;
import toolkit.utilities.FileChooser;
import toolkit.utilities.ProgressTask;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Tools > Pack Game Plans into Mod...: packs plans taken from your own game files (all the
 * instruments, the instruments found by name, or a list of your own) and every file they depend on
 * into ONE mod, each plan as its own inventory item. The work is {@link GamePlanPack}; the same job
 * runs from the command line as executables.PackInstruments. Runs in the background with the
 * progress dialog, then shows a summary with a way to see what was missing or skipped.
 */
public final class PackPlansDialog extends JDialog
{
    private static PackPlansDialog current;

    static final String NOTHING_LOADED = "Load your game data in Toolkit first. Open the game's file database (the .map) and its " +
        "archives (the .farc files) with File > Open, then come back to Tools > Pack Game Plans into Mod.";

    static final String PRESET_ALL = "All instruments";
    static final String PRESET_FILTER = "Instruments by name filter";
    static final String PRESET_CUSTOM = "Custom list file...";

    public final JLabel gameInfo = new JLabel();
    public final JComboBox<String> preset = new JComboBox<>();
    public final JTextField listField = new JTextField(40);
    public final JButton listBrowse = new JButton("Browse...");
    public final JTextField titleField = new JTextField(40);
    public final JTextField authorField = new JTextField(40);
    public final JComboBox<ModPlatform> platform = new JComboBox<>(ModPlatform.values());
    public final JTextField outputField = new JTextField(40);
    public final JLabel status = new JLabel(" ");
    public final JButton packButton = new JButton("Pack");

    /** When set (tests), summary and error messages are stored instead of shown as dialogs. */
    public boolean quiet;
    public String lastMessage = "";
    public String lastSummary = "";
    public String lastDetails = "";
    public GamePlanPack.Outcome lastOutcome;
    /** Set when a pack has finished (done, failed or cancelled); tests wait on it. */
    public volatile boolean finished;

    private String lastDefaultTitle = "";
    private final int listSize;

    public static void open(Window owner)
    {
        if (current != null && current.isDisplayable())
        {
            current.toFront();
            return;
        }
        if (GameFiles.loadedCounts()[0] == 0)
        {
            JOptionPane.showMessageDialog(owner, NOTHING_LOADED, "Pack Game Plans", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        current = new PackPlansDialog(owner);
        current.setVisible(true);
    }

    public PackPlansDialog(Window owner)
    {
        super(owner, "Pack Game Plans into Mod", ModalityType.MODELESS);
        setName("packPlansDialog");
        int size = 0;
        try { size = GamePlanPack.builtInInstrumentList().size(); }
        catch (GamePlanPack.PackException ex) { /* the preset then names no count */ }
        listSize = size;

        preset.addItem(PRESET_ALL + (size > 0 ? " (" + size + ")" : ""));
        preset.addItem(PRESET_FILTER);
        preset.addItem(PRESET_CUSTOM);

        JLabel intro = new JLabel("<html><body style='width: 520px'>Packs plans from the <b>game data you have loaded in " +
            "Toolkit</b>, and every file they use, into one mod. Each plan shows up as its own item when the mod is " +
            "installed. Nothing in your game files is changed.</body></html>");
        intro.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));

        int[] loaded = GameFiles.loadedCounts();
        gameInfo.setName("packPlansGameInfo");
        gameInfo.setText(loaded[0] > 0 ? loaded[0] + " files and " + loaded[1] + " archive" + (loaded[1] == 1 ? "" : "s") +
                                         " loaded in Toolkit" : "Nothing loaded in Toolkit yet");
        gameInfo.setToolTipText("The game's file database (.map) and archives (.farc) you opened in Toolkit. Plans and the files " +
                                "they use are read from these");

        preset.setName("packPlansPreset");
        preset.setToolTipText("Which plans to pack: the built-in list of every instrument, every plan whose file name starts with " +
                              "instr_ or contains \"instrument\", or your own list (a text file with one game path per line)");
        preset.addActionListener(e -> presetChanged());
        listField.setName("packPlansList");
        listField.setToolTipText("A text file with one game path per line (lines starting with # are ignored)");
        listBrowse.setName("packPlansListBrowse");
        listBrowse.setToolTipText("Choose the list file");
        listBrowse.addActionListener(e ->
        {
            File chosen = FileChooser.openFile(null, "txt", false);
            if (chosen != null) listField.setText(chosen.getAbsolutePath());
        });

        titleField.setName("packPlansTitle");
        titleField.setToolTipText("The mod's title");
        authorField.setName("packPlansAuthor");
        authorField.setToolTipText("The mod's author");
        authorField.setText("Toolkit-ATBR");
        platform.setName("packPlansPlatform");
        platform.setToolTipText("The console the game files are from, stored in the mod");
        platform.setSelectedItem(ModPlatform.PS4);

        outputField.setName("packPlansOutput");
        outputField.setToolTipText("Where the .mod is saved");
        outputField.setText(FileChooser.getHomePath(suggestedName() + ".mod"));
        JButton browse = new JButton("Browse...");
        browse.setName("packPlansBrowse");
        browse.setToolTipText("Choose where to save the mod");
        browse.addActionListener(e ->
        {
            File chosen = FileChooser.openFile(suggestedName() + ".mod", "mod", true);
            if (chosen != null) outputField.setText(chosen.getAbsolutePath());
        });

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
        int row = 0;
        addRow(form, row++, "Game data:", gameInfo);
        addRow(form, row++, "Pack:", preset);
        addRow(form, row++, "List file:", listField, listBrowse);
        addRow(form, row++, "Title:", titleField);
        addRow(form, row++, "Author:", authorField);
        addRow(form, row++, "Platform:", platform);
        addRow(form, row++, "Save to:", outputField, browse);

        status.setName("packPlansStatus");
        status.setBorder(BorderFactory.createEmptyBorder(4, 12, 2, 12));

        packButton.setName("packPlansPack");
        packButton.setToolTipText("Pack the plans and everything they use into the mod");
        packButton.addActionListener(e -> packNow());
        JButton close = new JButton("Close");
        close.setName("packPlansClose");
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(packButton);
        buttons.add(close);

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        JPanel buttonRow = new JPanel(new BorderLayout());
        buttonRow.add(buttons, BorderLayout.EAST);
        for (JComponent part : new JComponent[] { intro, form, status, buttonRow })
        {
            part.setAlignmentX(Component.LEFT_ALIGNMENT);
            content.add(part);
        }
        getContentPane().add(content);
        getRootPane().setDefaultButton(packButton);
        presetChanged();
        pack();
        setLocationRelativeTo(owner);
    }

    private static void addRow(JPanel panel, int row, String label, JComponent field, JComponent... buttons)
    {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row;
        c.insets = new Insets(2, 0, 2, 6);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        JLabel text = new JLabel(label);
        text.setPreferredSize(new Dimension(72, text.getPreferredSize().height));
        panel.add(text, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        panel.add(field, c);
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        for (JComponent button : buttons)
        {
            c.gridx++;
            panel.add(button, c);
        }
    }

    private String suggestedName()
    {
        return preset.getSelectedIndex() == 0 ? "LBP3-Instruments-all" : preset.getSelectedIndex() == 1 ?
            "LBP3-Instruments-by-name" : "Game-plans";
    }

    private void presetChanged()
    {
        int index = preset.getSelectedIndex();
        boolean custom = index == 2;
        listField.setEnabled(custom);
        listBrowse.setEnabled(custom);
        String defaultTitle = index == 0 ? "LBP3 Instruments (all)" : index == 1 ? "LBP3 Instruments (by name)" : "Game Plans";
        if (titleField.getText().isBlank() || titleField.getText().equals(lastDefaultTitle)) titleField.setText(defaultTitle);
        lastDefaultTitle = defaultTitle;
    }

    /**
     * Packs with the dialog's settings. Shows the summary (or a friendly error) and returns the outcome,
     * or null when nothing was written (error or cancelled).
     */
    public GamePlanPack.Outcome packNow()
    {
        finished = false;
        try { return doPack(); }
        finally { finished = true; }
    }

    private GamePlanPack.Outcome doPack()
    {
        GamePlanPack.Job job = new GamePlanPack.Job();
        job.useLoaded = true;
        if (GameFiles.loadedCounts()[0] == 0)
        {
            error(NOTHING_LOADED);
            return null;
        }
        int index = preset.getSelectedIndex();
        job.useList = index != 1;
        job.filter = index == 1;
        if (index == 2)
        {
            if (listField.getText().isBlank())
            {
                error("Choose the list file (a text file with one game path per line), or pick another preset.");
                return null;
            }
            job.listFile = new File(listField.getText().trim());
            if (!job.listFile.isFile())
            {
                error("Can't find the list file " + job.listFile.getPath() + ".");
                return null;
            }
        }
        String out = outputField.getText().trim();
        if (out.isEmpty())
        {
            error("Choose where to save the mod.");
            return null;
        }
        job.output = new File(out.endsWith(".mod") ? out : out + ".mod");
        if (job.output.isDirectory())
        {
            error("The save location is a folder. Choose a file name ending in .mod.");
            return null;
        }
        if (!quiet && !Toolkit.INSTANCE.confirmOverwrite(job.output)) return null;
        job.options.title = titleField.getText().isBlank() ? "Game Plans" : titleField.getText().trim();
        job.options.author = authorField.getText().trim();
        job.options.platform = (ModPlatform) platform.getSelectedItem();

        GamePlanPack.Outcome[] box = { null };
        setStatus("Packing...");
        ProgressTask.Outcome outcome = ProgressTask.run(this, "Pack Game Plans", "Loading game files...", true, progress ->
        {
            try
            {
                box[0] = GamePlanPack.run(job, new GamePlanPack.Progress()
                {
                    public void report(int current, int total, String message)
                    {
                        if (total > 0) progress.item(current, total, message);
                        else
                        {
                            progress.indeterminate();
                            if (message != null) progress.message(message);
                        }
                    }
                    public boolean cancelled() { return progress.cancelled(); }
                }, null);
            }
            catch (OutOfMemoryError oom)
            {
                throw new GamePlanPack.PackException("Toolkit ran out of memory. Close other programs and start Toolkit with " +
                    "more memory (java -Xmx4g -jar ...).");
            }
        });
        if (outcome.cancelled)
        {
            setStatus("Cancelled: nothing was saved.");
            lastMessage = "Cancelled: nothing was saved.";
            if (!quiet) JOptionPane.showMessageDialog(this, lastMessage, "Pack Game Plans", JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        if (outcome.error != null)
        {
            if (!(outcome.error instanceof GamePlanPack.PackException)) outcome.error.printStackTrace();
            error(outcome.error instanceof GamePlanPack.PackException ? outcome.error.getMessage() :
                "Something went wrong while packing: " + friendly(outcome.error) + "\nNothing was saved. The details are in " +
                "the console output.");
            return null;
        }
        lastOutcome = box[0];
        showSummary(box[0]);
        return box[0];
    }

    private static String friendly(Throwable ex)
    {
        String text = ex.getMessage();
        return text == null || text.isBlank() ? ex.getClass().getSimpleName() : text;
    }

    // ------------------------------------------------------------------ results

    static String summaryOf(GamePlanPack.Outcome o)
    {
        GamePlanPack.Result r = o.result;
        StringBuilder s = new StringBuilder();
        s.append("Packed ").append(r.planCount).append(" of ").append(r.plans.size()).append(" plans into ")
            .append(o.output.getName()).append(".\n");
        s.append("Inventory items: ").append(r.inventoryEntries).append("\n");
        s.append("Files in the mod: ").append(r.files).append("\n");
        s.append(String.format("Size: %.1f MB (data %.1f MB)%n", o.fileBytes / 1048576.0, r.bytes / 1048576.0));
        if (o.verification == null) s.append("Check: skipped\n");
        else if (o.checkPassed()) s.append("Check: passed (every file's SHA1 and every reference verified)\n");
        else s.append("Check: FAILED, see the details\n");
        if (!o.notPacked.isEmpty()) s.append(o.notPacked.size()).append(" plan(s) couldn't be found or read\n");
        if (!r.missing.isEmpty()) s.append(r.missing.size()).append(" file(s) they use couldn't be found and were skipped\n");
        return s.toString().trim();
    }

    static String detailsOf(GamePlanPack.Outcome o)
    {
        GamePlanPack.Result r = o.result;
        StringBuilder s = new StringBuilder();
        s.append("Saved to ").append(o.output.getAbsolutePath()).append("\n");
        s.append("Mod ID: ").append(r.mod.getConfig().ID).append(", platform ").append(r.mod.getConfig().getPlatform()).append("\n");
        s.append("Language for names: ").append(o.language == null ? "none found (names come from file names)" : o.language).append("\n");
        s.append("Plan revisions: ").append(r.revisions).append("\n\n");
        s.append("Plans not packed (").append(o.notPacked.size()).append("):\n");
        for (GamePlanPack.PlanResult p : o.notPacked) s.append("  ").append(p.requested).append(" - ").append(p.problem).append("\n");
        if (o.notPacked.isEmpty()) s.append("  none\n");
        s.append("\nFiles skipped because they couldn't be found (").append(r.missing.size()).append("):\n");
        for (String line : r.missing) s.append("  ").append(line).append("\n");
        if (r.missing.isEmpty()) s.append("  none\n");
        if (!r.excluded.isEmpty())
        {
            s.append("\nLeft out on purpose (").append(r.excluded.size()).append("):\n");
            for (String line : r.excluded) s.append("  ").append(line).append("\n");
        }
        if (r.sha1Differences > 0)
            s.append("\n").append(r.sha1Differences).append(" file(s) differ from the SHA1 the map lists (stored as found).\n");
        s.append("\nFiles by type:\n");
        for (Map.Entry<String, Integer> e : r.typeCounts.entrySet())
            s.append(String.format("  %-18s %6d files %9.1f MB%n", e.getKey(), e.getValue(), r.typeBytes.get(e.getKey()) / 1048576.0));
        s.append("\nCheck of the written mod:\n");
        GamePlanPack.Verification v = o.verification;
        if (v == null) s.append("  skipped\n");
        else
        {
            s.append(String.format("  rows %d, plans %d, inventory items %d, platform %s%n", v.rows, v.plans, v.inventoryEntries, v.platform));
            s.append(String.format("  SHA1 mismatches %d, rows without data %d, unresolved references %d, inventory problems %d%n",
                v.sha1Mismatches.size(), v.noData.size(), v.unresolved.size(), v.inventoryProblems.size()));
            for (int i = 0; i < v.unresolved.size() && i < 50; ++i) s.append("    unresolved: ").append(v.unresolved.get(i)).append("\n");
            for (String line : v.inventoryProblems) s.append("    inventory: ").append(line).append("\n");
        }
        return s.toString();
    }

    private void showSummary(GamePlanPack.Outcome o)
    {
        lastSummary = summaryOf(o);
        lastDetails = detailsOf(o);
        lastMessage = lastSummary;
        setStatus("Done: " + o.output.getName());
        if (quiet) return;
        boolean problems = !o.notPacked.isEmpty() || !o.result.missing.isEmpty() || (o.verification != null && !o.checkPassed());
        Object[] options = problems ? new Object[] { "Show details...", "OK" } : new Object[] { "OK", "Show details..." };
        int choice = JOptionPane.showOptionDialog(this, lastSummary, "Pack Game Plans", JOptionPane.DEFAULT_OPTION,
            o.verification != null && !o.checkPassed() ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE,
            null, options, options[0]);
        if (choice >= 0 && "Show details...".equals(options[choice])) showDetails();
    }

    /** The scrollable list of missing and skipped files. */
    public void showDetails()
    {
        JTextArea area = new JTextArea(lastDetails, 24, 90);
        area.setName("packPlansDetailsText");
        area.setEditable(false);
        area.setCaretPosition(0);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JOptionPane.showMessageDialog(this, new JScrollPane(area), "Pack Game Plans: details", JOptionPane.PLAIN_MESSAGE);
    }

    private void setStatus(String text) { status.setText(text); }

    private void error(String message)
    {
        lastMessage = message;
        setStatus("Couldn't pack.");
        if (!quiet)
            JOptionPane.showMessageDialog(this, message, "Pack Game Plans", JOptionPane.ERROR_MESSAGE);
    }
}
