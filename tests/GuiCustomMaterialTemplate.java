import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import configurations.Config;
import cwlib.enums.AudioMaterial;
import cwlib.enums.CollideType;
import cwlib.enums.InventoryObjectType;
import cwlib.enums.Part;
import cwlib.io.Serializable;
import cwlib.io.imports.MeshTexturer;
import cwlib.io.imports.TextureEncoder;
import cwlib.resources.RGfxMaterial;
import cwlib.resources.RMaterial;
import cwlib.resources.RPlan;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PBody;
import cwlib.structs.things.parts.PGeneratedMesh;
import cwlib.structs.things.parts.PPos;
import cwlib.structs.things.parts.PShape;
import cwlib.types.SerializedResource;
import cwlib.types.archives.FileArchive;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.enums.ResourceType;
import org.joml.Vector3f;
import org.joml.Vector4f;
import toolkit.templates.CustomMaterial;
import toolkit.templates.ModTemplates;
import toolkit.templates.TemplateBases;
import toolkit.templates.TemplateCatalog;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * Tests the Custom Material template (File > New > From Template > Custom Material...):
 * <pre>
 * xvfb-run -a java -cp toolkit/target/toolkit-0.1.jar tests/GuiCustomMaterialTemplate.java [real-sample.mod] [screenshot.png]
 * </pre>
 * Everything runs on synthetic data made here (a stand-in material base with fake shaders). If a
 * real LBP3 PS4 Basic Wood material mod is given (or TOOLKIT_ATBR_MATERIAL_SAMPLE / the default
 * /workspace/material-debug/basic-wood.bin exists), the layout it proves is also checked against it.
 * That file is a private reference: it's only read, never copied, and nothing from it is committed.
 */
