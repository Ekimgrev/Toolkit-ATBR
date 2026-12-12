import configurations.Config;
import cwlib.io.imports.anim.*;
import cwlib.resources.RAnimation;
import cwlib.structs.animation.AnimBone;
import cwlib.types.SerializedResource;
import cwlib.types.data.Revision;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import toolkit.windows.AnimationImportDialog;
import toolkit.functions.AnimationImportCallbacks;

import javax.imageio.ImageIO;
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

/**
 * Animation import (.fbx / .glb with Mixamo retargeting), under xvfb:
 *   xvfb-run -a -s "-screen 0 1600x1000x24" java -cp toolkit.jar tests/GuiAnimationImport.java [work-dir] [screenshot.png]
 * Synthetic binary FBX and .glb files (Mixamo and non-Mixamo) are generated here and always run. The private
 * reference files /workspace/anim-debug/mixamo-sample.fbx and sackboy.glb are used when present (skipped otherwise;
 * they are never copied or committed).
 */
public class GuiAnimationImport
{
    static final java.io.PrintStream OUT = System.out;
    static int failures = 0;
    static final File PRIVATE_FBX = new File("/workspace/anim-debug/mixamo-sample.fbx");
    static final File PRIVATE_GLB = new File("/workspace/anim-debug/sackboy.glb");

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "  ok   " : "  FAIL ") + what);
        if (!ok) failures++;
    }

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

    static boolean finite(Quaterniond q) { return Double.isFinite(q.x) && Double.isFinite(q.y) && Double.isFinite(q.z) && Double.isFinite(q.w); }

    /** Max angle (degrees) between target bone directions and their source bone directions over all frames. */
    static double worstDirection(SourceRig src, TargetSkeleton tgt, Map<String, String> map, AnimationRetargeter.Result r, String tb, String tc)
    {
        int b = tgt.indexOf(tb), c = tgt.indexOf(tc);
        int sb = r.targetToSource[b], sc = r.targetToSource[c];
        if (b < 0 || c < 0 || sb < 0 || sc < 0) return 999;
        double worst = 0;
        for (int f = 0; f < r.frames; f++)
        {
            Vector3d dt = new Vector3d(r.targetWorldPos[f][c]).sub(r.targetWorldPos[f][b]).normalize();
            Vector3d ds = new Vector3d(r.sourceWorldPos[f][sc]).sub(r.sourceWorldPos[f][sb]).normalize();
            worst = Math.max(worst, Math.toDegrees(dt.angle(ds)));
        }
        return worst;
    }

    static void checkResult(String label, SourceRig src, TargetSkeleton tgt, Map<String, String> map, AnimationRetargeter.Result r)
    {
        boolean unit = true, fin = true;
        for (Quaterniond[] fr : r.targetWorld) for (Quaterniond q : fr) { fin &= finite(q); unit &= Math.abs(Math.sqrt(q.lengthSquared()) - 1) < 1e-6; }
        RAnimation a = r.animation;
        for (var v : a.packedRotation) { fin &= Float.isFinite(v.x) && Float.isFinite(v.w); unit &= Math.abs(Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z + v.w * v.w) - 1) < 1e-4; }
        for (var v : a.packedPosition) fin &= Float.isFinite(v.x) && Float.isFinite(v.y) && Float.isFinite(v.z);
        check(fin, label + ": no NaN/Inf in rotations or positions");
        check(unit, label + ": all rotations are unit quaternions");
        for (String[] ch : new String[][] { { "Bip01 L UpperArm", "Bip01 L Forearm" }, { "Bip01 L Forearm", "Bip01 L Hand" },
            { "Bip01 R Thigh", "Bip01 R Calf" }, { "Bip01 L Calf", "Bip01 L Foot" }, { "Bip01 Pelvis", "Bip01 Spine" } })
        {
            double w = worstDirection(src, tgt, map, r, ch[0], ch[1]);
            check(w < 1.0, String.format(Locale.ROOT, "%s: %s -> %s follows the source direction (worst %.4f deg)", label, ch[0], ch[1], w));
        }
        // round trip through the binary .anim format
        try
        {
            Revision rev = new Revision(0x21803f9);
            byte[] data = SerializedResource.compress(a.build(rev, (byte) 7));
            RAnimation back = new SerializedResource(data).loadResource(RAnimation.class);
            boolean same = back.numFrames == a.numFrames && back.bones.length == a.bones.length
                           && back.rotBonesAnimated.length == a.rotBonesAnimated.length && back.posBonesAnimated.length == a.posBonesAnimated.length;
            double maxErr = 0;
            for (int i = 0; i < a.packedRotation.length && same; i++)
            {
                var x = a.packedRotation[i]; var y = back.packedRotation[i];
                maxErr = Math.max(maxErr, 1 - Math.abs(x.x * y.x + x.y * y.y + x.z * y.z + x.w * y.w));
            }
            for (int i = 0; i < a.bones.length && same; i++) same = a.bones[i].animHash == back.bones[i].animHash && a.bones[i].parent == back.bones[i].parent;
            check(same && maxErr < 1e-4, label + String.format(Locale.ROOT, ": RAnimation binary round trip (%d frames, %d bones, rotation error %.2e)",
                back.numFrames, back.bones.length, maxErr));
        }
        catch (Exception ex) { check(false, label + ": RAnimation round trip threw " + ex); }
    }

    public static void main(String[] args) throws Exception
    {
        File work = args.length > 0 ? new File(args[0]).getAbsoluteFile() : Files.createTempDirectory("gui-anim").toFile();
        File shot = new File(args.length > 1 ? args[1] : "/workspace/out/final/screenshots/animation-import.png");
        work.mkdirs();
        File configDir = new File(work, "gui-config");
        configDir.mkdirs();
        Config.path = new File(configDir, "config.json").toPath();
        Config.initialize();

        File mixFbx = new File(work, "synthetic-mixamo.fbx"), ueFbx = new File(work, "synthetic-unreal.fbx"), mixGlb = new File(work, "synthetic-mixamo.glb");
        Files.write(mixFbx.toPath(), fbx(null));
        Files.write(ueFbx.toPath(), fbx(UNREAL));
        Files.write(mixGlb.toPath(), glb());
        TargetSkeleton synth = syntheticTarget();
        Set<String> synthNames = new HashSet<>(Arrays.asList(synth.names));

        OUT.println("Synthetic Mixamo FBX");
        SourceRig s1 = FbxAnimationReader.read(Files.readAllBytes(mixFbx.toPath()));
        check(s1.bones.size() == 32 && s1.clips.size() == 1, "parsed 32 bones and 1 clip (" + s1.bones.size() + ", " + s1.clips.size() + ")");
        check(Math.abs(s1.clips.get(0).duration - 1.0) < 1e-6 && s1.clips.get(0).fps == 30, "clip is 1 s at 30 fps");
        check(BoneMapping.isMixamo(s1.names()), "detected as Mixamo");
        Map<String, String> m1 = BoneMapping.auto(s1.names(), synthNames);
        long mapped1 = m1.values().stream().filter(v -> !v.equals(BoneMapping.UNMAPPED)).count();
        check(mapped1 == 32, "every Mixamo bone mapped (" + mapped1 + "/32), Spine1+Spine2 -> Bip01 Spine1: " + m1.get("mixamorig:Spine2"));
        AnimationRetargeter.Options o = new AnimationRetargeter.Options();
        o.loop = false;
        AnimationRetargeter.Result r1 = AnimationRetargeter.retarget(s1, synth, m1, o);
        check(r1.unmappedTargets.equals(List.of("Dummy01")), "only Dummy01 left at rest: " + r1.unmappedTargets);
        check(Math.abs(r1.hipRatio - 0.4) < 0.02, String.format(Locale.ROOT, "hip motion scaled by hip height ratio (%.3f, expected 0.4)", r1.hipRatio));
        check(r1.frames == 31 && r1.animation.numFrames == 31 && r1.animation.fps == 30, "31 frames at 30 fps");
        checkResult("synthetic Mixamo FBX", s1, synth, m1, r1);
        int hip = r1.hipBone;
        Vector3d moved = new Vector3d(r1.targetWorldPos[30][hip]).sub(r1.targetWorldPos[0][hip]);
        check(Math.abs(moved.length() - 0.4 * Math.sqrt(20 * 20 + 5 * 5)) < 0.05, String.format(Locale.ROOT, "root motion is 0.4x the source (%.3f)", moved.length()));
        o.inPlace = true;
        AnimationRetargeter.Result r1b = AnimationRetargeter.retarget(s1, synth, m1, o);
        double horiz = 0;
        Vector3d up = new Vector3d(0, 0, 1);
        for (int f = 0; f < r1b.frames; f++)
        {
            Vector3d d = new Vector3d(r1b.targetWorldPos[f][hip]).sub(r1b.targetWorldPos[0][hip]);
            horiz = Math.max(horiz, new Vector3d(d).sub(new Vector3d(up).mul(d.dot(up))).length());
        }
        check(horiz < 1e-6, String.format(Locale.ROOT, "in place removes horizontal root motion (max %.2e)", horiz));

        OUT.println("Synthetic Mixamo .glb");
        SourceRig s2 = GltfAnimationReader.read(mixGlb.toPath());
        check(s2.bones.size() == 32 && s2.clips.size() == 1 && s2.clips.get(0).name.equals("Walk"), "parsed 32 bones and the Walk clip");
        Map<String, String> m2 = BoneMapping.auto(s2.names(), synthNames);
        AnimationRetargeter.Result r2 = AnimationRetargeter.retarget(s2, synth, m2, new AnimationRetargeter.Options());
        check(r2.mixamo, "detected as Mixamo");
        checkResult("synthetic Mixamo glb", s2, synth, m2, r2);

        OUT.println("Synthetic non-Mixamo (Unreal names) FBX");
        SourceRig s3 = FbxAnimationReader.read(Files.readAllBytes(ueFbx.toPath()));
        check(!BoneMapping.isMixamo(s3.names()), "not detected as Mixamo");
        Map<String, String> m3 = BoneMapping.auto(s3.names(), synthNames);
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, String> e : UNREAL.entrySet())
        {
            String want = BoneMapping.mixamoTable().get(e.getKey());
            if (!want.equals(m3.get(e.getValue())) && !e.getKey().equals("Spine2")) wrong.add(e.getValue() + "->" + m3.get(e.getValue()));
        }
        check(wrong.isEmpty(), "fuzzy matching maps the Unreal names like Mixamo " + wrong);
        AnimationRetargeter.Result r3 = AnimationRetargeter.retarget(s3, synth, m3, new AnimationRetargeter.Options());
        check(!r3.mixamo && !r3.warnings.isEmpty() && r3.warnings.get(0).contains("best effort"), "result carries the best-effort warning");
        checkResult("synthetic Unreal FBX", s3, synth, m3, r3);

        TargetSkeleton sackboy = null;
        if (PRIVATE_FBX.isFile() && PRIVATE_GLB.isFile())
        {
            OUT.println("Private reference files (mixamo-sample.fbx onto sackboy.glb)");
            SourceRig real = FbxAnimationReader.read(Files.readAllBytes(PRIVATE_FBX.toPath()));
            sackboy = TargetSkeleton.fromGltf(PRIVATE_GLB.toPath());
            check(real.bones.size() == 65 && BoneMapping.isMixamo(real.names()), "65 mixamorig bones, detected as Mixamo");
            check(sackboy.size() == 43, "Sackboy has 43 joints");
            Map<String, String> mr = BoneMapping.auto(real.names(), new HashSet<>(Arrays.asList(sackboy.names)));
            Set<String> targets = new TreeSet<>();
            for (String v : mr.values()) if (!v.equals(BoneMapping.UNMAPPED)) targets.add(v);
            Set<String> expected = new TreeSet<>(BoneMapping.mixamoTable().values());
            check(targets.equals(expected), "all 31 Bip01 body bones mapped (" + targets.size() + ")");
            AnimationRetargeter.Result rr = AnimationRetargeter.retarget(real, sackboy, mr, new AnimationRetargeter.Options());
            OUT.println("       " + rr.summary());
            check(rr.targetHipHeight > 0 && rr.sourceHipHeight > 50 && rr.hipRatio > 0.1 && rr.hipRatio < 2,
                String.format(Locale.ROOT, "sensible hip scaling: Sackboy %.1f / Mixamo %.1f = %.3f", rr.targetHipHeight, rr.sourceHipHeight, rr.hipRatio));
            double minH = Double.MAX_VALUE, maxH = -Double.MAX_VALUE;
            Vector3d upS = new Vector3d(sackboy.size() > 0 ? 0 : 0, 0, 0);
            int pel = sackboy.indexOf("Bip01 Pelvis"), head = sackboy.indexOf("Bip01 Head");
            Vector3d upT = new Vector3d(rr.targetWorldPos[0][head]).sub(rr.targetWorldPos[0][pel]).normalize();
            int toe = sackboy.indexOf("Bip01 L Toe0");
            for (int f = 0; f < rr.frames; f++)
            {
                double hh = rr.targetWorldPos[f][pel].dot(upT);
                minH = Math.min(minH, hh); maxH = Math.max(maxH, hh);
            }
            double rest = rr.targetWorldPos[0][pel].dot(upT);
            check(maxH - minH < rr.targetHipHeight * 1.5, String.format(Locale.ROOT, "pelvis height stays in range over %d frames (%.1f..%.1f)", rr.frames, minH, maxH));
            checkResult("mixamo-sample.fbx", real, sackboy, mr, rr);
        }
        else OUT.println("  skip private reference files not present (/workspace/anim-debug)");

        // ---------- PS4 .anim format (regressions from the first PS4 test) ----------
        OUT.println("PS4 .anim format");
        check(AnimationImportCallbacks.DEFAULT_REVISION.getHead() == 0x37b && AnimationRetargeter.PS4_ANIM_COMPRESSION == 7,
            "new .anim default revision is r891 (0x37b), compression 7 (not 0x21803f9)");
        check(AnimationRetargeter.animRevision(null).getHead() == 0x37b && AnimationRetargeter.animRevision(new Revision(0x21803f9)).getHead() == 0x37b &&
              AnimationRetargeter.animRevision(new Revision(0x272)).getHead() == 0x37b && AnimationRetargeter.animRevision(new Revision(0x38c)).getHead() == 0x38c,
            "a plan/mesh revision (0x21803f9) or pre-packed revision (0x272) is never used for a new .anim; a packed .anim revision (0x38c) is kept");
        {
            AnimBone[] bones = synth.animBones();
            boolean links = true;
            for (int p = 0; p < bones.length; p++)
            {
                List<Integer> kids = new ArrayList<>();
                for (int c = 0; c < bones.length; c++) if (synth.parents[c] == p) kids.add(c);
                Collections.reverse(kids);
                List<Integer> chain = new ArrayList<>();
                for (int c = bones[p].firstChild; c != -1 && chain.size() <= bones.length; c = bones[c].nextSibling) chain.add(c);
                links &= chain.equals(kids);
            }
            check(links, "bone links like the game's: first child = highest-index child, next sibling = the child before it");
            RAnimation built = AnimationRetargeter.retarget(s1, synth, m1, new AnimationRetargeter.Options()).animation;
            RAnimation back = new SerializedResource(AnimationImportCallbacks.build(built, AnimationRetargeter.animRevision(null), (byte) 7)).loadResource(RAnimation.class);
            boolean same = back.bones.length == built.bones.length;
            for (int i = 0; same && i < back.bones.length; i++)
                same = back.bones[i].parent == built.bones[i].parent && back.bones[i].firstChild == built.bones[i].firstChild && back.bones[i].nextSibling == built.bones[i].nextSibling;
            check(same, "parent / first child / next sibling survive the r891 .anim");
        }
        File privateTweaker = new File("/workspace/anim-debug/anim-tweaker.bin");
        if (sackboy != null && privateTweaker.isFile())
        {
            cwlib.types.mods.Mod tw = new cwlib.types.mods.Mod(privateTweaker);
            RAnimation ref = null; Revision refRev = null;
            for (cwlib.types.databases.FileDBRow row : tw)
                if (row.getPath().endsWith(".anim"))
                {
                    SerializedResource res = new SerializedResource(tw.extract(row.getSHA1()));
                    ref = res.loadResource(RAnimation.class); refRev = res.getRevision();
                }
            SourceRig real = FbxAnimationReader.read(Files.readAllBytes(PRIVATE_FBX.toPath()));
            RAnimation a = AnimationRetargeter.retarget(real, sackboy, BoneMapping.auto(real.names(), new HashSet<>(Arrays.asList(sackboy.names))), new AnimationRetargeter.Options()).animation;
            boolean bonesSame = ref != null && a.bones.length == ref.bones.length;
            for (int i = 0; bonesSame && i < a.bones.length; i++)
                bonesSame = a.bones[i].animHash == ref.bones[i].animHash && a.bones[i].parent == ref.bones[i].parent &&
                            a.bones[i].firstChild == ref.bones[i].firstChild && a.bones[i].nextSibling == ref.bones[i].nextSibling;
            check(bonesSame, "sackboy.glb skeleton: all 43 bones' hash / parent / first child / next sibling match the working PS4 tweaker .anim");
            check(ref != null && a.morphCount == ref.morphCount && a.packedMorph.length == ref.morphCount && a.fps == ref.fps,
                "Sackboy target: " + a.morphCount + " face morphs held (like the PS4 .anim), " + a.fps + " fps");
            check(refRev != null && AnimationRetargeter.animRevision(null).getHead() == refRev.getHead(), "default .anim revision equals the PS4 tweaker .anim's (0x" + (refRev == null ? "?" : Integer.toHexString(refRev.getHead())) + ")");
        }

        // ---------- GUI ----------
        OUT.println("Import dialog");
        final TargetSkeleton target = sackboy != null ? sackboy : synth;
        AnimationImportDialog[] dlg = new AnimationImportDialog[1];
        EventQueue.invokeAndWait(() ->
        {
            dlg[0] = new AnimationImportDialog(null, "Import", target, null);
            dlg[0].setModalityType(Dialog.ModalityType.MODELESS);
            dlg[0].setVisible(true);
        });
        AnimationImportDialog d = dlg[0];
        String[] text = new String[1];
        EventQueue.invokeAndWait(() -> text[0] = d.getWarningText());
        check(text[0].contains(AnimationImportDialog.WARNING_TEXT) && text[0].contains("Mixamo") && text[0].contains("Sackboy"),
            "warning says only Mixamo animations for Sackboy are guaranteed");
        check(text[0].contains("OddSock") && text[0].contains("Toggle") && text[0].contains("Swoop"), "warning names the non-humanoid characters");
        EventQueue.invokeAndWait(() -> { try { d.loadSource(ueFbx); text[0] = d.getWarningText(); } catch (Exception ex) { throw new RuntimeException(ex); } });
        check(text[0].contains(AnimationImportDialog.NON_MIXAMO_TEXT) && text[0].contains(AnimationImportDialog.WARNING_TEXT),
            "non-Mixamo file makes the warning explicit (best effort)");
        File screenSource = PRIVATE_FBX.isFile() ? PRIVATE_FBX : mixFbx;
        EventQueue.invokeAndWait(() -> { try { d.loadSource(screenSource); text[0] = d.getWarningText(); } catch (Exception ex) { throw new RuntimeException(ex); } });
        check(!text[0].contains(AnimationImportDialog.NON_MIXAMO_TEXT), "Mixamo file shows the standard warning");
        JTable table = find(d, "animMapping", JTable.class);
        check(table != null && table.getRowCount() > 40, "bone mapping table lists the source bones (" + (table == null ? 0 : table.getRowCount()) + ")");
        check(table != null && table.getColumnModel().getColumn(1).getCellEditor() instanceof DefaultCellEditor e
              && e.getComponent() instanceof JComboBox<?> cb && cb.getItemCount() == target.size() + 1, "target column edits with a Bip01 dropdown");
        int hipsRow = -1;
        for (int i = 0; table != null && i < table.getRowCount(); i++) if (String.valueOf(table.getValueAt(i, 0)).endsWith("Hips")) hipsRow = i;
        check(hipsRow >= 0 && "Bip01 Pelvis".equals(table.getValueAt(hipsRow, 1)), "Hips -> Bip01 Pelvis in the table");
        final int hr = hipsRow;
        EventQueue.invokeAndWait(() ->
        {
            table.setValueAt(BoneMapping.UNMAPPED, hr, 1);
            d.savePreset("Test preset");
            d.autoMap();
        });
        check("Bip01 Pelvis".equals(table.getValueAt(hr, 1)), "Auto-Map restores the mapping");
        String cfg = Files.readString(Config.path);
        check(cfg.contains("animationMappingPresets") && cfg.contains("Test preset"), "preset saved in config.json");
        boolean[] loaded = new boolean[1];
        EventQueue.invokeAndWait(() -> loaded[0] = d.loadPreset("Test preset"));
        check(loaded[0] && BoneMapping.UNMAPPED.equals(table.getValueAt(hr, 1)), "preset load applies the saved mapping");
        EventQueue.invokeAndWait(() -> { d.deletePreset("Test preset"); d.autoMap(); });
        check(!Config.instance.animationMappingPresets.containsKey("Test preset"), "preset delete");
        List<String> missing = new ArrayList<>();
        for (String n : new String[] { "animWarning", "animSource", "animTarget", "animClip", "animFps", "animLoop", "animInPlace", "animHipScale",
            "animMapping", "animPresets", "animSummary", "animImport", "animBrowseSource", "animBrowseTarget", "animPresetSave", "animPresetLoad",
            "animPresetDelete", "animAutoMap" })
        {
            JComponent c = find(d, n, JComponent.class);
            if (c == null || c.getToolTipText() == null || c.getToolTipText().isBlank()) missing.add(n);
        }
        check(missing.isEmpty(), "every control has a tooltip " + missing);
        AnimationRetargeter.Result[] res = new AnimationRetargeter.Result[1];
        EventQueue.invokeAndWait(() -> res[0] = d.runImport());
        check(res[0] != null && res[0].animation.numFrames > 1, "Import from the dialog: " + (res[0] == null ? "-" : res[0].summary()));
        JLabel summary = find(d, "animSummary", JLabel.class);
        check(summary != null && summary.getText().contains("Mixamo rig detected") && summary.getText().contains("All body bones mapped"), "summary shows mapped bones");

        shot.getParentFile().mkdirs();
        EventQueue.invokeAndWait(() ->
        {
            BufferedImage img = new BufferedImage(d.getWidth(), d.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            d.getRootPane().paint(g);
            g.dispose();
            try { ImageIO.write(img, "png", shot); } catch (Exception ex) { throw new RuntimeException(ex); }
            d.dispose();
        });
        check(shot.isFile() && shot.length() > 5000, "screenshot " + shot);

        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static <T> T find(Container root, String name, Class<T> type)
    {
        for (Component c : root.getComponents())
        {
            if (name.equals(c.getName()) && type.isInstance(c)) return type.cast(c);
            if (c instanceof Container k) { T t = find(k, name, type); if (t != null) return t; }
        }
        return null;
    }
}
