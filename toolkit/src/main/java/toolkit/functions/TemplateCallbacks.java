package toolkit.functions;

import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.TextureEncoder;
import cwlib.types.mods.Mod;
import toolkit.templates.ModTemplates;
import toolkit.templates.TemplateCatalog;
import toolkit.utilities.FileChooser;
import toolkit.utilities.ProgressTask;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * File &gt; New &gt; From Template: asks for a sticker image, a model (plus texture, material,
 * decoration or object) or a Magic Mouth voice clip, and the title, description and author,
 * then builds the mod with {@link ModTemplates} and offers to open it.
 */
public final class TemplateCallbacks
{
    private static final String TITLE = "New from Template";

    private TemplateCallbacks() { }

    /** File &gt; New &gt; From Template &gt; Sticker. */
    public static void sticker()
    {
        TemplateCatalog catalog = catalog();
        if (catalog != null) sticker(catalog);
    }

    /** File &gt; New &gt; From Template &gt; Model. */
    public static void model()
    {
        TemplateCatalog catalog = catalog();
        if (catalog != null) model(catalog);
    }

    /** File &gt; New &gt; From Template &gt; Magic Mouth. */
    public static void magicMouth()
    {
        TemplateCatalog catalog = catalog();
        if (catalog != null) magicMouth(catalog);
    }

    /** File &gt; New &gt; From Template &gt; Moon Song (Pod Sackbot Glitch). */
    public static void moonSong()
    {
        File audioFile = FileChooser.openFile("song.wav", "wav,mp3,ogg,flac,m4a,aac,opus,vop", false);
        if (audioFile == null) return;

        Form form = new Form();
        JTextField title = form.text("Title", "Moon Song");
        JTextArea description = form.area("Description", "A custom moon whose Sackbot plays a song in your Pod.");
        JTextField author = form.text("Author (PSN-style ID)", "");
        JComboBox<Integer> quality = new JComboBox<>(new Integer[] { 8, 7, 6, 5, 4, 3, 2, 1, 0 });
        form.add("Speex quality", quality);
        JCheckBox normalize = new JCheckBox("Normalize the clip's peak to -1 dBFS", true);
        form.add("", normalize);
        JTextField gain = form.text("Gain (dB, after normalizing)", "0");
        JCheckBox keep = new JCheckBox("Keep the base moon's name, description and creator exactly", false);
        form.add("", keep);
        form.note(String.format(java.util.Locale.ROOT,
                  "The community moon glitch: a moon (Pod planet item) with a Sackbot glued on whose\n" +
                  "Act behaviour holds a recording. Your audio becomes that recording's voice clip\n" +
                  "(8 kHz Speex, the game's format) and the recording is stretched to match; nothing\n" +
                  "else changes. Up to %.0f s is proven (the base clip); longer warns, over %.0f s is refused.",
            toolkit.templates.MoonSong.PROVEN_SECONDS, toolkit.templates.MoonSong.MAX_SECONDS));
        if (!form.show("New Moon Song")) return;

        toolkit.templates.MoonSong.Request request = new toolkit.templates.MoonSong.Request();
        request.audio = audioFile;
        request.details = new ModTemplates.Details(title.getText(), description.getText(), author.getText());
        request.keepDetails = keep.isSelected();
        request.quality = (Integer) quality.getSelectedItem();
        request.normalize = normalize.isSelected();
        try { request.gainDb = Float.parseFloat(gain.getText().trim().isEmpty() ? "0" : gain.getText().trim()); }
        catch (NumberFormatException ex)
        {
            error("\"" + gain.getText() + "\" isn't a number of dB.");
            return;
        }
        File output = askOutput(request.details.title);
        if (output == null) return;

        toolkit.templates.MoonSong.Result[] resultBox = { null };
        ProgressTask.Outcome built = ProgressTask.run(Toolkit.INSTANCE, TITLE,
            "Building Moon Song...", false, progress ->
        {
            resultBox[0] = toolkit.templates.MoonSong.build(request);
            progress.message("Writing " + output.getName() + "...");
            java.nio.file.Files.write(output.toPath(), resultBox[0].mod());
        });
        if (built.error != null)
        {
            built.error.printStackTrace();
            error("Couldn't make the mod:\n\n" + built.error.getClass().getSimpleName() + ": " + built.error.getMessage());
            return;
        }
        toolkit.templates.MoonSong.Result result = resultBox[0];
        if (result == null) return;
        StringBuilder message = new StringBuilder("Wrote " + output.getName() + ".\n\n");
        for (String line : result.log()) message.append("- ").append(line).append("\n");
        if (!result.warnings().isEmpty())
        {
            message.append("\nWarnings:\n");
            for (String warning : result.warnings()) message.append("- ").append(warning).append("\n");
        }
        message.append("\nInstall it, then put the moon on your Pod from the Popit's Pod/planet " +
                       "customisation (see MOON_SONG.md). The mod keeps the base's hash-only clip row, which " +
                       "the Toolkit's mod editor can't open, so it isn't opened here.");
        JTextArea text = new JTextArea(message.toString(), 16, 70);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, new JScrollPane(text), TITLE,
            result.warnings().isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
    }

