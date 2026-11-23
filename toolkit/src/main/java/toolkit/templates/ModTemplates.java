package toolkit.templates;

import cwlib.enums.InventoryObjectType;
import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshImporter;
import cwlib.io.imports.MeshPreview;
import cwlib.io.imports.MeshTexturer;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.io.imports.ShapeFitter;
import cwlib.io.imports.TextureEncoder;
import cwlib.resources.RGfxMaterial;
import cwlib.resources.RMesh;
import cwlib.resources.RPlan;
import cwlib.resources.RTexture;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.inventory.UserCreatedDetails;
import cwlib.structs.mesh.Primitive;
import cwlib.structs.texture.CellGcmTexture;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PGroup;
import cwlib.structs.things.parts.PShape;
import cwlib.structs.things.parts.PStickers;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.NetworkPlayerID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;

import javax.swing.ImageIcon;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Builds mods from templates (see {@link TemplateCatalog} and TEMPLATES.md): a sticker from an
 * image, or a decoration/object from a model, a texture and a material. Everything written is
 * PS4 LBP3 data: textures are GTF with the PS4 flags, materials are copies of retail ORBIS gmats
 * (never PS3 Cg ones), render assets go under gamedata_orbis/, plans stay at the retail plan
 * revision under gamedata/.
 */
public final class ModTemplates
{
    /** Retail PS4 LBP3 plan revision and compression (decor_screws.plan, obj_sandwich.plan). */
    public static final int PS4_PLAN_REVISION = 0x1a003f9;
    public static final byte PS4_PLAN_COMPRESSION = 7;
    public static final int ICON_SIZE = 256;

    private ModTemplates() { }

    /** Title, description and author for the mod and the item. */
    public static final class Details
    {
        public String title = "Untitled", description = "", author = "";

        public Details() { }

        public Details(String title, String description, String author)
        {
            if (title != null && !title.isBlank()) this.title = title.trim();
            if (description != null) this.description = description.trim();
            if (author != null) this.author = author.trim();
        }
    }

    public static final class ModelRequest
    {
        public TemplateCatalog.ModelTemplate template;
        public Path model;
        public File texture;
        /** "default" (the template's), "copy", "base", a material preset id, or g&lt;guid&gt;. */
        public String material = "default";
        public Details details = new Details();
        /** Null: the template's sizing. */
        public MeshBuilder.Options options;
        public int textureSize = TextureEncoder.DEFAULT_MAX_SIZE;
        /** Fresh GUIDs for the plan and mesh (a new item) instead of overriding the base item. */
        public boolean newItem;
        public boolean icon = true;
        /** Leave rows nothing references out of the mod. */
        public boolean prune = true;
    }

    public static final class StickerRequest
    {
        public TemplateCatalog.StickerTemplate template;
        public BufferedImage image;
        public String name = "sticker";
        public Details details = new Details();
        public int maxSize = 0;
        /** Built-from-scratch template: GUID for the plan (eg. a retail sticker's to override), or 0. */
        public long planGUID;
        /** Retail-based template: fresh plan GUID (a new item) instead of overriding the template's sticker. */
        public boolean newItem;
    }

    public static final class VoiceRequest
    {
        public TemplateCatalog.VoiceTemplate template;
        /** Any audio AudioIO reads (WAV, or anything ffmpeg reads). */
        public File audio;
        public Details details = new Details();
        /** Optional inventory icon image; null keeps the template's. */
        public BufferedImage icon;
        /** Speex quality, 0-8 (8 = what the game records). */
        public int quality = cwlib.io.audio.VoipRecording.MAX_QUALITY;
        /** Scale the clip's peak to -1 dBFS before encoding. */
        public boolean normalize = true;
        public float gainDb = 0;
        /** Fresh plan GUID (a new item) instead of overriding the template's. */
        public boolean newItem;
    }

    public record Output(Mod mod, List<String> log, BufferedImage preview, FileDBRow plan,
                         FileDBRow mesh, List<String> warnings) { }

    /** Options with the template's sizing, for callers that only want to tweak them. */
    public static MeshBuilder.Options defaultOptions(TemplateCatalog.ModelTemplate template)
    {
        MeshBuilder.Options options = new MeshBuilder.Options();
        options.fitSize = template.fitSize;
        options.center = template.center;
        options.sit = template.sit;
        return options;
    }

    public static String safeName(String name)
    {
        String safe = name == null ? "" : name.replaceAll("[^A-Za-z0-9_\\-]+", "_").toLowerCase(Locale.ROOT);
        safe = safe.replaceAll("^_+|_+$", "");
        return safe.isEmpty() ? "custom" : (safe.length() > 48 ? safe.substring(0, 48) : safe);
    }

    // ------------------------------------------------------------------ models

