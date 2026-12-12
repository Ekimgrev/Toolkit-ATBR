package cwlib.io.imports.anim;

import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.IOException;
import java.util.*;

/**
 * Turns a binary FBX node tree into a {@link SourceRig}: Model (LimbNode/Null/Root) hierarchy with
 * Lcl Translation/Rotation/Scaling, PreRotation, PostRotation and RotationOrder, and every
 * AnimationStack with its AnimationCurveNodes (T/R/S, d|X d|Y d|Z) and AnimationCurves.
 */
public final class FbxAnimationReader
{
    public static final double KTIME = 46186158000.0;

    private static final class Model
    {
        long id; String name; String type;
        Vector3d t = new Vector3d(), r = new Vector3d(), s = new Vector3d(1, 1, 1), pre = new Vector3d(), post = new Vector3d();
        Vector3d rotOffset = new Vector3d(), rotPivot = new Vector3d();
        int order = 0;
        long parent = 0;
    }

    private FbxAnimationReader() { }

    public static SourceRig read(byte[] data) throws IOException
    {
        FbxReader fbx = FbxReader.read(data);
        FbxReader.Node objects = fbx.find("Objects"), connections = fbx.find("Connections");
        if (objects == null || connections == null) throw new IOException("FBX has no Objects/Connections");

        double frameRate = frameRate(fbx.find("GlobalSettings"));

        Map<Long, Model> models = new LinkedHashMap<>();
        Map<Long, FbxReader.Node> curveNodes = new HashMap<>(), curves = new HashMap<>(), stacks = new LinkedHashMap<>(),
            layers = new HashMap<>();
        for (FbxReader.Node o : objects.children)
        {
            switch (o.name)
            {
                case "Model" ->
                {
                    Model m = new Model();
                    m.id = o.id(); m.name = o.objectName(); m.type = o.subClass();
                    FbxReader.Node p70 = o.child("Properties70");
                    if (p70 != null) for (FbxReader.Node p : p70.all("P"))
                    {
                        String key = String.valueOf(p.prop(0));
                        switch (key)
                        {
                            case "Lcl Translation" -> m.t = vec(p);
                            case "Lcl Rotation" -> m.r = vec(p);
                            case "Lcl Scaling" -> m.s = vec(p);
                            case "PreRotation" -> m.pre = vec(p);
                            case "PostRotation" -> m.post = vec(p);
                            case "RotationOffset" -> m.rotOffset = vec(p);
                            case "RotationPivot" -> m.rotPivot = vec(p);
                            case "RotationOrder" -> m.order = ((Number) p.prop(4)).intValue();
                            default -> { }
                        }
                    }
                    models.put(m.id, m);
                }
                case "AnimationCurveNode" -> curveNodes.put(o.id(), o);
                case "AnimationCurve" -> curves.put(o.id(), o);
                case "AnimationStack" -> stacks.put(o.id(), o);
                case "AnimationLayer" -> layers.put(o.id(), o);
                default -> { }
            }
        }
        if (models.isEmpty()) throw new IOException("FBX has no skeleton (no Model objects)");

        // Connections
        Map<Long, Map<String, Long>> curveToNode = new HashMap<>(); // curve node id -> axis -> curve id
        Map<Long, long[]> nodeTarget = new HashMap<>(); // curve node -> (model id)
        Map<Long, String> nodeProp = new HashMap<>();
        Map<Long, Long> nodeLayer = new HashMap<>(), layerStack = new HashMap<>();
        for (FbxReader.Node c : connections.all("C"))
        {
            String kind = String.valueOf(c.prop(0));
            long child = ((Number) c.prop(1)).longValue(), parent = ((Number) c.prop(2)).longValue();
            if (kind.equals("OO"))
            {
                if (models.containsKey(child) && models.containsKey(parent)) models.get(child).parent = parent;
                else if (curveNodes.containsKey(child) && layers.containsKey(parent)) nodeLayer.put(child, parent);
                else if (layers.containsKey(child) && stacks.containsKey(parent)) layerStack.put(child, parent);
            }
            else if (kind.equals("OP"))
            {
                String prop = String.valueOf(c.prop(3));
                if (curves.containsKey(child) && curveNodes.containsKey(parent))
                    curveToNode.computeIfAbsent(parent, k -> new HashMap<>()).put(prop, child);
                else if (curveNodes.containsKey(child) && models.containsKey(parent))
                {
                    nodeTarget.put(child, new long[] { parent });
                    nodeProp.put(child, prop);
                }
            }
        }

        // Skeleton: every Model except meshes/cameras/lights (keep Null and Root so hierarchy stays intact).
        List<Model> list = new ArrayList<>();
        for (Model m : models.values())
            if (!m.type.equals("Mesh") && !m.type.equals("Camera") && !m.type.equals("Light")) list.add(m);
        Map<Long, Integer> index = new HashMap<>();
        SourceRig rig = new SourceRig("FBX " + fbx.version);
        for (Model m : list) { index.put(m.id, rig.bones.size()); rig.bones.add(new SourceRig.Bone(m.name)); }
        for (int i = 0; i < list.size(); i++)
        {
            Integer p = index.get(list.get(i).parent);
            rig.bones.get(i).parent = p == null ? -1 : p;
        }

        // Clips: curves[clip][bone][0..8] = T xyz, R xyz, S xyz
        List<SourceRig.Curve[][]> clipCurves = new ArrayList<>();
        if (stacks.isEmpty() && !curveNodes.isEmpty()) stacks.put(0L, null);
        for (Map.Entry<Long, FbxReader.Node> stack : stacks.entrySet())
        {
            SourceRig.Curve[][] perBone = new SourceRig.Curve[list.size()][9];
            double minT = Double.MAX_VALUE, maxT = -Double.MAX_VALUE;
            for (Map.Entry<Long, long[]> e : nodeTarget.entrySet())
            {
                Long layer = nodeLayer.get(e.getKey());
                Long st = layer == null ? null : layerStack.get(layer);
                if (stack.getValue() != null && st != null && !st.equals(stack.getKey())) continue;
                Integer bone = index.get(e.getValue()[0]);
                if (bone == null) continue;
                String prop = nodeProp.get(e.getKey());
                int base = prop.equals("Lcl Translation") ? 0 : prop.equals("Lcl Rotation") ? 3 : prop.equals("Lcl Scaling") ? 6 : -1;
                if (base < 0) continue;
                Map<String, Long> axes = curveToNode.getOrDefault(e.getKey(), Map.of());
                String[] names = { "d|X", "d|Y", "d|Z" };
                for (int a = 0; a < 3; a++)
                {
                    Long cid = axes.get(names[a]);
                    if (cid == null) continue;
                    FbxReader.Node cv = curves.get(cid);
                    long[] kt = cv.child("KeyTime") == null ? new long[0] : (long[]) cv.child("KeyTime").prop(0);
                    double[] kv = cv.child("KeyValueFloat") == null ? new double[0] : (double[]) cv.child("KeyValueFloat").prop(0);
                    int n = Math.min(kt.length, kv.length);
                    if (n == 0) continue;
                    double[] times = new double[n], values = Arrays.copyOf(kv, n);
                    for (int k = 0; k < n; k++) times[k] = kt[k] / KTIME;
                    minT = Math.min(minT, times[0]); maxT = Math.max(maxT, times[n - 1]);
                    perBone[bone][base + a] = new SourceRig.Curve(times, values);
                }
            }
            if (minT == Double.MAX_VALUE) continue;
            String name = stack.getValue() == null ? "Take 001" : stack.getValue().objectName();
            rig.clips.add(new SourceRig.Clip(name, minT, Math.max(0, maxT - minT), frameRate));
            clipCurves.add(perBone);
        }

        final List<Model> skel = list;
        rig.sampler = (bone, clip, time) ->
        {
            Model m = skel.get(bone);
            double[] v = { m.t.x, m.t.y, m.t.z, m.r.x, m.r.y, m.r.z, m.s.x, m.s.y, m.s.z };
            if (clip != null)
            {
                SourceRig.Curve[] c = clipCurves.get(rig.clips.indexOf(clip))[bone];
                for (int k = 0; k < 9; k++) if (c[k] != null) v[k] = c[k].at(clip.start + time);
            }
            Quaterniond q = euler(m.pre.x, m.pre.y, m.pre.z, 0)
                .mul(euler(v[3], v[4], v[5], m.order))
                .mul(euler(m.post.x, m.post.y, m.post.z, 0).invert());
            Vector3d t = new Vector3d(v[0], v[1], v[2]).add(m.rotOffset);
            return new SourceRig.Trs(t, q.normalize(), new Vector3d(v[6], v[7], v[8]));
        };
        return rig;
    }

