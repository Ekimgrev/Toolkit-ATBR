package cwlib.io.imports.anim;

import de.javagl.jgltf.model.*;
import de.javagl.jgltf.model.io.GltfModelReader;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** Reads a .glb/.gltf skeleton (node TRS) and its animations (LINEAR, STEP and CUBICSPLINE samplers). */
public final class GltfAnimationReader
{
    private GltfAnimationReader() { }

    private static final class Channel { double[] times; double[][] values; boolean step; }

    public static GltfModel load(Path path) throws IOException
    {
        try { return new GltfModelReader().read(path.toUri()); }
        catch (Exception ex) { throw new IOException("Couldn't read glTF " + path.getFileName() + ": " + ex.getMessage(), ex); }
    }

    public static SourceRig read(Path path) throws IOException { return read(load(path)); }

    public static SourceRig read(GltfModel model)
    {
        // Bones: skin joints and animated nodes plus all their ancestors.
        LinkedHashSet<NodeModel> set = new LinkedHashSet<>();
        for (SkinModel skin : model.getSkinModels()) set.addAll(skin.getJoints());
        for (AnimationModel a : model.getAnimationModels())
            for (AnimationModel.Channel c : a.getChannels()) if (c.getNodeModel() != null) set.add(c.getNodeModel());
        List<NodeModel> nodes = new ArrayList<>();
        for (NodeModel n : set)
        {
            List<NodeModel> chain = new ArrayList<>();
            for (NodeModel p = n; p != null; p = p.getParent()) chain.add(0, p);
            for (NodeModel p : chain) if (!nodes.contains(p)) nodes.add(p);
        }
        SourceRig rig = new SourceRig("glTF");
        Map<NodeModel, Integer> index = new HashMap<>();
        for (NodeModel n : nodes)
        {
            index.put(n, rig.bones.size());
            rig.bones.add(new SourceRig.Bone(n.getName() == null ? "node" + model.getNodeModels().indexOf(n) : n.getName()));
        }
        for (NodeModel n : nodes)
            rig.bones.get(index.get(n)).parent = n.getParent() == null || !index.containsKey(n.getParent()) ? -1 : index.get(n.getParent());

        SourceRig.Trs[] rest = new SourceRig.Trs[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) rest[i] = restOf(nodes.get(i));

        List<Map<Integer, Channel[]>> clipData = new ArrayList<>();
        int ai = 0;
        for (AnimationModel a : model.getAnimationModels())
        {
            Map<Integer, Channel[]> per = new HashMap<>();
            double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
            for (AnimationModel.Channel c : a.getChannels())
            {
                Integer b = index.get(c.getNodeModel());
                int slot = switch (c.getPath()) { case "translation" -> 0; case "rotation" -> 1; case "scale" -> 2; default -> -1; };
                if (b == null || slot < 0) continue;
                AnimationModel.Sampler s = c.getSampler();
                double[][] in = floats(s.getInput());
                double[][] out = floats(s.getOutput());
                Channel ch = new Channel();
                ch.times = new double[in.length];
                for (int k = 0; k < in.length; k++) ch.times[k] = in[k][0];
                boolean cubic = s.getInterpolation() == AnimationModel.Interpolation.CUBICSPLINE;
                ch.values = new double[in.length][];
                for (int k = 0; k < in.length; k++) ch.values[k] = cubic ? out[k * 3 + 1] : out[Math.min(k, out.length - 1)];
                ch.step = s.getInterpolation() == AnimationModel.Interpolation.STEP;
                if (in.length > 0) { min = Math.min(min, ch.times[0]); max = Math.max(max, ch.times[in.length - 1]); }
                per.computeIfAbsent(b, k -> new Channel[3])[slot] = ch;
            }
            if (min == Double.MAX_VALUE) { min = 0; max = 0; }
            rig.clips.add(new SourceRig.Clip(a.getName() == null ? "Animation " + ai : a.getName(), min, max - min, 0));
            clipData.add(per);
            ai++;
        }

        rig.sampler = (bone, clip, time) ->
        {
            SourceRig.Trs r = rest[bone];
            if (clip == null) return r;
            Channel[] ch = clipData.get(rig.clips.indexOf(clip)).get(bone);
            if (ch == null) return r;
            double t = clip.start + time;
            Vector3d tr = ch[0] == null ? r.t() : vec(sample(ch[0], t, false));
            Quaterniond q = r.r();
            if (ch[1] != null) { double[] v = sample(ch[1], t, true); q = new Quaterniond(v[0], v[1], v[2], v[3]).normalize(); }
            Vector3d sc = ch[2] == null ? r.s() : vec(sample(ch[2], t, false));
            return new SourceRig.Trs(tr, q, sc);
        };
        return rig;
    }