    public static Output buildModel(ModelRequest request) throws IOException
    {
        TemplateCatalog.ModelTemplate template = request.template;
        if (template == null) throw new IllegalArgumentException("No model template chosen.");
        if (request.model == null) throw new IllegalArgumentException("No model file chosen.");
        ArrayList<String> log = new ArrayList<>(), warnings = new ArrayList<>();
        String safe = safeName(request.details.title.equals("Untitled") ?
            request.model.getFileName().toString().replaceFirst("\\.[^.]*$", "") : request.details.title);

        Mod mod = new Mod(template.baseFile());
        log.add("Template: " + template.name + " (" + template.baseFile().getName() + ")");
        for (long guid : template.drop)
        {
            FileDBRow row = mod.get(guid);
            if (row != null)
            {
                mod.remove(row);
                log.add("Left out g" + guid + " " + row.getPath());
            }
        }

        FileDBRow meshRow = mod.get(template.mesh);
        FileDBRow planRow = mod.get(template.plan);
        if (meshRow == null || planRow == null)
            throw new IllegalStateException("The template's mesh g" + template.mesh + " or plan g" + template.plan +
                                            " isn't in " + template.base);
        byte[] original = mod.extract(meshRow.getSHA1());
        SerializedResource meshResource = new SerializedResource(original);
        RMesh base = meshResource.loadResource(RMesh.class);

        MeshBuilder.Options options = request.options != null ? request.options : defaultOptions(template);
        MeshBuilder builder = new MeshBuilder(options);
        RMesh mesh = MeshImporter.importModel(request.model, base, builder);
        warnings.addAll(builder.warnings);
        log.add(String.format("Model: %s, %d verts, %d tris, %d primitive(s)", request.model.getFileName(),
            mesh.getNumVerts(), mesh.getNumTris(), mesh.getPrimitives().size()));

        // Material.
        BufferedImage texture = null;
        if (request.texture != null)
        {
            texture = javax.imageio.ImageIO.read(request.texture);
            if (texture == null) throw new IllegalArgumentException("Couldn't read the texture image " + request.texture);
        }
        String material = request.material == null || request.material.equalsIgnoreCase("default") ?
            template.defaultMaterial : request.material;
        applyMaterial(mod, mesh, material, texture, safe, request.textureSize, template, log, warnings);

        // Mesh row (and everything that referenced the old mesh by hash: the plan).
        byte[] meshData = MeshImporter.toResource(mesh, meshResource.getRevision(), meshResource.getCompressionFlags());
        SHA1 oldMesh = meshRow.getSHA1();
        ReferenceUpdater.replaceRow(mod, meshRow, meshData);
        for (String path : ReferenceUpdater.update(mod, oldMesh, meshRow.getSHA1(), ResourceType.MESH,
            (row, bytes) -> ReferenceUpdater.replaceRow(mod, row, bytes)))
            log.add("Pointed " + path + " at the new mesh");

        // Icon.
        BufferedImage preview = MeshPreview.render(mesh, diffuseImage(mod, mesh, texture), ICON_SIZE);

        // Plan: shape, item details, icon, GUIDs.
        SerializedResource planResource = new SerializedResource(mod.extract(planRow.getSHA1()));
        RPlan plan = planResource.loadResource(RPlan.class);
        Thing[] things = plan.getThings();
        if (template.shape != null && template.shape.equalsIgnoreCase("fit"))
        {
            boolean fitted = false;
            for (Thing thing : things)
            {
                if (thing == null || !thing.hasPart(Part.SHAPE)) continue;
                PShape shape = thing.getPart(Part.SHAPE);
                ShapeFitter.Fit fit = ShapeFitter.fit(mesh, mesh.getBones()[0].invSkinPoseMatrix,
                    ShapeFitter.DEFAULT_MAX_POINTS, ShapeFitter.DEFAULT_INSET);
                ShapeFitter.apply(shape, fit);
                StringBuilder outline = new StringBuilder();
                for (org.joml.Vector3f p : fit.outline())
                    outline.append(String.format(Locale.ROOT, " (%.0f,%.0f)", p.x, p.y));
                log.add(String.format(Locale.ROOT, "Collision shape fitted: %d points%s, thickness %.1f " +
                                                   "(material, mass depth, sound and flags kept)",
                    fit.outline().length, outline, fit.thickness()));
                fitted = true;
            }
            if (!fitted) warnings.add("The template's plan has no shape to fit.");
        }

        GUID planGUID = planRow.getGUID();
        if (request.newItem)
        {
            planGUID = freshGUID(mod, "plan:" + safe);
            repointPlanGUID(things, template.plan, planGUID);
        }

        InventoryItemDetails details = plan.inventoryData;
        applyDetails(details, request.details, warnings, things);
        ResourceDescriptor oldIcon = details.icon;
        if (request.icon)
        {
            int iconFlags = textureFlags(mod, oldIcon, TextureEncoder.FLAG_PS4) & ~0x1;
            TextureEncoder.EncodedTexture encoded = TextureEncoder.encode(preview, iconFlags, ICON_SIZE);
            FileDBRow iconRow = MeshTexturer.addRow(mod, "gamedata_orbis/custom/" + safe + "/" + safe + "_icon.tex",
                encoded.data());
            details.icon = new ResourceDescriptor(iconRow.getSHA1(), ResourceType.TEXTURE);
            log.add(String.format("Icon: %s (%dx%d %s, flags 0x%x) rendered from the model", iconRow.getPath(),
                encoded.width(), encoded.height(), encoded.format(), encoded.flags()));
        }
        plan.setThings(things);
        byte[] planData = SerializedResource.compress(plan.build(planResource.getRevision(),
            planResource.getCompressionFlags()));

        if (request.newItem)
        {
            FileDBRow newPlan = mod.newFileDBRow("gamedata/custom/" + safe + "/" + safe + ".plan", planGUID);
            mod.remove(planRow);
            planRow = newPlan;
            FileDBRow newMesh = mod.newFileDBRow("gamedata/custom/" + safe + "/" + safe + ".mol",
                freshGUID(mod, "mesh:" + safe));
            newMesh.setSHA1(meshRow.getSHA1());
            newMesh.setSize(meshRow.getSize());
            mod.remove(meshRow);
            meshRow = newMesh;
            log.add("New item: plan g" + planRow.getGUID().getValue() + ", mesh g" + meshRow.getGUID().getValue() +
                    " (install the mod into a profile to get it in your inventory)");
        }
        else log.add("Overrides the template item (plan g" + template.plan + ", mesh g" + template.mesh + ")");
        ReferenceUpdater.replaceRow(mod, planRow, planData);

        if (request.prune) prune(mod, planRow, log);

        mod.getConfig().ID = safe;
        mod.getConfig().title = request.details.title;
        mod.getConfig().description = request.details.description.isEmpty() ?
            "Made with New from Template (" + template.id + ")" : request.details.description;
        if (!request.details.author.isEmpty()) mod.getConfig().author = request.details.author;
        mod.setIcon(new ImageIcon(preview));
        return new Output(mod, log, preview, planRow, meshRow, warnings);
    }