    /** FBX Euler (degrees) to a quaternion. Order 0 = eEulerXYZ (X applied first) ... 5 = eEulerZYX; 6 = spheric (as XYZ). */
    public static Quaterniond euler(double x, double y, double z, int order)
    {
        // (built by hand: Quaterniond.rotationX/Y/Z in the JOML version we ship sets the wrong component)
        double hx = Math.toRadians(x) / 2, hy = Math.toRadians(y) / 2, hz = Math.toRadians(z) / 2;
        Quaterniond qx = new Quaterniond(Math.sin(hx), 0, 0, Math.cos(hx));
        Quaterniond qy = new Quaterniond(0, Math.sin(hy), 0, Math.cos(hy));
        Quaterniond qz = new Quaterniond(0, 0, Math.sin(hz), Math.cos(hz));
        Quaterniond[] q = switch (order)
        {
            case 1 -> new Quaterniond[] { qx, qz, qy };
            case 2 -> new Quaterniond[] { qy, qz, qx };
            case 3 -> new Quaterniond[] { qy, qx, qz };
            case 4 -> new Quaterniond[] { qz, qx, qy };
            case 5 -> new Quaterniond[] { qz, qy, qx };
            default -> new Quaterniond[] { qx, qy, qz };
        };
        // first applied is rightmost
        return new Quaterniond(q[2]).mul(q[1]).mul(q[0]);
    }

    private static Vector3d vec(FbxReader.Node p)
    {
        return new Vector3d(((Number) p.prop(4)).doubleValue(), ((Number) p.prop(5)).doubleValue(),
            ((Number) p.prop(6)).doubleValue());
    }

    private static double frameRate(FbxReader.Node settings)
    {
        if (settings == null || settings.child("Properties70") == null) return 30;
        int mode = -1; double custom = -1;
        for (FbxReader.Node p : settings.child("Properties70").all("P"))
        {
            String key = String.valueOf(p.prop(0));
            if (key.equals("TimeMode")) mode = ((Number) p.prop(4)).intValue();
            if (key.equals("CustomFrameRate")) custom = ((Number) p.prop(4)).doubleValue();
        }
        return switch (mode)
        {
            case 1 -> 120; case 2 -> 100; case 3 -> 60; case 4 -> 50; case 5 -> 48; case 6 -> 30; case 7, 8 -> 30;
            case 9 -> 29.97; case 10 -> 25; case 11 -> 24; case 13 -> 23.976; case 14 -> custom > 0 ? custom : 30;
            case 15 -> 96; case 16 -> 72; case 17 -> 59.94; case 18 -> 119.88;
            default -> 30;
        };
    }
}
