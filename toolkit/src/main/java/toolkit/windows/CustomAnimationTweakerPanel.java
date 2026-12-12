package toolkit.windows;

import cwlib.io.imports.anim.AnimationRetargeter;
import toolkit.templates.CustomAnimationTweaker;
import toolkit.templates.CustomMaterial;
import toolkit.templates.ModTemplates;
import toolkit.templates.TemplateBases;
import toolkit.templates.TemplateCatalog;
import toolkit.utilities.FileChooser;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The form of File &gt; New &gt; From Template &gt; Custom Animation Tweaker: the item's details and
 * icon, the animation (a Mixamo .fbx / .glb retargeted onto Sackboy, or an .anim), the base
 * Animation Tweaker and its playback settings. {@link #toRequest()} turns it into a
 * {@link CustomAnimationTweaker.Request}. Components are named (cat...) for the GUI tests.
 */
public final class CustomAnimationTweakerPanel extends JPanel
{
    public static final String TITLE = "New Custom Animation Tweaker";

    private final JTextField title = new JTextField("My Animation", 24), author = new JTextField(24);
    private final JTextArea description = new JTextArea("Plays a custom animation on Sackboy.", 3, 24);
    private final JTextField icon = new JTextField(24), animation = new JTextField(24), skeleton = new JTextField(24),
        baseFile = new JTextField(24);
    private final JComboBox<CustomAnimationTweaker.SourceKind> source = new JComboBox<>(CustomAnimationTweaker.SourceKind.values());
    private final JComboBox<CustomAnimationTweaker.BaseKind> base = new JComboBox<>(CustomAnimationTweaker.BaseKind.values());
    private final JLabel warning = new JLabel(), baseStatus = new JLabel(" "), mappingStatus = new JLabel("Bone mapping: automatic");
    private final JSpinner fps = new JSpinner(new SpinnerNumberModel(0, 0, 120, 1));
    private final JCheckBox loop = new JCheckBox("Loop", true), inPlace = new JCheckBox("In place", false),
        keepFace = new JCheckBox("Keep the base animation's face (morph) rest pose", true);
    private final JSpinner hipScale = new JSpinner(new SpinnerNumberModel(1.0, 0.0, 10.0, 0.05));
    private final JButton mappingButton = new JButton("Bone Mapping...");
    private final JButton previewButton = new JButton("Preview...");
    private final JSpinner speed = new JSpinner(new SpinnerNumberModel(1.0, 0.0, 10.0, 0.05)),
        blend = new JSpinner(new SpinnerNumberModel(0.25, 0.0, 10.0, 0.05)),
        start = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 1.0, 0.05)),
        end = new JSpinner(new SpinnerNumberModel(1.0, 0.0, 1.0, 0.05));
    private final JCheckBox playLoop = new JCheckBox("Loop playback", true),
        reset = new JCheckBox("Restart when switched off", true);
    private Map<String, String> mapping;

    public CustomAnimationTweakerPanel()
    {
        super(new GridBagLayout());
        name(title, "catTitle"); name(description, "catDescription"); name(author, "catAuthor"); name(icon, "catIcon");
        name(source, "catSource"); name(animation, "catAnimation"); name(skeleton, "catSkeleton"); name(base, "catBase");
        name(baseFile, "catBaseFile"); name(warning, "catWarning"); name(baseStatus, "catBaseStatus"); name(fps, "catFps");
        name(loop, "catLoop"); name(inPlace, "catInPlace"); name(hipScale, "catHipScale"); name(keepFace, "catKeepFace");
        name(mappingButton, "catMapping"); name(mappingStatus, "catMappingStatus"); name(speed, "catSpeed"); name(blend, "catBlend");
        name(start, "catStart"); name(end, "catEnd"); name(playLoop, "catPlaybackLoop"); name(reset, "catResetOnInactive");

        tip(title, "The Animation Tweaker's name in the Popit (and the mod's title)");
        tip(description, "The Animation Tweaker's description in the Popit");
        tip(author, "Saved as the item's creator: 3-16 letters, digits, - or _. Leave blank to keep the base's");
        tip(icon, "Optional Popit icon (PNG, JPG or .tex). Leave blank to keep the base's icon");
        tip(source, "Where the animation comes from: a Mixamo .fbx / .glb (retargeted onto Sackboy automatically) or an .anim you already have");
        tip(animation, "The animation file: a binary .fbx (Mixamo: Format FBX Binary) or .glb/.gltf, or an .anim");
        tip(skeleton, "Optional: the skeleton to retarget onto (a Sackboy .anim or .mol from your game data, or a Sackboy .glb). " +
            "Leave blank to use the base Animation Tweaker's own animation as Sackboy's skeleton");
        tip(base, "Which Animation Tweaker to copy: the game's own (built from your game files) or an Animation Tweaker .mod/.bin you saved");
        tip(baseFile, "The Animation Tweaker .mod/.bin to copy (for example one you exported from your profile)");
        tip(warning, CustomAnimationTweaker.WARNING_DETAIL);
        tip(fps, "Frames per second to resample the animation at; 0 uses the target skeleton's rate (30 for Sackboy)");
        tip(loop, "The animation loops: a last frame that repeats the first is dropped so the loop doesn't hitch");
        tip(inPlace, "Remove horizontal root motion so the animation plays on the spot (vertical bobbing is kept)");
        tip(hipScale, "Extra multiplier on root/hip motion; 1.0 = scaled to Sackboy's hip height automatically");
        tip(keepFace, "Hold the base animation's face shapes (morphs) at their rest pose; Mixamo animations have no face animation");
        tip(mappingButton, "Check or change which Sackboy bone each source bone drives (Mixamo maps automatically); presets are shared with Import Animation");
        tip(mappingStatus, "Whether the bone mapping is automatic or one you set");
        tip(speed, "Animation speed on the tweaker: 1 is normal, 2 is twice as fast");
        tip(blend, "Seconds to blend from Sackboy's own animation into this one (and back)");
        tip(start, "Where in the animation playback starts, from 0 (the start) to 1 (the end)");
        tip(end, "Where in the animation playback ends, from 0 (the start) to 1 (the end)");
        tip(playLoop, "The tweaker keeps looping the animation while it's switched on");
        tip(reset, "The animation starts from the beginning each time the tweaker is switched on again");

        warning.setText("<html><b>Warning: " + CustomAnimationTweaker.WARNING_TEXT + "</b><br>" + CustomAnimationTweaker.WARNING_DETAIL + "</html>");
        warning.setForeground(new Color(0xB00020));
        warning.setOpaque(true);
        warning.setBackground(new Color(0xFFF1F0));
        warning.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0xB00020)),
            BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        warning.setPreferredSize(new Dimension(600, 64));

        int row = 0;
        row = note(row, warning);
        row = line(row, "Name", title, null);
        row = area(row, "Description", description);
        row = line(row, "Author (PSN-style ID)", author, null);
        row = line(row, "Icon (optional)", icon, browse(icon, "icon.png", "png,jpg,jpeg,tex"));
        row = line(row, "Animation source", source, null);
        row = line(row, "Animation file", animation, browse(animation, "animation.fbx", "fbx,glb,gltf,anim"));
        row = line(row, "Target skeleton (optional)", skeleton, browse(skeleton, "sackboy.anim", "anim,mol,glb,gltf"));
        JPanel opts = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        opts.add(label("FPS", fps)); opts.add(fps); opts.add(loop); opts.add(inPlace); opts.add(label("Hip motion scale", hipScale)); opts.add(hipScale);
        row = line(row, "Import options", opts, null);
        JPanel map = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        map.add(mappingButton); map.add(previewButton); map.add(mappingStatus);
        row = line(row, "", map, null);
        row = line(row, "", keepFace, null);
        row = line(row, "Base Animation Tweaker", base, null);
        row = line(row, "Base file", baseFile, browse(baseFile, "animation-tweaker.mod", "mod,bin"));
        row = note(row, baseStatus);
        JPanel play = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        play.add(label("Speed", speed)); play.add(speed); play.add(label("Blend (s)", blend)); play.add(blend);
        play.add(label("Start", start)); play.add(start); play.add(label("End", end)); play.add(end);
        row = line(row, "Playback", play, null);
        JPanel play2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        play2.add(playLoop); play2.add(reset);
        row = line(row, "", play2, null);
        JLabel help = new JLabel("<html>Your animation goes on a copy of an Animation Tweaker: its microchip and settings are kept and it's pointed at " +
            "your animation, with new GUIDs so no game file is replaced. A Mixamo file is retargeted onto Sackboy using the base's own " +
            "animation as the skeleton. <b>Honest note:</b> checked structurally, not yet tested in game.</html>");
        help.setPreferredSize(new Dimension(600, 62));
        row = note(row, help);

        for (JSpinner s : new JSpinner[] { fps, hipScale, speed, blend, start, end })
            if (s.getEditor() instanceof JSpinner.DefaultEditor editor) editor.getTextField().setColumns(4);
        source.addActionListener(e -> update());
        base.addActionListener(e -> update());
        animation.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
        {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { mapping = null; updateMapping(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { mapping = null; updateMapping(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        mappingButton.addActionListener(e -> editMapping());
        previewButton.setName("catPreview");
        tip(previewButton, "Play the chosen animation as a 3D skeleton before making the .mod: an .anim as it is, or the " +
            ".fbx / .glb retargeted onto Sackboy with the current settings (in memory, nothing is saved)");
        previewButton.addActionListener(e -> preview());
        TemplateBases.Spec spec = spec();
        boolean available = spec != null && (TemplateBases.find(spec) != null || TemplateBases.gameDataLoaded());
        base.setSelectedItem(available ? CustomAnimationTweaker.BaseKind.RETAIL : CustomAnimationTweaker.BaseKind.MOD);
        update();
    }

    private static TemplateBases.Spec spec()
    {
        try { return TemplateCatalog.load().retailBase(CustomAnimationTweaker.BASE_FILE); }
        catch (Exception ex) { return null; }
    }

    private void update()
    {
        boolean importing = source.getSelectedItem() == CustomAnimationTweaker.SourceKind.IMPORT;
        warning.setVisible(importing);
        for (JComponent c : new JComponent[] { skeleton, fps, loop, inPlace, hipScale, mappingButton, keepFace }) c.setEnabled(importing);
        CustomAnimationTweaker.BaseKind kind = (CustomAnimationTweaker.BaseKind) base.getSelectedItem();
        baseFile.setEnabled(kind == CustomAnimationTweaker.BaseKind.MOD);
        TemplateBases.Spec spec = spec();
        String status;
        if (kind == CustomAnimationTweaker.BaseKind.RETAIL)
        {
            if (spec != null && TemplateBases.find(spec) != null) status = "The Animation Tweaker base is built (" + TemplateBases.folder() + ").";
            else if (TemplateBases.gameDataLoaded()) status = "Game data is loaded: the Animation Tweaker base will be built from it now.";
            else status = "Not built yet: load your game data (File > Load > Gamedata) and run Tools > Templates > Build Template Bases from My Game Files, or pick an Animation Tweaker .mod/.bin.";
        }
        else status = "Pick an Animation Tweaker .mod/.bin (for example one you saved from your profile): its microchip and settings are copied, and its animation is the skeleton.";
        baseStatus.setText("<html>" + status + "</html>");
        baseStatus.setPreferredSize(new Dimension(600, 34));
        updateMapping();
        revalidate();
        repaint();
    }

    private void updateMapping()
    {
        mappingStatus.setText(mapping == null ? "Bone mapping: automatic (Mixamo maps 1-to-1 onto Sackboy)" : "Bone mapping: your mapping (" + mapping.size() + " bones)");
    }

    /** Opens the Import Animation bone mapping table for the chosen file and keeps the mapping. */
    private void editMapping()
    {
        try
        {
            CustomAnimationTweaker.Request request = toRequest();
            if (request.source != CustomAnimationTweaker.SourceKind.IMPORT) return;
            CustomAnimationTweaker.Target target = CustomAnimationTweaker.target(request, request.skeletonFile != null ? null : CustomAnimationTweaker.loadBase(request));
            AnimationImportDialog dialog = new AnimationImportDialog(SwingUtilities.getWindowAncestor(this), "Use Mapping", target.skeleton(), target.revision());
            dialog.loadSource(request.animationFile);
            if (mapping != null) dialog.setMapping(mapping);
            dialog.setVisible(true);
            AnimationRetargeter.Result result = dialog.getResult();
            if (result != null) mapping = new LinkedHashMap<>(dialog.getMapping());
            updateMapping();
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, ex.getMessage(), TITLE, JOptionPane.ERROR_MESSAGE);
        }
    }

    /** The animation Preview... shows: made in memory from the form (throws with a message for the user). */
    public cwlib.resources.RAnimation previewAnimation() throws IOException
    {
        return CustomAnimationTweaker.previewAnimation(toRequest(true));
    }

    /** Preview...: opens the 3D skeleton preview of the chosen animation; null (after a message) when it can't. */
    public AnimationPreviewDialog preview()
    {
        try
        {
            cwlib.resources.RAnimation anim = previewAnimation();
            return AnimationPreviewDialog.open(SwingUtilities.getWindowAncestor(this), new File(animation.getText().trim()).getName() +
                " (preview, not saved)", anim);
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, ex.getMessage(), TITLE, JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }

    public String getWarningText() { return warning.isVisible() ? CustomAnimationTweaker.WARNING_TEXT : ""; }
    public void setMapping(Map<String, String> mapping) { this.mapping = mapping == null ? null : new LinkedHashMap<>(mapping); updateMapping(); }

    /** The request the form describes; throws IllegalArgumentException with a message for the user. */
    public CustomAnimationTweaker.Request toRequest() { return toRequest(false); }

    /** forPreview: an .anim preview doesn't need the base, so a missing base file isn't an error. */
    private CustomAnimationTweaker.Request toRequest(boolean forPreview)
    {
        CustomAnimationTweaker.Request request = new CustomAnimationTweaker.Request();
        request.details = new ModTemplates.Details(title.getText(), description.getText(), author.getText());
        try { if (!icon.getText().isBlank()) request.icon = CustomMaterial.readImage(new File(icon.getText().trim())); }
        catch (IOException ex) { throw new IllegalArgumentException(ex.getMessage()); }
        request.source = (CustomAnimationTweaker.SourceKind) source.getSelectedItem();
        if (animation.getText().isBlank()) throw new IllegalArgumentException("Pick the animation file.");
        request.animationFile = new File(animation.getText().trim());
        String n = request.animationFile.getName().toLowerCase(Locale.ROOT);
        if (request.source == CustomAnimationTweaker.SourceKind.IMPORT && !(n.endsWith(".fbx") || n.endsWith(".glb") || n.endsWith(".gltf")))
            throw new IllegalArgumentException("Pick a Mixamo .fbx or a .glb / .gltf (or choose 'An .anim file' as the source).");
        if (request.source == CustomAnimationTweaker.SourceKind.ANIM && !n.endsWith(".anim"))
            throw new IllegalArgumentException("Pick an .anim file (or choose Mixamo .fbx / .glb as the source).");
        if (!skeleton.getText().isBlank()) request.skeletonFile = new File(skeleton.getText().trim());
        request.fps = (Integer) fps.getValue();
        request.loop = loop.isSelected();
        request.inPlace = inPlace.isSelected();
        request.hipScale = ((Number) hipScale.getValue()).doubleValue();
        request.keepFaceMorphs = keepFace.isSelected();
        request.mapping = mapping;
        request.base = (CustomAnimationTweaker.BaseKind) base.getSelectedItem();
        if (request.base == CustomAnimationTweaker.BaseKind.MOD)
        {
            if (!baseFile.getText().isBlank()) request.baseFile = new File(baseFile.getText().trim());
            else if (!(forPreview && (request.source == CustomAnimationTweaker.SourceKind.ANIM || request.skeletonFile != null)))
                throw new IllegalArgumentException("Pick the base Animation Tweaker .mod / .bin.");
        }
        request.speed = ((Number) speed.getValue()).floatValue();
        request.blendTime = ((Number) blend.getValue()).floatValue();
        request.start = ((Number) start.getValue()).floatValue();
        request.end = ((Number) end.getValue()).floatValue();
        if (request.end <= request.start) throw new IllegalArgumentException("Playback end must be after its start.");
        request.playbackLoop = playLoop.isSelected();
        request.resetOnInactive = reset.isSelected();
        return request;
    }

    // ---------------------------------------------------------------- layout

    private static void name(JComponent c, String name) { c.setName(name); }
    private static void tip(JComponent c, String text) { c.setToolTipText(text); }

    private static JLabel label(String text, JComponent field)
    {
        JLabel l = new JLabel(text + ":");
        l.setToolTipText(field.getToolTipText());
        return l;
    }

    private JButton browse(JTextField target, String sample, String extensions)
    {
        JButton button = new JButton("Browse...");
        button.setToolTipText("Choose a file");
        button.addActionListener(e ->
        {
            File file = FileChooser.openFile(sample, extensions, false);
            if (file != null) target.setText(file.getAbsolutePath());
        });
        return button;
    }

    private int line(int row, String label, JComponent field, JComponent extra)
    {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row; c.insets = new Insets(3, 3, 3, 3); c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        JLabel name = new JLabel(label);
        name.setToolTipText(field.getToolTipText());
        add(name, c);
        c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1;
        add(field, c);
        if (extra != null) { c.gridx = 2; c.weightx = 0; add(extra, c); }
        return row + 1;
    }

    private int area(int row, String label, JTextArea area)
    {
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row; c.insets = new Insets(3, 3, 3, 3); c.anchor = GridBagConstraints.NORTHWEST;
        add(new JLabel(label), c);
        c.gridx = 1; c.fill = GridBagConstraints.BOTH; c.weightx = 1;
        add(new JScrollPane(area), c);
        return row + 1;
    }

    private int note(int row, JLabel label)
    {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row; c.gridx = 0; c.gridwidth = 3; c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(3, 3, 3, 3);
        add(label, c);
        return row + 1;
    }
}
