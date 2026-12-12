package toolkit.windows;

import cwlib.enums.AudioMaterial;
import toolkit.templates.CustomMaterial;
import toolkit.templates.ModTemplates;
import toolkit.templates.TemplateBases;
import toolkit.templates.TemplateCatalog;
import toolkit.utilities.FileChooser;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * The form of File &gt; New &gt; From Template &gt; Custom Material: texture and icon, which
 * base material (and so which PS4 shader) to copy, and the physics (a preset, the game's own
 * .mat, a .mat file or custom settings). {@link #toRequest()} turns it into a
 * {@link CustomMaterial.Request}. Components are named (cm...) for the GUI tests.
 */
public final class CustomMaterialPanel extends JPanel
{
    public static final String TITLE = "New Custom Material";

    private final JTextField title = new JTextField("My Material", 24), author = new JTextField(24);
    private final JTextArea description = new JTextArea("A custom Popit material.", 3, 24);
    private final JTextField texture = new JTextField(24), icon = new JTextField(24), baseFile = new JTextField(24),
        matFile = new JTextField(24);
    private final JComboBox<CustomMaterial.BaseKind> base = new JComboBox<>(CustomMaterial.BaseKind.values());
    private final JCheckBox flatBump = new JCheckBox("Flat surface (replace the base material's bump map)", true);
    private final JLabel baseStatus = new JLabel(" ");
    private final JComboBox<CustomMaterial.PhysicsKind> physicsKind = new JComboBox<>(CustomMaterial.PhysicsKind.values());
    private final JComboBox<CustomMaterial.Preset> preset = new JComboBox<>(CustomMaterial.PRESETS.toArray(CustomMaterial.Preset[]::new));
    private final JCheckBox preferGame = new JCheckBox("Use the game's own .mat for this preset when it is in my loaded game data", false);
    private final JLabel presetNote = new JLabel(" ");
    private final JComboBox<Object> gameMat = new JComboBox<>();
    private final JTextField friction = new JTextField("0.8", 6), rolling = new JTextField("1.8", 6),
        bounce = new JTextField("0.3", 6), density = new JTextField("2.0", 6), traction = new JTextField("1.0", 6);
    private final JComboBox<AudioMaterial> sound = new JComboBox<>(AudioMaterial.values());
    private final JCheckBox grabbable = new JCheckBox("Grabbable"), stickable = new JCheckBox("Stickable"),
        destructible = new JCheckBox("Destructible (breaks)"), dissolvable = new JCheckBox("Dissolves"),
        collidable = new JCheckBox("Collidable", true), movable = new JCheckBox("Movable (not static)", true);
    private final JComboBox<CustomMaterial.Preset> startFrom = new JComboBox<>(CustomMaterial.PRESETS.toArray(CustomMaterial.Preset[]::new));
    private final CardLayout cards = new CardLayout();
    private final JPanel physicsCards = new JPanel(cards);

    public CustomMaterialPanel()
    {
        super(new GridBagLayout());
        name(title, "cmTitle"); name(description, "cmDescription"); name(author, "cmAuthor");
        name(texture, "cmTexture"); name(icon, "cmIcon"); name(baseFile, "cmBaseFile"); name(matFile, "cmMatFile");
        name(base, "cmBase"); name(flatBump, "cmFlatBump"); name(physicsKind, "cmPhysicsKind"); name(preset, "cmPreset");
        name(preferGame, "cmPreferGame"); name(gameMat, "cmGameMat"); name(friction, "cmFriction"); name(rolling, "cmRolling");
        name(bounce, "cmBounce"); name(density, "cmDensity"); name(traction, "cmTraction"); name(sound, "cmSound");
        name(grabbable, "cmGrabbable"); name(stickable, "cmStickable"); name(destructible, "cmDestructible");
        name(dissolvable, "cmDissolvable"); name(collidable, "cmCollidable"); name(movable, "cmMovable");
        name(startFrom, "cmStartFrom"); name(baseStatus, "cmBaseStatus"); name(presetNote, "cmPresetNote");

        tip(title, "The material's name in the Popit (and the mod's title)");
        tip(description, "The material's description in the Popit");
        tip(author, "Saved as the item's creator: 3-16 letters, digits, - or _. Leave blank to keep the base's");
        tip(texture, "The material's texture: a PNG, JPG or .tex. It becomes the diffuse (colour) texture of the material and, " +
            "unless you pick another icon, the Popit icon");
        tip(icon, "Optional separate Popit icon (PNG, JPG or .tex). Leave blank to use the texture");
        tip(base, "Which material to copy the PS4 shader from. A real LBP3 PS4 material needs a compiled shader, which Toolkit " +
            "can't make: copy one from your game files or a material mod. 'Basic' has none (viewer/testing only)");
        tip(baseFile, "The material .mod/.bin or .gmat file to copy the shader from");
        tip(flatBump, "The base material's bump (normal) map is drawn for its own texture, so a new texture looks best with a flat one");
        tip(physicsKind, "Where the material's physics (.mat) come from");
        tip(preset, "Physics presets. Wood is the game's exact base_wood.mat; the others are approximations of the game's feel");
        tip(preferGame, "Copy the game's own base_<name>.mat from your loaded game data (as a new row, so no game file is replaced)");
        tip(gameMat, "Any .mat in your loaded game data, copied into the mod as a new row");
        tip(matFile, "A .mat file on disk (for example one you extracted from the game or another mod)");
        tip(friction, "Sliding friction: how much it grips when something slides on it (0.8 is wood)");
        tip(rolling, "Rolling friction: how much it slows rolling things (1.8 is wood)");
        tip(bounce, "Bounciness (restitution): 0 doesn't bounce, 1 bounces fully (0.3 is wood)");
        tip(density, "Density: how heavy it is for its size (2 is wood)");
        tip(traction, "Traction: grip for Sackboy walking on it (1 is wood)");
        tip(sound, "The sound it makes when touched or hit");
        tip(grabbable, "Sackboy can grab onto it with R2");
        tip(stickable, "Things can be glued/stuck to it (stored on the plan's shape: unverified against the game)");
        tip(destructible, "It can be broken by impacts (breakable)");
        tip(dissolvable, "It dissolves when burnt, like the Dissolve material");
        tip(collidable, "Things collide with it. Untick for a ghost-like material");
        tip(movable, "Untick for a static material that never moves (stored on the plan's shape: unverified against the game)");
        tip(startFrom, "Fill the physics fields from a preset, then change what you like");

        int row = 0;
        row = line(row, "Material name", title, null);
        row = area(row, "Description", description);
        row = line(row, "Author (PSN-style ID)", author, null);
        row = line(row, "Texture (PNG/JPG/.tex)", texture, browse(texture, "texture.png", "png,jpg,jpeg,tex"));
        row = line(row, "Icon (optional)", icon, browse(icon, "icon.png", "png,jpg,jpeg,tex"));
        row = line(row, "Base material", base, null);
        row = line(row, "Base file", baseFile, browse(baseFile, "material.mod", "mod,bin,gmat"));
        row = line(row, "", flatBump, null);
        row = note(row, baseStatus);
        row = line(row, "Physics", physicsKind, null);

        JPanel presetCard = new JPanel(new GridBagLayout());
        card(presetCard, 0, "Preset", preset);
        card(presetCard, 1, "", preferGame);
        card(presetCard, 2, "", presetNote);
        JPanel gameCard = new JPanel(new GridBagLayout());
        card(gameCard, 0, "Game .mat", gameMat);
        JPanel fileCard = new JPanel(new GridBagLayout());
        card(fileCard, 0, ".mat file", matFile);
        JPanel fileButton = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        fileButton.add(browse(matFile, "physics.mat", "mat"));
        card(fileCard, 1, "", fileButton);
        JPanel customCard = new JPanel(new GridBagLayout());
        card(customCard, 0, "Start from", startFrom);
        JPanel numbers = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        numbers.add(new JLabel("Friction")); numbers.add(friction); numbers.add(new JLabel("Rolling")); numbers.add(rolling);
        numbers.add(new JLabel("Bounce")); numbers.add(bounce);
        JPanel numbers2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        numbers2.add(new JLabel("Density")); numbers2.add(density); numbers2.add(new JLabel("Traction")); numbers2.add(traction);
        numbers2.add(new JLabel("Sound")); numbers2.add(sound);
        JPanel flags = new JPanel(new GridLayout(2, 3));
        for (JCheckBox c : new JCheckBox[] { grabbable, stickable, destructible, dissolvable, collidable, movable }) flags.add(c);
        card(customCard, 1, "", numbers);
        card(customCard, 2, "", numbers2);
        card(customCard, 3, "", flags);
        JLabel keep = new JLabel("<html>The base material's own physics (needs a material .mod base).</html>");
        JPanel keepCard = new JPanel(new FlowLayout(FlowLayout.LEFT));
        keepCard.add(keep);
        physicsCards.add(presetCard, CustomMaterial.PhysicsKind.PRESET.name());
        physicsCards.add(gameCard, CustomMaterial.PhysicsKind.GAME_MAT.name());
        physicsCards.add(fileCard, CustomMaterial.PhysicsKind.MAT_FILE.name());
        physicsCards.add(customCard, CustomMaterial.PhysicsKind.CUSTOM.name());
        physicsCards.add(keepCard, CustomMaterial.PhysicsKind.KEEP.name());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0; c.gridy = row++; c.gridwidth = 3; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1;
        add(physicsCards, c);
        JLabel help = new JLabel("<html>The texture becomes your material's colour; the physics come from a preset, the game's own .mat, a .mat file or " +
            "your own settings. <b>Honest note:</b> LBP3 on PS4 needs a compiled PS4 shader, which Toolkit can't create, so the material copies one " +
            "from the base (your game files or a material mod). 'Basic' has none and won't render properly on PS4.</html>");
        help.setPreferredSize(new Dimension(600, 76));
        c.gridy = row++; c.insets = new Insets(6, 3, 3, 3);
        add(help, c);

        base.addActionListener(e -> update());
        physicsKind.addActionListener(e -> update());
        preset.addActionListener(e -> update());
        startFrom.addActionListener(e -> { if (startFrom.getSelectedItem() instanceof CustomMaterial.Preset p) load(p.physics); });
        sound.setSelectedItem(AudioMaterial.WOOD);
        reloadGameMats();
        TemplateBases.Spec spec = spec();
        boolean available = spec != null && (TemplateBases.find(spec) != null || TemplateBases.gameDataLoaded());
        base.setSelectedItem(available ? CustomMaterial.BaseKind.RETAIL : CustomMaterial.BaseKind.BASIC);
        update();
    }

    private static TemplateBases.Spec spec()
    {
        try { return TemplateCatalog.load().retailBase(CustomMaterial.BASE_FILE); }
        catch (Exception ex) { return null; }
    }

    /** Re-reads the .mat files in the loaded game data into the Game .mat list. */
    public void reloadGameMats()
    {
        gameMat.removeAllItems();
        List<CustomMaterial.GameMat> mats = CustomMaterial.gameMats();
        if (mats.isEmpty()) gameMat.addItem("(load your game data to list the game's .mat files)");
        else for (CustomMaterial.GameMat mat : mats) gameMat.addItem(mat);
    }

    private void update()
    {
        CustomMaterial.BaseKind kind = (CustomMaterial.BaseKind) base.getSelectedItem();
        baseFile.setEnabled(kind == CustomMaterial.BaseKind.MOD || kind == CustomMaterial.BaseKind.GMAT);
        flatBump.setEnabled(kind != CustomMaterial.BaseKind.BASIC);
        TemplateBases.Spec spec = spec();
        String status;
        switch (kind)
        {
            case RETAIL ->
            {
                if (spec != null && TemplateBases.find(spec) != null) status = "The Basic Wood base is built (" + TemplateBases.folder() + "): its PS4 shader will be copied.";
                else if (TemplateBases.gameDataLoaded()) status = "Game data is loaded: the Basic Wood base will be built from it now.";
                else status = "Not built yet: load your game data (File > Load > Gamedata) and run Tools > Templates > Build Template Bases from My Game Files, or pick a material .mod below.";
            }
            case MOD -> status = "Pick a material .mod/.bin (for example a Basic Wood material you exported from your game): its PS4 shader and layout are copied.";
            case GMAT -> status = "Pick an ORBIS .gmat with a compiled PS4 shader: it's put in a plan with the real material layout.";
            default -> status = "No compiled shader: shows in Toolkit's viewer but won't render properly in LBP3 on PS4.";
        }
        baseStatus.setText("<html>" + status + "</html>");
        baseStatus.setPreferredSize(new Dimension(600, 34));
        CustomMaterial.PhysicsKind pk = (CustomMaterial.PhysicsKind) physicsKind.getSelectedItem();
        cards.show(physicsCards, pk.name());
        if (preset.getSelectedItem() instanceof CustomMaterial.Preset p)
            presetNote.setText("<html>" + (p.verified ? "Exact values of the game's own file. " : "Approximate values, not the game's file. ") + p.note + "</html>");
        revalidate();
        repaint();
    }

    private void load(CustomMaterial.Physics p)
    {
        friction.setText(String.valueOf(p.friction)); rolling.setText(String.valueOf(p.rollingFriction));
        bounce.setText(String.valueOf(p.bounciness)); density.setText(String.valueOf(p.density));
        traction.setText(String.valueOf(p.traction));
        sound.setSelectedItem(AudioMaterial.valueOf(p.sound));
        grabbable.setSelected(p.grabbable); stickable.setSelected(p.stickable); destructible.setSelected(p.destructible);
        dissolvable.setSelected(p.dissolvable); collidable.setSelected(p.collidable); movable.setSelected(p.movable);
    }

    /** The request the form describes; throws IllegalArgumentException with a message for the user. */
    public CustomMaterial.Request toRequest()
    {
        CustomMaterial.Request request = new CustomMaterial.Request();
        request.details = new ModTemplates.Details(title.getText(), description.getText(), author.getText());
        if (texture.getText().isBlank()) throw new IllegalArgumentException("Pick the texture (PNG, JPG or .tex).");
        try
        {
            request.texture = CustomMaterial.readImage(new File(texture.getText().trim()));
            if (!icon.getText().isBlank()) request.icon = CustomMaterial.readImage(new File(icon.getText().trim()));
        }
        catch (IOException ex) { throw new IllegalArgumentException(ex.getMessage()); }
        request.base = (CustomMaterial.BaseKind) base.getSelectedItem();
        if (request.base == CustomMaterial.BaseKind.MOD || request.base == CustomMaterial.BaseKind.GMAT)
        {
            if (baseFile.getText().isBlank()) throw new IllegalArgumentException("Pick the base file.");
            request.baseFile = new File(baseFile.getText().trim());
        }
        request.flatBump = flatBump.isSelected();
        request.physicsKind = (CustomMaterial.PhysicsKind) physicsKind.getSelectedItem();
        switch (request.physicsKind)
        {
            case PRESET ->
            {
                request.preset = ((CustomMaterial.Preset) preset.getSelectedItem()).id;
                request.preferGameMat = preferGame.isSelected();
            }
            case GAME_MAT ->
            {
                if (!(gameMat.getSelectedItem() instanceof CustomMaterial.GameMat mat))
                    throw new IllegalArgumentException("No game .mat to pick: load your game data first.");
                request.gameMat = mat.guid();
            }
            case MAT_FILE ->
            {
                if (matFile.getText().isBlank()) throw new IllegalArgumentException("Pick the .mat file.");
                request.matFile = new File(matFile.getText().trim());
            }
            case CUSTOM ->
            {
                CustomMaterial.Physics p = new CustomMaterial.Physics();
                p.friction = number(friction, "Friction"); p.rollingFriction = number(rolling, "Rolling friction");
                p.bounciness = number(bounce, "Bounce"); p.density = number(density, "Density");
                p.traction = number(traction, "Traction");
                p.sound = ((AudioMaterial) sound.getSelectedItem()).name();
                p.grabbable = grabbable.isSelected(); p.stickable = stickable.isSelected();
                p.destructible = destructible.isSelected(); p.dissolvable = dissolvable.isSelected();
                p.collidable = collidable.isSelected(); p.movable = movable.isSelected();
                request.custom = p;
            }
            default -> { }
        }
        return request;
    }

    private static float number(JTextField field, String what)
    {
        try
        {
            float value = Float.parseFloat(field.getText().trim().toLowerCase(Locale.ROOT));
            if (Float.isNaN(value) || Float.isInfinite(value) || value < 0) throw new NumberFormatException();
            return value;
        }
        catch (NumberFormatException ex) { throw new IllegalArgumentException(what + " must be a number, 0 or more (got \"" + field.getText() + "\")."); }
    }

    // ---------------------------------------------------------------- layout

    private static void name(JComponent c, String name) { c.setName(name); }
    private static void tip(JComponent c, String text) { c.setToolTipText(text); }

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

    private static void card(JPanel panel, int row, String label, JComponent field)
    {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row; c.insets = new Insets(2, 3, 2, 3); c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        panel.add(new JLabel(label), c);
        c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1;
        panel.add(field, c);
    }
}