    private static void applyMaterial(Mod mod, RMesh mesh, String material, BufferedImage texture, String safe,
                                      int textureSize, TemplateCatalog.ModelTemplate template,
                                      List<String> log, List<String> warnings) throws IOException
    {
        String choice = material.trim();
        if (choice.matches("(?i)g?\\d+") && !choice.equalsIgnoreCase("g"))
        {
            long guid = Long.parseLong(choice.replaceFirst("(?i)^g", ""));
            if (guid <= 0 || guid > 0xFFFFFFFFL) throw new IllegalArgumentException("Material GUID out of range: " + choice);
            ResourceDescriptor descriptor = new ResourceDescriptor(new GUID(guid), ResourceType.GFX_MATERIAL);
            for (Primitive primitive : mesh.getPrimitives()) primitive.setMaterial(descriptor);
            log.add("Material: g" + guid + " referenced by GUID (must be a PS4 ORBIS gmat in your game; not checked)");
            if (texture != null)
                warnings.add("The texture isn't used with a material picked by GUID: the material isn't in the mod, " +
                             "so its texture can't be repointed. The model shows that material's own textures.");
            return;
        }
        switch (choice.toLowerCase(Locale.ROOT))
        {
            case "base" ->
            {
                log.add("Material: the template's own (" + materialName(mod, mesh) + "), unchanged");
                if (texture != null) warnings.add("The texture isn't used with the \"base\" material.");
            }
            case "copy" -> copyWithTexture(mod, mesh, texture, safe, textureSize, log, warnings);
            default ->
            {
                TemplateCatalog.MaterialPreset preset = template.catalog.material(choice);
                if (preset == null)
                    throw new IllegalArgumentException("Unknown material \"" + material + "\": use copy, base, " +
                                                       "a preset (" + presetIds(template.catalog) + ") or g<guid>");
                ResourceDescriptor descriptor = importMaterial(mod, preset, log);
                for (Primitive primitive : mesh.getPrimitives()) primitive.setMaterial(descriptor);
                copyWithTexture(mod, mesh, texture, safe, textureSize, log, warnings);
            }
        }
    }

    private static String presetIds(TemplateCatalog catalog)
    {
        StringBuilder ids = new StringBuilder();
        for (TemplateCatalog.MaterialPreset preset : catalog.materials)
            ids.append(ids.length() == 0 ? "" : ", ").append(preset.id);
        return ids.toString();
    }

    private static void copyWithTexture(Mod mod, RMesh mesh, BufferedImage texture, String safe, int size,
                                        List<String> log, List<String> warnings)
    {
        if (texture == null)
        {
            log.add("Material: " + materialName(mod, mesh) + " (no texture given, so not copied)");
            return;
        }
        MeshTexturer.Result result = MeshTexturer.apply(mod, mesh, texture, safe, size, true);
        log.addAll(result.log());
        log.add("Added " + result.texture().getPath() + " and " + result.material().getPath());
    }

    /** Copies a preset's gmat and everything it depends on (from its base mod) into the mod. */
    private static ResourceDescriptor importMaterial(Mod mod, TemplateCatalog.MaterialPreset preset,
                                                     List<String> log) throws IOException
    {
        Mod source = new Mod(preset.baseFile());
        FileDBRow gmat = source.get(preset.gmat);
        if (gmat == null) throw new IllegalStateException("Material preset " + preset.id + ": g" + preset.gmat +
                                                          " isn't in " + preset.base);
        ArrayDeque<FileDBRow> queue = new ArrayDeque<>();
        HashSet<FileDBRow> done = new HashSet<>();
        queue.add(gmat);
        while (!queue.isEmpty())
        {
            FileDBRow row = queue.poll();
            if (!done.add(row)) continue;
            byte[] data = source.extract(row.getSHA1());
            if (data == null) continue;
            if (mod.get(row.getGUID()) == null)
            {
                mod.add(data);
                FileDBRow copy = mod.newFileDBRow(row.getPath(), row.getGUID());
                copy.setSHA1(row.getSHA1());
                copy.setSize(data.length);
            }
            for (ResourceDescriptor dependency : dependencies(data))
            {
                FileDBRow next = dependency.isGUID() ? source.get(dependency.getGUID()) :
                    dependency.getSHA1() != null ? source.get(dependency.getSHA1()) : null;
                if (next != null) queue.add(next);
            }
        }
        log.add("Material preset " + preset.id + ": copied " + gmat.getPath() + " and " + (done.size() - 1) +
                " resource(s) it uses from " + preset.base);
        return new ResourceDescriptor(gmat.getSHA1(), ResourceType.GFX_MATERIAL);
    }

