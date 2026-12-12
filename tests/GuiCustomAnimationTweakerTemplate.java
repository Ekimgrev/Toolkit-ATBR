import configurations.Config;
import cwlib.enums.InventoryObjectType;
import cwlib.enums.Part;
import cwlib.enums.SwitchType;
import cwlib.enums.ToolType;
import cwlib.enums.ResourceType;
import cwlib.io.imports.TextureEncoder;
import cwlib.io.imports.anim.*;
import cwlib.resources.RAnimation;
import cwlib.resources.RPlan;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.inventory.UserCreatedDetails;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PAnimationTweak;
import cwlib.structs.things.parts.PPos;
import cwlib.structs.things.parts.PSequencer;
import cwlib.structs.things.parts.PMicrochip;
import cwlib.structs.things.parts.PSwitch;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector4f;
import toolkit.templates.CustomAnimationTweaker;
import toolkit.templates.ModTemplates;
import toolkit.templates.TemplateBases;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.Math;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * Tests the Custom Animation Tweaker template (File > New > From Template > Custom Animation Tweaker...), under xvfb:
 * <pre>
 * xvfb-run -a -s "-screen 0 1600x1000x24" java -cp toolkit/target/toolkit-0.1.jar tests/GuiCustomAnimationTweakerTemplate.java [work-dir] [screenshot.png]
 * </pre>
 * A synthetic Animation Tweaker base, synthetic Mixamo .fbx / .glb files and .anim files are made here and always run.
 * The private references /workspace/anim-debug/anim-tweaker.bin (a real LBP3 PS4 Animation Tweaker) and
 * mixamo-sample.fbx are used when present (skipped otherwise); they are only read, never copied or committed.
 */
public class GuiCustomAnimationTweakerTemplate
{
    static final java.io.PrintStream OUT = System.out;
    static int failures = 0;
    static final File PRIVATE_TWEAKER = new File("/workspace/anim-debug/anim-tweaker.bin");
    static final File PRIVATE_FBX = new File("/workspace/anim-debug/mixamo-sample.fbx");
    static final Revision REV = new Revision(0x21803f9);

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    // ---------- synthetic humanoid, FBX and .glb writers (as in GuiAnimationImport) ----------
    // ---------- synthetic humanoid (Y-up, cm, facing +Z, character's left = +X) ----------
    record J(String name, String parent, double x, double y, double z) { }

    static List<J> humanoid()
    {
        List<J> j = new ArrayList<>();
        j.add(new J("Hips", null, 0, 100, 0));
        j.add(new J("Spine", "Hips", 0, 10, 0)); j.add(new J("Spine1", "Spine", 0, 10, 0)); j.add(new J("Spine2", "Spine1", 0, 10, 0));
        j.add(new J("Neck", "Spine2", 0, 15, 0)); j.add(new J("Head", "Neck", 0, 10, 0));
        for (int s = 0; s < 2; s++)
        {
            String S = s == 0 ? "Left" : "Right"; double m = s == 0 ? 1 : -1;
            j.add(new J(S + "Shoulder", "Spine2", 5 * m, 12, 0)); j.add(new J(S + "Arm", S + "Shoulder", 10 * m, 0, 0));
            j.add(new J(S + "ForeArm", S + "Arm", 25 * m, 0, 0)); j.add(new J(S + "Hand", S + "ForeArm", 25 * m, 0, 0));
            j.add(new J(S + "HandThumb1", S + "Hand", 3 * m, 0, 3)); j.add(new J(S + "HandIndex1", S + "Hand", 8 * m, 0, 2));
            j.add(new J(S + "HandMiddle1", S + "Hand", 8 * m, 0, 0)); j.add(new J(S + "HandRing1", S + "Hand", 8 * m, 0, -2));
            j.add(new J(S + "HandPinky1", S + "Hand", 7 * m, 0, -4));
            j.add(new J(S + "UpLeg", "Hips", 9 * m, -5, 0)); j.add(new J(S + "Leg", S + "UpLeg", 0, -42, 0));
            j.add(new J(S + "Foot", S + "Leg", 0, -42, 0)); j.add(new J(S + "ToeBase", S + "Foot", 0, -8, 12));
        }
        return j;
    }

    static final Map<String, String> UNREAL = new LinkedHashMap<>();
    static
    {
        String[][] t = { { "Hips", "pelvis" }, { "Spine", "spine_01" }, { "Spine1", "spine_02" }, { "Spine2", "spine_03" },
            { "Neck", "neck_01" }, { "Head", "head" } };
        for (String[] p : t) UNREAL.put(p[0], p[1]);
        for (String[] s : new String[][] { { "Left", "l" }, { "Right", "r" } })
        {
            String S = s[0], x = "_" + s[1];
            UNREAL.put(S + "Shoulder", "clavicle" + x); UNREAL.put(S + "Arm", "upperarm" + x); UNREAL.put(S + "ForeArm", "lowerarm" + x);
            UNREAL.put(S + "Hand", "hand" + x); UNREAL.put(S + "HandThumb1", "thumb_01" + x); UNREAL.put(S + "HandIndex1", "index_01" + x);
            UNREAL.put(S + "HandMiddle1", "middle_01" + x); UNREAL.put(S + "HandRing1", "ring_01" + x); UNREAL.put(S + "HandPinky1", "pinky_01" + x);
            UNREAL.put(S + "UpLeg", "thigh" + x); UNREAL.put(S + "Leg", "calf" + x); UNREAL.put(S + "Foot", "foot" + x); UNREAL.put(S + "ToeBase", "ball" + x);
        }
    }

    static final int FRAMES = 31;
    /** Animated values at frame f (1 s at 30 fps): hips translation, LeftArm Z, LeftForeArm Y, Spine X (degrees). */
    static double[] anim(int f)
    {
        double a = f / 30.0;
        return new double[] { 20 * a, 100 + 3 * Math.sin(a * Math.PI * 2), 5 * a, -60 * a, 45 * a, 20 * a };
    }

    // ---------- binary FBX writer (7400) ----------
    static final class FNode
    {
        final String name; final List<Object> props = new ArrayList<>(); final List<FNode> kids = new ArrayList<>();
        FNode(String n, Object... p) { name = n; props.addAll(Arrays.asList(p)); }
        FNode add(FNode k) { kids.add(k); return this; }
    }

    static byte[] props(List<Object> props)
    {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (Object p : props)
        {
            ByteBuffer b;
            if (p instanceof Long l) { b = le(9); b.put((byte) 'L').putLong(l); }
            else if (p instanceof Integer i) { b = le(5); b.put((byte) 'I').putInt(i); }
            else if (p instanceof Double d) { b = le(9); b.put((byte) 'D').putDouble(d); }
            else if (p instanceof String s) { byte[] sb = s.getBytes(StandardCharsets.UTF_8); b = le(5 + sb.length); b.put((byte) 'S').putInt(sb.length).put(sb); }
            else if (p instanceof long[] a) { b = le(13 + 8 * a.length); b.put((byte) 'l').putInt(a.length).putInt(0).putInt(8 * a.length); for (long v : a) b.putLong(v); }
            else if (p instanceof float[] a) { b = le(13 + 4 * a.length); b.put((byte) 'f').putInt(a.length).putInt(0).putInt(4 * a.length); for (float v : a) b.putFloat(v); }
            else throw new IllegalArgumentException(String.valueOf(p));
            o.writeBytes(b.array());
        }
        return o.toByteArray();
    }

