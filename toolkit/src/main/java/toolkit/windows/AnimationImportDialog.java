package toolkit.windows;

import configurations.Config;
import cwlib.io.imports.anim.*;
import cwlib.resources.RAnimation;
import cwlib.resources.RMesh;
import cwlib.types.SerializedResource;
import cwlib.types.data.Revision;
import toolkit.utilities.FileChooser;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;

/**
 * Import Animation (.fbx / .glb): reads a Mixamo (or other) animation, maps its bones onto Sackboy's
 * Bip01 skeleton and retargets it. Components are named (anim...) for the GUI tests.
 */
public final class AnimationImportDialog extends JDialog
{
    public static final String TITLE = "Import Animation (.fbx / .glb)";
    public static final String WARNING_TEXT = "Only Mixamo animations for Sackboy are guaranteed to work.";
    public static final String WARNING_DETAIL = "LBP3's other characters (OddSock, Toggle, Swoop) aren't humanoid, and " +
        "animations from other rigs may need manual bone mapping and aren't guaranteed to retarget cleanly.";
    public static final String NON_MIXAMO_TEXT = "This file is NOT a Mixamo rig: the import is best effort only.";
    public static final String NON_MIXAMO_DETAIL = "Bones were matched by name guesses. Check every row of the bone mapping " +
        "table below; the result is not guaranteed to look right in game.";

    private final JLabel warning = new JLabel();
    private final JTextField sourceField = new JTextField(30), targetField = new JTextField(30);
    private final JComboBox<SourceRig.Clip> clip = new JComboBox<>();
    private final JSpinner fps = new JSpinner(new SpinnerNumberModel(30, 1, 120, 1));
    private final JCheckBox loop = new JCheckBox("Loop", true), inPlace = new JCheckBox("In place (lock XZ root motion)", false);
    private final JSpinner hipScale = new JSpinner(new SpinnerNumberModel(1.0, 0.0, 10.0, 0.05));
    private final DefaultTableModel model = new DefaultTableModel(new Object[] { "Source bone", "Target bone (Bip01)" }, 0)
    {
        @Override public boolean isCellEditable(int row, int column) { return column == 1; }
    };
    private final JTable table = new JTable(model);
    private final JComboBox<String> targetEditor = new JComboBox<>();
    private final JComboBox<String> presets = new JComboBox<>();
    private final JLabel summary = new JLabel(" ");
    private final JButton importButton = new JButton("Import");
    private final JButton previewButton = new JButton("Preview...");

    private SourceRig source;
    private TargetSkeleton target;
    private Revision targetRevision;
    private boolean mixamo = true;
    private AnimationRetargeter.Result result;

