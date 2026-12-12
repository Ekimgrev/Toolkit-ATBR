package toolkit.templates;

import cwlib.enums.AudioMaterial;
import cwlib.enums.CollideType;
import cwlib.enums.InventoryObjectType;
import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.io.imports.MeshTexturer;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.io.imports.TextureEncoder;
import cwlib.resources.RGfxMaterial;
import cwlib.resources.RMaterial;
import cwlib.resources.RPlan;
import cwlib.resources.RTexture;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.gmat.MaterialBox;
import cwlib.structs.gmat.MaterialWire;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.texture.CellGcmTexture;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PBody;
import cwlib.structs.things.parts.PGeneratedMesh;
import cwlib.structs.things.parts.PPos;
import cwlib.structs.things.parts.PShape;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import org.joml.Vector3f;
import org.joml.Vector4f;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/**
 * The Custom Material template: a Popit material (a PRIMITIVE_MATERIAL plan) with your own
 * texture and physics.
 *
 * <p>The layout is the one verified in a real LBP3 PS4 material mod (Basic Wood,
 * palette_primitives_372.plan, g31701): a plan at revision 0x397 holding one Thing with PBody,
 * PPos, PGeneratedMesh (gmat + bevel) and PShape (a 200x200 square, the physics .mat), whose
 * references are all by hash; the gmat is an ORBIS one with compiled shaders and two texture
 * slots (0 = diffuse, DXT1; 1 = bump/normal, DXT5, wired to port 3); the .mat is a tiny
 * RMaterial. Nothing from the game is committed or shipped by Toolkit-ATBR:
 * <ul>
 * <li><b>Retail base (default):</b> {@value #BASE_FILE}, built from your own game data by
 * Tools &gt; Templates &gt; Build Template Bases from My Game Files. Its compiled PS4 gmat is
 * copied and its diffuse slot pointed at your texture (the bump map is flattened unless you
 * keep it), the plan's Thing is kept, and the bevel stays a reference to the game's own bevel by GUID.</li>
 * <li><b>Your own material mod</b> (a .mod or .bin holding a material plan) or <b>a .gmat file</b>:
 * the same, using that gmat.</li>
 * <li><b>Basic:</b> a generated diffuse-only gmat with <i>no compiled shader</i>. It works in
 * Toolkit's viewer and for testing, but LBP3 on PS4 needs a compiled ORBIS shader, so it will
 * not render properly in game.</li>
 * </ul>
 * The physics .mat is generated (presets, custom physics), taken from a .mat file, or copied from
 * the game's own .mat in your loaded game data; it's always added to the mod as its own row with
 * a new GUID, so no game file is overridden.
 */
public final class CustomMaterial
{
    /** The retail base (see templates.json retailBases): Basic Wood from the Popit, as in a real PS4 mod. */
    public static final String BASE_FILE = "material-wood.mod";
    /** Verified in a real LBP3 PS4 Basic Wood material mod. */
    public static final long BASE_PLAN = 31701, BASE_GMAT = 10811, BASE_MAT = 10717, BASE_BEVEL = 10790;
    public static final long BASE_DIFFUSE = 1678, BASE_BUMP = 10773, BASE_ICON = 34135;
    /** Location and category key of the Popit's Materials in the real plan (a LAMS key hash). */
    public static final long MATERIALS_KEY = 3325975096L;
    /** The plan revision the real material plan has. */
    public static final int PLAN_REVISION = 0x397;
    public static final byte COMPRESSION = 7;
    public static final int ICON_SIZE = 256;

    private CustomMaterial() { }

    // ------------------------------------------------------------------ physics

    /** Editable physics (what the dialog's Custom physics panel shows). */
    public static final class Physics
    {
        public String sound = "WOOD";
        public float density = 2.0f, friction = 0.8f, rollingFriction = 1.8f, bounciness = 0.3f, traction = 1.0f;
        public boolean grabbable, stickable, destructible, dissolvable, collidable = true, movable = true;

        public Physics copy()
        {
            Physics p = new Physics();
            p.sound = sound; p.density = density; p.friction = friction; p.rollingFriction = rollingFriction;
            p.bounciness = bounciness; p.traction = traction; p.grabbable = grabbable; p.stickable = stickable;
            p.destructible = destructible; p.dissolvable = dissolvable; p.collidable = collidable; p.movable = movable;
            return p;
        }