    static ByteBuffer le(int n) { return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN); }

    static void write(ByteArrayOutputStream out, FNode n)
    {
        byte[] p = props(n.props), name = n.name.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream kids = new ByteArrayOutputStream();
        int start = out.size() + 13 + name.length + p.length;
        for (FNode k : n.kids)
        {
            ByteArrayOutputStream tmp = new ByteArrayOutputStream();
            tmp.writeBytes(new byte[start + kids.size()]); // offsets are absolute
            write(tmp, k);
            byte[] all = tmp.toByteArray();
            kids.write(all, start + kids.size(), all.length - start - kids.size());
        }
        if (!n.kids.isEmpty()) kids.writeBytes(new byte[13]);
        int end = start + kids.size();
        ByteBuffer h = le(13); h.putInt(end).putInt(n.props.size()).putInt(p.length).put((byte) name.length);
        out.writeBytes(h.array()); out.writeBytes(name); out.writeBytes(p); out.writeBytes(kids.toByteArray());
    }

    static FNode p70(String key, double x, double y, double z)
    {
        return new FNode("P", key, key, "", "A", x, y, z);
    }

    static byte[] fbx(Map<String, String> rename)
    {
        List<J> sk = humanoid();
        Map<String, Long> ids = new HashMap<>();
        FNode objects = new FNode("Objects"), conns = new FNode("Connections");
        long id = 1000;
        for (J j : sk)
        {
            ids.put(j.name, ++id);
            String nm = rename == null ? "mixamorig:" + j.name : rename.get(j.name);
            objects.add(new FNode("Model", id, nm + "\0\1Model", "LimbNode").add(new FNode("Properties70").add(p70("Lcl Translation", j.x, j.y, j.z))));
        }
        for (J j : sk) conns.add(new FNode("C", "OO", ids.get(j.name), j.parent == null ? 0L : ids.get(j.parent)));
        long stack = ++id, layer = ++id;
        objects.add(new FNode("AnimationStack", stack, "Take 001\0\1AnimStack", ""));
        objects.add(new FNode("AnimationLayer", layer, "BaseLayer\0\1AnimLayer", ""));
        conns.add(new FNode("C", "OO", layer, stack));
        long[] times = new long[FRAMES];
        for (int f = 0; f < FRAMES; f++) times[f] = Math.round(f / 30.0 * FbxAnimationReader.KTIME);
        Object[][] channels = { { "Hips", "Lcl Translation", new int[] { 0, 1, 2 } }, { "LeftArm", "Lcl Rotation", new int[] { -1, -1, 3 } },
            { "LeftForeArm", "Lcl Rotation", new int[] { -1, 4, -1 } }, { "Spine", "Lcl Rotation", new int[] { 5, -1, -1 } } };
        for (Object[] ch : channels)
        {
            long cn = ++id;
            objects.add(new FNode("AnimationCurveNode", cn, (ch[1].equals("Lcl Translation") ? "T" : "R") + "\0\1AnimCurveNode", ""));
            conns.add(new FNode("C", "OO", cn, layer));
            conns.add(new FNode("C", "OP", cn, ids.get((String) ch[0]), (String) ch[1]));
            int[] src = (int[]) ch[2];
            for (int a = 0; a < 3; a++)
            {
                if (src[a] < 0) continue;
                float[] v = new float[FRAMES];
                for (int f = 0; f < FRAMES; f++) v[f] = (float) anim(f)[src[a]];
                long cv = ++id;
                objects.add(new FNode("AnimationCurve", cv, "\0\1AnimCurve", "").add(new FNode("KeyTime", (Object) times)).add(new FNode("KeyValueFloat", (Object) v)));
                conns.add(new FNode("C", "OP", cv, cn, "d|" + "XYZ".charAt(a)));
            }
        }
        FNode settings = new FNode("GlobalSettings").add(new FNode("Properties70").add(new FNode("P", "TimeMode", "enum", "", "", 6)));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(FbxReader.MAGIC.getBytes(StandardCharsets.ISO_8859_1));
        out.writeBytes(new byte[] { 0, 0x1a, 0 });
        out.writeBytes(le(4).putInt(7400).array());
        write(out, settings); write(out, objects); write(out, conns);
        out.writeBytes(new byte[13]);
        return out.toByteArray();
    }

    // ---------- .glb writer ----------
    static byte[] glb()
    {
        List<J> sk = humanoid();
        Map<String, Integer> idx = new HashMap<>();
        for (int i = 0; i < sk.size(); i++) idx.put(sk.get(i).name, i);
        int nj = sk.size();
        ByteBuffer bin = le(4 * FRAMES * (1 + 3 + 4) + 64 * nj);
        for (int f = 0; f < FRAMES; f++) bin.putFloat(f / 30f);
        for (int f = 0; f < FRAMES; f++) { double[] a = anim(f); bin.putFloat((float) a[0]).putFloat((float) a[1]).putFloat((float) a[2]); }
        for (int f = 0; f < FRAMES; f++)
        {
            double h = Math.toRadians(anim(f)[3]) / 2;
            bin.putFloat(0).putFloat(0).putFloat((float) Math.sin(h)).putFloat((float) Math.cos(h));
        }
        for (int i = 0; i < nj; i++) for (int k = 0; k < 16; k++) bin.putFloat(k % 5 == 0 ? 1 : 0); // identity inverse bind matrices
        StringBuilder nodes = new StringBuilder();
        for (int i = 0; i < sk.size(); i++)
        {
            J j = sk.get(i);
            List<Integer> kids = new ArrayList<>();
            for (int k = 0; k < sk.size(); k++) if (j.name.equals(sk.get(k).parent)) kids.add(k);
            if (i > 0) nodes.append(',');
            nodes.append(String.format(Locale.ROOT, "{\"name\":\"mixamorig:%s\",\"translation\":[%f,%f,%f]%s}", j.name, j.x, j.y, j.z,
                kids.isEmpty() ? "" : ",\"children\":" + kids));
        }
        StringBuilder joints = new StringBuilder();
        for (int i = 0; i < sk.size(); i++) joints.append(i == 0 ? "" : ",").append(i);
        int n = FRAMES;
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[" + nodes + "]," +
            "\"skins\":[{\"inverseBindMatrices\":3,\"joints\":[" + joints + "]}]," +
            "\"buffers\":[{\"byteLength\":" + bin.capacity() + "}]," +
            "\"bufferViews\":[{\"buffer\":0,\"byteOffset\":0,\"byteLength\":" + 4 * n + "},{\"buffer\":0,\"byteOffset\":" + 4 * n + ",\"byteLength\":" + 12 * n +
            "},{\"buffer\":0,\"byteOffset\":" + 16 * n + ",\"byteLength\":" + 16 * n + "},{\"buffer\":0,\"byteOffset\":" + 32 * n + ",\"byteLength\":" + 64 * nj + "}]," +
            "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":" + n + ",\"type\":\"SCALAR\",\"min\":[0],\"max\":[1]}," +
            "{\"bufferView\":1,\"componentType\":5126,\"count\":" + n + ",\"type\":\"VEC3\"},{\"bufferView\":2,\"componentType\":5126,\"count\":" + n + ",\"type\":\"VEC4\"},{\"bufferView\":3,\"componentType\":5126,\"count\":" + nj + ",\"type\":\"MAT4\"}]," +
            "\"animations\":[{\"name\":\"Walk\",\"samplers\":[{\"input\":0,\"output\":1},{\"input\":0,\"output\":2}]," +
            "\"channels\":[{\"sampler\":0,\"target\":{\"node\":" + idx.get("Hips") + ",\"path\":\"translation\"}},{\"sampler\":1,\"target\":{\"node\":" +
            idx.get("LeftArm") + ",\"path\":\"rotation\"}}]}]}";
        byte[] js = json.getBytes(StandardCharsets.UTF_8);
        int jl = (js.length + 3) & ~3;
        ByteBuffer out = le(12 + 8 + jl + 8 + bin.capacity());
        out.putInt(0x46546C67).putInt(2).putInt(out.capacity());
        out.putInt(jl).putInt(0x4E4F534A).put(js);
        for (int i = js.length; i < jl; i++) out.put((byte) ' ');
        out.putInt(bin.capacity()).putInt(0x004E4942).put(bin.array());
        return out.array();
    }

    /** A synthetic Bip01 target: Z-up, 0.4 scale, arms in an A-pose (so alignment has work to do). */
    static TargetSkeleton syntheticTarget()
    {
        Map<String, String> toBip = BoneMapping.mixamoTable();
        List<J> sk = humanoid();
        List<String> names = new ArrayList<>(List.of("Dummy01"));
        for (J j : sk) if (!j.name.equals("Spine2")) names.add(toBip.get(j.name));
        TargetSkeleton t = new TargetSkeleton("synthetic", names.size());
        for (int i = 0; i < names.size(); i++)
        {
            t.names[i] = names.get(i); t.hashes[i] = RAnimation.calculateAnimationHash(names.get(i));
            t.restR[i] = new Quaterniond(); t.restS[i] = new Vector3d(1, 1, 1);
        }
        t.parents[0] = -1; t.restT[0] = new Vector3d();
        double h = Math.sqrt(0.5);
        t.restR[0] = new Quaterniond(Math.sin(Math.PI / 4), 0, 0, Math.cos(Math.PI / 4)); // Y-up -> Z-up
        for (J j : sk)
        {
            if (j.name.equals("Spine2")) continue;
            int i = names.indexOf(toBip.get(j.name));
            String parent = j.parent == null ? "Dummy01" : toBip.get(j.parent.equals("Spine2") ? "Spine1" : j.parent);
            t.parents[i] = names.indexOf(parent);
            Vector3d v = new Vector3d(j.x, j.y, j.z).mul(0.4);
            if (j.name.equals("Neck") || j.name.contains("Shoulder")) v.y += 4; // Spine2 folded into Spine1
            if (j.name.endsWith("ForeArm")) v.set(v.x * h, -Math.abs(v.x) * h, 0); // A-pose
            t.restT[i] = v;
        }
        return t;
    }

    // ---------- synthetic Animation Tweaker base ----------

    static byte[] baseAnim, baseIcon;

    static RAnimation retargetGlb(byte[] glb, Path work, AnimationRetargeter.Options o) throws Exception
    {
        Path file = work.resolve("tmp-" + System.nanoTime() + ".glb");
        Files.write(file, glb);
        SourceRig src = GltfAnimationReader.read(file);
        TargetSkeleton t = syntheticTarget();
        return AnimationRetargeter.retarget(src, t, BoneMapping.auto(src.names(), new LinkedHashSet<>(Arrays.asList(t.names))), o).animation;
    }

    static File makeBase(Path work, String name, long planGuid) throws Exception
    {
        AnimationRetargeter.Options o = new AnimationRetargeter.Options();
        o.hipScale = 0.5;
        RAnimation a = retargetGlb(glb(), work, o);
        // Give the base face morphs, like Sackboy's animations.
        a.morphCount = 3;
        a.packedMorph = new float[] { 0.1f, 0.2f, 0.3f };
        a.morphsAnimated = new byte[0];
        baseAnim = SerializedResource.compress(a.build(new Revision(0x37b), (byte) 7));
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics(); g.setColor(Color.ORANGE); g.fillRect(0, 0, 64, 64); g.dispose();
        baseIcon = TextureEncoder.encode(img, TextureEncoder.FLAG_PS4, 64).data();
        Thing thing = new Thing(2);
        thing.setPart(Part.POS, new PPos());
        PAnimationTweak tweak = new PAnimationTweak();
        tweak.anim = new ResourceDescriptor(SHA1.fromBuffer(baseAnim), ResourceType.ANIMATION);
        tweak.animPos = 0.43f;
        tweak.animBlendTime = 0.25833333f;
        tweak.animToOverride = 46;
        tweak.containerType = 6;
        tweak.actorName = "";
        tweak.yawRate = 0.20943952f;
        thing.setPart(Part.ANIMATION_TWEAK, tweak);
        InventoryItemDetails d = new InventoryItemDetails();
        d.type = EnumSet.of(InventoryObjectType.USER_OBJECT);
        d.colour = 8289379;
        d.locationIndex = -1; d.categoryIndex = -1;
        d.userCreatedDetails = new UserCreatedDetails("Stand-in Tweaker", "");
        d.icon = new ResourceDescriptor(SHA1.fromBuffer(baseIcon), ResourceType.TEXTURE);
        RPlan plan = new RPlan(REV, (byte) 7, thing, d);
        byte[] planData = SerializedResource.compress(plan.build(REV, (byte) 7));
        Mod mod = new Mod();
        mod.add("bundles/resources/texture/standin.tex", baseIcon, new GUID(1572864));
        mod.add("bundles/resources/animation/standin.anim", baseAnim, new GUID(1572865));
        mod.add("bundles/resources/plan/standin.plan", planData, new GUID(planGuid));
        mod.getConfig().title = "Stand-in Tweaker";
        File file = work.resolve(name).toFile();
        if (!mod.save(file)) throw new IllegalStateException("couldn't save the stand-in base");
        return file;
    }

    // ---------- checks on a built mod ----------

    record Built(Mod mod, FileDBRow planRow, FileDBRow animRow, RPlan plan, List<PAnimationTweak> tweaks, RAnimation anim, SerializedResource planRes) { }

    static Built verify(String label, File output, File baseFile) throws Exception
    {
        Mod out = new Mod(output), base = new Mod(baseFile);
        FileDBRow planRow = null, animRow = null;
        for (FileDBRow row : out)
        {
            if (row.getPath().endsWith(".plan")) planRow = row;
            if (row.getPath().endsWith(".anim")) animRow = row;
        }
        check(planRow != null && animRow != null, label + ": has a .plan and an .anim row");
        Set<Long> baseGuids = new HashSet<>();
        Set<SHA1> baseAnimHashes = new HashSet<>(), baseHashes = new HashSet<>();
        for (FileDBRow row : base)
        {
            baseGuids.add(row.getGUID().getValue());
            baseHashes.add(row.getSHA1());
            if (row.getPath().endsWith(".anim")) baseAnimHashes.add(row.getSHA1());
        }
        check(!baseGuids.contains(planRow.getGUID().getValue()) && !baseGuids.contains(animRow.getGUID().getValue()) &&
              planRow.getGUID().getValue() >= 0x800000L && animRow.getGUID().getValue() >= 0x800000L,
            label + ": new GUIDs (plan g" + planRow.getGUID().getValue() + ", anim g" + animRow.getGUID().getValue() + ")");
        check(!baseHashes.contains(planRow.getSHA1()) && !baseHashes.contains(animRow.getSHA1()), label + ": new hashes for the plan and .anim");
        boolean noOld = true;
        for (FileDBRow row : out) noOld &= !baseAnimHashes.contains(row.getSHA1());
        check(noOld, label + ": no row carries the base's animation bytes");
        SerializedResource planRes = new SerializedResource(out.extract(planRow.getSHA1()));
        RPlan plan = planRes.loadResource(RPlan.class);
        List<PAnimationTweak> tweaks = new ArrayList<>();
        for (Thing t : plan.getThings()) if (t != null && t.hasPart(Part.ANIMATION_TWEAK)) tweaks.add(t.getPart(Part.ANIMATION_TWEAK));
        ResourceDescriptor want = new ResourceDescriptor(animRow.getSHA1(), ResourceType.ANIMATION);
        boolean points = !tweaks.isEmpty();
        for (PAnimationTweak t : tweaks) points &= want.equals(t.anim) && !t.anim.isGUID();
        check(points, label + ": every animation tweak part points at the new .anim by hash");
        boolean depNew = false, depOld = false;
        for (ResourceDescriptor d : planRes.getDependencies())
        {
            if (want.equals(d)) depNew = true;
            if (d.getSHA1() != null && baseAnimHashes.contains(d.getSHA1())) depOld = true;
        }
        check(depNew && !depOld, label + ": the plan depends on the new .anim and not the old one");
        SerializedResource animRes = new SerializedResource(out.extract(animRow.getSHA1()));
        check(animRes.getResourceType() == ResourceType.ANIMATION, label + ": the .anim row is an animation");
        RAnimation anim = animRes.loadResource(RAnimation.class);
        byte[] again = SerializedResource.compress(anim.build(animRes.getRevision(), animRes.getCompressionFlags()));
        RAnimation back = new SerializedResource(again).loadResource(RAnimation.class);
        boolean same = back.numFrames == anim.numFrames && back.bones.length == anim.bones.length && back.fps == anim.fps &&
            back.packedRotation.length == anim.packedRotation.length && back.morphCount == anim.morphCount;
        check(same && finite(anim) && finite(back), label + ": .anim round-trips (" + anim.bones.length + " bones, " + anim.numFrames +
            " frames at " + anim.fps + " fps, " + anim.morphCount + " morphs) with no NaN/Inf");
        ModTemplates.saveAndCheck(out, output.toPath().resolveSibling(output.getName() + ".reopen.mod").toFile());
        Built built = new Built(out, planRow, animRow, plan, tweaks, anim, planRes);
        goodies(label, built, animRes);
        return built;
    }

    /** Regressions from the first PS4 test: Goodies Bag, Sackboy tweak target, microchip layout, PS4 .anim. */
    static void goodies(String label, Built b, SerializedResource animRes)
    {
        InventoryItemDetails d = b.plan().inventoryData;
        check(d.type.equals(EnumSet.of(InventoryObjectType.USER_OBJECT)) && d.subType == 0 && d.toolType == ToolType.NONE && d.flags == 0 &&
              d.location == CustomAnimationTweaker.GOODIES_LOCATION && d.category == CustomAnimationTweaker.GOODIES_CATEGORY &&
              d.locationIndex == -1 && d.categoryIndex == -1 && d.titleKey == 0,
            label + ": Goodies Bag object (USER_OBJECT, sub type 0, tool type NONE, flags 0, location 0, category " + d.category + "), not Tools Bag");
        boolean tweak = !b.tweaks().isEmpty();
        for (PAnimationTweak t : b.tweaks())
            tweak &= t.animToOverride == 46 && t.containerType == 6 && t.subContainerIndex == 0 && t.type == 0 && t.containerFile == null &&
                     t.tweakMeshFile != null && t.tweakMeshFile.getValue() == 1087 && t.cachedMeshFile != null && t.cachedMeshFile.getValue() == 1087 &&
                     t.actorName != null && t.anim != null;
        check(tweak, label + ": tweak targets Sackboy (anim to override 46, container type 6, tweak/cached mesh g1087) with the .anim set");
        boolean layout = true;
        Set<Integer> all = new HashSet<>();
        for (Thing t : b.plan().getThings()) if (t != null) all.add(t.UID);
        for (Thing t : b.plan().getThings())
        {
            if (t == null || !t.hasPart(Part.ANIMATION_TWEAK)) continue;
            PSwitch sw = t.getPart(Part.SWITCH);
            PMicrochip chip = t.getPart(Part.MICROCHIP);
            PSequencer seq = t.getPart(Part.SEQUENCER);
            Thing board = chip == null || chip.circuitBoardThing == null ? null : byUid(b.plan(), chip.circuitBoardThing.UID);
            Thing head = t.groupHead == null ? null : byUid(b.plan(), t.groupHead.UID);
            boolean ok = sw != null && sw.type == SwitchType.MICROCHIP && board != null &&
                      board.hasPart(Part.SWITCH) && ((PSwitch) board.getPart(Part.SWITCH)).type == SwitchType.CIRCUIT_BOARD &&
                      board.parent != null && board.parent.UID == t.UID && seq != null && seq.animationSequencer && t.hasPart(Part.GROUP) && t.hasPart(Part.POS) &&
                      head != null && head.hasPart(Part.GROUP) && !t.hidden;
            if (!ok) OUT.println("     layout: switch " + (sw == null ? null : sw.type) + ", board " + board + ", board parent " + (board == null || board.parent == null ? null : board.parent.UID) +
                ", sequencer " + (seq != null && seq.animationSequencer) + ", group " + t.hasPart(Part.GROUP) + ", head " + head + ", things " + all);
            layout &= ok;
        }
        check(layout, label + ": tweak Thing is a microchip (switch, circuit board Thing, animation sequencer, group) inside a capture group");
        RAnimation a = b.anim();
        int v = animRes.getRevision().getVersion();
        check(v >= 0x378 && v <= 0x3b1 && animRes.getCompressionFlags() == 7,
            label + ": .anim is packed-format revision 0x" + Integer.toHexString(animRes.getRevision().getHead()) + ", compression " + animRes.getCompressionFlags());
        boolean links = true;
        for (int p = 0; p < a.bones.length; p++)
        {
            List<Integer> kids = new ArrayList<>();
            for (int c = 0; c < a.bones.length; c++) if (a.bones[c].parent == p) kids.add(c);
            Collections.reverse(kids);
            List<Integer> chain = new ArrayList<>();
            for (int c = a.bones[p].firstChild; c >= 0 && c < a.bones.length && chain.size() <= a.bones.length; c = a.bones[c].nextSibling) chain.add(c);
            links &= chain.equals(kids);
        }
        check(links, label + ": .anim bone tree links (first child / next sibling) are complete and in the game's order");
    }

    /**
     * A stand-in for the game's own Animation Tweaker (g231773) as Build Template Bases extracts it: a Tools Bag
     * gadget (GADGET, a tool type, sub type, flags), one bare Thing with an unbound tweak part and no .anim.
     */
    static File makeRetailGadget(Path work, String name) throws Exception
    {
        Thing thing = new Thing(1);
        thing.setPart(Part.POS, new PPos());
        PAnimationTweak tweak = new PAnimationTweak();
        tweak.anim = null;
        tweak.animToOverride = 0;
        tweak.containerType = 0;
        tweak.actorName = null;
        thing.setPart(Part.ANIMATION_TWEAK, tweak);
        InventoryItemDetails d = new InventoryItemDetails();
        d.type = EnumSet.of(InventoryObjectType.GADGET);
        d.subType = 0x200;
        d.toolType = ToolType.CURSOR;
        d.flags = 3;
        d.titleKey = 1234; d.descriptionKey = 5678;
        d.location = 99; d.category = 77;
        d.icon = new ResourceDescriptor(new GUID(15525), ResourceType.TEXTURE);
        RPlan plan = new RPlan(REV, (byte) 7, thing, d);
        byte[] planData = SerializedResource.compress(plan.build(REV, (byte) 7));
        Mod mod = new Mod();
        mod.add("gamedata/tools/animation_tweaker.plan", planData, new GUID(CustomAnimationTweaker.BASE_PLAN));
        mod.getConfig().title = "Retail gadget stand-in";
        File file = work.resolve(name).toFile();
        if (!mod.save(file)) throw new IllegalStateException("couldn't save the retail gadget stand-in");
        return file;
    }

    static Thing byUid(RPlan plan, int uid)
    {
        for (Thing t : plan.getThings()) if (t != null && t.UID == uid) return t;
        return null;
    }

    static boolean near(float[] a, float[] b)
    {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (Math.abs(a[i] - b[i]) > 1e-3) return false;
        return true;
    }

    static boolean finite(RAnimation a)
    {
        for (Vector4f[] arr : List.of(a.packedRotation, a.packedPosition, a.packedScale))
            for (Vector4f v : arr) if (v == null || !Float.isFinite(v.x) || !Float.isFinite(v.y) || !Float.isFinite(v.z) || !Float.isFinite(v.w)) return false;
        if (a.packedMorph != null) for (float f : a.packedMorph) if (!Float.isFinite(f)) return false;
        return true;
    }

    static CustomAnimationTweaker.Request request(String title, CustomAnimationTweaker.BaseKind kind, File baseFile,
                                                  CustomAnimationTweaker.SourceKind source, File animation)
    {
        CustomAnimationTweaker.Request r = new CustomAnimationTweaker.Request();
        r.details = new ModTemplates.Details(title, "A test animation", "grevlar");
        r.base = kind; r.baseFile = baseFile; r.source = source; r.animationFile = animation;
        return r;
    }

    static File build(Path work, CustomAnimationTweaker.Request r, String name) throws Exception
    {
        ModTemplates.Output o = CustomAnimationTweaker.build(r);
        File f = work.resolve(name + ".mod").toFile();
        ModTemplates.saveAndCheck(o.mod(), f);
        for (String w : o.warnings()) OUT.println("     warning: " + w);
        return f;
    }

    // ---------- synthetic tests ----------

    static void synthetic(Path work) throws Exception
    {
        File base = makeBase(work, "stand-in-tweaker.mod", 1572866);
        File glbFile = work.resolve("mixamo-synthetic.glb").toFile(), fbxFile = work.resolve("mixamo-synthetic.fbx").toFile();
        Files.write(glbFile.toPath(), glb());
        Files.write(fbxFile.toPath(), fbx(null));
        File unrealFbx = work.resolve("unreal-synthetic.fbx").toFile();
        Files.write(unrealFbx.toPath(), fbx(UNREAL));

        // .glb, base's own .anim as the skeleton, custom playback.
        CustomAnimationTweaker.Request r = request("Synthetic Glb", CustomAnimationTweaker.BaseKind.MOD, base, CustomAnimationTweaker.SourceKind.IMPORT, glbFile);
        r.speed = 1.5f; r.blendTime = 0.5f; r.playbackLoop = false; r.resetOnInactive = false; r.start = 0.1f; r.end = 0.9f;
        ModTemplates.Output out = CustomAnimationTweaker.build(r);
        check(String.join("\n", out.log()).contains(CustomAnimationTweaker.WARNING_TEXT), "Mixamo import logs the Mixamo-for-Sackboy guarantee");
        File glbMod = work.resolve("synthetic-glb.mod").toFile();
        ModTemplates.saveAndCheck(out.mod(), glbMod);
        Built b = verify("Synthetic .glb", glbMod, base);
        PAnimationTweak t = b.tweaks().get(0);
        check(t.animSpeed == 1.5f && t.animBlendTime == 0.5f && !t.animLoop && !t.animResetOnInactive && t.animStart == 0.1f && t.animEnd == 0.9f &&
              t.animPos == 0.1f, "Synthetic .glb: playback fields written (speed, blend, loop, reset, start/end, position reset)");
        check(t.animToOverride == 46 && t.containerType == 6 && Math.abs(t.yawRate - 0.20943952f) < 1e-6, "Synthetic .glb: other tweak fields kept from the base");
        check(b.anim().morphCount == 3 && near(b.anim().getBaseWeights(), new float[] { 0.1f, 0.2f, 0.3f }) &&
              b.anim().morphsAnimated.length == 0, "Synthetic .glb: the base's face (morph) rest weights are held");
        check(b.plan().inventoryData.userCreatedDetails != null && "Synthetic Glb".equals(b.plan().inventoryData.userCreatedDetails.name),
            "Synthetic .glb: name in the plan");
        check(b.planRes().getRevision().getHead() == REV.getHead() && b.planRes().getCompressionFlags() == 7, "Synthetic .glb: plan keeps the base's revision and compression");
        int rows = 0; for (FileDBRow ignored : b.mod()) rows++;
        check(rows == 3, "Synthetic .glb: 3 rows (plan, .anim, base icon copied under a new GUID)");
        boolean iconNew = false;
        for (FileDBRow row : b.mod()) if (row.getPath().endsWith("_icon.tex")) iconNew = row.getGUID().getValue() != 1572864 && row.getSHA1().equals(SHA1.fromBuffer(baseIcon));
        check(iconNew, "Synthetic .glb: the base's icon is kept, as a row with a new GUID");

        // .fbx, own icon, no face morphs.
        r = request("Synthetic Fbx", CustomAnimationTweaker.BaseKind.MOD, base, CustomAnimationTweaker.SourceKind.IMPORT, fbxFile);
        BufferedImage icon = new BufferedImage(100, 80, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = icon.createGraphics(); g.setColor(Color.BLUE); g.fillRect(0, 0, 100, 80); g.dispose();
        r.icon = icon; r.keepFaceMorphs = false; r.inPlace = true;
        File fbxMod = build(work, r, "synthetic-fbx");
        b = verify("Synthetic .fbx", fbxMod, base);
        check(b.anim().morphCount == 0, "Synthetic .fbx: face morphs left out when unticked");
        SHA1 iconSha = b.plan().inventoryData.icon.getSHA1();
        check(iconSha != null && !iconSha.equals(SHA1.fromBuffer(baseIcon)) && b.mod().get(iconSha) != null, "Synthetic .fbx: your icon is a new row in the plan");

        // Non-Mixamo rig: built, with a warning.
        r = request("Unreal Rig", CustomAnimationTweaker.BaseKind.MOD, base, CustomAnimationTweaker.SourceKind.IMPORT, unrealFbx);
        out = CustomAnimationTweaker.build(r);
        check(out.warnings().stream().anyMatch(w -> w.contains("NOT a Mixamo rig") && w.contains(CustomAnimationTweaker.WARNING_TEXT)),
            "Non-Mixamo rig: warned that only Mixamo animations for Sackboy are guaranteed");

        // .anim input.
        AnimationRetargeter.Options o = new AnimationRetargeter.Options();
        o.inPlace = true;
        File animFile = work.resolve("custom.anim").toFile();
        Files.write(animFile.toPath(), SerializedResource.compress(retargetGlb(glb(), work, o).build(new Revision(0x37b), (byte) 7)));
        r = request("Synthetic Anim", CustomAnimationTweaker.BaseKind.MOD, base, CustomAnimationTweaker.SourceKind.ANIM, animFile);
        File animMod = build(work, r, "synthetic-anim");
        b = verify("Synthetic .anim", animMod, base);
        check(Arrays.equals(b.mod().extract(b.animRow().getSHA1()), Files.readAllBytes(animFile.toPath())), "Synthetic .anim: your .anim is used byte for byte");

        // Errors.
        try { CustomAnimationTweaker.build(request("Same", CustomAnimationTweaker.BaseKind.MOD, base, CustomAnimationTweaker.SourceKind.ANIM, writeTemp(work, baseAnim))); check(false, "Base's own .anim refused"); }
        catch (IllegalArgumentException ex) { check(ex.getMessage().contains("base's own"), "The base's own .anim is refused: " + ex.getMessage()); }
        File notTweaker = work.resolve("not-tweaker.mod").toFile();
        Mod empty = new Mod(); empty.add("x.anim", baseAnim, new GUID(5)); empty.save(notTweaker);
        try { CustomAnimationTweaker.build(request("Bad", CustomAnimationTweaker.BaseKind.MOD, notTweaker, CustomAnimationTweaker.SourceKind.IMPORT, glbFile)); check(false, "Non-tweaker base refused"); }
        catch (IllegalArgumentException ex) { check(ex.getMessage().contains("Animation Tweaker"), "A .mod without an Animation Tweaker is refused: " + ex.getMessage()); }

        // Retail base (as Build Template Bases leaves it).
        Path bases = work.resolve("bases");
        Files.createDirectories(bases);
        File retail = makeBase(work, "retail-standin.mod", CustomAnimationTweaker.BASE_PLAN);
        Files.copy(retail.toPath(), bases.resolve(CustomAnimationTweaker.BASE_FILE));
        System.setProperty(TemplateBases.PROPERTY, bases.toString());
        r = request("Retail Based", CustomAnimationTweaker.BaseKind.RETAIL, null, CustomAnimationTweaker.SourceKind.IMPORT, glbFile);
        File retailMod = build(work, r, "retail-based");
        b = verify("Retail base", retailMod, retail);
        check(b.planRow().getGUID().getValue() != CustomAnimationTweaker.BASE_PLAN, "Retail base: the game's plan GUID (g231773) isn't overridden");

        // The game's own Animation Tweaker (Tools Bag gadget, no .anim, unbound tweak): what the first PS4 test used.
        Path gadgetBases = work.resolve("bases-gadget");
        Files.createDirectories(gadgetBases);
        File gadget = makeRetailGadget(work, "retail-gadget.mod");
        Files.copy(gadget.toPath(), gadgetBases.resolve(CustomAnimationTweaker.BASE_FILE), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        System.setProperty(TemplateBases.PROPERTY, gadgetBases.toString());
        File skeleton = work.resolve("skeleton-21803f9.anim").toFile();
        Files.write(skeleton.toPath(), SerializedResource.compress(retargetGlb(glb(), work, new AnimationRetargeter.Options()).build(REV, (byte) 7)));
        r = request("Retail Gadget", CustomAnimationTweaker.BaseKind.RETAIL, null, CustomAnimationTweaker.SourceKind.IMPORT, glbFile);
        r.skeletonFile = skeleton;
        out = CustomAnimationTweaker.build(r);
        File gadgetMod = work.resolve("retail-gadget-based.mod").toFile();
        ModTemplates.saveAndCheck(out.mod(), gadgetMod);
        b = verify("Retail Tools Bag gadget base", gadgetMod, gadget);
        SerializedResource gAnim = new SerializedResource(b.mod().extract(b.animRow().getSHA1()));
        check(gAnim.getRevision().getHead() == 0x37b && gAnim.getCompressionFlags() == 7,
            "Retail gadget: .anim written at r891 (0x37b) / compression 7, not the skeleton's 0x21803f9");
        Thing gt = null; for (Thing th : b.plan().getThings()) if (th.hasPart(Part.ANIMATION_TWEAK)) gt = th;
        check(gt != null && gt.planGUID != null && gt.planGUID.getValue() == CustomAnimationTweaker.BASE_PLAN &&
              ((cwlib.structs.things.parts.PGroup) gt.getPart(Part.GROUP)).planDescriptor != null && b.plan().getThings().length == 3,
            "Retail gadget: tweak Thing marked as from g231773 with its group, plus circuit board and capture group Things (3 Things)");
        check(b.plan().inventoryData.titleKey == 0 && b.plan().inventoryData.descriptionKey == 0 && "Retail Gadget".equals(b.plan().inventoryData.userCreatedDetails.name),
            "Retail gadget: the game's name keys dropped, your name used");
        check(String.join("\n", out.log()).contains("Goodies Bag"), "Retail gadget: log says it's a Goodies Bag object");
    }

    static File writeTemp(Path work, byte[] data) throws Exception
    {
        File f = work.resolve("tmp-" + System.nanoTime() + ".anim").toFile();
        Files.write(f.toPath(), data);
        return f;
    }

    // ---------- the real Animation Tweaker (private, optional) ----------

    static void real(Path work) throws Exception
    {
        if (!PRIVATE_TWEAKER.isFile() || !PRIVATE_FBX.isFile()) { OUT.println("SKIP real Animation Tweaker checks (no " + PRIVATE_TWEAKER + " / " + PRIVATE_FBX + ")"); return; }
        OUT.println("Real sample: " + PRIVATE_TWEAKER + " + " + PRIVATE_FBX + " (read only)");
        Mod real = new Mod(PRIVATE_TWEAKER);
        FileDBRow realPlan = CustomAnimationTweaker.findTweakerPlan(real);
        SerializedResource realPlanRes = new SerializedResource(real.extract(realPlan.getSHA1()));
        RPlan rp = realPlanRes.loadResource(RPlan.class);
        Thing first = rp.getThings()[0];
        check(first.hasPart(Part.ANIMATION_TWEAK) && first.hasPart(Part.SWITCH) && first.hasPart(Part.MICROCHIP) && first.hasPart(Part.SEQUENCER) &&
              first.planGUID != null && first.planGUID.getValue() == CustomAnimationTweaker.BASE_PLAN,
            "Real tweaker: Thing 0 has switch, microchip, sequencer and the animation tweak, from the game's plan g231773");
        PAnimationTweak realTweak = first.getPart(Part.ANIMATION_TWEAK);
        check(!realTweak.anim.isGUID() && real.get(realTweak.anim.getSHA1()) != null, "Real tweaker: the animation is referenced by hash and is in the .bin");

        CustomAnimationTweaker.Request r = request("Real Mixamo", CustomAnimationTweaker.BaseKind.MOD, PRIVATE_TWEAKER, CustomAnimationTweaker.SourceKind.IMPORT, PRIVATE_FBX);
        File out = build(work, r, "real-mixamo");
        Built b = verify("Real .bin + Mixamo .fbx", out, PRIVATE_TWEAKER);
        check(b.plan().getThings().length == rp.getThings().length, "Real: all " + rp.getThings().length + " Things kept");
        Thing t0 = b.plan().getThings()[0];
        check(t0.hasPart(Part.SWITCH) && t0.hasPart(Part.MICROCHIP) && t0.hasPart(Part.SEQUENCER) && t0.hasPart(Part.GROUP), "Real: switch, microchip, sequencer and group parts kept");
        check(b.planRes().getRevision().getHead() == realPlanRes.getRevision().getHead(), "Real: plan revision kept (0x" + Integer.toHexString(realPlanRes.getRevision().getHead()) + ")");
        RAnimation realAnim = new SerializedResource(real.extract(realTweak.anim.getSHA1())).loadResource(RAnimation.class);
        boolean sameBones = b.anim().bones.length == realAnim.bones.length;
        for (int i = 0; sameBones && i < realAnim.bones.length; i++) sameBones = b.anim().bones[i].animHash == realAnim.bones[i].animHash;
        check(sameBones, "Real: retargeted onto the base's own .anim skeleton (" + realAnim.bones.length + " Sackboy bones, same hashes)");
        check(b.anim().morphCount == realAnim.morphCount, "Real: the base's " + realAnim.morphCount + " face morph rest weights held");
        check(b.anim().numFrames > 300 && b.anim().rotBonesAnimated.length >= 20, "Real: " + b.anim().numFrames + " frames, " + b.anim().rotBonesAnimated.length + " bones animated");

        // Every field that matters matches the working PS4 Animation Tweaker.
        InventoryItemDetails rd = rp.inventoryData, gd = b.plan().inventoryData;
        check(rd.type.equals(gd.type) && rd.subType == gd.subType && rd.toolType == gd.toolType && rd.flags == gd.flags &&
              rd.location == gd.location && rd.category == gd.category && rd.locationIndex == gd.locationIndex && rd.categoryIndex == gd.categoryIndex &&
              rd.colour == gd.colour, "Real: inventory type / sub type / tool type / flags / location / category / colour equal the PS4 tweaker's");
        PAnimationTweak gtw = b.tweaks().get(0);
        check(gtw.animToOverride == realTweak.animToOverride && gtw.containerType == realTweak.containerType &&
              gtw.tweakMeshFile.equals(realTweak.tweakMeshFile) && gtw.cachedMeshFile.equals(realTweak.cachedMeshFile) &&
              gtw.subContainerIndex == realTweak.subContainerIndex && gtw.type == realTweak.type && Objects.equals(gtw.actorName, realTweak.actorName),
            "Real: tweak animToOverride / containerType / tweak + cached mesh / sub container / type / actor equal the PS4 tweaker's");
        SerializedResource realAnimRes = new SerializedResource(real.extract(realTweak.anim.getSHA1()));
        SerializedResource genAnimRes = new SerializedResource(b.mod().extract(b.animRow().getSHA1()));
        check(genAnimRes.getRevision().getHead() == realAnimRes.getRevision().getHead() && genAnimRes.getCompressionFlags() == realAnimRes.getCompressionFlags(),
            "Real: .anim revision 0x" + Integer.toHexString(genAnimRes.getRevision().getHead()) + " / compression " + genAnimRes.getCompressionFlags() + " equal the PS4 tweaker .anim's");
        boolean links = true;
        for (int i = 0; i < realAnim.bones.length; i++)
            links &= b.anim().bones[i].parent == realAnim.bones[i].parent && b.anim().bones[i].firstChild == realAnim.bones[i].firstChild &&
                     b.anim().bones[i].nextSibling == realAnim.bones[i].nextSibling;
        check(links, "Real: every bone's parent / first child / next sibling equal the PS4 tweaker .anim's");
        check(b.anim().fps == realAnim.fps && b.anim().loopStart == realAnim.loopStart && b.anim().scaledBonesAnimated.length == realAnim.scaledBonesAnimated.length &&
              b.anim().packedScale.length == realAnim.packedScale.length && b.anim().locators.length == 0,
            "Real: .anim fps / loop start / scale tracks / locators like the PS4 tweaker .anim");

        // The game's own Animation Tweaker as the base (Tools Bag gadget, no .anim), Sackboy .glb as the skeleton.
        File sackboyGlb = new File("/workspace/anim-debug/sackboy.glb");
        if (sackboyGlb.isFile())
        {
            Path gadgetBases = work.resolve("bases-gadget-real");
            Files.createDirectories(gadgetBases);
            File gadget = makeRetailGadget(work, "retail-gadget-real.mod");
            Files.copy(gadget.toPath(), gadgetBases.resolve(CustomAnimationTweaker.BASE_FILE), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            System.setProperty(TemplateBases.PROPERTY, gadgetBases.toString());
            CustomAnimationTweaker.Request gr = request("Retail Mixamo", CustomAnimationTweaker.BaseKind.RETAIL, null, CustomAnimationTweaker.SourceKind.IMPORT, PRIVATE_FBX);
            gr.skeletonFile = sackboyGlb;
            Built g = verify("Retail gadget + sackboy.glb + Mixamo .fbx", build(work, gr, "real-retail-gadget"), gadget);
            SerializedResource gres = new SerializedResource(g.mod().extract(g.animRow().getSHA1()));
            boolean same = g.anim().bones.length == realAnim.bones.length;
            for (int i = 0; same && i < realAnim.bones.length; i++)
                same = g.anim().bones[i].animHash == realAnim.bones[i].animHash && g.anim().bones[i].parent == realAnim.bones[i].parent &&
                       g.anim().bones[i].firstChild == realAnim.bones[i].firstChild && g.anim().bones[i].nextSibling == realAnim.bones[i].nextSibling;
            check(same && g.anim().morphCount == realAnim.morphCount && gres.getRevision().getHead() == realAnimRes.getRevision().getHead() &&
                  gres.getCompressionFlags() == realAnimRes.getCompressionFlags(),
                "Real retail gadget: .anim bones, " + g.anim().morphCount + " face morphs and revision 0x" + Integer.toHexString(gres.getRevision().getHead()) + " match the PS4 tweaker .anim");
            InventoryItemDetails xd = g.plan().inventoryData;
            check(xd.type.equals(rd.type) && xd.toolType == rd.toolType && xd.subType == rd.subType && xd.flags == rd.flags && xd.category == rd.category && xd.location == rd.location,
                "Real retail gadget: Goodies Bag inventory details equal the PS4 tweaker's");
        }

        // The converted .anim fed back in as an .anim.
        File anim = work.resolve("real-converted.anim").toFile();
        Files.write(anim.toPath(), b.mod().extract(b.animRow().getSHA1()));
        r = request("Real Anim", CustomAnimationTweaker.BaseKind.MOD, PRIVATE_TWEAKER, CustomAnimationTweaker.SourceKind.ANIM, anim);
        verify("Real .bin + .anim", build(work, r, "real-anim"), PRIVATE_TWEAKER);
    }

    // ---------- GUI ----------

    static void gui(Path work, File screenshot) throws Exception
    {
        System.setProperty(TemplateBases.PROPERTY, work.resolve("bases-empty").toString());
        File base = makeBase(work, "gui-base.mod", 1572866);
        File glbFile = work.resolve("Mixamo Dance.glb").toFile(), output = work.resolve("gui-tweaker.mod").toFile();
        Files.write(glbFile.toPath(), glb());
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
        check(item[0] != null, "File > New > From Template > Custom Animation Tweaker...");
        check(item[0] != null && item[0].getToolTipText() != null && item[0].getToolTipText().contains("Animation Tweaker"), "...has a tooltip");

        EventQueue.invokeLater(item[0]::doClick);
        JDialog dialog = waitDialog(d -> "New Custom Animation Tweaker".equals(d.getTitle()));
        String[] names = { "catTitle", "catDescription", "catAuthor", "catIcon", "catSource", "catAnimation", "catSkeleton", "catBase", "catBaseFile",
            "catWarning", "catFps", "catLoop", "catInPlace", "catHipScale", "catKeepFace", "catMapping", "catSpeed", "catBlend", "catStart", "catEnd",
            "catPlaybackLoop", "catResetOnInactive" };
        List<String> missing = new ArrayList<>(), noTip = new ArrayList<>();
        onEdt(() ->
        {
            for (String name : names)
            {
                JComponent c = component(dialog, name);
                if (c == null) missing.add(name); else if (c.getToolTipText() == null || c.getToolTipText().isBlank()) noTip.add(name);
            }
        });
        check(missing.isEmpty(), "Dialog has every control" + (missing.isEmpty() ? "" : ": missing " + missing));
        check(noTip.isEmpty(), "Every control has a tooltip" + (noTip.isEmpty() ? "" : ": missing " + noTip));
        onEdt(() ->
        {
            JLabel warning = (JLabel) component(dialog, "catWarning");
            check(warning.isShowing() && warning.getText().contains("Only Mixamo animations for Sackboy are guaranteed to work") &&
                  warning.getText().contains("OddSock") && warning.getText().contains("Toggle") && warning.getText().contains("Swoop"),
                "Prominent warning: only Mixamo animations for Sackboy are guaranteed (OddSock, Toggle, Swoop aren't humanoid)");
            JComboBox<?> source = (JComboBox<?>) component(dialog, "catSource");
            source.setSelectedItem(CustomAnimationTweaker.SourceKind.ANIM);
            check(!warning.isShowing() && !component(dialog, "catSkeleton").isEnabled(), "Choosing an .anim hides the Mixamo warning and the import options");
            source.setSelectedItem(CustomAnimationTweaker.SourceKind.IMPORT);
            check(warning.isShowing(), "Back to .fbx / .glb shows the warning again");
            check(((JComboBox<?>) component(dialog, "catBase")).getSelectedItem() == CustomAnimationTweaker.BaseKind.MOD &&
                  ((JLabel) component(dialog, "catBaseStatus")).getText().contains("Animation Tweaker"),
                "Without a built base, the default base is an Animation Tweaker file (with a status line)");
        });

        // No animation: a message, then the dialog comes back.
        clickButton(dialog, "OK");
        JDialog error = waitDialog(d -> "New from Template".equals(d.getTitle()));
        String[] message = { "" };
        onEdt(() -> { for (JLabel l : find(error, JLabel.class)) message[0] += l.getText(); });
        check(message[0].contains("Pick the animation"), "No animation: asks for one (" + message[0] + ")");
        clickButton(error, "OK");

        JDialog again = waitDialog(d -> "New Custom Animation Tweaker".equals(d.getTitle()));
        onEdt(() ->
        {
            ((JTextField) component(again, "catTitle")).setText("Mixamo Dance");
            ((JTextField) component(again, "catAuthor")).setText("grevlar");
            ((JTextField) component(again, "catAnimation")).setText(glbFile.getAbsolutePath());
            ((JTextField) component(again, "catBaseFile")).setText(base.getAbsolutePath());
            ((JSpinner) component(again, "catSpeed")).setValue(1.25);
        });
        Thread.sleep(300);
        screenshot.getParentFile().mkdirs();
        onEdt(() ->
        {
            again.validate();
            Container content = again.getContentPane();
            BufferedImage image = new BufferedImage(content.getWidth(), content.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            content.printAll(g);
            g.dispose();
            javax.imageio.ImageIO.write(image, "png", screenshot);
        });
        check(screenshot.isFile() && screenshot.length() > 5000, "Screenshot written: " + screenshot);
        clickButton(again, "OK");
        chooseFile(output);
        JDialog result = waitDialog(d -> "New from Template".equals(d.getTitle()) && !find(d, JTextArea.class).isEmpty());
        String[] text = { "" };
        onEdt(() -> { for (JTextArea a : find(result, JTextArea.class)) text[0] += a.getText(); });
        check(text[0].contains("Wrote gui-tweaker.mod") && text[0].contains("retargeted"), "Result lists what was built");
        clickButton(result, "No");
        Built b = verify("GUI", output, base);
        check(b.tweaks().get(0).animSpeed == 1.25f && "Mixamo Dance".equals(b.plan().inventoryData.userCreatedDetails.name), "GUI speed and name reach the plan");
    }

    static void walk(JMenu menu, String path, JMenuItem[] item)
    {
        for (Component c : menu.getMenuComponents())
        {
            if (c instanceof JMenu sub) walk(sub, path + " > " + sub.getText(), item);
            else if (c instanceof JMenuItem mi && path.endsWith("From Template") && "Custom Animation Tweaker...".equals(mi.getText())) item[0] = mi;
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
            throw new IllegalStateException("No button " + text + " in " + dialog.getTitle());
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

    public static void main(String[] args)
    {
        try
        {
            Path work = args.length > 0 ? Files.createDirectories(Path.of(args[0])) : Files.createTempDirectory("custom-anim-tweaker");
            File screenshot = new File(args.length > 1 ? args[1] : "/workspace/out/final/screenshots/custom-animation-tweaker.png");
            synthetic(work);
            real(work);
            gui(work, screenshot);
        }
        catch (Throwable t) { t.printStackTrace(OUT); OUT.println("TEST ERROR"); System.exit(2); }
        OUT.println(failures == 0 ? "CUSTOM ANIMATION TWEAKER TEMPLATE PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