    private static String materialName(Mod mod, RMesh mesh)
    {
        if (mesh.getPrimitives().isEmpty()) return "none";
        ResourceDescriptor descriptor = mesh.getPrimitives().get(0).getMaterial();
        FileDBRow row = find(mod, descriptor);
        return row != null ? row.getPath() : String.valueOf(descriptor);
    }

    /** The image the mesh's first material shows as its diffuse, for the icon. */
    private static BufferedImage diffuseImage(Mod mod, RMesh mesh, BufferedImage fallback)
    {
        try
        {
            ResourceDescriptor descriptor = mesh.getPrimitives().get(0).getMaterial();
            FileDBRow row = find(mod, descriptor);
            if (row == null) return fallback;
            RGfxMaterial gmat = new SerializedResource(mod.extract(row.getSHA1())).loadResource(RGfxMaterial.class);
            FileDBRow textureRow = find(mod, gmat.textures[MeshTexturer.findDiffuseSlot(gmat)]);
            if (textureRow == null) return fallback;
            BufferedImage image = new RTexture(mod.extract(textureRow.getSHA1())).getImage();
            return image != null ? image : fallback;
        }
        catch (Exception ex) { return fallback; }
    }

    // ---------------------------------------------------------------- stickers

    public static Output buildSticker(StickerRequest request) throws IOException
    {
        TemplateCatalog.StickerTemplate template = request.template;
        if (template == null) throw new IllegalArgumentException("No sticker template chosen.");
        if (request.image == null) throw new IllegalArgumentException("No sticker image chosen.");
        ArrayList<String> log = new ArrayList<>(), warnings = new ArrayList<>();
        String safe = safeName(request.details.title.equals("Untitled") ? request.name : request.details.title);
        int maxSize = request.maxSize > 0 ? request.maxSize : template.maxSize;

        BufferedImage square = squareCanvas(request.image, maxSize);
        BufferedImage preview = square;
        FileDBRow planRow;
        Mod mod;
        if (template.base == null)
        {
            mod = new Mod();
            TextureEncoder.EncodedTexture encoded = TextureEncoder.encode(square, TextureEncoder.FLAG_PS4, maxSize, true);
            FileDBRow textureRow = MeshTexturer.addRow(mod, "gamedata_orbis/custom/stickers/" + safe + ".tex",
                encoded.data());
            log.add(String.format("Texture: %s, %dx%d %s, %d mips, flags 0x%x (PS4), %d bytes", textureRow.getPath(),
                encoded.width(), encoded.height(), encoded.format(), encoded.mips(), encoded.flags(),
                encoded.data().length));
            ResourceDescriptor texture = new ResourceDescriptor(textureRow.getSHA1(), ResourceType.TEXTURE);

            Thing thing = new Thing(1);
            thing.setPart(Part.STICKERS, new PStickers(texture));
            InventoryItemDetails details = new InventoryItemDetails();
            details.type = EnumSet.of(InventoryObjectType.STICKER);
            details.icon = texture;
            applyDetails(details, request.details, warnings, new Thing[] { thing });
            RPlan plan = new RPlan(new Revision(PS4_PLAN_REVISION), PS4_PLAN_COMPRESSION, thing, details);
            byte[] planData = SerializedResource.compress(plan.build());
            GUID guid = request.planGUID > 0 ? new GUID(request.planGUID) : freshGUID(mod, "sticker:" + safe);
            if (mod.get(guid) != null) throw new IllegalArgumentException("GUID g" + guid.getValue() + " is taken.");
            planRow = mod.newFileDBRow("gamedata/custom/stickers/" + safe + ".plan", guid);
            ReferenceUpdater.replaceRow(mod, planRow, planData);
            log.add(String.format("Plan: %s (g%d), revision 0x%x, type STICKER, the texture as its decal and icon",
                planRow.getPath(), guid.getValue(), PS4_PLAN_REVISION));
            if (request.planGUID > 0) log.add("Overrides plan g" + request.planGUID);
            else log.add("New item: install the mod into a profile to get it in your inventory");
        }
        else
        {
            // A retail sticker mod as the base (eg. stick_egg.plan): keep its plan exactly
            // (Thing with PStickers, PGeneratedMesh, PShape, PGroup; STICKER details), add the new
            // image as a texture row of its own with the retail texture's flags, and point the
            // plan's decal and icon at it by hash. The retail texture row is left out, so
            // nothing else that uses it (eg. levels placing that sticker) changes.
            mod = new Mod(template.baseFile());
            planRow = mod.get(template.plan);
            if (planRow == null) throw new IllegalStateException("The sticker template's plan g" + template.plan +
                                                                 " isn't in " + template.base);
            SerializedResource planResource = new SerializedResource(mod.extract(planRow.getSHA1()));
            RPlan plan = planResource.loadResource(RPlan.class);
            ResourceDescriptor icon = plan.inventoryData.icon;
            FileDBRow oldTextureRow = find(mod, icon);
            if (oldTextureRow == null) throw new IllegalStateException("The sticker template's texture isn't in its mod.");
            int flags = textureFlags(mod, icon, TextureEncoder.FLAG_PS4) & ~0x1;
            TextureEncoder.EncodedTexture encoded = TextureEncoder.encode(square, flags, maxSize, true);
            String folder = oldTextureRow.getPath().startsWith("gamedata_orbis/") ? "gamedata_orbis" : "gamedata";
            FileDBRow textureRow = MeshTexturer.addRow(mod, folder + "/custom/stickers/" + safe + ".tex", encoded.data());
            log.add(String.format("Texture: %s, %dx%d %s, %d mips, flags 0x%x (from %s), %d bytes", textureRow.getPath(),
                encoded.width(), encoded.height(), encoded.format(), encoded.mips(), encoded.flags(),
                oldTextureRow.getPath(), encoded.data().length));
            ResourceDescriptor oldDependency = null;
            for (ResourceDescriptor dependency : planResource.getDependencies())
                if (dependency.equals(icon)) oldDependency = dependency;
            planResource.replaceDependency(oldDependency != null ? oldDependency : icon,
                new ResourceDescriptor(textureRow.getSHA1(), ResourceType.TEXTURE));
            mod.remove(oldTextureRow);
            planResource = new SerializedResource(planResource.compress());
            plan = planResource.loadResource(RPlan.class);
            Thing[] things = plan.getThings();
            GUID planGUID = planRow.getGUID();
            if (request.newItem)
            {
                planGUID = freshGUID(mod, "sticker:" + safe);
                repointPlanGUID(things, template.plan, planGUID);
            }
            else if (request.planGUID > 0) throw new IllegalArgumentException("--plan-guid is only for the " +
                                                                               "built-from-scratch sticker template");
            applyDetails(plan.inventoryData, request.details, warnings, things);
            plan.setThings(things);
            byte[] planData = SerializedResource.compress(plan.build(planResource.getRevision(),
                planResource.getCompressionFlags()));
            if (request.newItem)
            {
                FileDBRow newPlan = mod.newFileDBRow("gamedata/custom/stickers/" + safe + ".plan", planGUID);
                mod.remove(planRow);
                planRow = newPlan;
                log.add("New item: plan g" + planGUID.getValue() + " (install the mod into a profile to get it " +
                        "in your inventory)");
            }
            else log.add("Overrides the template sticker (" + planRow.getPath() + ", g" + template.plan + ")");
            ReferenceUpdater.replaceRow(mod, planRow, planData);
            log.add(String.format("Plan: %s, revision 0x%x, the template's Thing (decal, generated mesh, shape) " +
                                  "kept, decal and icon -> the new texture", planRow.getPath(),
                planResource.getRevision().getHead()));
            prune(mod, planRow, log);
        }

        mod.getConfig().ID = safe;
        mod.getConfig().title = request.details.title;
        mod.getConfig().description = request.details.description.isEmpty() ?
            "Made with New from Template (sticker)" : request.details.description;
        if (!request.details.author.isEmpty()) mod.getConfig().author = request.details.author;
        mod.setIcon(new ImageIcon(scaled(preview, 128)));
        return new Output(mod, log, preview, planRow, null, warnings);
    }