        /** The .mat (RMaterial) these settings make. */
        public RMaterial toMaterial()
        {
            RMaterial m = new RMaterial();
            m.density = density;
            m.traction = traction;
            m.restitution = bounciness;
            m.slidingFriction = friction;
            m.rollingFriction = rollingFriction;
            AudioMaterial audio = AudioMaterial.valueOf(sound);
            m.soundEnum = audio.getValue();
            m.grabbable = grabbable;
            m.dissolvable = dissolvable;
            m.explodable = false;
            m.cuttableByExplosion = false;
            m.collideType = collidable ? CollideType.NORMAL : CollideType.NONE;
            m.breakable = destructible;
            if (destructible) { m.breakMinVel = 8.0f; m.breakMinForce = 400.0f; }
            return m;
        }

        /** The parts of the settings that live on the plan's shape rather than in the .mat. */
        public void applyToShape(PShape shape)
        {
            shape.stickiness = (byte) (stickable ? 1 : 0);
            shape.isStatic = !movable;
        }

        /** Reads settings back from a .mat (for the dialog's "start from"). */
        public static Physics of(RMaterial m)
        {
            Physics p = new Physics();
            p.density = m.density; p.traction = m.traction; p.bounciness = m.restitution;
            p.friction = m.slidingFriction; p.rollingFriction = m.rollingFriction;
            AudioMaterial audio = AudioMaterial.fromValue(m.soundEnum);
            p.sound = audio != null ? audio.name() : "NONE";
            p.grabbable = m.grabbable; p.dissolvable = m.dissolvable; p.destructible = m.breakable;
            p.collidable = m.collideType != CollideType.NONE;
            return p;
        }
    }

    /**
     * A physics preset. Wood's values are exactly the real base_wood.mat of a PS4 LBP3 material
     * mod (density 2, traction 1, bounce 0.3, friction 0.8 / 1.8, WOOD sound). The others are
     * <b>approximations</b> built on it, not copies of the game's files: pick the game's own .mat
     * from your loaded game data (or tick "use the game's own .mat when found") for exact values.
     */
    public static final class Preset
    {
        public final String id, name, note;
        public final Physics physics;
        /** Name of the game's own file under gamedata/materials/base_materials/, eg. base_wood.mat. */
        public final String retailFile;
        public final boolean verified;

        Preset(String id, String name, boolean verified, String note, Physics physics)
        {
            this.id = id; this.name = name; this.verified = verified; this.note = note; this.physics = physics;
            this.retailFile = "base_" + id + ".mat";
        }

        @Override public String toString() { return name + (verified ? " (exact game values)" : " (approximate)"); }
    }

    public static final List<Preset> PRESETS = presets();

    private static List<Preset> presets()
    {
        ArrayList<Preset> list = new ArrayList<>();
        list.add(new Preset("wood", "Wood", true, "The real base_wood.mat of the Basic Wood material.",
            physics("WOOD", 2.0f, 0.8f, 1.8000001f, 0.3f, false, false, false)));
        list.add(new Preset("cardboard", "Cardboard", false, "Light and grippy.",
            physics("CARDBOARD", 1.0f, 0.9f, 1.8f, 0.1f, false, false, false)));
        list.add(new Preset("sponge", "Sponge", false, "Soft, grabbable and bouncy-ish.",
            physics("SPONGE", 1.0f, 1.0f, 2.0f, 0.2f, true, false, false)));
        list.add(new Preset("polystyrene", "Polystyrene / Foam", false, "Very light.",
            physics("POLYSTYRENE", 0.5f, 0.6f, 1.2f, 0.2f, false, false, false)));
        list.add(new Preset("metal", "Metal", false, "Heavy and slippery.",
            physics("METAL", 5.0f, 0.4f, 0.8f, 0.2f, false, false, false)));
        list.add(new Preset("glass", "Glass", false, "Slippery and breakable.",
            physics("GLASS", 3.0f, 0.2f, 0.4f, 0.1f, false, true, false)));
        list.add(new Preset("stone", "Stone", false, "Heavy, grippy.",
            physics("STONE", 6.0f, 0.8f, 1.8f, 0.1f, false, false, false)));
        list.add(new Preset("concrete", "Concrete", false, "Like stone, a little heavier.",
            physics("STONE", 7.0f, 0.9f, 2.0f, 0.05f, false, false, false)));
        list.add(new Preset("rubber", "Rubber", false, "Grippy and very bouncy.",
            physics("RUBBER", 3.0f, 1.5f, 3.0f, 0.8f, false, false, false)));
        list.add(new Preset("dissolve", "Dissolve", false, "Dissolves when touched by fire.",
            physics("DISSOLVE", 1.0f, 0.8f, 1.8f, 0.3f, false, false, true)));
        return List.copyOf(list);
    }