    static SourceRig.Trs restOf(NodeModel n)
    {
        float[] m = n.getMatrix();
        if (m != null && n.getTranslation() == null && n.getRotation() == null && n.getScale() == null)
        {
            org.joml.Matrix4d mat = new org.joml.Matrix4d().set(toDouble(m));
            return new SourceRig.Trs(mat.getTranslation(new Vector3d()), mat.getNormalizedRotation(new Quaterniond()),
                mat.getScale(new Vector3d()));
        }
        float[] t = n.getTranslation(), r = n.getRotation(), s = n.getScale();
        return new SourceRig.Trs(t == null ? new Vector3d() : new Vector3d(t[0], t[1], t[2]),
            r == null ? new Quaterniond() : new Quaterniond(r[0], r[1], r[2], r[3]).normalize(),
            s == null ? new Vector3d(1, 1, 1) : new Vector3d(s[0], s[1], s[2]));
    }

    private static double[] toDouble(float[] f) { double[] d = new double[f.length]; for (int i = 0; i < f.length; i++) d[i] = f[i]; return d; }

    private static Vector3d vec(double[] v) { return new Vector3d(v[0], v[1], v[2]); }

    private static double[] sample(Channel c, double t, boolean quat)
    {
        int n = c.times.length;
        if (t <= c.times[0] || n == 1) return c.values[0];
        if (t >= c.times[n - 1]) return c.values[n - 1];
        int lo = 0, hi = n - 1;
        while (hi - lo > 1) { int mid = (lo + hi) >>> 1; if (c.times[mid] <= t) lo = mid; else hi = mid; }
        if (c.step) return c.values[lo];
        double f = (t - c.times[lo]) / Math.max(1e-12, c.times[hi] - c.times[lo]);
        double[] a = c.values[lo], b = c.values[hi];
        if (quat)
        {
            Quaterniond qa = new Quaterniond(a[0], a[1], a[2], a[3]), qb = new Quaterniond(b[0], b[1], b[2], b[3]);
            Quaterniond q = qa.slerp(qb, f, new Quaterniond());
            return new double[] { q.x, q.y, q.z, q.w };
        }
        double[] o = new double[a.length];
        for (int i = 0; i < a.length; i++) o[i] = a[i] + (b[i] - a[i]) * f;
        return o;
    }

    /** Reads any accessor as floats (normalized integer types are converted). */
    static double[][] floats(AccessorModel accessor)
    {
        int count = accessor.getCount(), comps = accessor.getElementType().getNumComponents();
        AccessorData data = accessor.getAccessorData();
        double[][] out = new double[count][comps];
        for (int i = 0; i < count; i++)
            for (int c = 0; c < comps; c++)
            {
                if (data instanceof AccessorFloatData f) out[i][c] = f.get(i, c);
                else if (data instanceof AccessorShortData s) out[i][c] = s.isUnsigned() ? s.get(i, c) / 65535.0 : Math.max(s.get(i, c) / 32767.0, -1);
                else if (data instanceof AccessorByteData b) out[i][c] = b.isUnsigned() ? b.get(i, c) / 255.0 : Math.max(b.get(i, c) / 127.0, -1);
                else if (data instanceof AccessorIntData in) out[i][c] = in.get(i, c);
            }
        return out;
    }
}