    // ------------------------------------------------------------------ voice clips

    /**
     * A voice clip mod (eg. a Magic Mouth speaking your audio). The template's VoIP row gets the
     * new clip (Speex NB, 8 kHz, the template clip's revision and flags). The plan's Thing data
     * is byte-patched, not re-serialized (cwlib can't round-trip LBP3 script instances): its one
     * reference to the old clip hash is swapped and the clip length field is set to the new
     * length. Item details are replaced as for the other templates.
     */
    public static Output buildVoice(VoiceRequest request) throws IOException
    {
        TemplateCatalog.VoiceTemplate template = request.template;
        if (template == null) throw new IllegalArgumentException("No voice clip template chosen.");
        if (request.audio == null) throw new IllegalArgumentException("No audio file chosen.");
        ArrayList<String> log = new ArrayList<>(), warnings = new ArrayList<>();
        String safe = safeName(request.details.title.equals("Untitled") ?
            request.audio.getName().replaceFirst("\\.[^.]*$", "") : request.details.title);

        Mod mod = new Mod(template.baseFile());
        log.add("Template: " + template.name + " (" + template.baseFile().getName() + ")");
        FileDBRow planRow = mod.get(template.plan), voipRow = mod.get(template.voip);
        if (planRow == null || voipRow == null)
            throw new IllegalStateException("The template's plan g" + template.plan + " or clip g" + template.voip +
                                            " isn't in " + template.base);

        // The clip.
        byte[] oldClip = mod.extract(voipRow.getSHA1());
        cwlib.io.audio.AudioIO.Clip clip = cwlib.io.audio.AudioIO.read(request.audio);
        float[] samples = cwlib.io.audio.AudioIO.resample(clip.samples(), clip.sampleRate(),
            cwlib.io.audio.VoipRecording.SAMPLE_RATE);
        if (request.normalize) samples = cwlib.io.audio.AudioIO.normalize(samples, (float) Math.pow(10, -1 / 20.0));
        if (request.gainDb != 0)
        {
            float gain = (float) Math.pow(10, request.gainDb / 20.0);
            for (int i = 0; i < samples.length; i++) samples[i] *= gain;
        }
        if (samples.length == 0) throw new IllegalArgumentException(request.audio.getName() + " has no audio.");
        byte[] payload = cwlib.io.audio.VoipRecording.encode(samples, request.quality, 10);
        cwlib.io.audio.VoipRecording.Info info = cwlib.io.audio.VoipRecording.inspect(payload);
        int lengthMs = info.frames() * 1000 * cwlib.io.audio.VoipRecording.FRAME_SAMPLES /
                       cwlib.io.audio.VoipRecording.SAMPLE_RATE;
        double seconds = lengthMs / 1000.0;
        if (seconds > template.warnSeconds)
            warnings.add(String.format(Locale.ROOT, "The clip is %.1f s; clips over %.0f s are untested in game.",
                seconds, template.warnSeconds));
        byte[] clipData = cwlib.io.audio.VoipRecording.toResource(payload, oldClip, null, (byte) 0);
        SHA1 oldClipHash = voipRow.getSHA1(), newClipHash = SHA1.fromBuffer(clipData);
        log.add(String.format(Locale.ROOT, "Clip: %s, %d Hz %.2f s -> Speex NB 8 kHz quality %d, %.2f s (%d frames), %d bytes",
            request.audio.getName(), clip.sampleRate(), clip.samples().length / (double) clip.sampleRate(),
            request.quality, seconds, info.frames(), clipData.length));

        // The plan: clip reference and length in the Thing data, then details and icon.
        SerializedResource planResource = new SerializedResource(mod.extract(planRow.getSHA1()));
        Revision revision = planResource.getRevision();
        byte flags = planResource.getCompressionFlags();
        RPlan plan = planResource.loadResource(RPlan.class);
        int oldLength = scriptInt(plan, template.lengthField);
        byte[] oldRef = cwlib.util.Bytes.getResourceReference(
            new ResourceDescriptor(oldClipHash, ResourceType.VOIP_RECORDING), revision, flags);
        byte[] newRef = cwlib.util.Bytes.getResourceReference(
            new ResourceDescriptor(newClipHash, ResourceType.VOIP_RECORDING), revision, flags);
        int[] refs = cwlib.util.Matcher.indicesOf(plan.thingData, oldRef);
        if (refs.length != 1)
            throw new IllegalStateException("Expected one reference to the template clip in the plan, found " + refs.length);
        byte[] thingData = plan.thingData.clone();
        System.arraycopy(newRef, 0, thingData, refs[0], newRef.length);
        thingData = patchIntBefore(thingData, refs[0], oldLength, lengthMs, flags, template.lengthField);
        plan.thingData = thingData;
        // Check the patched Thing data parses and says what it should.
        if (scriptInt(plan, template.lengthField) != lengthMs || !newClipHash.equals(scriptResource(plan, template.resourceField)))
            throw new IllegalStateException("The patched plan doesn't read back as expected.");
        log.add(String.format("Plan: %s -> the new clip, %s %d -> %d ms (Thing data byte-patched; scripts, " +
                              "triggers and settings untouched)", template.resourceField, template.lengthField,
            oldLength, lengthMs));

        applyDetails(plan.inventoryData, request.details, warnings, null);
        ResourceDescriptor oldIcon = plan.inventoryData.icon, newIcon = null;
        if (request.icon != null)
        {
            TextureEncoder.EncodedTexture encoded = TextureEncoder.encode(squareCanvas(request.icon, ICON_SIZE),
                textureFlags(mod, oldIcon, TextureEncoder.FLAG_PS4) & ~0x1, ICON_SIZE);
            FileDBRow iconRow = MeshTexturer.addRow(mod, "gamedata_orbis/custom/voice/" + safe + "_icon.tex", encoded.data());
            newIcon = new ResourceDescriptor(iconRow.getSHA1(), ResourceType.TEXTURE);
            plan.inventoryData.icon = newIcon;
            log.add(String.format("Icon: %s (%dx%d %s)", iconRow.getPath(), encoded.width(), encoded.height(), encoded.format()));
        }

        ArrayList<ResourceDescriptor> dependencies = new ArrayList<>();
        for (ResourceDescriptor dependency : planResource.getDependencies())
        {
            if (dependency.isHash() && oldClipHash.equals(dependency.getSHA1()))
                dependency = new ResourceDescriptor(newClipHash, ResourceType.VOIP_RECORDING);
            else if (newIcon != null && dependency.equals(oldIcon)) dependency = newIcon;
            dependencies.add(dependency);
        }
        byte[] planData = SerializedResource.compress(new cwlib.io.serializer.SerializationData(
            plan.build(revision, flags).getBuffer(), revision, flags, ResourceType.PLAN,
            cwlib.enums.SerializationType.BINARY, dependencies.toArray(ResourceDescriptor[]::new)));

        ReferenceUpdater.replaceRow(mod, voipRow, clipData);
        if (request.newItem)
        {
            FileDBRow newPlan = mod.newFileDBRow("gamedata/custom/voice/" + safe + ".plan", freshGUID(mod, "voice:" + safe));
            mod.remove(planRow);
            planRow = newPlan;
            FileDBRow newClip = mod.newFileDBRow("gamedata/custom/voice/" + safe + ".vop", freshGUID(mod, "voip:" + safe));
            newClip.setSHA1(voipRow.getSHA1());
            newClip.setSize(voipRow.getSize());
            mod.remove(voipRow);
            voipRow = newClip;
            log.add("New item: plan g" + planRow.getGUID().getValue() + " (install the mod into a profile to get it " +
                    "in your inventory)");
        }
        else log.add("Overrides the template item (plan g" + template.plan + ")");
        ReferenceUpdater.replaceRow(mod, planRow, planData);
        // Bundle rows are named after their hash; keep the names honest.
        for (FileDBRow row : new FileDBRow[] { planRow, voipRow })
        {
            String path = row.getPath();
            if (path.startsWith("bundles/") && path.matches(".*/[0-9a-f]{40}\\.[a-z]+$"))
                row.setPath(path.replaceFirst("[0-9a-f]{40}(\\.[a-z]+)$", row.getSHA1().toString() + "$1"));
        }
        prune(mod, planRow, log);

        mod.getConfig().ID = safe;
        mod.getConfig().title = request.details.title;
        mod.getConfig().description = request.details.description.isEmpty() ?
            "Made with New from Template (" + template.id + ")" : request.details.description;
        if (!request.details.author.isEmpty()) mod.getConfig().author = request.details.author;
        BufferedImage preview = request.icon != null ? squareCanvas(request.icon, ICON_SIZE) : null;
        if (preview != null) mod.setIcon(new ImageIcon(scaled(preview, 128)));
        return new Output(mod, log, preview, planRow, voipRow, warnings);
    }

