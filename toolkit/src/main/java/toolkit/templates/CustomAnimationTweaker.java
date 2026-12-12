package toolkit.templates;

import cwlib.enums.InventoryObjectType;
import cwlib.enums.Part;
import cwlib.enums.SwitchType;
import cwlib.enums.ToolType;
import cwlib.enums.ResourceType;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.io.imports.TextureEncoder;
import cwlib.io.imports.anim.AnimationRetargeter;
import cwlib.io.imports.anim.BoneMapping;
import cwlib.io.imports.anim.FbxAnimationReader;
import cwlib.io.imports.anim.GltfAnimationReader;
import cwlib.io.imports.anim.SourceRig;
import cwlib.io.imports.anim.TargetSkeleton;
import cwlib.resources.RAnimation;
import cwlib.resources.RMesh;
import cwlib.resources.RPlan;
import cwlib.resources.RTexture;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.things.Thing;
import cwlib.structs.things.components.CompactComponent;
import cwlib.structs.things.parts.PAnimationTweak;
import cwlib.structs.things.parts.PGroup;
import cwlib.structs.things.parts.PMicrochip;
import cwlib.structs.things.parts.PPos;
import cwlib.structs.things.parts.PSequencer;
import cwlib.structs.things.parts.PSwitch;
import cwlib.types.data.NetworkPlayerID;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import org.joml.Vector4f;
import cwlib.util.UserGameFiles;

import javax.swing.ImageIcon;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.List;

/**
 * File &gt; New &gt; From Template &gt; Custom Animation Tweaker: an Animation Tweaker (the LBP3
 * gadget that plays a custom animation on Sackboy) that plays your animation.
 * <p>
 * The base is an Animation Tweaker plan: the game's own (g231773, built from your game data by
 * Build Template Bases as {@value #BASE_FILE}) or an Animation Tweaker .mod/.bin you saved. Its
 * Things are kept exactly (switch, microchip, sequencer and the {@link PAnimationTweak} part); only
 * the tweak part's {@code anim} is repointed, by hash, at a new .anim row and the playback fields
 * you set are written. The animation is either a Mixamo .fbx / .glb retargeted onto Sackboy's
 * Bip01 skeleton (the base's own .anim is the target skeleton, so no separate skeleton file is
 * needed) or an .anim file. The .anim, the plan and a new icon all get new GUIDs, so no game file
 * is overridden.
 */
public final class CustomAnimationTweaker
{
    /** The retail base (see templates.json retailBases): the game's Animation Tweaker. */
    public static final String BASE_FILE = "animation-tweaker.mod";
    public static final long BASE_PLAN = 231773;
    public static final int ICON_SIZE = 256;
    /** The Popit colour of the real Animation Tweaker items. */
    public static final int DEFAULT_COLOUR = 8289379;
    /** r891 (0x37b), compression 7: the .anim revision of a working LBP3 PS4 Animation Tweaker. */
    public static final Revision DEFAULT_ANIM_REVISION = AnimationRetargeter.PS4_ANIM_REVISION;
    public static final byte ANIM_COMPRESSION = AnimationRetargeter.PS4_ANIM_COMPRESSION;

    /**
     * Goodies Bag placement of a saved Animation Tweaker object (from a working LBP3 PS4 one):
     * a USER_OBJECT, no tool type, sub type 0, flags 0, location 0, this category key. The game's own
     * Animation Tweaker (g231773) is a Tools Bag gadget, which is placed as a bare tweaker that only
     * shows up on a circuit board, so its inventory details are never kept.
     */
    public static final long GOODIES_LOCATION = 0, GOODIES_CATEGORY = 3423480070L;
    /** The tweak part's target for Sackboy (from a working LBP3 PS4 Animation Tweaker). */
    public static final int SACKBOY_ANIM_TO_OVERRIDE = 46, SACKBOY_CONTAINER_TYPE = 6;
    public static final long SACKBOY_TWEAK_MESH = 1087;

    public static final String WARNING_TEXT = "Only Mixamo animations for Sackboy are guaranteed to work.";
    public static final String WARNING_DETAIL = "LBP3's other characters (OddSock, Toggle and Swoop) aren't humanoid, so " +
        "Mixamo's humanoid animations are only retargeted onto Sackboy. Other rigs are matched by bone-name guesses: best effort only.";