    public AnimationImportDialog(Window owner, String okLabel, TargetSkeleton target, Revision revision)
    {
        super(owner, TITLE, ModalityType.APPLICATION_MODAL);
        name(warning, "animWarning"); name(sourceField, "animSource"); name(targetField, "animTarget"); name(clip, "animClip");
        name(fps, "animFps"); name(loop, "animLoop"); name(inPlace, "animInPlace"); name(hipScale, "animHipScale");
        name(table, "animMapping"); name(presets, "animPresets"); name(summary, "animSummary"); name(importButton, "animImport");
        importButton.setText(okLabel);
        sourceField.setEditable(false); targetField.setEditable(false);

        warning.setOpaque(true);
        warning.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0xC08000), 2),
            BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        warning.setToolTipText("Mixamo rigs map 1-to-1 onto Sackboy's Bip01 skeleton; anything else is matched by name guesses");
        updateWarning();

        JButton browseSource = new JButton("Choose .fbx / .glb...");
        browseSource.setName("animBrowseSource");
        browseSource.setToolTipText("Pick the animation: a binary FBX (Mixamo: Format FBX Binary, Skin: With or Without) or a .glb/.gltf");
        browseSource.addActionListener(e ->
        {
            File f = FileChooser.openFile("animation.fbx", "fbx,glb,gltf", false);
            if (f != null) tryRun(() -> loadSource(f));
        });
        JButton browseTarget = new JButton("Choose skeleton...");
        browseTarget.setName("animBrowseTarget");
        browseTarget.setToolTipText("The skeleton to retarget onto: an .anim or .mol extracted from your game data, or a .glb " +
            "exported from a Sackboy mesh here (Export > glTF)");
        browseTarget.addActionListener(e ->
        {
            File f = FileChooser.openFile("sackboy.glb", "glb,gltf,anim,mol", false);
            if (f != null) tryRun(() -> loadTarget(f));
        });

        sourceField.setToolTipText("The animation file being imported");
        targetField.setToolTipText("The skeleton (bone hashes and rest pose) the animation is retargeted onto");
        clip.setToolTipText("Which animation clip (take) in the file to import");
        fps.setToolTipText("Frames per second to resample the animation at (defaults to the target .anim's rate, or 30)");
        loop.setToolTipText("The animation loops: a last frame that repeats the first is dropped so the loop doesn't hitch");
        inPlace.setToolTipText("Remove horizontal root motion so the animation plays on the spot (vertical bobbing is kept)");
        hipScale.setToolTipText("Extra multiplier on root/hip motion; 1.0 = scaled to Sackboy's hip height automatically");
        table.setToolTipText("Which Sackboy bone each source bone drives; pick (not mapped) to ignore a bone");
        presets.setToolTipText("Saved bone mappings (stored in config.json)");
        summary.setToolTipText("How many bones are mapped, left at rest or unused");
        importButton.setToolTipText("Retarget and import the animation");
        table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(targetEditor));
        table.setRowHeight(20);
        model.addTableModelListener(e -> updateSummary());

        JButton save = button("Save Preset...", "animPresetSave", "Save the current bone mapping as a named preset",
            () -> { String n = JOptionPane.showInputDialog(this, "Preset name:", "Bone mapping preset", JOptionPane.PLAIN_MESSAGE);
                    if (n != null && !n.isBlank()) savePreset(n.trim()); });
        JButton load = button("Load", "animPresetLoad", "Apply the selected preset to the bone mapping table",
            () -> { if (presets.getSelectedItem() != null) loadPreset((String) presets.getSelectedItem()); });
        JButton delete = button("Delete", "animPresetDelete", "Delete the selected preset",
            () -> { if (presets.getSelectedItem() != null) deletePreset((String) presets.getSelectedItem()); });
        JButton auto = button("Auto-Map", "animAutoMap", "Redo the automatic mapping (Mixamo table, else name matching)", this::autoMap);
        presets.setPrototypeDisplayValue("My mapping preset name");
        refreshPresets();

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4); c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL;
        int y = 0;
        c.gridx = 0; c.gridy = y++; c.gridwidth = 3; c.weightx = 1; form.add(warning, c); c.gridwidth = 1; c.weightx = 0;
        row(form, c, y++, "Animation file:", sourceField, browseSource);
        row(form, c, y++, "Target skeleton:", targetField, browseTarget);
        row(form, c, y++, "Clip:", clip, null);
        JPanel opts = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        opts.add(new JLabel("FPS:")); opts.add(fps); opts.add(loop); opts.add(inPlace); opts.add(new JLabel("Hip motion scale:")); opts.add(hipScale);
        c.gridx = 0; c.gridy = y++; c.gridwidth = 3; form.add(opts, c);
        JPanel presetRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        presetRow.add(new JLabel("Mapping preset:")); presetRow.add(presets); presetRow.add(load); presetRow.add(save); presetRow.add(delete); presetRow.add(auto);
        c.gridy = y++; form.add(presetRow, c);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(640, 260));
        c.gridy = y++; c.fill = GridBagConstraints.BOTH; c.weighty = 1; form.add(scroll, c);
        c.gridy = y; c.weighty = 0; c.fill = GridBagConstraints.HORIZONTAL; form.add(summary, c);

        JButton cancel = new JButton("Cancel");
        cancel.setToolTipText("Close without importing");
        cancel.addActionListener(e -> { result = null; dispose(); });
        importButton.addActionListener(e -> tryRun(() -> { result = runImport(); dispose(); }));
        previewButton.setName("animPreview");
        previewButton.setToolTipText("Retarget with the current settings in memory (nothing is saved) and play the result " +
            "as a 3D skeleton, to check the retarget before importing");
        previewButton.addActionListener(e -> tryRun(this::preview));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(previewButton); buttons.add(importButton); buttons.add(cancel);

        JPanel root = new JPanel(new BorderLayout());
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(form, BorderLayout.CENTER); root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        if (target != null) setTarget(target, target.source, revision);
        updateSummary();
        pack();
        setLocationRelativeTo(owner);
    }

    // ---- API (also used by the tests) ----

    public void loadSource(File file) throws Exception
    {
        String n = file.getName().toLowerCase(Locale.ROOT);
        setSource(n.endsWith(".fbx") ? FbxAnimationReader.read(Files.readAllBytes(file.toPath()))
                                     : GltfAnimationReader.read(file.toPath()), file.getName());
    }

    /** Uses an already-read source rig (label is shown as the animation file). */
    public void setSource(SourceRig rig, String label)
    {
        source = rig;
        sourceField.setText(label);
        clip.removeAllItems();
        for (SourceRig.Clip cl : source.clips) clip.addItem(cl);
        clip.setEnabled(source.clips.size() > 1);
        mixamo = BoneMapping.isMixamo(source.names());
        updateWarning();
        autoMap();
    }

    public void loadTarget(File file) throws Exception
    {
        String n = file.getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".glb") || n.endsWith(".gltf")) { setTarget(TargetSkeleton.fromGltf(file.toPath()), file.getName(), null); return; }
        SerializedResource res = new SerializedResource(file.getAbsolutePath());
        if (n.endsWith(".mol")) setTarget(TargetSkeleton.fromMesh(res.loadResource(RMesh.class), file.getName()), file.getName(), res.getRevision());
        else setTarget(TargetSkeleton.fromAnimation(res.loadResource(RAnimation.class), file.getName()), file.getName(), res.getRevision());
    }

    public void setTarget(TargetSkeleton t, String label, Revision revision)
    {
        target = t;
        targetRevision = revision;
        targetField.setText(label);
        fps.setValue(Math.max(1, Math.min(120, t.fps)));
        targetEditor.removeAllItems();
        targetEditor.addItem(BoneMapping.UNMAPPED);
        for (String name : t.names) targetEditor.addItem(name);
        if (source != null) autoMap();
    }

    public void autoMap()
    {
        if (source == null) return;
        Set<String> names = target == null ? new LinkedHashSet<>(TargetSkeleton.BIP01) : new LinkedHashSet<>(Arrays.asList(target.names));
        setMapping(BoneMapping.auto(source.names(), names));
    }

    public LinkedHashMap<String, String> getMapping()
    {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
        LinkedHashMap<String, String> m = new LinkedHashMap<>();
        for (int r = 0; r < model.getRowCount(); r++) m.put((String) model.getValueAt(r, 0), (String) model.getValueAt(r, 1));
        return m;
    }

    public void setMapping(Map<String, String> mapping)
    {
        model.setRowCount(0);
        List<String> rows = source != null ? source.names() : new ArrayList<>(mapping.keySet());
        for (String s : rows) model.addRow(new Object[] { s, mapping.getOrDefault(s, BoneMapping.UNMAPPED) });
        updateSummary();
    }

    public void savePreset(String name)
    {
        Config.instance.animationMappingPresets.put(name, new LinkedHashMap<>(getMapping()));
        Config.save();
        refreshPresets();
        presets.setSelectedItem(name);
    }

    public boolean loadPreset(String name)
    {
        Map<String, String> p = Config.instance.animationMappingPresets.get(name);
        if (p == null) return false;
        LinkedHashMap<String, String> m = getMapping();
        for (String k : m.keySet()) if (p.containsKey(k)) m.put(k, p.get(k));
        setMapping(m);
        return true;
    }

    public void deletePreset(String name)
    {
        Config.instance.animationMappingPresets.remove(name);
        Config.save();
        refreshPresets();
    }

    public AnimationRetargeter.Result runImport()
    {
        if (source == null) throw new IllegalStateException("Choose an animation file first");
        if (target == null) throw new IllegalStateException("Choose a target skeleton first (an .anim, .mol or Sackboy .glb)");
        AnimationRetargeter.Options o = new AnimationRetargeter.Options();
        o.clip = Math.max(0, clip.getSelectedIndex());
        o.fps = (Integer) fps.getValue();
        o.loop = loop.isSelected();
        o.inPlace = inPlace.isSelected();
        o.hipScale = ((Number) hipScale.getValue()).doubleValue();
        return AnimationRetargeter.retarget(source, target, getMapping(), o);
    }

    /** Preview...: retargets in memory with the current settings and opens the skeleton preview. Writes nothing. */
    public AnimationPreviewDialog preview()
    {
        AnimationRetargeter.Result r = runImport();
        return AnimationPreviewDialog.open(this, (sourceField.getText().isBlank() ? "retarget" : sourceField.getText()) +
            " (retarget preview, not saved)", r.animation);
    }

    public AnimationRetargeter.Result getResult() { return result; }
    public Revision getTargetRevision() { return targetRevision; }
    public boolean isMixamo() { return mixamo; }
    public String getWarningText() { return warning.getText(); }

    // ---- helpers ----

    private void updateWarning()
    {
        String base = "<b>&#9888; " + WARNING_TEXT + "</b><br>" + WARNING_DETAIL;
        if (!mixamo)
        {
            warning.setBackground(new Color(0xFFD6D6)); warning.setForeground(new Color(0x700000));
            warning.setText("<html><div style='width:560px'>" + base + "<br><br><b>" + NON_MIXAMO_TEXT + "</b> " + NON_MIXAMO_DETAIL + "</div></html>");
        }
        else
        {
            warning.setBackground(new Color(0xFFF3C4)); warning.setForeground(new Color(0x4A3600));
            warning.setText("<html><div style='width:560px'>" + base + "</div></html>");
        }
    }

    private void updateSummary()
    {
        if (source == null) { summary.setText("Choose an animation file to see the bone mapping."); return; }
        Map<String, String> m = new LinkedHashMap<>();
        for (int r = 0; r < model.getRowCount(); r++) m.put((String) model.getValueAt(r, 0), (String) model.getValueAt(r, 1));
        Set<String> mapped = new TreeSet<>();
        for (String v : m.values()) if (v != null && !v.equals(BoneMapping.UNMAPPED)) mapped.add(v);
        List<String> core = new ArrayList<>();
        for (String b : BoneMapping.mixamoTable().values()) if (!mapped.contains(b) && !core.contains(b)
            && (target == null || target.indexOf(b) >= 0)) core.add(b);
        summary.setText("<html>" + (mixamo ? "Mixamo rig detected. " : "<b>Not a Mixamo rig.</b> ") + mapped.size() +
            " Sackboy bones mapped from " + m.values().stream().filter(v -> v != null && !v.equals(BoneMapping.UNMAPPED)).count() +
            " source bones; " + (m.size() - m.values().stream().filter(v -> v != null && !v.equals(BoneMapping.UNMAPPED)).count()) +
            " source bones unused." + (core.isEmpty() ? " All body bones mapped." : " Unmapped body bones (stay at rest): " + String.join(", ", core)) + "</html>");
    }

    private void refreshPresets()
    {
        presets.removeAllItems();
        for (String k : Config.instance.animationMappingPresets.keySet()) presets.addItem(k);
    }

    private interface Action { void run() throws Exception; }

    private void tryRun(Action a)
    {
        try { a.run(); }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, ex.getMessage() == null ? ex.toString() : ex.getMessage(), TITLE, JOptionPane.ERROR_MESSAGE);
        }
    }

    private static JButton button(String text, String name, String tip, Runnable r)
    {
        JButton b = new JButton(text);
        b.setName(name); b.setToolTipText(tip); b.addActionListener(e -> r.run());
        return b;
    }

    private static void row(JPanel p, GridBagConstraints c, int y, String label, JComponent field, JComponent extra)
    {
        c.gridy = y; c.gridx = 0; c.gridwidth = 1; c.weightx = 0; p.add(new JLabel(label), c);
        c.gridx = 1; c.weightx = 1; c.gridwidth = extra == null ? 2 : 1; p.add(field, c);
        if (extra != null) { c.gridx = 2; c.weightx = 0; c.gridwidth = 1; p.add(extra, c); }
        c.gridwidth = 1;
    }

    private static void name(Component c, String n) { c.setName(n); }
}