    /** The first Thing script field with this name, as an int. */
    private static int scriptInt(RPlan plan, String field)
    {
        Object value = scriptField(plan, field);
        if (!(value instanceof Number number)) throw new IllegalStateException("The plan has no int script field " + field);
        return number.intValue();
    }

    /** The hash of the first Thing script field with this name holding a resource. */
    private static SHA1 scriptResource(RPlan plan, String field)
    {
        Object value = scriptField(plan, field);
        if (value instanceof cwlib.structs.things.components.script.ScriptObject object &&
            object.value instanceof ResourceDescriptor descriptor && descriptor.isHash())
            return descriptor.getSHA1();
        throw new IllegalStateException("The plan has no resource script field " + field);
    }

    private static Object scriptField(RPlan plan, String field)
    {
        for (Thing thing : plan.getThings())
        {
            if (thing == null || !thing.hasPart(Part.SCRIPT)) continue;
            cwlib.structs.things.parts.PScript script = thing.getPart(Part.SCRIPT);
            if (script.instance == null) continue;
            var details = script.instance.getField(field);
            if (details != null) return details.value;
        }
        return null;
    }

    /**
     * Replaces the integer {@code oldValue} (as the plan's serializer writes it) in the bytes
     * just before {@code before}; it must be there exactly once.
     */
    private static byte[] patchIntBefore(byte[] data, int before, int oldValue, int newValue, byte flags, String name)
    {
        byte[] from = cwlib.util.Bytes.getIntegerBuffer(oldValue, flags);
        byte[] to = cwlib.util.Bytes.getIntegerBuffer(newValue, flags);
        int start = Math.max(0, before - 48), found = -1;
        for (int i = start; i + from.length <= before; i++)
        {
            if (!java.util.Arrays.equals(data, i, i + from.length, from, 0, from.length)) continue;
            if (found >= 0) throw new IllegalStateException("Can't tell where " + name + " is in the plan.");
            found = i;
        }
        if (found < 0) throw new IllegalStateException("Couldn't find " + name + " in the plan.");
        byte[] out = new byte[data.length - from.length + to.length];
        System.arraycopy(data, 0, out, 0, found);
        System.arraycopy(to, 0, out, found, to.length);
        System.arraycopy(data, found + from.length, out, found + to.length, data.length - found - from.length);
        return out;
    }