    private CustomAnimationTweaker() { }

    public enum BaseKind
    {
        RETAIL("Your game's Animation Tweaker (built from your game files)"),
        MOD("An Animation Tweaker .mod / .bin file");

        public final String label;
        BaseKind(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public enum SourceKind
    {
        IMPORT("Mixamo .fbx / .glb (retargeted onto Sackboy)"),
        ANIM("An .anim file (already converted)");

        public final String label;
        SourceKind(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public static final class Request
    {
        public ModTemplates.Details details = new ModTemplates.Details();
        /** Optional Popit icon; null keeps the base's. */
        public BufferedImage icon;

        public TemplateCatalog catalog;
        public BaseKind base = BaseKind.RETAIL;
        public File baseFile;

        public SourceKind source = SourceKind.IMPORT;
        /** The .fbx/.glb/.gltf (IMPORT) or .anim (ANIM). */
        public File animationFile;
        /** Optional target skeleton (.anim, .mol or Sackboy .glb); null uses the base's own .anim. */
        public File skeletonFile;
        /** Import options: 0 fps uses the target skeleton's rate. */
        public int clip = 0, fps = 0;
        public boolean loop = true, inPlace = false;
        public double hipScale = 1.0;
        /** Source bone to Sackboy bone; null (or bones it leaves out) maps automatically. */
        public Map<String, String> mapping;
        /** Hold the base animation's face (morph) rest weights in the imported animation. */
        public boolean keepFaceMorphs = true;

        /** Playback fields on the tweak part; null keeps the base's value. */
        public Float speed, blendTime, start, end;
        public Boolean playbackLoop, resetOnInactive;
    }

    /** What an Animation Tweaker base holds (also used by the form and the tests). */
    public static final class Base
    {
        public Mod mod;
        public FileDBRow planRow;
        public SerializedResource planResource;
        public RPlan plan;
        public Thing[] things;
        public List<PAnimationTweak> tweaks = new ArrayList<>();
        public ResourceDescriptor anim;
        public byte[] animData;
        public RAnimation animation;
        public Revision animRevision;
        public byte animCompression = ANIM_COMPRESSION;
        public String label;
    }

    public record Target(TargetSkeleton skeleton, Revision revision, String label) { }

    // ------------------------------------------------------------------ base

    public static Base loadBase(Request request) throws IOException
    {
        Base base = new Base();
        switch (request.base)
        {
            case RETAIL ->
            {
                TemplateCatalog catalog = request.catalog != null ? request.catalog : TemplateCatalog.load();
                TemplateBases.Spec spec = catalog.retailBase(BASE_FILE);
                if (spec == null) throw new IllegalStateException(BASE_FILE + " isn't in templates.json retailBases.");
                base.mod = new Mod(TemplateBases.locate(spec));
                base.planRow = base.mod.get(new GUID(BASE_PLAN));
                if (base.planRow == null) base.planRow = findTweakerPlan(base.mod);
                if (base.planRow == null) throw new IllegalStateException("g" + BASE_PLAN + " isn't in " + BASE_FILE);
                base.label = "the game's Animation Tweaker (" + BASE_FILE + ", from your game files)";
            }
            case MOD ->
            {
                if (request.baseFile == null) throw new IllegalArgumentException("Pick the Animation Tweaker .mod / .bin to use as the base.");
                try { base.mod = new Mod(request.baseFile); }
                catch (Exception ex)
                {
                    throw new IllegalArgumentException(request.baseFile.getName() + " isn't a readable .mod / .bin (" + ex.getMessage() + ").");
                }
                base.planRow = findTweakerPlan(base.mod);
                if (base.planRow == null)
                    throw new IllegalArgumentException(request.baseFile.getName() + " has no Animation Tweaker plan (a plan with an animation tweak part).");
                base.label = request.baseFile.getName();
            }
        }
        base.planResource = new SerializedResource(base.mod.extract(base.planRow.getSHA1()));
        base.plan = base.planResource.loadResource(RPlan.class);
        base.things = base.plan.getThings();
        for (Thing thing : base.things)
            if (thing != null && thing.hasPart(Part.ANIMATION_TWEAK)) base.tweaks.add(thing.getPart(Part.ANIMATION_TWEAK));
        if (base.tweaks.isEmpty()) throw new IllegalArgumentException(base.label + ": the plan has no animation tweak part.");
        for (PAnimationTweak tweak : base.tweaks) if (tweak.anim != null) { base.anim = tweak.anim; break; }
        if (base.anim != null)
        {
            FileDBRow row = ModTemplates.find(base.mod, base.anim);
            byte[] data = row != null ? base.mod.extract(row.getSHA1()) : null;
            if (data == null)
            {
                try { data = ResourceSystem.extract(base.anim); } catch (Exception ignored) { }
            }
            if (data != null)
            {
                try
                {
                    SerializedResource res = new SerializedResource(data);
                    base.animation = res.loadResource(RAnimation.class);
                    base.animRevision = res.getRevision();
                    base.animCompression = res.getCompressionFlags();
                    base.animData = data;
                }
                catch (Exception ignored) { base.animation = null; }
            }
        }
        return base;
    }

    /** The first plan in a mod with an animation tweak part. */
    public static FileDBRow findTweakerPlan(Mod mod)
    {
        for (FileDBRow row : mod)
        {
            if (row.getPath() == null || !row.getPath().toLowerCase(Locale.ROOT).endsWith(".plan")) continue;
            try
            {
                RPlan plan = new SerializedResource(mod.extract(row.getSHA1())).loadResource(RPlan.class);
                for (Thing thing : plan.getThings()) if (thing != null && thing.hasPart(Part.ANIMATION_TWEAK)) return row;
            }
            catch (Exception ignored) { }
        }
        return null;
    }

    /** The skeleton an imported animation is retargeted onto. */
    public static Target target(Request request, Base base) throws IOException
    {
        if (request.skeletonFile != null)
        {
            File file = request.skeletonFile;
            String n = file.getName().toLowerCase(Locale.ROOT);
            try
            {
                if (n.endsWith(".glb") || n.endsWith(".gltf")) return new Target(TargetSkeleton.fromGltf(file.toPath()), null, file.getName());
                SerializedResource res = new SerializedResource(file.getAbsolutePath());
                if (n.endsWith(".mol")) return new Target(TargetSkeleton.fromMesh(res.loadResource(RMesh.class), file.getName()), res.getRevision(), file.getName());
                return new Target(TargetSkeleton.fromAnimation(res.loadResource(RAnimation.class), file.getName()), res.getRevision(), file.getName());
            }
            catch (IOException ex) { throw ex; }
            catch (Exception ex) { throw new IllegalArgumentException(file.getName() + " isn't a skeleton Toolkit can read (" + ex.getMessage() + ")."); }
        }
        if (base != null && base.animation != null)
            return new Target(TargetSkeleton.fromAnimation(base.animation, "the base's own .anim"), base.animRevision, "the base's own .anim (" + base.animation.bones.length + " bones)");
        File template = new File(UserGameFiles.folder(), "template.anim");
        if (template.isFile())
        {
            try
            {
                SerializedResource res = new SerializedResource(template.getAbsolutePath());
                return new Target(TargetSkeleton.fromAnimation(res.loadResource(RAnimation.class), "template.anim"), res.getRevision(), "template.anim (your game files)");
            }
            catch (Exception ignored) { }
        }
        throw new IllegalArgumentException("The base has no animation to use as Sackboy's skeleton: pick a target skeleton " +
            "(a Sackboy .anim or .mol from your game data, or a Sackboy .glb).");
    }

    public static SourceRig readSource(File file) throws IOException
    {
        String n = file.getName().toLowerCase(Locale.ROOT);
        try
        {
            if (n.endsWith(".fbx")) return FbxAnimationReader.read(Files.readAllBytes(file.toPath()));
            if (n.endsWith(".glb") || n.endsWith(".gltf")) return GltfAnimationReader.read(file.toPath());
        }
        catch (IOException ex) { throw ex; }
        catch (Exception ex) { throw new IllegalArgumentException(file.getName() + " couldn't be read as an animation (" + ex.getMessage() + ")."); }
        throw new IllegalArgumentException(file.getName() + ": pick a binary .fbx (Mixamo) or a .glb / .gltf.");
    }

    // ------------------------------------------------------------------ build

    /** Retargets the request's source rig onto the target with its mapping and import options. */
    static AnimationRetargeter.Result retarget(Request request, SourceRig rig, Target target)
    {
        Set<String> targetNames = new LinkedHashSet<>(Arrays.asList(target.skeleton().names));
        LinkedHashMap<String, String> mapping = BoneMapping.auto(rig.names(), targetNames);
        if (request.mapping != null)
            for (Map.Entry<String, String> e : request.mapping.entrySet())
                if (mapping.containsKey(e.getKey())) mapping.put(e.getKey(), e.getValue());
        AnimationRetargeter.Options options = new AnimationRetargeter.Options();
        options.clip = Math.max(0, Math.min(request.clip, Math.max(0, rig.clips.size() - 1)));
        options.fps = request.fps > 0 ? request.fps : Math.max(1, Math.min(120, target.skeleton().fps));
        options.loop = request.loop;
        options.inPlace = request.inPlace;
        options.hipScale = request.hipScale;
        return AnimationRetargeter.retarget(rig, target.skeleton(), mapping, options);
    }

    /**
     * The animation the request would put in the tweaker, made in memory for the Preview... button
     * (the .anim as it is, or the .fbx / .glb retargeted onto the skeleton). Nothing is written.
     */
    public static RAnimation previewAnimation(Request request) throws IOException
    {
        if (request.animationFile == null) throw new IllegalArgumentException("Pick the animation (.fbx / .glb, or .anim).");
        if (!request.animationFile.isFile()) throw new IllegalArgumentException(request.animationFile + " doesn't exist.");
        if (request.source == SourceKind.IMPORT)
        {
            Target target = target(request, request.skeletonFile != null ? null : loadBase(request));
            RAnimation animation = retarget(request, readSource(request.animationFile), target).animation;
            checkFinite(animation);
            return animation;
        }
        try
        {
            SerializedResource res = new SerializedResource(Files.readAllBytes(request.animationFile.toPath()));
            if (res.getResourceType() != ResourceType.ANIMATION) throw new IllegalArgumentException("it's a " + res.getResourceType());
            return res.loadResource(RAnimation.class);
        }
        catch (Exception ex)
        {
            throw new IllegalArgumentException(request.animationFile.getName() + " isn't an .anim Toolkit can read (" + ex.getMessage() + ").");
        }
    }

    public static ModTemplates.Output build(Request request) throws IOException
    {
        if (request.animationFile == null) throw new IllegalArgumentException("Pick the animation (.fbx / .glb, or .anim).");
        if (!request.animationFile.isFile()) throw new IllegalArgumentException(request.animationFile + " doesn't exist.");
        ArrayList<String> log = new ArrayList<>(), warnings = new ArrayList<>();
        String safe = ModTemplates.safeName(request.details.title.equals("Untitled") ? "custom_animation" : request.details.title);
        String data = "gamedata/custom/animation_tweakers/" + safe + "/";
        Mod mod = new Mod();

        // 1. The base Animation Tweaker.
        Base base = loadBase(request);
        log.add("Base: " + base.label + ", plan " + base.planRow.getPath() + " (" + base.tweaks.size() + " animation tweak part" +
            (base.tweaks.size() == 1 ? "" : "s") + ")");
        if (base.anim != null)
            log.add("Base animation: " + base.anim + (base.animation != null ? " (" + base.animation.bones.length + " bones, " +
                base.animation.numFrames + " frames at " + base.animation.fps + " fps)" : " (not in the base; it's replaced anyway)"));

        // 2. The animation.
        byte[] animData;
        RAnimation animation;
        if (request.source == SourceKind.IMPORT)
        {
            Target target = target(request, base);
            SourceRig rig = readSource(request.animationFile);
            boolean mixamo = BoneMapping.isMixamo(rig.names());
            AnimationRetargeter.Result result = retarget(request, rig, target);
            animation = result.animation;
            if (request.keepFaceMorphs && base.animation != null && base.animation.morphCount > 0 &&
                base.animation.bones.length == animation.bones.length)
            {
                animation.morphCount = base.animation.morphCount;
                animation.packedMorph = base.animation.getBaseWeights();
                animation.morphsAnimated = new byte[0];
                log.add("Face: the base animation's " + animation.morphCount + " face (morph) rest weights are held");
            }
            // A real game .anim's (packed-format) revision is copied; otherwise r891 / compression 7, never a
            // plan's or mesh's revision such as 0x21803f9 (the game's own tweaker has no .anim to copy).
            Revision preferred = base.animRevision != null ? base.animRevision : target.revision();
            Revision revision = AnimationRetargeter.animRevision(preferred);
            byte compression = revision == base.animRevision ? base.animCompression : ANIM_COMPRESSION;
            log.add(String.format("Animation revision: 0x%x, compression %d", revision.getHead(), compression));
            animData = SerializedResource.compress(animation.build(revision, compression));
            log.add("Animation: " + request.animationFile.getName() + " retargeted onto " + target.label() + ": " + result.summary());
            warnings.addAll(result.warnings);
            if (!mixamo)
                warnings.add(request.animationFile.getName() + " is NOT a Mixamo rig, so its bones were matched by name guesses (best effort). " + WARNING_TEXT);
            else log.add("Mixamo rig: mapped onto Sackboy's Bip01 skeleton automatically. " + WARNING_TEXT);
        }
        else
        {
            animData = Files.readAllBytes(request.animationFile.toPath());
            try
            {
                SerializedResource res = new SerializedResource(animData);
                if (res.getResourceType() != ResourceType.ANIMATION) throw new IllegalArgumentException("it's a " + res.getResourceType());
                animation = res.loadResource(RAnimation.class);
            }
            catch (Exception ex)
            {
                throw new IllegalArgumentException(request.animationFile.getName() + " isn't an .anim Toolkit can read (" + ex.getMessage() + ").");
            }
            log.add("Animation: " + request.animationFile.getName() + " (" + animation.bones.length + " bones, " + animation.numFrames +
                " frames at " + animation.fps + " fps), as it is");
            if (base.animation != null && !sameSkeleton(base.animation, animation))
                warnings.add(request.animationFile.getName() + "'s bones aren't the same as the base animation's (" + animation.bones.length +
                    " vs " + base.animation.bones.length + "): it may not play on Sackboy.");
        }
        checkFinite(animation);
        if (base.animData != null && Arrays.equals(base.animData, animData))
            throw new IllegalArgumentException("That animation is the base's own animation: pick a different one.");
        GUID animGUID = ModTemplates.freshGUID(mod, "animation:" + safe);
        FileDBRow animRow = mod.add(data + safe + ".anim", animData, animGUID);
        ResourceDescriptor newAnim = new ResourceDescriptor(SHA1.fromBuffer(animData), ResourceType.ANIMATION);
        log.add(String.format("Animation row: %s (g%d, %s)", animRow.getPath(), animGUID.getValue(), animRow.getSHA1()));

        // 3. The icon: yours, or the base's.
        InventoryItemDetails details = base.plan.inventoryData;
        if (details == null)
        {
            details = new InventoryItemDetails();
            details.type = EnumSet.of(InventoryObjectType.USER_OBJECT);
            details.colour = DEFAULT_COLOUR;
            details.locationIndex = -1;
            details.categoryIndex = -1;
            base.plan.inventoryData = details;
        }
        BufferedImage preview = null;
        if (request.icon != null)
        {
            preview = ModTemplates.squareCanvas(request.icon, ICON_SIZE);
            TextureEncoder.EncodedTexture icon = TextureEncoder.encode(preview, TextureEncoder.FLAG_PS4, ICON_SIZE);
            GUID iconGUID = ModTemplates.freshGUID(mod, "icon:" + safe);
            FileDBRow iconRow = mod.add(data + safe + "_icon.tex", icon.data(), iconGUID);
            details.icon = new ResourceDescriptor(iconRow.getSHA1(), ResourceType.TEXTURE);
            log.add(String.format("Icon: %s (g%d, %dx%d %s)", iconRow.getPath(), iconGUID.getValue(), icon.width(), icon.height(), icon.format()));
        }
        else if (details.icon != null)
        {
            FileDBRow iconRow = ModTemplates.find(base.mod, details.icon);
            byte[] iconData = iconRow != null ? base.mod.extract(iconRow.getSHA1()) : null;
            if (details.icon.isGUID()) log.add("Icon: the base's (g" + details.icon.getGUID().getValue() + ", by GUID, not copied)");
            else if (iconData != null)
            {
                GUID iconGUID = ModTemplates.freshGUID(mod, "icon:" + safe);
                FileDBRow copy = mod.add(data + safe + "_icon.tex", iconData, iconGUID);
                log.add("Icon: the base's, copied as " + copy.getPath() + " (g" + iconGUID.getValue() + ")");
            }
            else warnings.add("The base's icon (" + details.icon + ") isn't in the base, so it's referenced as it is.");
            if (iconData != null)
            {
                try { preview = new RTexture(iconData).getImage(); } catch (Exception ignored) { }
            }
        }
        if (preview == null) preview = placeholder(request.details.title);

        // 4. The plan: the base's Things, the tweak part repointed at the new animation.
        for (PAnimationTweak tweak : base.tweaks)
        {
            tweak.anim = newAnim;
            if (request.speed != null) tweak.animSpeed = request.speed;
            if (request.blendTime != null) tweak.animBlendTime = request.blendTime;
            if (request.start != null) tweak.animStart = request.start;
            if (request.end != null) tweak.animEnd = request.end;
            if (request.playbackLoop != null) tweak.animLoop = request.playbackLoop;
            if (request.resetOnInactive != null) tweak.animResetOnInactive = request.resetOnInactive;
            if (tweak.animEnd < tweak.animStart) throw new IllegalArgumentException("The animation's end must be after its start.");
            tweak.animPos = tweak.animStart;
        }
        for (PAnimationTweak tweak : base.tweaks) sackboyTweak(tweak);
        log.add("Tweak target: Sackboy (anim to override " + SACKBOY_ANIM_TO_OVERRIDE + ", container type " + SACKBOY_CONTAINER_TYPE +
            ", tweak mesh g" + SACKBOY_TWEAK_MESH + ")");
        base.things = goodiesBag(base, request.base, request.details.author, log);
        PAnimationTweak first = base.tweaks.get(0);
        log.add(String.format(Locale.ROOT, "Playback: speed %.3g, blend %.3gs, %s to %s of the clip, %s, %s", first.animSpeed, first.animBlendTime,
            pct(first.animStart), pct(first.animEnd), first.animLoop ? "loops" : "plays once",
            first.animResetOnInactive ? "resets when switched off" : "holds when switched off"));
        ModTemplates.applyDetails(details, request.details, warnings, base.things);
        base.plan.setThings(base.things);
        Revision revision = base.planResource.getRevision();
        byte compression = base.planResource.getCompressionFlags();
        byte[] planData = SerializedResource.compress(base.plan.build(revision, compression));
        GUID planGUID = ModTemplates.freshGUID(mod, "animation-tweaker:" + safe);
        FileDBRow planRow = mod.newFileDBRow(data + safe + ".plan", planGUID);
        ReferenceUpdater.replaceRow(mod, planRow, planData);
        log.add(String.format("Plan: %s (g%d), revision 0x%x, the base's %d Things kept", planRow.getPath(), planGUID.getValue(),
            revision.getHead(), base.things.length));

        // 5. Check what was written reads back and points at the new animation only.
        SerializedResource checkResource = new SerializedResource(planData);
        RPlan check = checkResource.loadResource(RPlan.class);
        int pointing = 0;
        for (Thing thing : check.getThings())
            if (thing != null && thing.hasPart(Part.ANIMATION_TWEAK))
            {
                PAnimationTweak tweak = thing.getPart(Part.ANIMATION_TWEAK);
                if (!newAnim.equals(tweak.anim)) throw new IllegalStateException("The finished plan's animation tweak doesn't point at the new animation.");
                pointing++;
            }
        if (pointing != base.tweaks.size()) throw new IllegalStateException("The finished plan lost an animation tweak part.");
        boolean dependency = false;
        for (ResourceDescriptor d : checkResource.getDependencies())
        {
            if (newAnim.equals(d)) dependency = true;
            if (base.anim != null && base.anim.equals(d)) throw new IllegalStateException("The finished plan still depends on the base's animation.");
        }
        if (!dependency) throw new IllegalStateException("The finished plan doesn't list the new animation as a dependency.");

        mod.getConfig().ID = safe;
        mod.getConfig().title = request.details.title;
        mod.getConfig().description = request.details.description.isEmpty() ?
            "Made with New from Template (custom animation tweaker)" : request.details.description;
        if (!request.details.author.isEmpty()) mod.getConfig().author = request.details.author;
        mod.setIcon(new ImageIcon(preview.getScaledInstance(128, 128, java.awt.Image.SCALE_SMOOTH)));
        log.add("New item: install the mod into a profile, then find it in your Popit's Goodies Bag (My Objects) and place it to play the animation on Sackboy");
        return new ModTemplates.Output(mod, log, preview, planRow, null, warnings);
    }

    /** Points a tweak part at Sackboy, like a working Animation Tweaker (the game's own tweaker is unbound). */
    public static void sackboyTweak(PAnimationTweak tweak)
    {
        tweak.animToOverride = SACKBOY_ANIM_TO_OVERRIDE;
        tweak.containerType = SACKBOY_CONTAINER_TYPE;
        tweak.subContainerIndex = 0;
        tweak.type = 0;
        tweak.tweakMeshFile = new GUID(SACKBOY_TWEAK_MESH);
        tweak.cachedMeshFile = new GUID(SACKBOY_TWEAK_MESH);
        tweak.containerFile = null;
        if (tweak.actorName == null) tweak.actorName = "";
        tweak.animPlaying = true;
    }

    /**
     * Makes the plan a Goodies Bag object laid out like a saved Animation Tweaker: inventory details of
     * a USER_OBJECT (never the Tools Bag gadget type of the game's g231773), and each tweak Thing a
     * microchip (switch, microchip with its circuit board Thing, animation sequencer, group) inside a
     * capture group, adding whatever the base lacks. Returns the plan's Things.
     */
    public static Thing[] goodiesBag(Base base, BaseKind kind, String author, List<String> log)
    {
        InventoryItemDetails d = base.plan.inventoryData;
        String before = d.type + ", sub type " + d.subType + ", tool " + d.toolType + ", flags " + d.flags;
        d.type = EnumSet.of(InventoryObjectType.USER_OBJECT);
        d.subType = 0;
        d.toolType = ToolType.NONE;
        d.flags = 0;
        d.location = GOODIES_LOCATION;
        d.category = GOODIES_CATEGORY;
        d.locationTag = "";
        d.categoryTag = "";
        d.locationIndex = -1;
        d.categoryIndex = -1;
        d.primaryIndex = 0;
        d.levelUnlockSlotID = new cwlib.structs.slot.SlotID();
        if (d.colour == -1 || d.colour == 0) d.colour = DEFAULT_COLOUR;
        log.add("Goodies Bag: USER_OBJECT, sub type 0, tool type NONE, flags 0 (the base was " + before + ")");

        ArrayList<Thing> things = new ArrayList<>();
        int uid = 0;
        for (Thing t : base.things) if (t != null) { things.add(t); uid = Math.max(uid, t.UID); }
        ArrayList<String> added = new ArrayList<>();
        for (Thing t : new ArrayList<>(things))
        {
            if (!t.hasPart(Part.ANIMATION_TWEAK)) continue;
            t.hidden = false;
            if (kind == BaseKind.RETAIL && t.planGUID == null) t.planGUID = new GUID(BASE_PLAN);
            if (!t.hasPart(Part.POS)) { t.setPart(Part.POS, new PPos()); added.add("position"); }
            PSwitch sw = t.hasPart(Part.SWITCH) ? t.getPart(Part.SWITCH) : null;
            if (sw == null) { sw = new PSwitch(); t.setPart(Part.SWITCH, sw); added.add("microchip switch"); }
            sw.type = SwitchType.MICROCHIP;
            PMicrochip chip = t.hasPart(Part.MICROCHIP) ? t.getPart(Part.MICROCHIP) : null;
            if (chip == null)
            {
                chip = new PMicrochip();
                chip.hideInPlayMode = true;
                chip.wiresVisible = true;
                chip.offset = new Vector4f(0, 250, 50, 0);
                chip.name = "";
                chip.components = new CompactComponent[0];
                chip.circuitBoardSizeX = 420;
                chip.circuitBoardSizeY = 105;
                t.setPart(Part.MICROCHIP, chip);
                added.add("microchip");
            }
            if (chip.circuitBoardThing == null || !things.contains(chip.circuitBoardThing))
            {
                Thing board = new Thing(++uid);
                PSwitch boardSwitch = new PSwitch();
                boardSwitch.type = SwitchType.CIRCUIT_BOARD;
                board.setPart(Part.SWITCH, boardSwitch);
                board.parent = t;
                board.groupHead = t;
                board.planGUID = t.planGUID;
                things.add(board);
                chip.circuitBoardThing = board;
                added.add("circuit board");
            }
            if (!t.hasPart(Part.SEQUENCER))
            {
                PSequencer seq = new PSequencer();
                seq.tempo = 125;
                seq.echoTime = 2;
                seq.echoMix = 0.5f;
                seq.reverbSettings = 3;
                seq.numChannels = 1;
                seq.isPlaying = true;
                seq.animationSequencer = true;
                seq.behavior = 2;
                t.setPart(Part.SEQUENCER, seq);
                added.add("animation sequencer");
            }
            if (!t.hasPart(Part.GROUP))
            {
                PGroup group = new PGroup();
                if (t.planGUID != null) group.planDescriptor = new ResourceDescriptor(t.planGUID, ResourceType.PLAN);
                group.aliveFrames = 11;
                group.flags = 2;
                t.setPart(Part.GROUP, group);
                added.add("group");
            }
            if (t.groupHead == null)
            {
                // A saved object's capture group (like the game writes when you capture an object).
                Thing capture = new Thing(++uid);
                PGroup group = new PGroup();
                if (author != null && author.matches("[A-Za-z][A-Za-z0-9_\\-]{2,15}")) group.creator = new NetworkPlayerID(author);
                capture.setPart(Part.GROUP, group);
                t.groupHead = capture;
                things.add(capture);
                added.add("capture group");
            }
        }
        if (!added.isEmpty()) log.add("Saved-object layout: added " + String.join(", ", new LinkedHashSet<>(added)) + " (the base didn't have them)");
        return things.toArray(new Thing[0]);
    }

    private static String pct(float f) { return Math.round(f * 100) + "%"; }

    static boolean sameSkeleton(RAnimation a, RAnimation b)
    {
        if (a.bones.length != b.bones.length) return false;
        for (int i = 0; i < a.bones.length; i++) if (a.bones[i].animHash != b.bones[i].animHash) return false;
        return true;
    }

    static void checkFinite(RAnimation animation)
    {
        for (var arrays : List.of(animation.packedRotation, animation.packedPosition, animation.packedScale))
            if (arrays != null)
                for (var v : arrays)
                    if (v == null || !Float.isFinite(v.x) || !Float.isFinite(v.y) || !Float.isFinite(v.z) || !Float.isFinite(v.w))
                        throw new IllegalStateException("The animation has an invalid (NaN or infinite) key.");
    }

    private static BufferedImage placeholder(String title)
    {
        BufferedImage image = new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(DEFAULT_COLOUR));
        g.fillRoundRect(8, 8, ICON_SIZE - 16, ICON_SIZE - 16, 48, 48);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
        String text = title.length() > 14 ? title.substring(0, 14) : title;
        FontMetrics m = g.getFontMetrics();
        g.drawString(text, (ICON_SIZE - m.stringWidth(text)) / 2, ICON_SIZE / 2 + m.getAscent() / 2);
        g.dispose();
        return image;
    }
}