    /** File &gt; New &gt; From Template &gt; Custom Material: a Popit material with your texture and physics. */
    public static void customMaterial()
    {
        TemplateCatalog catalog = catalog();
        if (catalog == null) return;
        toolkit.windows.CustomMaterialPanel panel = new toolkit.windows.CustomMaterialPanel();
        JScrollPane scroll = new JScrollPane(panel);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setPreferredSize(new Dimension(panel.getPreferredSize().width + 30, Math.min(640, panel.getPreferredSize().height + 24)));
        toolkit.templates.CustomMaterial.Request request;
        while (true)
        {
            int choice = JOptionPane.showConfirmDialog(Toolkit.INSTANCE, scroll, toolkit.windows.CustomMaterialPanel.TITLE,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return;
            try { request = panel.toRequest(); break; }
            catch (IllegalArgumentException ex) { error(ex.getMessage()); }
        }
        request.catalog = catalog;
        File output = askOutput(request.details.title);
        if (output == null) return;
        final toolkit.templates.CustomMaterial.Request finished = request;
        run(() -> toolkit.templates.CustomMaterial.build(finished), output);
    }

    /** File &gt; New &gt; From Template &gt; Custom Animation Tweaker: an Animation Tweaker that plays your animation. */
    public static void customAnimationTweaker()
    {
        TemplateCatalog catalog = catalog();
        if (catalog == null) return;
        toolkit.windows.CustomAnimationTweakerPanel panel = new toolkit.windows.CustomAnimationTweakerPanel();
        JScrollPane scroll = new JScrollPane(panel);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setPreferredSize(new Dimension(panel.getPreferredSize().width + 30, Math.min(680, panel.getPreferredSize().height + 24)));
        toolkit.templates.CustomAnimationTweaker.Request request;
        while (true)
        {
            int choice = JOptionPane.showConfirmDialog(Toolkit.INSTANCE, scroll, toolkit.windows.CustomAnimationTweakerPanel.TITLE,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return;
            try { request = panel.toRequest(); break; }
            catch (IllegalArgumentException ex) { error(ex.getMessage()); }
        }
        request.catalog = catalog;
        File output = askOutput(request.details.title);
        if (output == null) return;
        final toolkit.templates.CustomAnimationTweaker.Request finished = request;
        run(() -> toolkit.templates.CustomAnimationTweaker.build(finished), output);
    }

    /** Tools &gt; Templates &gt; Build Template Bases from My Game Files. */
    public static void buildBases()
    {
        TemplateCatalog catalog = catalog();
        if (catalog == null) return;
        if (!toolkit.templates.TemplateBases.gameDataLoaded())
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE,
                "The screw, sandwich and egg sticker template bases are retail game items, so Toolkit-ATBR builds\n" +
                "them from your own LBP3 PS4 game files instead of shipping them.\n\n" +
                "Load your game data first: File > Load > Gamedata > FileDB (.MAP) (blurayguids.map), then\n" +
                "File > Load > Gamedata > File Archive (.FARC) for your .farc archives. Then run this again.\n\n" +
                "Bases are saved in " + toolkit.templates.TemplateBases.folder(), TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<String>[] logBox = new List[] { null };
        ProgressTask.Outcome outcome = ProgressTask.run(Toolkit.INSTANCE, TITLE,
            "Building template bases...", true, progress ->
        {
            logBox[0] = toolkit.templates.TemplateBases.buildAll(catalog, progress);
        });
        List<String> log = logBox[0] == null ? List.of() : logBox[0];
        if (outcome.cancelled)
            log = new java.util.ArrayList<>(log);
        boolean failed = log.stream().anyMatch(line -> line.startsWith("FAILED"));
        JTextArea text = new JTextArea(String.join("\n", log), 10, 70);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, new JScrollPane(text), TITLE,
            failed ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }

    /** File > New > From Template > Custom Shirt (LBP Loves Chile): every character's shirt, re-textured. */
    public static void customShirt()
    {
        toolkit.templates.ChileShirt.Scan[] scanBox = { null };
        ProgressTask.Outcome scanned = ProgressTask.run(Toolkit.INSTANCE, TITLE,
            "Looking for LBP Loves Chile shirts in your game data...", false, progress ->
        {
            scanBox[0] = toolkit.templates.ChileShirt.scan(null);
        });
        if (scanned.error != null)
        {
            error("Custom Shirt (LBP Loves Chile):\n\n" + scanned.error.getMessage().replace(" (CLI: --map/--farc)", "")
                .replace(" (CLI: or name the plans with --plan g<guid>)", ""));
            return;
        }
        toolkit.templates.ChileShirt.Scan scan = scanBox[0];
        if (scan == null) return;

        JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Found " + scan.plans().size() + " LBP Loves Chile shirts.\n\n" +
            "Pick the shirt's base (colour) image next, then the logo image (cancel the logo to keep the print).",
            TITLE, JOptionPane.INFORMATION_MESSAGE);
        File baseFile = FileChooser.openFile("shirt.png", "png,jpg,jpeg", false);
        if (baseFile == null) return;
        File logoFile = FileChooser.openFile("logo.png", "png,jpg,jpeg", false);
        BufferedImage baseImage, logoImage = null;
        try
        {
            baseImage = javax.imageio.ImageIO.read(baseFile);
            if (logoFile != null) logoImage = javax.imageio.ImageIO.read(logoFile);
        }
        catch (Exception ex) { baseImage = null; }
        if (baseImage == null || (logoFile != null && logoImage == null))
        {
            error("Couldn't read the image (use PNG or JPG).");
            return;
        }

        Form form = new Form();
        JTextField title = form.text("Title", "Custom Shirt");
        JTextArea description = form.area("Description", "A one-size-fits-all shirt for every character.");
        JTextField author = form.text("Author (PSN-style ID)", "");
        JComboBox<Object> base = textureCombo(scan, scan.base(), false);
        base.setName("shirtBaseTexture");
        form.add("Base texture", base);
        JComboBox<Object> logo = textureCombo(scan, logoImage == null ? null : scan.logo(), true);
        logo.setName("shirtLogoTexture");
        form.add("Logo texture", logo);
        form.note("Your images go into the textures every shirt shares (same size, PS4 GTF): the base is\n" +
                  "stretched to fill, the logo is fitted with its transparency. Every shirt (one per character)\n" +
                  "gets new GUIDs, your details and an icon of the logo on the base. Install the mod into your profile.");
        if (!form.show("New Custom Shirt (LBP Loves Chile)")) return;

        toolkit.templates.ChileShirt.Request request = new toolkit.templates.ChileShirt.Request();
        request.base = baseImage;
        request.logo = logoImage;
        request.details = new ModTemplates.Details(title.getText(), description.getText(), author.getText());
        if (!(base.getSelectedItem() instanceof toolkit.templates.ChileShirt.Texture b))
        {
            error("Pick the base texture.");
            return;
        }
        request.baseTexture = b.guid().getValue();
        request.logoTexture = logo.getSelectedItem() instanceof toolkit.templates.ChileShirt.Texture l && logoImage != null
            ? l.guid().getValue() : -1;
        File output = askOutput(request.details.title);
        if (output == null) return;
        final toolkit.templates.ChileShirt.Scan found = scan;
        run(() -> toolkit.templates.ChileShirt.build(request, found), output);
    }

    private static JComboBox<Object> textureCombo(toolkit.templates.ChileShirt.Scan scan,
                                                  toolkit.templates.ChileShirt.Texture selected, boolean optional)
    {
        JComboBox<Object> combo = new JComboBox<>();
        if (optional) combo.addItem("(leave as it is)");
        for (toolkit.templates.ChileShirt.Texture texture : scan.shared()) combo.addItem(texture);
        combo.setSelectedItem(selected != null ? selected : combo.getItemAt(0));
        combo.setRenderer(new DefaultListCellRenderer()
        {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focus)
            {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, selected, focus);
                label.setIcon(value instanceof toolkit.templates.ChileShirt.Texture t ?
                    new ImageIcon(t.preview().getScaledInstance(48, 48, Image.SCALE_SMOOTH)) : null);
                return label;
            }
        });
        return combo;
    }

    /** Explains a missing retail base and offers to build the bases. */
    private static boolean missingBase(Throwable ex)
    {
        for (Throwable t = ex; t != null; t = t.getCause())
            if (t instanceof toolkit.templates.TemplateBases.MissingBaseException missing)
            {
                Object[] options = { "Build Template Bases...", "Close" };
                int choice = JOptionPane.showOptionDialog(Toolkit.INSTANCE, missing.getMessage(), TITLE,
                    JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
                if (choice == 0) buildBases();
                return true;
            }
        return false;
    }

    private static TemplateCatalog catalog()
    {
        try { return TemplateCatalog.load(); }
        catch (Exception ex)
        {
            error("Couldn't load the templates: " + ex.getMessage());
            return null;
        }
    }

    // --------------------------------------------------------------- magic mouth

    private static void magicMouth(TemplateCatalog catalog)
    {
        if (catalog.voices.isEmpty())
        {
            error("No voice clip templates.");
            return;
        }
        File audioFile = FileChooser.openFile("clip.wav", "wav,mp3,ogg,flac,m4a,aac,opus,vop", false);
        if (audioFile == null) return;
        String name = audioFile.getName().replaceFirst("\\.[^.]*$", "");

        Form form = new Form();
        JComboBox<TemplateCatalog.VoiceTemplate> template =
            new JComboBox<>(catalog.voices.toArray(TemplateCatalog.VoiceTemplate[]::new));
        if (catalog.voices.size() > 1) form.add("Template", template);
        JTextField title = form.text("Title", name);
        JTextArea description = form.area("Description", "");
        JTextField author = form.text("Author (PSN-style ID)", "");
        JComboBox<Integer> quality = new JComboBox<>(new Integer[] { 8, 7, 6, 5, 4, 3, 2, 1, 0 });
        form.add("Speex quality", quality);
        JCheckBox normalize = new JCheckBox("Normalize the clip's peak to -1 dBFS", true);
        form.add("", normalize);
        JTextField gain = form.text("Gain (dB, after normalizing)", "0");
        JTextField icon = form.text("Icon image (optional, PNG/JPG)", "");
        JButton browse = new JButton("Browse...");
        browse.addActionListener(e ->
        {
            File file = FileChooser.openFile("icon.png", "png,jpg,jpeg", false);
            if (file != null) icon.setText(file.getAbsolutePath());
        });
        form.add("", browse);
        JCheckBox newItem = new JCheckBox("New Magic Mouth with its own GUID (install into a profile) instead of " +
                                          "replacing the template's demo mouth", false);
        form.add("", newItem);
        form.note("Your audio becomes the Magic Mouth's voice clip: 8 kHz mono Speex like the game's own\n" +
                  "recordings (that low quality is the game's format). The mouth's settings, triggers\n" +
                  "and scripts are kept; only the clip, its length and the item details change.\n" +
                  "A .vop (a clip from your game) is used as-is, without re-encoding.");
        if (!form.show("New Magic Mouth")) return;

        ModTemplates.VoiceRequest request = new ModTemplates.VoiceRequest();
        request.template = (TemplateCatalog.VoiceTemplate) template.getSelectedItem();
        request.audio = audioFile;
        request.details = new ModTemplates.Details(title.getText(), description.getText(), author.getText());
        request.quality = (Integer) quality.getSelectedItem();
        request.normalize = normalize.isSelected();
        request.newItem = newItem.isSelected();
        try { request.gainDb = Float.parseFloat(gain.getText().trim().isEmpty() ? "0" : gain.getText().trim()); }
        catch (NumberFormatException ex)
        {
            error("\"" + gain.getText() + "\" isn't a number of dB.");
            return;
        }
        String iconPath = icon.getText().trim();
        if (!iconPath.isEmpty())
        {
            try { request.icon = ImageIO.read(new File(iconPath)); }
            catch (Exception ex) { request.icon = null; }
            if (request.icon == null)
            {
                error("Couldn't read the icon image " + iconPath);
                return;
            }
        }
        File output = askOutput(request.details.title);
        if (output == null) return;
        run(() -> ModTemplates.buildVoice(request), output);
    }

    // ------------------------------------------------------------------ sticker

    private static void sticker(TemplateCatalog catalog)
    {
        if (catalog.stickers.isEmpty())
        {
            error("No sticker templates.");
            return;
        }
        File imageFile = FileChooser.openFile("sticker.png", "png,jpg,jpeg", false);
        if (imageFile == null) return;
        BufferedImage image;
        try { image = ImageIO.read(imageFile); }
        catch (Exception ex) { image = null; }
        if (image == null)
        {
            error("Couldn't read the image " + imageFile.getName());
            return;
        }
        String name = imageFile.getName().replaceFirst("\\.[^.]*$", "");

        Form form = new Form();
        JComboBox<TemplateCatalog.StickerTemplate> template =
            new JComboBox<>(catalog.stickers.toArray(TemplateCatalog.StickerTemplate[]::new));
        if (catalog.stickers.size() > 1) form.add("Template", template);
        JTextField title = form.text("Title", name);
        JTextArea description = form.area("Description", "");
        JTextField author = form.text("Author (PSN-style ID)", "");
        JComboBox<Integer> size = new JComboBox<>(new Integer[] { 256, 512, 1024 });
        size.setSelectedItem(512);
        form.add("Texture size", size);
        JCheckBox newItem = new JCheckBox("New sticker with its own GUID (install into a profile) instead of " +
                                          "replacing the template's sticker", false);
        form.add("", newItem);
        JTextField guid = form.text("Plan GUID (scratch template only)", "");
        form.note(String.format("Image %dx%d. It's centred on a transparent square so it keeps its shape.\n" +
                                "The default template is the retail PS4 egg sticker (stick_egg.plan): its plan\n" +
                                "is kept and your image, title, description and author are swapped in.",
            image.getWidth(), image.getHeight()));
        if (!form.show("New Sticker")) return;

        ModTemplates.StickerRequest request = new ModTemplates.StickerRequest();
        request.template = (TemplateCatalog.StickerTemplate) template.getSelectedItem();
        request.image = image;
        request.name = name;
        request.details = new ModTemplates.Details(title.getText(), description.getText(), author.getText());
        request.maxSize = (Integer) size.getSelectedItem();
        request.newItem = newItem.isSelected();
        String guidText = guid.getText().trim();
        if (!guidText.isEmpty())
        {
            try { request.planGUID = Long.parseLong(guidText.replaceFirst("(?i)^g", "")); }
            catch (NumberFormatException ex)
            {
                error("\"" + guidText + "\" isn't a GUID (eg. g12345).");
                return;
            }
        }
        File output = askOutput(request.details.title);
        if (output == null) return;
        run(() -> ModTemplates.buildSticker(request), output);
    }

    // -------------------------------------------------------------------- model

    private static final String GUID_CHOICE = "Another PS4 material by GUID...";

    private static void model(TemplateCatalog catalog)
    {
        if (catalog.models.isEmpty())
        {
            error("No model templates.");
            return;
        }
        File modelFile = FileChooser.openFile("model.obj", "obj,glb,gltf", false);
        if (modelFile == null) return;
        String name = modelFile.getName().replaceFirst("\\.[^.]*$", "");

        Form form = new Form();
        JTextField title = form.text("Title", name);
        JTextArea description = form.area("Description", "");
        JTextField author = form.text("Author (PSN-style ID)", "");

        JCheckBox decoration = new JCheckBox("Use as a decoration (untick for a placeable object)",
            catalog.model(true) != null);
        decoration.setEnabled(catalog.model(true) != null && catalog.model(false) != null);
        form.add("", decoration);
        JComboBox<TemplateCatalog.ModelTemplate> template = new JComboBox<>();
        form.add("Template", template);

        JTextField texture = form.text("Texture (PNG/JPG)", guessTexture(modelFile));
        JButton browse = new JButton("Browse...");
        browse.addActionListener(e ->
        {
            File file = FileChooser.openFile("texture.png", "png,jpg,jpeg", false);
            if (file != null) texture.setText(file.getAbsolutePath());
        });
        form.add("", browse);

        JComboBox<Object> material = new JComboBox<>();
        form.add("Material", material);
        JTextField materialGUID = form.text("Material GUID", "g");
        materialGUID.setEnabled(false);

        JTextField fitSize = form.text("Largest side (game units)", "");
        JCheckBox yUp = new JCheckBox("The model is Y-up (most OBJ/glTF exports): stand it up", true);
        form.add("", yUp);
        JCheckBox newItem = new JCheckBox("New item with its own GUIDs (install into a profile) instead of " +
                                          "replacing the template's item", false);
        form.add("", newItem);
        JLabel info = form.note("");

        Runnable refreshTemplates = () ->
        {
            template.removeAllItems();
            for (TemplateCatalog.ModelTemplate t : catalog.models)
                if (t.decoration == decoration.isSelected()) template.addItem(t);
        };
        Runnable refreshMaterials = () ->
        {
            TemplateCatalog.ModelTemplate t = (TemplateCatalog.ModelTemplate) template.getSelectedItem();
            material.removeAllItems();
            if (t == null) return;
            for (String id : t.materials) material.addItem(new MaterialChoice(id, describe(catalog, t, id)));
            material.addItem(GUID_CHOICE);
            for (int i = 0; i < material.getItemCount(); ++i)
                if (material.getItemAt(i) instanceof MaterialChoice c && c.id.equals(t.defaultMaterial))
                    material.setSelectedIndex(i);
            fitSize.setText(String.valueOf(t.fitSize));
            info.setText("<html>" + (t.decoration ?
                "Decoration: overrides the retail screw decoration (decor_screws.plan), the path tested on PS4." :
                "Object: overrides the retail sandwich (obj_sandwich.plan). The collision outline is fitted to " +
                "your model; it becomes rigid (the sandwich's soft-body settings are dropped). Not tested in game.") +
                         "</html>");
        };
        decoration.addActionListener(e -> { refreshTemplates.run(); refreshMaterials.run(); });
        template.addActionListener(e -> refreshMaterials.run());
        material.addActionListener(e -> materialGUID.setEnabled(material.getSelectedItem() == GUID_CHOICE));
        refreshTemplates.run();
        refreshMaterials.run();

        if (!form.show("New Model Mod")) return;

        ModTemplates.ModelRequest request = new ModTemplates.ModelRequest();
        request.template = (TemplateCatalog.ModelTemplate) template.getSelectedItem();
        if (request.template == null) return;
        request.model = modelFile.toPath();
        request.details = new ModTemplates.Details(title.getText(), description.getText(), author.getText());
        String texturePath = texture.getText().trim();
        if (!texturePath.isEmpty())
        {
            request.texture = new File(texturePath);
            if (!request.texture.isFile())
            {
                error("Texture " + texturePath + " doesn't exist.");
                return;
            }
        }
        Object choice = material.getSelectedItem();
        if (choice == GUID_CHOICE)
        {
            String guid = materialGUID.getText().trim();
            if (!guid.matches("(?i)g?\\d+"))
            {
                error("\"" + guid + "\" isn't a GUID (eg. g12345).");
                return;
            }
            request.material = guid;
        }
        else request.material = ((MaterialChoice) choice).id;
        MeshBuilder.Options options = ModTemplates.defaultOptions(request.template);
        try
        {
            float size = Float.parseFloat(fitSize.getText().trim());
            if (!(size > 0)) throw new NumberFormatException();
            options.fitSize = size;
        }
        catch (NumberFormatException ex)
        {
            error("\"" + fitSize.getText() + "\" isn't a size.");
            return;
        }
        if (yUp.isSelected()) options.rotation.set(90, 0, 0);
        request.options = options;
        request.newItem = newItem.isSelected();
        request.textureSize = TextureEncoder.DEFAULT_MAX_SIZE;

        File output = askOutput(request.details.title);
        if (output == null) return;
        run(() -> ModTemplates.buildModel(request), output);
    }

    private record MaterialChoice(String id, String label)
    {
        @Override public String toString() { return label; }
    }

    private static String describe(TemplateCatalog catalog, TemplateCatalog.ModelTemplate template, String id)
    {
        if (id.equals("copy")) return "Template's material with your texture (default)";
        if (id.equals("base")) return "Template's material unchanged (ignores the texture)";
        TemplateCatalog.MaterialPreset preset = catalog.material(id);
        return preset != null ? preset.name + " with your texture" : id;
    }

    private static String guessTexture(File model)
    {
        File folder = model.getAbsoluteFile().getParentFile();
        String base = model.getName().replaceFirst("\\.[^.]*$", "");
        for (String ext : new String[] { ".png", ".jpg", ".jpeg" })
        {
            File candidate = new File(folder, base + ext);
            if (candidate.isFile()) return candidate.getAbsolutePath();
        }
        return "";
    }

    // ------------------------------------------------------------------- shared

    private interface Builder { ModTemplates.Output build() throws Exception; }

    private static File askOutput(String title)
    {
        File file = FileChooser.openFile(ModTemplates.safeName(title) + ".mod", "mod", true);
        if (file == null) return null;
        if (!file.getName().toLowerCase().endsWith(".mod")) file = new File(file.getPath() + ".mod");
        if (file.exists() && !Toolkit.INSTANCE.confirmOverwrite(file)) return null;
        return file;
    }

    private static void run(Builder builder, File output)
    {
        ModTemplates.Output[] resultBox = { null };
        ProgressTask.Outcome built = ProgressTask.run(Toolkit.INSTANCE, TITLE,
            "Building template...", true, progress ->
        {
            resultBox[0] = builder.build();
            progress.throwIfCancelled();
        });
        if (built.cancelled)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Cancelled: " + output.getName() + " wasn't saved.",
                TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (built.error != null)
        {
            built.error.printStackTrace();
            if (missingBase(built.error)) return;
            StringBuilder fail = new StringBuilder("Couldn't make the mod:\n");
            for (Throwable t = built.error; t != null; t = t.getCause())
                fail.append("\n").append(t.getClass().getSimpleName()).append(": ").append(t.getMessage());
            error(fail.toString());
            return;
        }
        ModTemplates.Output result = resultBox[0];
        if (result == null) return;
        int rows;
        java.util.List<String> reviewLog = java.util.List.of();
        // Review the plans before saving (File > Settings > Templates > Review Plans Before Saving).
        java.util.List<toolkit.templates.PlanEdits.Entry> plans =
            toolkit.windows.PlanReviewDialog.review(Toolkit.INSTANCE, result.mod(), output.getName());
        if (plans == null)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Cancelled: " + output.getName() + " wasn't saved.",
                TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try
        {
            reviewLog = toolkit.templates.PlanEdits.apply(result.mod(), plans);
        }
        catch (Exception ex)
        {
            ex.printStackTrace();
            if (missingBase(ex)) return;
            StringBuilder message = new StringBuilder("Couldn't make the mod:\n");
            for (Throwable t = ex; t != null; t = t.getCause())
                message.append("\n").append(t.getClass().getSimpleName()).append(": ").append(t.getMessage());
            error(message.toString());
            return;
        }
        int[] rowsBox = { 0 };
        ProgressTask.Outcome written = ProgressTask.run(Toolkit.INSTANCE, TITLE,
            "Saving " + output.getName() + "...", false, progress ->
        {
            rowsBox[0] = ModTemplates.saveAndCheck(result.mod(), output);
        });
        if (written.error != null)
        {
            written.error.printStackTrace();
            if (missingBase(written.error)) return;
            error("Couldn't write " + output.getName() + ": " + written.error.getMessage());
            return;
        }
        rows = rowsBox[0];

        StringBuilder message = new StringBuilder("Wrote " + output.getName() + " (" + rows + " rows).\n\n");
        for (String line : result.log()) message.append("- ").append(line).append("\n");
        for (String line : reviewLog) message.append("- ").append(line).append("\n");
        if (!result.warnings().isEmpty())
        {
            message.append("\nWarnings:\n");
            for (String warning : result.warnings()) message.append("- ").append(warning).append("\n");
        }
        message.append("\nOpen it now?");
        JTextArea text = new JTextArea(message.toString(), 18, 70);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        if (result.preview() != null)
            panel.add(new JLabel(new ImageIcon(result.preview().getScaledInstance(128, 128, Image.SCALE_SMOOTH))),
                BorderLayout.WEST);
        panel.add(new JScrollPane(text), BorderLayout.CENTER);
        int open = JOptionPane.showConfirmDialog(Toolkit.INSTANCE, panel, TITLE, JOptionPane.YES_NO_OPTION,
            result.warnings().isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
        if (open != JOptionPane.YES_OPTION) return;
        Mod mod = ModCallbacks.loadMod(output);
        if (mod != null)
        {
            Toolkit.INSTANCE.addTab(mod);
            Toolkit.INSTANCE.updateWorkspace();
        }
    }

    private static void error(String message)
    {
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, message, TITLE, JOptionPane.ERROR_MESSAGE);
    }

    /** A two-column form shown in a dialog. */
    private static final class Form
    {
        final JPanel panel = new JPanel(new GridBagLayout());
        int row = 0;

        /** Tooltips by field label, or by the start of a checkbox's text. */
        static final java.util.Map<String, String> TIPS = java.util.Map.ofEntries(
            java.util.Map.entry("Title", "The item's name in the inventory (also the mod's title)"),
            java.util.Map.entry("Description", "The item's description in the inventory"),
            java.util.Map.entry("Author (PSN-style ID)", "Saved as the item's creator: 3-16 letters, digits, - or _. " +
                "Leave blank to keep the template's; anything else is skipped with a warning"),
            java.util.Map.entry("Speex quality", "Voice encoding quality, 0-8. 8 is what the game records at"),
            java.util.Map.entry("Gain (dB, after normalizing)", "Make the clip louder (+) or quieter (-), in dB"),
            java.util.Map.entry("Icon image (optional, PNG/JPG)", "A new inventory icon; leave blank to keep the template's"),
            java.util.Map.entry("Texture size", "Largest side of the sticker texture in pixels (512 matches the retail sticker)"),
            java.util.Map.entry("Plan GUID (scratch template only)", "Only for the scratch sticker template: the GUID its plan gets"),
            java.util.Map.entry("Template", "Which template the item is built from"),
            java.util.Map.entry("Texture (PNG/JPG)", "The model's texture, put on the model with its UVs (top-left origin)"),
            java.util.Map.entry("Material", "copy: the template's material with your texture; base: the template's untouched; " +
                "a preset; or a gmat GUID from your game"),
            java.util.Map.entry("Material GUID", "The GUID of a PS4 gmat in your loaded game data (used when Material is a GUID)"),
            java.util.Map.entry("Largest side (game units)", "Scale the model so its largest side is this long; blank uses the template's size"),
            java.util.Map.entry("Base texture", "Which shared shirt texture gets your base image (stretched to fill, same size)"),
            java.util.Map.entry("Logo texture", "Which shared shirt texture gets your logo (fitted, transparency kept), or leave it as it is"),
            java.util.Map.entry("Normalize", "Scale the clip so its loudest peak is at -1 dBFS before the gain"),
            java.util.Map.entry("Keep the base moon", "Don't change the base moon's name, description or creator"),
            java.util.Map.entry("New ", "Give the item new GUIDs so it's added to your inventory when installed, instead of " +
                "replacing the template's item"),
            java.util.Map.entry("Use as a decoration", "Ticked: a decoration stuck on surfaces (screw template). Unticked: a placeable object (sandwich template)"),
            java.util.Map.entry("The model is Y-up", "Rotate a Y-up model (most OBJ/glTF exports) so it stands up in game"));

        static String tip(String label, JComponent field)
        {
            if (TIPS.containsKey(label)) return TIPS.get(label);
            if (field instanceof AbstractButton button && label.isEmpty())
                for (var entry : TIPS.entrySet())
                    if (button.getText().startsWith(entry.getKey())) return entry.getValue();
            return null;
        }

        void add(String label, JComponent field)
        {
            String tooltip = tip(label, field);
            if (tooltip != null && field.getToolTipText() == null) field.setToolTipText(tooltip);
            GridBagConstraints c = new GridBagConstraints();
            c.gridy = row++;
            c.insets = new Insets(3, 3, 3, 3);
            c.anchor = GridBagConstraints.WEST;
            c.gridx = 0;
            JLabel name = new JLabel(label);
            name.setToolTipText(tooltip);
            panel.add(name, c);
            c.gridx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            panel.add(field, c);
        }

        JTextField text(String label, String value)
        {
            JTextField field = new JTextField(value, 32);
            add(label, field);
            return field;
        }

        JTextArea area(String label, String value)
        {
            JTextArea area = new JTextArea(value, 3, 32);
            area.setLineWrap(true);
            area.setWrapStyleWord(true);
            JScrollPane scroll = new JScrollPane(area);
            area.setToolTipText(TIPS.get(label));
            GridBagConstraints c = new GridBagConstraints();
            c.gridy = row++;
            c.insets = new Insets(3, 3, 3, 3);
            c.anchor = GridBagConstraints.NORTHWEST;
            c.gridx = 0;
            panel.add(new JLabel(label), c);
            c.gridx = 1;
            c.fill = GridBagConstraints.BOTH;
            c.weightx = 1;
            panel.add(scroll, c);
            return area;
        }

        JLabel note(String text)
        {
            JLabel label = new JLabel(text.isEmpty() ? "" : "<html>" + text.replace("\n", "<br>") + "</html>");
            label.setPreferredSize(new Dimension(460, 60));
            GridBagConstraints c = new GridBagConstraints();
            c.gridy = row++;
            c.gridx = 0;
            c.gridwidth = 2;
            c.insets = new Insets(6, 3, 3, 3);
            c.fill = GridBagConstraints.HORIZONTAL;
            panel.add(label, c);
            return label;
        }

        boolean show(String title)
        {
            return JOptionPane.showConfirmDialog(Toolkit.INSTANCE, panel, title, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION;
        }
    }
}