    /**
     * The image scaled so its longest side is a power of two (at most maxSize), centred on a
     * transparent square of that size, so the sticker keeps its proportions.
     */
    public static BufferedImage squareCanvas(BufferedImage image, int maxSize)
    {
        int longest = Math.max(image.getWidth(), image.getHeight());
        int next = Integer.highestOneBit(Math.max(1, longest));
        if (next < longest) next <<= 1;
        int side = Math.max(8, Math.min(next, Integer.highestOneBit(Math.max(8, maxSize))));
        float scale = side / (float) longest;
        int w = Math.max(1, Math.round(image.getWidth() * scale)), h = Math.max(1, Math.round(image.getHeight() * scale));
        BufferedImage canvas = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(image, (side - w) / 2, (side - h) / 2, w, h, null);
        g.dispose();
        return canvas;
    }

    private static BufferedImage scaled(BufferedImage image, int size)
    {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, size, size, null);
        g.dispose();
        return out;
    }

    // ---------------------------------------------------------------- shared

    /** Points a plan's Things (their planGUID and PGroup plan) from the old plan GUID to a new one. */
    private static void repointPlanGUID(Thing[] things, long oldGUID, GUID newGUID)
    {
        for (Thing thing : things)
        {
            if (thing == null) continue;
            if (thing.planGUID != null && thing.planGUID.getValue() == oldGUID) thing.planGUID = newGUID;
            if (thing.hasPart(Part.GROUP))
            {
                PGroup group = thing.getPart(Part.GROUP);
                if (group.planDescriptor != null && group.planDescriptor.isGUID() &&
                    group.planDescriptor.getGUID().getValue() == oldGUID)
                    group.planDescriptor = new ResourceDescriptor(newGUID, ResourceType.PLAN);
            }
        }
    }

    /**
     * The item's name and description become the creator's own (UserCreatedDetails), and the
     * retail LAMS keys are cleared so they don't take precedence; the author becomes the creator
     * when it's a valid PSN-style ID.
     */
    static void applyDetails(InventoryItemDetails details, Details input, List<String> warnings, Thing[] things)
    {
        details.userCreatedDetails = new UserCreatedDetails(input.title, input.description);
        details.titleKey = 0;
        details.descriptionKey = 0;
        details.translationTag = "";
        if (!input.author.isEmpty())
        {
            if (input.author.matches("[A-Za-z][A-Za-z0-9_\\-]{2,15}"))
            {
                details.creator = new NetworkPlayerID(input.author);
                if (things != null)
                    for (Thing thing : things)
                        if (thing != null && thing.hasPart(Part.GROUP))
                            ((PGroup) thing.getPart(Part.GROUP)).creator = new NetworkPlayerID(input.author);
            }
            else warnings.add("Author \"" + input.author + "\" isn't a PSN-style ID (3-16 letters, digits, - or _), " +
                              "so it's only in the mod's info; the item keeps its creator.");
        }
    }

    private static int textureFlags(FileDB mod, ResourceDescriptor descriptor, int fallback)
    {
        FileDBRow row = find(mod, descriptor);
        byte[] data = row != null ? mod.extract(row.getSHA1()) : null;
        if (data == null || data.length < 0x20 || !new String(data, 0, 4).equals("GTF ")) return fallback;
        CellGcmTexture info = new SerializedResource(data).getTextureInfo();
        return info != null ? info.getFlags() : fallback;
    }

    static FileDBRow find(FileDB database, ResourceDescriptor descriptor)
    {
        if (descriptor == null) return null;
        if (descriptor.isGUID()) return database.get(descriptor.getGUID());
        return descriptor.getSHA1() != null ? database.get(descriptor.getSHA1()) : null;
    }

    private static ResourceDescriptor[] dependencies(byte[] data)
    {
        try
        {
            if (data.length < 4) return new ResourceDescriptor[0];
            ResourceDescriptor[] dependencies = new SerializedResource(data).getDependencies();
            return dependencies != null ? dependencies : new ResourceDescriptor[0];
        }
        catch (Exception ex) { return new ResourceDescriptor[0]; }
    }

    /** A GUID above the games' range, picked from a name, not used in the mod. */
    static GUID freshGUID(FileDB database, String seed)
    {
        byte[] hash = SHA1.fromBuffer(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8)).getHash();
        long guid = 0x800000L + (((hash[0] & 0xFFL) << 16) | ((hash[1] & 0xFFL) << 8) | (hash[2] & 0xFFL));
        while (database.get(new GUID(guid)) != null) guid++;
        return new GUID(guid);
    }

    /**
     * Removes rows nothing reachable from the plan uses (eg. the template's original texture
     * and material once the copy replaces them), so the mod only overrides what it changes.
     */
    private static void prune(Mod mod, FileDBRow plan, List<String> log)
    {
        HashSet<FileDBRow> keep = new HashSet<>();
        ArrayDeque<FileDBRow> queue = new ArrayDeque<>();
        queue.add(plan);
        while (!queue.isEmpty())
        {
            FileDBRow row = queue.poll();
            if (!keep.add(row)) continue;
            byte[] data = mod.extract(row.getSHA1());
            if (data == null) continue;
            for (ResourceDescriptor dependency : dependencies(data))
            {
                FileDBRow next = find(mod, dependency);
                if (next != null) queue.add(next);
            }
        }
        ArrayList<FileDBRow> unused = new ArrayList<>();
        for (FileDBRow row : mod) if (!keep.contains(row)) unused.add(row);
        for (FileDBRow row : unused)
        {
            mod.remove(row);
            log.add("Left out unused " + row.getPath() + " (g" + row.getGUID().getValue() + ")");
        }
    }

    /** Saves and reopens the mod, checking every row kept its data. */
    public static int saveAndCheck(Mod mod, File output)
    {
        mod.save(output);
        Mod check = new Mod(output);
        int missing = 0;
        for (FileDBRow row : check) if (check.extract(row.getSHA1()) == null) missing++;
        if (missing != 0) throw new IllegalStateException(missing + " row(s) lost their data writing " + output);
        return check.getEntryCount();
    }
}