public class GuiCustomMaterialTemplate
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;
    static final Gson GSON = new GsonBuilder().serializeSpecialFloatingPointValues().create();

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args)
    {
        try { test(args); }
        catch (Throwable t) { t.printStackTrace(OUT); OUT.println("TEST ERROR"); System.exit(2); }
    }

    static void test(String[] args) throws Exception
    {
        Path work = Files.createTempDirectory("custom-material");
        System.setProperty(TemplateBases.PROPERTY, work.resolve("bases").toString());
        String samplePath = args.length > 0 ? args[0] : System.getenv("TOOLKIT_ATBR_MATERIAL_SAMPLE") != null ?
            System.getenv("TOOLKIT_ATBR_MATERIAL_SAMPLE") : "/workspace/material-debug/basic-wood.bin";
        File screenshot = new File(args.length > 1 ? args[1] : work.resolve("custom-material-template.png").toString());

        File base = work.resolve("stand-in-material.mod").toFile();
        StandIn standIn = makeStandIn(base);
        models(work, base, standIn);
        File sample = new File(samplePath);
        if (sample.isFile()) realSample(work, sample); else OUT.println("SKIP real-sample checks (no " + samplePath + ")");
        System.setProperty(TemplateBases.PROPERTY, work.resolve("bases-empty").toString());
        gui(work, base, screenshot);
        OUT.println(failures == 0 ? "CUSTOM MATERIAL TEMPLATE PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    // ----------------------------------------------------------- stand-in base

    record StandIn(SHA1 diffuse, SHA1 bump, SHA1 gmat, SHA1 mat, SHA1 bevel, SHA1 plan, byte[][] shaders) { }

    static BufferedImage image(int size, int a, int b)
    {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) img.setRGB(x, y, ((x / 8 + y / 8) % 2 == 0) ? a : b);
        return img;
    }

    /** A made-up material mod in the layout of a real PS4 material (fake shader bytes, no game data). */
    static StandIn makeStandIn(File file) throws Exception
    {
        Mod mod = new Mod();
        var diffuse = TextureEncoder.encode(image(64, 0x886644, 0x553311), 0x2, 64);
        var bump = TextureEncoder.encode(image(64, 0x8080FF, 0x7F7FFF), 0x3, 64);
        SHA1 diffuseSHA = SHA1.fromBuffer(diffuse.data()), bumpSHA = SHA1.fromBuffer(bump.data());
        mod.add("gamedata_orbis/texture_library/test/standin_diffuse.tex", diffuse.data(), new GUID(1678));
        mod.add("gamedata_orbis/texture_library/test/standin_bump.tex", bump.data(), new GUID(10773));
        byte[][] shaders = new byte[10][];
        for (int i = 0; i < shaders.length; i++) shaders[i] = new byte[] { (byte) i, (byte) (i + 1), (byte) (i + 2), 42 };
        RGfxMaterial gmat = RGfxMaterial.getBumpLayout(new Vector4f(1, 1, 0, 0), new Vector4f(1, 1, 0, 0),
            new ResourceDescriptor(diffuseSHA, ResourceType.TEXTURE), new ResourceDescriptor(bumpSHA, ResourceType.TEXTURE), false, false);
        gmat.shaders = shaders;
        byte[] gmatData = SerializedResource.compress(gmat.build(new Revision(0x19c03f9), (byte) 7));
        mod.add("gamedata_orbis/gmat/standin_base.gmat", gmatData, new GUID(10811));
        byte[] matData = SerializedResource.compress(CustomMaterial.preset("wood").physics.toMaterial().build(new Revision(0x132), (byte) 0));
        mod.add("gamedata/materials/base_materials/base_wood.mat", matData, new GUID(10717));
        byte[] bevelData = new byte[] { 'B', 'E', 'V', 'b', 1, 2, 3, 4 };
        mod.add("gamedata/bevels/general_rounded.bev", bevelData, new GUID(10790));
        byte[] iconData = TextureEncoder.encode(image(32, 0xFF0000, 0x00FF00), 0x2, 32).data();
        mod.add("gamedata/texture_library/ui/auto_icons/standin.tex", iconData, new GUID(34135));

        Thing thing = new Thing(372);
        thing.planGUID = new GUID(31701);
        thing.setPart(Part.BODY, new PBody());
        thing.setPart(Part.POS, new PPos());
        PGeneratedMesh mesh = new PGeneratedMesh(new ResourceDescriptor(SHA1.fromBuffer(gmatData), ResourceType.GFX_MATERIAL),
            new ResourceDescriptor(SHA1.fromBuffer(bevelData), ResourceType.BEVEL));
        mesh.uvOffset = new Vector4f();
        thing.setPart(Part.GENERATED_MESH, mesh);
        PShape shape = new PShape(new Vector3f[] { new Vector3f(-100, -100, 0), new Vector3f(-100, 100, 0), new Vector3f(100, 100, 0), new Vector3f(100, -100, 0) });
        shape.polygon.requiresZ = false;
        shape.material = new ResourceDescriptor(SHA1.fromBuffer(matData), ResourceType.MATERIAL);
        shape.flags = 7;
        thing.setPart(Part.SHAPE, shape);
        cwlib.structs.inventory.InventoryItemDetails details = new cwlib.structs.inventory.InventoryItemDetails();
        details.type = EnumSet.of(InventoryObjectType.PRIMITIVE_MATERIAL);
        details.icon = new ResourceDescriptor(SHA1.fromBuffer(iconData), ResourceType.TEXTURE);
        details.location = CustomMaterial.MATERIALS_KEY;
        details.category = CustomMaterial.MATERIALS_KEY;
        RPlan plan = new RPlan(new Revision(CustomMaterial.PLAN_REVISION), (byte) 7, thing, details);
        byte[] planData = SerializedResource.compress(plan.build(new Revision(CustomMaterial.PLAN_REVISION), (byte) 7));
        mod.add("gamedata/plans/palettes/standin_material.plan", planData, new GUID(31701));
        mod.getConfig().title = "palette_primitives_372";
        if (!mod.save(file)) throw new IllegalStateException("couldn't save the stand-in base");
        return new StandIn(diffuseSHA, bumpSHA, SHA1.fromBuffer(gmatData), SHA1.fromBuffer(matData), SHA1.fromBuffer(bevelData), SHA1.fromBuffer(planData), shaders);
    }

    // ------------------------------------------------------------ result reader

    static final class Result
    {
        Mod mod; FileDBRow planRow; RPlan plan; Thing thing; PGeneratedMesh mesh; PShape shape; RGfxMaterial gmat; RMaterial mat;
        FileDBRow gmatRow, matRow; int rows; Revision revision;
    }

    static Result read(File file)
    {
        Result r = new Result();
        r.mod = new Mod(file);
        for (FileDBRow row : r.mod) { r.rows++; if (row.getPath().endsWith(".plan")) r.planRow = row; }
        SerializedResource planResource = new SerializedResource(r.mod.extract(r.planRow.getSHA1()));
        r.revision = planResource.getRevision();
        r.plan = planResource.loadResource(RPlan.class);
        r.thing = r.plan.getThings()[0];
        r.mesh = r.thing.getPart(Part.GENERATED_MESH);
        r.shape = r.thing.getPart(Part.SHAPE);
        r.gmatRow = ModTemplates_find(r.mod, r.mesh.gfxMaterial);
        r.matRow = ModTemplates_find(r.mod, r.shape.material);
        r.gmat = new SerializedResource(r.mod.extract(r.gmatRow.getSHA1())).loadResource(RGfxMaterial.class);
        r.mat = new SerializedResource(r.mod.extract(r.matRow.getSHA1())).loadResource(RMaterial.class);
        return r;
    }

    static FileDBRow ModTemplates_find(Mod mod, ResourceDescriptor d)
    {
        if (d == null) return null;
        return d.isGUID() ? mod.get(d.getGUID()) : d.getSHA1() == null ? null : mod.get(d.getSHA1());
    }

    static CustomMaterial.Request request(String title, CustomMaterial.BaseKind kind, File baseFile)
    {
        CustomMaterial.Request r = new CustomMaterial.Request();
        r.details = new ModTemplates.Details(title, "A test material", "grevlar");
        r.texture = image(128, 0xCC3300, 0x2255AA);
        r.base = kind;
        r.baseFile = baseFile;
        return r;
    }

    static Result build(Path work, CustomMaterial.Request request, String name) throws Exception
    {
        ModTemplates.Output out = CustomMaterial.build(request);
        File file = work.resolve(name + ".mod").toFile();
        ModTemplates.saveAndCheck(out.mod(), file);
        lastWarnings = out.warnings();
        lastLog = out.log();
        return read(file);
    }

    static List<String> lastWarnings = List.of(), lastLog = List.of();

    // ------------------------------------------------------------------- models

    static void models(Path work, File base, StandIn standIn) throws Exception
    {
        // The wood preset is exactly the real base_wood.mat of a PS4 material mod.
        RMaterial wood = CustomMaterial.preset("wood").physics.toMaterial();
        check(wood.density == 2.0f && wood.traction == 1.0f && wood.restitution == 0.3f && wood.slidingFriction == 0.8f &&
              wood.rollingFriction == 1.8000001f && wood.soundEnum == AudioMaterial.WOOD.getValue() && !wood.grabbable, "Wood preset = the real base_wood.mat values");

        // 1. Base .mod + a preset.
        CustomMaterial.Request r = request("Preset Material", CustomMaterial.BaseKind.MOD, base);
        r.physicsKind = CustomMaterial.PhysicsKind.PRESET;
        r.preset = "cardboard";
        Result res = build(work, r, "preset");
        check(res.rows == 5, "Preset mod has 5 rows (plan, gmat, mat, diffuse, bump; the texture is the icon): " + res.rows);
        check(res.plan.inventoryData.type.equals(EnumSet.of(InventoryObjectType.PRIMITIVE_MATERIAL)), "Plan is a Popit material (PRIMITIVE_MATERIAL)");
        check(res.plan.inventoryData.location == CustomMaterial.MATERIALS_KEY && res.plan.inventoryData.category == CustomMaterial.MATERIALS_KEY,
            "Plan is filed under the Materials location/category key");
        check(res.thing.hasPart(Part.BODY) && res.thing.hasPart(Part.POS) && res.thing.hasPart(Part.GENERATED_MESH) && res.thing.hasPart(Part.SHAPE) && !res.thing.hasPart(Part.GROUP),
            "Thing has BODY, POS, GENERATED_MESH, SHAPE like the real material");
        check(res.mesh.bevel != null && res.mesh.bevel.isGUID() && res.mesh.bevel.getGUID().getValue() == 10790, "Bevel stays a reference to the game's bevel by GUID (g10790), not copied");
        check(res.mod.get(new GUID(10790)) == null, "The game's bevel isn't in the mod");
        check(res.gmat.shaders.length == 10 && Arrays.deepEquals(res.gmat.shaders, standIn.shaders()), "gmat keeps its 10 compiled shaders byte for byte");
        int slot = MeshTexturer.findDiffuseSlot(res.gmat);
        FileDBRow diffuse = ModTemplates_find(res.mod, res.gmat.textures[slot]);
        check(slot == 0 && diffuse != null && diffuse.getPath().endsWith("_diff.tex") && !diffuse.getSHA1().equals(standIn.diffuse()), "Diffuse slot 0 -> the new texture");
        byte[] diffuseData = res.mod.extract(diffuse.getSHA1());
        check(new String(diffuseData, 0, 4).equals("GTF ") && new SerializedResource(diffuseData).getTextureInfo().getFlags() == 0x2, "New texture is a PS4 GTF (flags 0x2, like the base's)");
        FileDBRow bump = ModTemplates_find(res.mod, res.gmat.textures[1]);
        check(bump != null && !bump.getSHA1().equals(standIn.bump()) && (new SerializedResource(res.mod.extract(bump.getSHA1())).getTextureInfo().getFlags() & 1) == 1,
            "Bump slot 1 -> a flat normal map (normal flag kept), the base's isn't copied");
        check(res.mat.soundEnum == AudioMaterial.CARDBOARD.getValue() && res.mat.density == 1.0f, "Preset .mat written (cardboard sound)");
        check(res.matRow.getPath().endsWith(".mat") && res.matRow.getPath().startsWith("gamedata/"), ".mat row is in gamedata/: " + res.matRow.getPath());
        check(res.gmatRow.getPath().startsWith("gamedata_orbis/") && diffuse.getPath().startsWith("gamedata_orbis/"), "gmat and textures are under gamedata_orbis/");
        FileDBRow icon = ModTemplates_find(res.mod, res.plan.inventoryData.icon);
        check(icon != null && icon.getSHA1().equals(diffuse.getSHA1()), "Icon is the texture row (a texture up to 256 px is its own icon)");
        check(res.plan.inventoryData.userCreatedDetails != null && "Preset Material".equals(res.plan.inventoryData.userCreatedDetails.name), "Name is in the plan");
        check(res.planRow.getGUID().getValue() >= 0x800000L && res.planRow.getGUID().getValue() != 31701, "Plan has a new GUID (doesn't override the game's)");
        check(res.thing.planGUID.equals(res.planRow.getGUID()), "Thing's planGUID follows");
        boolean disjoint = true;
        Set<SHA1> baseHashes = Set.of(standIn.diffuse(), standIn.bump(), standIn.gmat(), standIn.mat(), standIn.bevel(), standIn.plan());
        for (FileDBRow row : res.mod) disjoint &= !baseHashes.contains(row.getSHA1());
        check(disjoint, "No base row is copied unchanged into the mod");
        check(lastWarnings.stream().anyMatch(w -> w.contains("approximations")), "Approximate preset warns");

        // 2. Keep the bump map.
        r = request("Keep Bump", CustomMaterial.BaseKind.MOD, base);
        r.flatBump = false;
        res = build(work, r, "keepbump");
        check(res.mod.get(standIn.bump()) != null, "flatBump off: the base bump map is copied");
        check(lastWarnings.stream().anyMatch(w -> w.contains("don't share")), "...with a warning not to share it");

        // 3. A .mat file.
        RMaterial custom = new RMaterial();
        custom.density = 7.5f; custom.grabbable = true; custom.breakable = true; custom.slidingFriction = 0.33f;
        custom.soundEnum = AudioMaterial.METAL.getValue();
        File matFile = work.resolve("custom.mat").toFile();
        Files.write(matFile.toPath(), SerializedResource.compress(custom.build(new Revision(CustomMaterial.PLAN_REVISION), (byte) 7)));
        r = request("Mat File", CustomMaterial.BaseKind.MOD, base);
        r.physicsKind = CustomMaterial.PhysicsKind.MAT_FILE;
        r.matFile = matFile;
        res = build(work, r, "matfile");
        check(res.mat.density == 7.5f && res.mat.grabbable && res.mat.breakable && res.mat.slidingFriction == 0.33f && res.mat.soundEnum == AudioMaterial.METAL.getValue(),
            "A .mat file's fields round-trip into the mod");
        check(Arrays.equals(res.mod.extract(res.matRow.getSHA1()), Files.readAllBytes(matFile.toPath())), "...and its bytes are used as they are");

        // 4. Custom physics.
        r = request("Custom Physics", CustomMaterial.BaseKind.MOD, base);
        r.physicsKind = CustomMaterial.PhysicsKind.CUSTOM;
        CustomMaterial.Physics p = new CustomMaterial.Physics();
        p.friction = 0.11f; p.rollingFriction = 0.22f; p.bounciness = 0.77f; p.density = 4.5f; p.traction = 0.5f;
        p.sound = "GLASS"; p.grabbable = true; p.stickable = true; p.destructible = true; p.dissolvable = true; p.collidable = false; p.movable = false;
        r.custom = p;
        res = build(work, r, "custom");
        check(res.mat.slidingFriction == 0.11f && res.mat.rollingFriction == 0.22f && res.mat.restitution == 0.77f && res.mat.density == 4.5f && res.mat.traction == 0.5f,
            "Custom friction / bounce / density / traction round-trip");
        check(res.mat.soundEnum == AudioMaterial.GLASS.getValue() && res.mat.grabbable && res.mat.breakable && res.mat.dissolvable && res.mat.collideType == CollideType.NONE,
            "Custom sound / grabbable / destructible / dissolves / not collidable round-trip");
        check(res.shape.stickiness == 1 && res.shape.isStatic, "Stickable and static are set on the plan's shape");
        RMaterial back = Objects.requireNonNull(CustomMaterial.Physics.of(res.mat)).toMaterial();
        check(back.density == 4.5f && back.soundEnum == AudioMaterial.GLASS.getValue(), "Physics.of(mat).toMaterial() is stable");

        // 5. Same as the base.
        r = request("Keep Physics", CustomMaterial.BaseKind.MOD, base);
        r.physicsKind = CustomMaterial.PhysicsKind.KEEP;
        res = build(work, r, "keep");
        check(res.mat.soundEnum == AudioMaterial.WOOD.getValue() && res.mat.density == 2.0f, "Same-as-base physics copies the base's .mat");

        // 6. A .gmat file: a plan in the real layout is generated.
        File gmatFile = work.resolve("standin.gmat").toFile();
        Files.write(gmatFile.toPath(), new Mod(base).extract(standIn.gmat()));
        r = request("Gmat Material", CustomMaterial.BaseKind.GMAT, gmatFile);
        r.physicsKind = CustomMaterial.PhysicsKind.CUSTOM;
        res = build(work, r, "gmat");
        check(res.thing.hasPart(Part.BODY) && res.thing.hasPart(Part.POS) && res.thing.hasPart(Part.GENERATED_MESH) && res.thing.hasPart(Part.SHAPE), "Generated plan has the real material's four parts");
        check(res.revision.getHead() == CustomMaterial.PLAN_REVISION, "...at the real plan revision 0x397");
        check(res.gmat.shaders.length == 10 && MeshTexturer.findDiffuseSlot(res.gmat) == 0 &&
              !res.gmat.textures[0].getSHA1().equals(standIn.diffuse()), "...with the gmat's shaders and its diffuse slot on the new texture");
        check(res.shape.polygon.vertices.length == 4 && res.shape.thickness == 90.0f && res.shape.bevelSize == 10.0f, "...a 200x200 shape like the real one");
        check(lastWarnings.stream().anyMatch(w -> w.contains("no bevel")), "...and says it has no bevel");

        // 7. Basic.
        r = request("Basic Material", CustomMaterial.BaseKind.BASIC, null);
        r.physicsKind = CustomMaterial.PhysicsKind.PRESET;
        r.preset = "wood";
        res = build(work, r, "basic");
        check(res.gmat.textures[0] != null && ModTemplates_find(res.mod, res.gmat.textures[0]) != null, "Basic gmat points at the new texture");
        check(lastWarnings.stream().anyMatch(w -> w.contains("no compiled PS4 shader")), "Basic warns it has no PS4 shader");

        // 8. Every preset builds a readable .mat.
        for (CustomMaterial.Preset preset : CustomMaterial.PRESETS)
        {
            RMaterial m = new SerializedResource(SerializedResource.compress(preset.physics.toMaterial().build(new Revision(CustomMaterial.PLAN_REVISION), (byte) 7))).loadResource(RMaterial.class);
            check(m.density == preset.physics.density && AudioMaterial.fromValue(m.soundEnum) != null, "Preset " + preset.id + " .mat reads back");
        }

        // 9. Errors.
        expectError("no texture", () -> { CustomMaterial.Request e = request("E", CustomMaterial.BaseKind.BASIC, null); e.texture = null; CustomMaterial.build(e); });
        File garbage = work.resolve("garbage.mat").toFile();
        Files.write(garbage.toPath(), "not a mat".getBytes());
        expectError("a bad .mat file", () -> { CustomMaterial.Request e = request("E", CustomMaterial.BaseKind.BASIC, null); e.physicsKind = CustomMaterial.PhysicsKind.MAT_FILE; e.matFile = garbage; CustomMaterial.build(e); });
        expectError("a mod without a material plan", () -> CustomMaterial.build(request("E", CustomMaterial.BaseKind.MOD, garbage)));
        expectError("same-as-base without a base", () -> { CustomMaterial.Request e = request("E", CustomMaterial.BaseKind.BASIC, null); e.physicsKind = CustomMaterial.PhysicsKind.KEEP; CustomMaterial.build(e); });
        ResourceSystem.reset();
        try
        {
            CustomMaterial.build(request("Retail", CustomMaterial.BaseKind.RETAIL, null));
            check(false, "Retail base without game data is reported");
        }
        catch (TemplateBases.MissingBaseException ex)
        {
            check(ex.getMessage().contains("Load your game data") && ex.getMessage().contains("material-wood.mod"), "Retail base without game data: tells you to load game data");
        }
        check(CustomMaterial.gameMats().isEmpty(), "No game data: no game .mat list");

        TemplateBases.Spec spec = TemplateCatalog.load().retailBase(CustomMaterial.BASE_FILE);
        check(spec != null && spec.plan == CustomMaterial.BASE_PLAN && Arrays.stream(spec.requires).boxed().toList().containsAll(List.of(CustomMaterial.BASE_GMAT, CustomMaterial.BASE_MAT, CustomMaterial.BASE_BEVEL)),
            "templates.json lists the material base (plan g31701; gmat, .mat, bevel)");
    }

    interface Throwing { void run() throws Exception; }

    static void expectError(String what, Throwing action)
    {
        try { action.run(); check(false, "Error for " + what); }
        catch (IllegalArgumentException ex) { check(ex.getMessage() != null && !ex.getMessage().isBlank(), "Clear error for " + what + ": " + ex.getMessage()); }
        catch (Exception ex) { check(false, "Error for " + what + " should be an IllegalArgumentException, was " + ex); }
    }

    // ------------------------------------------------------------ real sample

    static JsonObject json(Object part, String... drop)
    {
        JsonObject o = GSON.toJsonTree(part).getAsJsonObject();
        for (String key : drop) o.remove(key);
        return o;
    }

    static void realSample(Path work, File sample) throws Exception
    {
        OUT.println("Real sample: " + sample + " (read only)");
        Mod real = new Mod(sample);
        Map<Long, FileDBRow> byGuid = new HashMap<>();
        for (FileDBRow row : real) byGuid.put(row.getGUID().getValue(), row);
        check(byGuid.size() == 7, "Sample has 7 rows (plan, gmat, mat, bevel, 2 textures, icon)");
        check(byGuid.containsKey(CustomMaterial.BASE_PLAN) && byGuid.get(CustomMaterial.BASE_GMAT).getPath().endsWith(".gmat") &&
              byGuid.get(CustomMaterial.BASE_MAT).getPath().endsWith(".mat") && byGuid.get(CustomMaterial.BASE_BEVEL).getPath().endsWith(".bev") &&
              byGuid.containsKey(CustomMaterial.BASE_DIFFUSE) && byGuid.containsKey(CustomMaterial.BASE_BUMP) && byGuid.containsKey(CustomMaterial.BASE_ICON),
            "The template's GUID constants are all in the real material");
        FileDBRow planRow = byGuid.get(CustomMaterial.BASE_PLAN);
        SerializedResource planResource = new SerializedResource(real.extract(planRow.getSHA1()));
        RPlan plan = planResource.loadResource(RPlan.class);
        Thing thing = plan.getThings()[0];
        check(planResource.getRevision().getHead() == CustomMaterial.PLAN_REVISION && planResource.getCompressionFlags() == CustomMaterial.COMPRESSION, "Real plan: revision 0x397, compression 7");
        check(plan.inventoryData.type.equals(EnumSet.of(InventoryObjectType.PRIMITIVE_MATERIAL)) && plan.inventoryData.location == CustomMaterial.MATERIALS_KEY &&
              plan.inventoryData.category == CustomMaterial.MATERIALS_KEY, "Real plan: PRIMITIVE_MATERIAL in the Materials key");
        PGeneratedMesh realMesh = thing.getPart(Part.GENERATED_MESH);
        PShape realShape = thing.getPart(Part.SHAPE);
        RGfxMaterial realGmat = new SerializedResource(real.extract(byGuid.get(CustomMaterial.BASE_GMAT).getSHA1())).loadResource(RGfxMaterial.class);
        check(MeshTexturer.findDiffuseSlot(realGmat) == 0 && realGmat.textures[0].getSHA1().equals(byGuid.get(CustomMaterial.BASE_DIFFUSE).getSHA1()) &&
              realGmat.textures[1].getSHA1().equals(byGuid.get(CustomMaterial.BASE_BUMP).getSHA1()), "Real gmat: slot 0 diffuse, slot 1 bump");
        boolean normalWire = realGmat.wires.stream().anyMatch(w -> w.boxTo == 0 && w.portTo == MeshTexturer.PORT_NORMAL && realGmat.boxes.get(w.boxFrom).isTexture() &&
            realGmat.boxes.get(w.boxFrom).getParameters()[5] == 1);
        check(normalWire, "Real gmat: bump texture is wired to the normal port (3)");
        check(realMesh.bevel.getSHA1().equals(byGuid.get(CustomMaterial.BASE_BEVEL).getSHA1()) && realShape.material.getSHA1().equals(byGuid.get(CustomMaterial.BASE_MAT).getSHA1()),
            "Real plan: bevel, gmat and .mat are by hash to those rows");
        RMaterial realMat = new SerializedResource(real.extract(byGuid.get(CustomMaterial.BASE_MAT).getSHA1())).loadResource(RMaterial.class);
        RMaterial presetWood = CustomMaterial.preset("wood").physics.toMaterial();
        check(realMat.density == presetWood.density && realMat.traction == presetWood.traction && realMat.restitution == presetWood.restitution &&
              realMat.slidingFriction == presetWood.slidingFriction && realMat.rollingFriction == presetWood.rollingFriction &&
              realMat.soundEnum == presetWood.soundEnum && realMat.grabbable == presetWood.grabbable, "Wood preset matches the real base_wood.mat");

        // Our output built on the real material.
        CustomMaterial.Request r = request("Real Based", CustomMaterial.BaseKind.MOD, sample);
        r.physicsKind = CustomMaterial.PhysicsKind.PRESET;
        r.preset = "wood";
        Result res = build(work, r, "real-based");
        check(res.rows == 5, "Built on the real material: 5 rows");
        check(json(res.shape, "material").equals(json(realShape, "material")), "Shape fields identical to the real plan's (except the .mat)");
        check(json(res.mesh, "gfxMaterial", "bevel", "planGUID").equals(json(realMesh, "gfxMaterial", "bevel", "planGUID")), "Generated mesh fields identical to the real plan's (except material/bevel)");
        check(json(res.thing.<PBody>getPart(Part.BODY)).equals(json(thing.<PBody>getPart(Part.BODY))), "Body identical to the real plan's");
        check(res.mesh.bevel.isGUID() && res.mesh.bevel.getGUID().getValue() == 10790, "Bevel is the real bevel's GUID (g10790)");
        check(Arrays.deepEquals(res.gmat.shaders, realGmat.shaders), "gmat shaders identical to the real gmat's");
        Set<SHA1> realHashes = new HashSet<>();
        for (FileDBRow row : real) realHashes.add(row.getSHA1());
        boolean disjoint = true;
        for (FileDBRow row : res.mod) disjoint &= !realHashes.contains(row.getSHA1());
        check(disjoint, "No retail row (texture, bump, .mat, bevel, icon, plan) is copied unchanged into the output");

        // Our generated plan against the real one.
        r = request("Real Layout", CustomMaterial.BaseKind.BASIC, null);
        r.physicsKind = CustomMaterial.PhysicsKind.PRESET;
        r.preset = "wood";
        Result synth = build(work, r, "real-layout");
        check(json(synth.shape, "material").equals(json(realShape, "material")), "Generated plan: shape identical to the real plan's: " + diff(json(synth.shape, "material"), json(realShape, "material")));
        check(json(synth.mesh, "gfxMaterial", "bevel", "planGUID").equals(json(realMesh, "gfxMaterial", "bevel", "planGUID")), "Generated plan: mesh identical to the real plan's: " + diff(json(synth.mesh, "gfxMaterial", "bevel", "planGUID"), json(realMesh, "gfxMaterial", "bevel", "planGUID")));
        check(json(synth.thing.<PBody>getPart(Part.BODY)).equals(json(thing.<PBody>getPart(Part.BODY))), "Generated plan: body identical: " + diff(json(synth.thing.<PBody>getPart(Part.BODY)), json(thing.<PBody>getPart(Part.BODY))));
        check(synth.plan.inventoryData.colour == plan.inventoryData.colour && synth.plan.inventoryData.locationIndex == plan.inventoryData.locationIndex &&
              synth.plan.inventoryData.primaryIndex == plan.inventoryData.primaryIndex && synth.plan.inventoryData.toolType == plan.inventoryData.toolType &&
              synth.plan.inventoryData.makeSizeProportional == plan.inventoryData.makeSizeProportional, "Generated plan: inventory details like the real plan's");

        // "Build Template Bases": a stand-in blurayguids.map + data.farc holding the real rows.
        ResourceSystem.reset();
        FileDB map = new FileDB(0x01480100);
        File farcFile = work.resolve("data.farc").toFile();
        Files.write(farcFile.toPath(), new byte[] { 0, 0, 0, 0, 0x46, 0x41, 0x52, 0x43 });
        FileArchive farc = new FileArchive(farcFile);
        Map<SHA1, GUID> guids = new HashMap<>();
        for (FileDBRow row : real) guids.put(row.getSHA1(), row.getGUID());
        for (FileDBRow row : real)
        {
            byte[] data = gameForm(real.extract(row.getSHA1()), guids);
            map.newFileDBRow(row.getPath(), row.getGUID()).setDetails(data);
            farc.add(data);
        }
        File mapFile = work.resolve("blurayguids.map").toFile();
        map.save(mapFile);
        farc.save();
        executables.BuildTemplateBases.loadGameData(List.of(mapFile), List.of(farcFile));
        TemplateCatalog catalog = TemplateCatalog.load();
        TemplateBases.Spec spec = catalog.retailBase(CustomMaterial.BASE_FILE);
        List<String> log = TemplateBases.buildAll(catalog);
        File built = TemplateBases.find(spec);
        check(built != null, "Build Template Bases builds " + CustomMaterial.BASE_FILE + " from game data" + (built == null ? ": " + log : ""));
        if (built != null)
        {
            Mod b = new Mod(built);
            check(rows(real).equals(new TreeSet<>(rows(b)).stream().toList()) || new TreeSet<>(rows(real)).equals(new TreeSet<>(rows(b))),
                "The built base has the real material's rows (GUID, path, SHA1, size): " + rows(b).size());
            boolean same = true;
            for (FileDBRow row : real) same &= Arrays.equals(real.extract(row.getSHA1()), b.extract(row.getSHA1()));
            check(same, "...and every resource byte-identical");
            // The template, with the retail base now built from (stand-in) game data.
            r = request("Retail Based", CustomMaterial.BaseKind.RETAIL, null);
            r.catalog = catalog;
            r.physicsKind = CustomMaterial.PhysicsKind.PRESET;
            r.preset = "wood";
            r.preferGameMat = true;
            Result viaBase = build(work, r, "retail-based");
            check(viaBase.rows == 5 && Arrays.deepEquals(viaBase.gmat.shaders, realGmat.shaders), "Template on the built retail base: 5 rows, shaders kept");
            CustomMaterial.GameMat found = CustomMaterial.gameMatFor(CustomMaterial.preset("wood"));
            check(found != null && found.guid().getValue() == CustomMaterial.BASE_MAT, "Wood preset finds the game's base_wood.mat (g10717) in loaded game data");
            check(Arrays.equals(viaBase.mod.extract(viaBase.matRow.getSHA1()), real.extract(byGuid.get(CustomMaterial.BASE_MAT).getSHA1())) && viaBase.matRow.getGUID().getValue() != CustomMaterial.BASE_MAT,
                "preferGameMat copies the game's .mat bytes as a new row (new GUID, nothing overridden)");
            check(CustomMaterial.gameMats().size() == 1, "gameMats() lists the .mat in loaded game data");
        }
        ResourceSystem.reset();
    }

    static String diff(JsonObject a, JsonObject b)
    {
        StringBuilder out = new StringBuilder();
        for (String key : new TreeSet<>(union(a, b)))
            if (!Objects.equals(a.get(key), b.get(key))) out.append(key).append(" ").append(a.get(key)).append(" vs ").append(b.get(key)).append("; ");
        return out.toString();
    }

    static Set<String> union(JsonObject a, JsonObject b)
    {
        Set<String> keys = new HashSet<>(a.keySet());
        keys.addAll(b.keySet());
        return keys;
    }

    static List<String> rows(Mod mod)
    {
        List<String> rows = new ArrayList<>();
        for (FileDBRow row : mod) rows.add("g" + row.getGUID().getValue() + " " + row.getPath() + " " + row.getSHA1() + " " + row.getSize());
        Collections.sort(rows);
        return rows;
    }

    static byte[] gameForm(byte[] data, Map<SHA1, GUID> guids)
    {
        if (data.length < 4 || data[3] != 'b') return data;
        SerializedResource resource;
        try { resource = new SerializedResource(data); }
        catch (Exception ex) { return data; }
        boolean changed = false;
        for (ResourceDescriptor dependency : resource.getDependencies())
        {
            if (dependency == null || !dependency.isHash() || !guids.containsKey(dependency.getSHA1())) continue;
            resource.replaceDependency(dependency, new ResourceDescriptor(guids.get(dependency.getSHA1()), dependency.getType()));
            changed = true;
        }
        return changed ? resource.compress(resource.getStream().getBuffer()) : data;
    }

    // ---------------------------------------------------------------------- GUI

    static void gui(Path work, File base, File screenshot) throws Exception
    {
        File texture = work.resolve("wood-texture.png").toFile(), output = work.resolve("gui-material.mod").toFile();
        javax.imageio.ImageIO.write(image(256, 0xB5651D, 0x6B3A10), "png", texture);
        Config.path = work.resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        Config.instance.reviewTemplatePlans = false;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        JMenuItem[] item = { null };
        onEdt(() ->
        {
            for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
                if (tk.getJMenuBar().getMenu(i) != null) walk(tk.getJMenuBar().getMenu(i), tk.getJMenuBar().getMenu(i).getText(), item);
        });
        check(item[0] != null, "File > New > From Template > Custom Material...");
        check(item[0] != null && item[0].getToolTipText() != null && item[0].getToolTipText().contains("physics"), "...has a tooltip");

        EventQueue.invokeLater(item[0]::doClick);
        JDialog dialog = waitDialog(d -> "New Custom Material".equals(d.getTitle()));
        String[] names = { "cmTitle", "cmDescription", "cmAuthor", "cmTexture", "cmIcon", "cmBase", "cmBaseFile", "cmFlatBump", "cmPhysicsKind", "cmPreset", "cmPreferGame",
            "cmGameMat", "cmMatFile", "cmFriction", "cmRolling", "cmBounce", "cmDensity", "cmTraction", "cmSound", "cmGrabbable", "cmStickable", "cmDestructible",
            "cmDissolvable", "cmCollidable", "cmMovable", "cmStartFrom" };
        List<String> missing = new ArrayList<>(), noTip = new ArrayList<>();
        onEdt(() ->
        {
            for (String name : names)
            {
                JComponent c = component(dialog, name);
                if (c == null) missing.add(name); else if (c.getToolTipText() == null) noTip.add(name);
            }
        });
        check(missing.isEmpty(), "Dialog has every control" + (missing.isEmpty() ? "" : ": missing " + missing));
        check(noTip.isEmpty(), "Every control has a tooltip" + (noTip.isEmpty() ? "" : ": missing " + noTip));
        onEdt(() ->
        {
            JComboBox<?> kinds = (JComboBox<?>) component(dialog, "cmPhysicsKind");
            check(kinds.getItemCount() == 5, "Physics choices: preset, game .mat, .mat file, custom, same as base");
            JComboBox<?> bases = (JComboBox<?>) component(dialog, "cmBase");
            check(bases.getSelectedItem() == CustomMaterial.BaseKind.BASIC, "Without game data or a built base the default base is Basic (with its warning)");
            check(String.valueOf(((JLabel) component(dialog, "cmBaseStatus")).getText()).contains("compiled shader"), "Status line explains the shader");
            JComboBox<?> presets = (JComboBox<?>) component(dialog, "cmPreset");
            check(presets.getItemCount() == CustomMaterial.PRESETS.size() && presets.getItemCount() >= 9, "Preset list: " + presets.getItemCount());
            JTextField friction = (JTextField) component(dialog, "cmFriction");
            check(!friction.isShowing(), "Custom physics fields are hidden until Custom physics is chosen");
            kinds.setSelectedItem(CustomMaterial.PhysicsKind.CUSTOM);
            check(friction.isShowing(), "Choosing Custom physics shows the fields");
            ((JComboBox<?>) component(dialog, "cmStartFrom")).setSelectedItem(CustomMaterial.preset("rubber"));
            check(((JTextField) component(dialog, "cmBounce")).getText().equals("0.8") && ((JComboBox<?>) component(dialog, "cmSound")).getSelectedItem() == AudioMaterial.RUBBER,
                "Start from a preset fills the fields");
            ((JTextField) component(dialog, "cmFriction")).setText("0.55");
            ((JTextField) component(dialog, "cmDensity")).setText("3.25");
            ((JCheckBox) component(dialog, "cmGrabbable")).setSelected(true);
            ((JCheckBox) component(dialog, "cmStickable")).setSelected(true);
        });

        // No texture: a message, then the dialog comes back.
        clickButton(dialog, "OK");
        JDialog error = waitDialog(d -> "New from Template".equals(d.getTitle()));
        String[] message = { "" };
        onEdt(() -> { for (JLabel l : find(error, JLabel.class)) message[0] += l.getText(); });
        check(message[0].contains("Pick the texture"), "No texture: asks for one (" + message[0] + ")");
        clickButton(error, "OK");

        JDialog again = waitDialog(d -> "New Custom Material".equals(d.getTitle()));
        onEdt(() ->
        {
            ((JTextField) component(again, "cmTitle")).setText("GUI Wood");
            ((JTextField) component(again, "cmTexture")).setText(texture.getAbsolutePath());
            JComboBox<CustomMaterial.BaseKind> bases = (JComboBox<CustomMaterial.BaseKind>) component(again, "cmBase");
            bases.setSelectedItem(CustomMaterial.BaseKind.MOD);
            ((JTextField) component(again, "cmBaseFile")).setText(base.getAbsolutePath());
            check(((JTextField) component(again, "cmBaseFile")).isEnabled(), "A file base enables the base file field");
        });
        Thread.sleep(300);
        screenshot.getParentFile().mkdirs();
        onEdt(() ->
        {
            // Show the preset view in the screenshot.
            ((JComboBox<?>) component(again, "cmPhysicsKind")).setSelectedItem(CustomMaterial.PhysicsKind.PRESET);
            ((JComboBox<?>) component(again, "cmPreset")).setSelectedItem(CustomMaterial.preset("wood"));
            again.validate();
            Container content = again.getContentPane();
            BufferedImage image = new BufferedImage(content.getWidth(), content.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            content.printAll(g);
            g.dispose();
            javax.imageio.ImageIO.write(image, "png", screenshot);
            // Back to the custom physics we want built.
            ((JComboBox<?>) component(again, "cmPhysicsKind")).setSelectedItem(CustomMaterial.PhysicsKind.CUSTOM);
        });
        check(screenshot.isFile() && screenshot.length() > 5000, "Screenshot written: " + screenshot);
        clickButton(again, "OK");
        chooseFile(output);
        JDialog result = waitDialog(d -> "New from Template".equals(d.getTitle()) && !find(d, JTextArea.class).isEmpty());
        String[] text = { "" };
        onEdt(() -> { for (JTextArea a : find(result, JTextArea.class)) text[0] += a.getText(); });
        check(text[0].contains("Wrote gui-material.mod") && text[0].contains("Popit material") && text[0].contains("custom settings"), "Result lists what was built");
        clickButton(result, "No");
        check(output.isFile(), "Wrote " + output.getName());
        Result res = read(output);
        check(res.rows == 5 && res.plan.inventoryData.type.contains(InventoryObjectType.PRIMITIVE_MATERIAL), "GUI mod: 5 rows, a Popit material");
        check(res.mat.slidingFriction == 0.55f && res.mat.density == 3.25f && res.mat.grabbable && res.shape.stickiness == 1 && res.mat.soundEnum == AudioMaterial.RUBBER.getValue(),
            "GUI custom physics reach the .mat and shape");
        check(res.plan.inventoryData.userCreatedDetails != null && "GUI Wood".equals(res.plan.inventoryData.userCreatedDetails.name), "GUI name is in the plan");
        ModTemplates.saveAndCheck(new Mod(output), work.resolve("reopen.mod").toFile());
        check(true, "The mod reopens and saves cleanly");
    }

    static void walk(JMenu menu, String path, JMenuItem[] item)
    {
        for (Component c : menu.getMenuComponents())
        {
            if (c instanceof JMenu sub) walk(sub, path + " > " + sub.getText(), item);
            else if (c instanceof JMenuItem mi && path.endsWith("From Template") && mi.getText().equals("Custom Material...")) item[0] = mi;
        }
    }

    static JComponent component(Container root, String name)
    {
        for (Component c : root.getComponents())
        {
            if (c instanceof JComponent j && name.equals(j.getName())) return j;
            if (c instanceof Container container) { JComponent found = component(container, name); if (found != null) return found; }
        }
        return null;
    }

    static void chooseFile(File file) throws Exception
    {
        JDialog dialog = waitDialog(d -> !find(d, JFileChooser.class).isEmpty());
        onEdt(() ->
        {
            JFileChooser chooser = find(dialog, JFileChooser.class).get(0);
            chooser.setSelectedFile(file);
            chooser.approveSelection();
        });
    }

    static void clickButton(JDialog dialog, String text) throws Exception
    {
        onEdt(() ->
        {
            for (JButton button : find(dialog, JButton.class))
                if (text.equals(button.getText())) { button.doClick(); return; }
            throw new IllegalStateException("No button " + text + " in " + dialog.getTitle() + ": " + find(dialog, JButton.class).stream().map(AbstractButton::getText).toList());
        });
    }

    static final Set<JDialog> handled = Collections.newSetFromMap(new IdentityHashMap<>());

    static JDialog waitDialog(Predicate<JDialog> match) throws Exception
    {
        long end = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < end)
        {
            for (Window w : Window.getWindows())
                if (w instanceof JDialog d && d.isShowing() && !handled.contains(d) && match.test(d))
                {
                    Thread.sleep(300);
                    handled.add(d);
                    return d;
                }
            Thread.sleep(100);
        }
        StringBuilder open = new StringBuilder();
        for (Window w : Window.getWindows()) if (w.isShowing() && w instanceof Dialog d) open.append(d.getTitle()).append("; ");
        throw new IllegalStateException("Timed out waiting for a dialog; open: " + open);
    }

    interface Action { void run() throws Exception; }

    static void onEdt(Action action) throws Exception
    {
        Exception[] error = { null };
        EventQueue.invokeAndWait(() -> { try { action.run(); } catch (Exception ex) { error[0] = ex; } });
        if (error[0] != null) throw error[0];
    }

    static <T extends Component> List<T> find(Container root, Class<T> type)
    {
        ArrayList<T> found = new ArrayList<>();
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c)) found.add(type.cast(c));
            if (c instanceof Container container) found.addAll(find(container, type));
        }
        return found;
    }
}