    private static Physics physics(String sound, float density, float friction, float rolling, float bounce,
                                   boolean grabbable, boolean destructible, boolean dissolvable)
    {
        Physics p = new Physics();
        p.sound = sound; p.density = density; p.friction = friction; p.rollingFriction = rolling;
        p.bounciness = bounce; p.grabbable = grabbable; p.destructible = destructible; p.dissolvable = dissolvable;
        return p;
    }

    public static Preset preset(String id)
    {
        for (Preset p : PRESETS) if (p.id.equalsIgnoreCase(id)) return p;
        return null;
    }

    // --------------------------------------------------------- game data lookups

    /** A .mat in the loaded game data. */
    public record GameMat(String path, GUID guid) { @Override public String toString() { return path + " (g" + guid.getValue() + ")"; } }

    /** Every .mat in the loaded game data (not mods), sorted by path. */
    public static List<GameMat> gameMats()
    {
        ArrayList<GameMat> mats = new ArrayList<>();
        for (var database : ResourceSystem.getDatabases())
        {
            if (!(database instanceof FileDB db) || database instanceof Mod) continue;
            for (FileDBRow row : db)
                if (row.getPath() != null && row.getPath().toLowerCase(Locale.ROOT).endsWith(".mat") && row.getGUID() != null)
                    mats.add(new GameMat(row.getPath(), row.getGUID()));
        }
        mats.sort(java.util.Comparator.comparing(GameMat::path));
        return mats;
    }

    /** The game's own .mat for a preset in the loaded game data (gamedata/materials/base_materials/base_&lt;id&gt;.mat), or null. */
    public static GameMat gameMatFor(Preset preset)
    {
        for (GameMat mat : gameMats())
            if (mat.path().toLowerCase(Locale.ROOT).endsWith("/" + preset.retailFile)) return mat;
        return null;
    }

    // ------------------------------------------------------------------ request

    public enum BaseKind
    {
        /** material-wood.mod, built from the user's game data. */
        RETAIL("Your game's Basic Wood material (built from your game files; PS4 shader)"),
        /** A material .mod / .bin holding a PRIMITIVE_MATERIAL plan. */
        MOD("A material .mod / .bin file (its gmat is copied)"),
        /** A .gmat file with a compiled PS4 shader. */
        GMAT("A .gmat file (ORBIS, compiled PS4 shader)"),
        /** Generated diffuse-only gmat with no compiled shader. */
        BASIC("Basic generated material (no PS4 shader: viewer/testing only)");

        public final String label;
        BaseKind(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public enum PhysicsKind
    {
        PRESET("A preset"),
        GAME_MAT("The game's own .mat (from loaded game data)"),
        MAT_FILE("A .mat file"),
        CUSTOM("Custom physics"),
        KEEP("Same as the base material");

        public final String label;
        PhysicsKind(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public static final class Request
    {
        public ModTemplates.Details details = new ModTemplates.Details();
        public BufferedImage texture;
        /** Optional separate Popit icon; null uses the texture. */
        public BufferedImage icon;
        public int textureSize = TextureEncoder.DEFAULT_MAX_SIZE;
        /** Replace the base material's bump map with a flat one (recommended with a new texture). */
        public boolean flatBump = true;

        public TemplateCatalog catalog;
        public BaseKind base = BaseKind.RETAIL;
        public File baseFile;

        public PhysicsKind physicsKind = PhysicsKind.PRESET;
        public String preset = "wood";
        /** With a preset: use the game's own .mat when it is in the loaded game data. */
        public boolean preferGameMat = false;
        public GUID gameMat;
        public File matFile;
        public Physics custom = new Physics();
    }

    /** Reads a PNG/JPG, or a .tex (decoded), as an image. */
    public static BufferedImage readImage(File file) throws IOException
    {
        if (file.getName().toLowerCase(Locale.ROOT).endsWith(".tex"))
        {
            BufferedImage image = new RTexture(Files.readAllBytes(file.toPath())).getImage();
            if (image == null) throw new IOException(file.getName() + " isn't a texture Toolkit can decode.");
            return image;
        }
        BufferedImage image = ImageIO.read(file);
        if (image == null) throw new IOException(file.getName() + " isn't a PNG or JPG image.");
        return image;
    }

    // -------------------------------------------------------------------- build

    public static ModTemplates.Output build(Request request) throws IOException
    {
        if (request.texture == null) throw new IllegalArgumentException("No texture chosen.");
        ArrayList<String> log = new ArrayList<>(), warnings = new ArrayList<>();
        String safe = ModTemplates.safeName(request.details.title.equals("Untitled") ? "custom_material" : request.details.title);
        String assets = "gamedata_orbis/custom/materials/" + safe + "/", data = "gamedata/custom/materials/" + safe + "/";
        Mod mod = new Mod();

        // 1. The base: a gmat (compiled shaders) and, usually, a plan to keep the Thing of.
        Mod source = null;
        FileDBRow sourcePlan = null;
        byte[] gmatBytes;
        switch (request.base)
        {
            case RETAIL ->
            {
                TemplateCatalog catalog = request.catalog != null ? request.catalog : TemplateCatalog.load();
                TemplateBases.Spec spec = catalog.retailBase(BASE_FILE);
                if (spec == null) throw new IllegalStateException(BASE_FILE + " isn't in templates.json retailBases.");
                source = new Mod(TemplateBases.locate(spec));
                sourcePlan = source.get(BASE_PLAN);
                if (sourcePlan == null) throw new IllegalStateException("g" + BASE_PLAN + " isn't in " + BASE_FILE);
                log.add("Base: Basic Wood material built from your game files (" + BASE_FILE + ")");
            }
            case MOD ->
            {
                if (request.baseFile == null) throw new IllegalArgumentException("Pick the material .mod / .bin to use as the base.");
                try { source = new Mod(request.baseFile); }
                catch (Exception ex)
                {
                    throw new IllegalArgumentException(request.baseFile.getName() + " isn't a readable .mod / .bin (" + ex.getMessage() + ").");
                }
                sourcePlan = findMaterialPlan(source);
                if (sourcePlan == null)
                    throw new IllegalArgumentException(request.baseFile.getName() + " has no material plan (a plan whose " +
                                                       "item type is a Popit material with a generated mesh).");
                log.add("Base: " + sourcePlan.getPath() + " from " + request.baseFile.getName());
            }
            case GMAT ->
            {
                if (request.baseFile == null) throw new IllegalArgumentException("Pick the .gmat file to use.");
                log.add("Base: " + request.baseFile.getName() + " (a plan is generated in the real material layout)");
            }
            case BASIC ->
            {
                log.add("Base: generated basic material");
                warnings.add("The basic material has no compiled PS4 shader, so it won't render properly in LBP3 on PS4. " +
                             "Build the template bases from your game files, or pick a material .mod / .gmat, for a real material.");
            }
        }

        RPlan plan = null;
        SerializedResource planResource = null;
        ResourceDescriptor oldGmat = null, oldMat = null;
        if (sourcePlan != null)
        {
            planResource = new SerializedResource(source.extract(sourcePlan.getSHA1()));
            plan = planResource.loadResource(RPlan.class);
            Thing[] things = plan.getThings();
            PGeneratedMesh mesh = things.length == 0 ? null : things[0].getPart(Part.GENERATED_MESH);
            if (mesh == null || mesh.gfxMaterial == null)
                throw new IllegalArgumentException("The base plan has no generated mesh with a material.");
            oldGmat = mesh.gfxMaterial;
            PShape oldShape = things[0].getPart(Part.SHAPE);
            oldMat = oldShape == null ? null : oldShape.material;
            FileDBRow gmatRow = ModTemplates.find(source, oldGmat);
            if (gmatRow == null) throw new IllegalArgumentException("The base's material (" + oldGmat + ") isn't in the mod.");
            gmatBytes = source.extract(gmatRow.getSHA1());
        }
        else if (request.base == BaseKind.GMAT)
            gmatBytes = Files.readAllBytes(request.baseFile.toPath());
        else gmatBytes = null;

        // 2. The texture, and the gmat pointed at it.
        int diffuseFlags = TextureEncoder.FLAG_PS4;
        if (gmatBytes != null)
        {
            RGfxMaterial gmat = new SerializedResource(gmatBytes).loadResource(RGfxMaterial.class);
            int slot = MeshTexturer.findDiffuseSlot(gmat);
            ResourceDescriptor oldTexture = gmat.textures[slot];
            if (oldTexture == null) throw new IllegalArgumentException("The base gmat has no diffuse texture to replace.");
            diffuseFlags = textureFlags(source, oldTexture, TextureEncoder.FLAG_PS4) & ~0x1;
        }
        TextureEncoder.EncodedTexture encoded = TextureEncoder.encode(request.texture, diffuseFlags, request.textureSize);
        FileDBRow textureRow = MeshTexturer.addRow(mod, assets + safe + "_diff.tex", encoded.data());
        log.add(String.format("Texture: %s, %dx%d %s, %d mips, flags 0x%x (PS4), %d bytes", textureRow.getPath(),
            encoded.width(), encoded.height(), encoded.format(), encoded.mips(), encoded.flags(), encoded.data().length));
        ResourceDescriptor newTexture = new ResourceDescriptor(textureRow.getSHA1(), ResourceType.TEXTURE);

        FileDBRow gmatRow;
        if (gmatBytes == null)
        {
            RGfxMaterial basic = RGfxMaterial.getDiffuseLayout(new Vector4f(1, 1, 0, 0), newTexture, false, false);
            Revision gmatRevision = new Revision(0x19c03f9);
            // Placeholder one-byte shader slots (a gmat with no shader bytes at all can't be read back).
            basic.shaders = new byte[basic.getBlobOffsetCount(gmatRevision)][];
            for (int i = 0; i < basic.shaders.length; ++i) basic.shaders[i] = new byte[] { 0 };
            byte[] built = SerializedResource.compress(basic.build(gmatRevision, COMPRESSION));
            gmatRow = MeshTexturer.addRow(mod, assets + safe + ".gmat", built);
            log.add("Material: generated diffuse-only " + gmatRow.getPath() + " (no compiled shader)");
        }
        else
            gmatRow = retexture(mod, source, gmatBytes, newTexture, assets + safe, request.flatBump, log, warnings);
        ResourceDescriptor newGmat = new ResourceDescriptor(gmatRow.getSHA1(), ResourceType.GFX_MATERIAL);

        // 3. The physics .mat.
        Physics shapePhysics = null;
        byte[] matBytes = null;
        String matLog;
        Revision matRevision = new Revision(PLAN_REVISION);
        switch (request.physicsKind)
        {
            case PRESET ->
            {
                Preset preset = preset(request.preset);
                if (preset == null) throw new IllegalArgumentException("Unknown preset \"" + request.preset + "\".");
                GameMat retail = request.preferGameMat ? gameMatFor(preset) : null;
                if (retail != null)
                {
                    matBytes = ResourceSystem.extract(retail.guid());
                    matLog = "Physics: the game's own " + retail.path() + " (g" + retail.guid().getValue() + "), copied from your game data as a new row";
                }
                else
                {
                    shapePhysics = preset.physics.copy();
                    matBytes = SerializedResource.compress(shapePhysics.toMaterial().build(matRevision, COMPRESSION));
                    matLog = "Physics: generated " + preset.name + " preset" + (preset.verified ? " (the game's exact base_wood.mat values)" :
                        " (approximate values, not the game's file)") + (request.preferGameMat ? "; no " + preset.retailFile + " in loaded game data" : "");
                    if (!preset.verified && !request.preferGameMat)
                        warnings.add(preset.name + " physics are approximations. For the game's exact values pick the game's own .mat from loaded game data.");
                }
            }
            case GAME_MAT ->
            {
                if (request.gameMat == null) throw new IllegalArgumentException("Pick a .mat from your game data.");
                matBytes = ResourceSystem.extract(request.gameMat);
                if (matBytes == null) throw new IllegalArgumentException("g" + request.gameMat.getValue() + " isn't in the loaded game data.");
                matLog = "Physics: the game's g" + request.gameMat.getValue() + ".mat, copied from your game data as a new row";
            }
            case MAT_FILE ->
            {
                if (request.matFile == null) throw new IllegalArgumentException("Pick the .mat file.");
                matBytes = Files.readAllBytes(request.matFile.toPath());
                matLog = "Physics: " + request.matFile.getName();
            }
            case CUSTOM ->
            {
                shapePhysics = request.custom.copy();
                matBytes = SerializedResource.compress(shapePhysics.toMaterial().build(matRevision, COMPRESSION));
                matLog = "Physics: custom settings";
            }
            default ->
            {
                if (source == null || oldMat == null) throw new IllegalArgumentException("\"Same as the base\" needs a base material mod.");
                FileDBRow baseMat = ModTemplates.find(source, oldMat);
                if (baseMat == null) throw new IllegalArgumentException("The base's physics material isn't in its mod.");
                matBytes = source.extract(baseMat.getSHA1());
                matLog = "Physics: the base's " + baseMat.getPath();
            }
        }
        RMaterial parsed;
        try { parsed = new SerializedResource(matBytes).loadResource(RMaterial.class); }
        catch (Exception ex) { throw new IllegalArgumentException("That isn't a valid .mat file: " + ex.getMessage()); }
        FileDBRow matRow = MeshTexturer.addRow(mod, data + safe + ".mat", matBytes);
        log.add(matLog + String.format(" -> %s (density %.2f, friction %.2f/%.2f, bounce %.2f, sound %s%s)", matRow.getPath(),
            parsed.density, parsed.slidingFriction, parsed.rollingFriction, parsed.restitution,
            AudioMaterial.fromValue(parsed.soundEnum), parsed.grabbable ? ", grabbable" : ""));
        ResourceDescriptor newMat = new ResourceDescriptor(matRow.getSHA1(), ResourceType.MATERIAL);

        // 4. The icon: yours, or the texture.
        BufferedImage iconImage = request.icon != null ? ModTemplates.squareCanvas(request.icon, ICON_SIZE) : request.texture;
        TextureEncoder.EncodedTexture icon = TextureEncoder.encode(iconImage, TextureEncoder.FLAG_PS4, ICON_SIZE);
        ResourceDescriptor newIcon;
        if (java.util.Arrays.equals(icon.data(), encoded.data()))
        {
            newIcon = newTexture;
            log.add("Icon: the texture itself (" + textureRow.getPath() + ")");
        }
        else
        {
            FileDBRow iconRow = MeshTexturer.addRow(mod, assets + safe + "_icon.tex", icon.data());
            newIcon = new ResourceDescriptor(iconRow.getSHA1(), ResourceType.TEXTURE);
            log.add(String.format("Icon: %s (%dx%d %s, from %s)", iconRow.getPath(), icon.width(), icon.height(), icon.format(),
                request.icon != null ? "your icon image" : "the texture"));
        }

        // 5. The plan: the base's Thing, or a new one in the real layout.
        GUID planGUID = ModTemplates.freshGUID(mod, "material:" + safe);
        Thing thing;
        InventoryItemDetails details;
        Revision revision;
        byte compression;
        boolean needsNewer = shapePhysics != null && (shapePhysics.stickable || !shapePhysics.movable);
        if (plan != null)
        {
            revision = planResource.getRevision();
            compression = planResource.getCompressionFlags();
            Thing[] things = plan.getThings();
            thing = things[0];
            details = plan.inventoryData;
            PGeneratedMesh mesh = thing.getPart(Part.GENERATED_MESH);
            // Keep the game's bevel by GUID (it isn't copied into the mod).
            if (mesh.bevel != null && !mesh.bevel.isGUID())
            {
                FileDBRow bevelRow = ModTemplates.find(source, mesh.bevel);
                if (bevelRow != null) mesh.bevel = new ResourceDescriptor(bevelRow.getGUID(), ResourceType.BEVEL);
            }
            mesh.gfxMaterial = newGmat;
            PShape shape = thing.getPart(Part.SHAPE);
            shape.material = newMat;
            if (shapePhysics != null) shapePhysics.applyToShape(shape);
            thing.planGUID = planGUID;
            ModTemplates.applyDetails(details, request.details, warnings, things);
            details.icon = newIcon;
            if (needsNewer)
            {
                // Stickiness and static are plan-shape fields the real 0x397 plan can't hold.
                revision = new Revision(ModTemplates.PS4_PLAN_REVISION);
                compression = ModTemplates.PS4_PLAN_COMPRESSION;
                plan.revision = revision;
                plan.compressionFlags = compression;
                warnings.add("Stickable / static are stored on the plan's shape, which needs the newer PS4 plan revision (0x" +
                             Integer.toHexString(ModTemplates.PS4_PLAN_REVISION) + "), so the plan isn't at the real material's revision. Not tested in game.");
            }
            plan.setThings(things);
        }
        else
        {
            revision = new Revision(needsNewer ? ModTemplates.PS4_PLAN_REVISION : PLAN_REVISION);
            compression = needsNewer ? ModTemplates.PS4_PLAN_COMPRESSION : COMPRESSION;
            if (needsNewer)
                warnings.add("Stickable / static are stored on the plan's shape, which needs the newer PS4 plan revision (0x" +
                             Integer.toHexString(ModTemplates.PS4_PLAN_REVISION) + "), so the plan isn't at the real material's revision. Not tested in game.");
            thing = new Thing(1);
            thing.planGUID = planGUID;
            PBody body = new PBody();
            body.posVel = new Vector3f(0, -2.696364f, 0); // as saved in the real material
            thing.setPart(Part.BODY, body);
            thing.setPart(Part.POS, new PPos());
            PGeneratedMesh mesh = new PGeneratedMesh(newGmat, null);
            mesh.uvOffset = new Vector4f(0f);
            thing.setPart(Part.GENERATED_MESH, mesh);
            PShape shape = new PShape(new Vector3f[] { new Vector3f(-100, -100, 0), new Vector3f(-100, 100, 0),
                new Vector3f(100, 100, 0), new Vector3f(100, -100, 0) });
            shape.polygon.requiresZ = false;
            shape.material = newMat;
            shape.massDepth = 1.0f;
            shape.thickness = 90.0f;
            shape.brightness = 1.0f;
            shape.bevelSize = 10.0f;
            shape.colorOff = -1;
            shape.playerNumberColor = -1;
            shape.flags = 7;
            if (shapePhysics != null) shapePhysics.applyToShape(shape);
            thing.setPart(Part.SHAPE, shape);
            details = new InventoryItemDetails();
            details.type = EnumSet.of(InventoryObjectType.PRIMITIVE_MATERIAL);
            details.colour = 12950385;
            details.dateAdded = 0;
            details.location = MATERIALS_KEY;
            details.category = MATERIALS_KEY;
            details.locationIndex = -1;
            details.categoryIndex = -1;
            details.icon = newIcon;
            ModTemplates.applyDetails(details, request.details, warnings, new Thing[] { thing });
            plan = new RPlan(revision, compression, thing, details);
            if (request.base != BaseKind.BASIC)
                warnings.add("No base plan was used, so the material has no bevel: the game's bevel (general_rounded.bev) isn't referenced. " +
                             "Use the built template base or a material .mod to keep it.");
        }
        byte[] planData = SerializedResource.compress(plan.build(revision, compression));
        FileDBRow planRow = mod.newFileDBRow("gamedata/custom/materials/" + safe + "/" + safe + ".plan", planGUID);
        ReferenceUpdater.replaceRow(mod, planRow, planData);
        log.add(String.format("Plan: %s (g%d), revision 0x%x, Popit material (PRIMITIVE_MATERIAL), parts %s; the texture is the icon%s",
            planRow.getPath(), planGUID.getValue(), revision.getHead(), partNames(thing),
            request.icon != null ? " (separate icon)" : ""));
        log.add("New item: install the mod into a profile to get it in your Popit's materials");

        // 6. Check what was written reads back.
        RPlan check = new SerializedResource(planData).loadResource(RPlan.class);
        Thing checked = check.getThings()[0];
        PShape checkedShape = checked.getPart(Part.SHAPE);
        PGeneratedMesh checkedMesh = checked.getPart(Part.GENERATED_MESH);
        if (!newMat.equals(checkedShape.material) || !newGmat.equals(checkedMesh.gfxMaterial))
            throw new IllegalStateException("The finished plan doesn't point at the new material and physics.");

        mod.getConfig().ID = safe;
        mod.getConfig().title = request.details.title;
        mod.getConfig().description = request.details.description.isEmpty() ?
            "Made with New from Template (custom material)" : request.details.description;
        if (!request.details.author.isEmpty()) mod.getConfig().author = request.details.author;
        BufferedImage preview = iconImage;
        mod.setIcon(new ImageIcon(preview.getScaledInstance(128, 128, java.awt.Image.SCALE_SMOOTH)));
        return new ModTemplates.Output(mod, log, preview, planRow, null, warnings);
    }

    private static String partNames(Thing thing)
    {
        StringBuilder names = new StringBuilder("[");
        for (Part part : Part.values()) if (thing.hasPart(part)) names.append(names.length() > 1 ? ", " : "").append(part);
        return names.append("]").toString();
    }

    /** The first plan in a mod that is a Popit material with a generated mesh. */
    public static FileDBRow findMaterialPlan(Mod mod)
    {
        FileDBRow fallback = null;
        for (FileDBRow row : mod)
        {
            if (row.getPath() == null || !row.getPath().toLowerCase(Locale.ROOT).endsWith(".plan")) continue;
            try
            {
                RPlan plan = new SerializedResource(mod.extract(row.getSHA1())).loadResource(RPlan.class);
                Thing[] things = plan.getThings();
                if (things.length == 0 || !things[0].hasPart(Part.GENERATED_MESH) || !things[0].hasPart(Part.SHAPE)) continue;
                if (plan.inventoryData != null && plan.inventoryData.type.contains(InventoryObjectType.PRIMITIVE_MATERIAL)) return row;
                if (fallback == null) fallback = row;
            }
            catch (Exception ignored) { }
        }
        return fallback;
    }

    /** Output ports of the gmat's main box that take a normal map (as MeshTexturer). */
    private static final int PORT_NORMAL = MeshTexturer.PORT_NORMAL;

    /**
     * Copies a gmat (keeping its compiled shaders byte for byte), pointing its diffuse slot at
     * the new texture and, with flatBump, its normal slot at a flat normal map.
     */
    private static FileDBRow retexture(Mod mod, FileDB source, byte[] gmatBytes, ResourceDescriptor newTexture, String path,
                                       boolean flatBump, List<String> log, List<String> warnings)
    {
        SerializedResource material = new SerializedResource(gmatBytes);
        RGfxMaterial gmat = material.loadResource(RGfxMaterial.class);
        int slot = MeshTexturer.findDiffuseSlot(gmat);
        ResourceDescriptor oldTexture = gmat.textures[slot];
        if (gmat.wrapS[slot] != cwlib.enums.TextureWrap.WRAP || gmat.wrapT[slot] != cwlib.enums.TextureWrap.WRAP)
            log.add("Note: the material doesn't repeat this texture (" + gmat.wrapS[slot] + "/" + gmat.wrapT[slot] + ").");
        material.replaceDependency(dependencyFor(material, oldTexture), newTexture);
        log.add("Material: copy of the base gmat (" + (gmat.shaders == null ? 0 : gmat.shaders.length) +
                " compiled shaders kept as they are), diffuse slot " + slot + " -> your texture");

        boolean bumpFound = false;
        for (MaterialWire wire : gmat.wires)
        {
            if (wire.boxTo != 0 || wire.portTo != PORT_NORMAL || wire.boxFrom < 0 || wire.boxFrom >= gmat.boxes.size()) continue;
            MaterialBox box = gmat.boxes.get(wire.boxFrom);
            if (!box.isTexture()) continue;
            int bumpSlot = box.getParameters()[5];
            if (bumpSlot == slot || bumpSlot < 0 || bumpSlot >= gmat.textures.length || gmat.textures[bumpSlot] == null) continue;
            bumpFound = true;
            if (!flatBump)
            {
                log.add("Bump map: the base's, kept (slot " + bumpSlot + ")");
                if (source == null || ModTemplates.find(source, gmat.textures[bumpSlot]) == null)
                    warnings.add("The base's bump map isn't in the mod, so it's referenced as it is (by hash or GUID).");
                else
                {
                    FileDBRow old = ModTemplates.find(source, gmat.textures[bumpSlot]);
                    byte[] bumpData = source.extract(old.getSHA1());
                    if (bumpData != null && mod.get(old.getSHA1()) == null)
                    {
                        FileDBRow copy = MeshTexturer.addRow(mod, old.getPath(), bumpData, old.getSHA1());
                        log.add("Bump map copied into the mod: " + copy.getPath());
                        warnings.add("The bump map " + copy.getPath() + " is a game texture copied from your game data; don't share the mod publicly with it.");
                    }
                }
                continue;
            }
            int flags = textureFlags(source, gmat.textures[bumpSlot], TextureEncoder.FLAG_PS4 | 0x1) | 0x1;
            BufferedImage flat = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 64; ++y) for (int x = 0; x < 64; ++x) flat.setRGB(x, y, 0x80808080);
            TextureEncoder.EncodedTexture bump = TextureEncoder.encode(flat, flags, 64);
            FileDBRow bumpRow = MeshTexturer.addRow(mod, path + "_norm.tex", bump.data());
            material.replaceDependency(dependencyFor(material, gmat.textures[bumpSlot]),
                new ResourceDescriptor(bumpRow.getSHA1(), ResourceType.TEXTURE));
            log.add(String.format("Bump map: slot %d replaced by a flat %s normal map (flags 0x%x): %s", bumpSlot,
                bump.format(), bump.flags(), bumpRow.getPath()));
        }
        if (!bumpFound) log.add("Bump map: the base gmat has none");
        byte[] out = material.compress();
        RGfxMaterial checked = new SerializedResource(out).loadResource(RGfxMaterial.class);
        if (!newTexture.equals(checked.textures[slot]))
            throw new IllegalStateException("Couldn't repoint the copied material at the new texture.");
        FileDBRow row = MeshTexturer.addRow(mod, path + ".gmat", out);
        log.add("Material: " + row.getPath());
        return row;
    }

    private static ResourceDescriptor dependencyFor(SerializedResource resource, ResourceDescriptor wanted)
    {
        for (ResourceDescriptor dependency : resource.getDependencies())
        {
            if (dependency.isGUID() && wanted.isGUID() && dependency.getGUID().equals(wanted.getGUID())) return dependency;
            if (dependency.getSHA1() != null && dependency.getSHA1().equals(wanted.getSHA1())) return dependency;
        }
        return wanted;
    }

    private static int textureFlags(FileDB database, ResourceDescriptor descriptor, int fallback)
    {
        if (database == null) return fallback;
        FileDBRow row = ModTemplates.find(database, descriptor);
        byte[] data = row != null ? database.extract(row.getSHA1()) : null;
        if (data == null || data.length < 0x20 || !new String(data, 0, 4).equals("GTF ")) return fallback;
        CellGcmTexture info = new SerializedResource(data).getTextureInfo();
        return info != null ? info.getFlags() : fallback;
    }
}
