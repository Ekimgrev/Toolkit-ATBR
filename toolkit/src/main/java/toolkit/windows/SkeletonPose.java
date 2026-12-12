package toolkit.windows;

import cwlib.io.imports.anim.TargetSkeleton;
import cwlib.resources.RAnimation;
import cwlib.structs.animation.AnimBone;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Locale;

/**
 * World-space joint positions of an {@link RAnimation}, frame by frame, for the animation skeleton
 * preview. Each bone's local transform (translation, rotation, scale for that frame) is multiplied
 * onto its parent's, walking parent to child. Positions are turned so the character stands upright
 * (+Y up, facing +Z, its left on +X) whether the file is Y-up or Z-up: the up axis comes from
 * pelvis to head (or the root to the highest joint, or the widest spread of the bones).
 */
public final class SkeletonPose
{
    public enum Side { LEFT, RIGHT, CENTER, ROOT, HELPER, FACE }

    private final RAnimation animation;
    private final int bones, frames, fps;
    private final String[] names;
    private final int[] parents;
    private final Side[] sides;
    private final Vector3f[][] world;
    private final Matrix3f orient = new Matrix3f();
    private String upAxis = "+Y";
    private final Vector3f min = new Vector3f(), max = new Vector3f();
    private int nonFinite;
    private float frameRadius;

    public SkeletonPose(RAnimation animation)
    {
        if (animation == null || animation.bones == null) throw new IllegalArgumentException("No animation to preview.");
        this.animation = animation;
        this.bones = animation.bones.length;
        this.frames = Math.max(1, animation.numFrames & 0xffff);
        this.fps = animation.fps > 0 ? animation.fps : 30;
        names = new String[bones];
        parents = new int[bones];
        sides = new Side[bones];
        for (int i = 0; i < bones; i++)
        {
            AnimBone b = animation.bones[i];
            names[i] = boneName(b.animHash);
            int p = b.parent;
            parents[i] = p < 0 || p >= bones || p == i ? -1 : p;
            sides[i] = side(names[i]);
        }
        // A parent loop would make the walk spin forever: cut it.
        for (int i = 0; i < bones; i++)
        {
            int steps = 0;
            for (int p = parents[i]; p >= 0; p = parents[p]) if (++steps > bones) { parents[i] = -1; break; }
        }

        Vector3f[][] raw = new Vector3f[frames][];
        for (int f = 0; f < frames; f++) raw[f] = computeWorld(f);
        detectOrientation(raw[0]);
        world = new Vector3f[frames][bones];
        min.set(Float.MAX_VALUE); max.set(-Float.MAX_VALUE);
        for (int f = 0; f < frames; f++)
            for (int i = 0; i < bones; i++)
            {
                Vector3f v = orient.transform(new Vector3f(raw[f][i]));
                if (!Float.isFinite(v.x) || !Float.isFinite(v.y) || !Float.isFinite(v.z)) { nonFinite++; v.set(0); }
                world[f][i] = v;
                min.min(v); max.max(v);
            }
        if (bones == 0) { min.set(-1); max.set(1); }
        for (int f = 0; f < frames; f++) frameRadius = Math.max(frameRadius, new Vector3f(getFrameMax(f)).sub(getFrameMin(f)).length() / 2);
    }

    // ---------------------------------------------------------------- names

    /** A known Sackboy Bip01 bone name for the hash, or bone_xxxxxxxx (the hash in hex). */
    public static String boneName(int hash) { return TargetSkeleton.nameForHash(hash); }

    public static Side side(String name)
    {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals("dummy01") || n.equals("bip01") || n.endsWith("footsteps")) return Side.HELPER;
        if (n.endsWith("pelvis")) return Side.ROOT;
        if (n.startsWith("bone_")) return Side.FACE;
        if (n.contains(" l ") || n.endsWith(" l") || n.contains("left")) return Side.LEFT;
        if (n.contains(" r ") || n.endsWith(" r") || n.contains("right")) return Side.RIGHT;
        return Side.CENTER;
    }

    // ---------------------------------------------------------------- frames

    private Vector4f packed(Vector4f[] pack, byte[] animated, int bone, int frame)
    {
        Vector4f base = pack != null && bone < pack.length ? pack[bone] : null;
        if (frame > 0 && animated != null && pack != null)
        {
            for (int i = 0; i < animated.length; i++)
                if ((animated[i] & 0xff) == bone)
                {
                    int at = bones + (frame - 1) * animated.length + i;
                    if (at < pack.length && pack[at] != null) return pack[at];
                    break;
                }
        }
        return base;
    }

    /** Local transform of a bone at a frame (frame 0 is the rest pose stored in the file). */
    public Matrix4f local(int bone, int frame)
    {
        Vector4f t = packed(animation.packedPosition, animation.posBonesAnimated, bone, frame);
        Vector4f r = packed(animation.packedRotation, animation.rotBonesAnimated, bone, frame);
        Vector4f s = packed(animation.packedScale, animation.scaledBonesAnimated, bone, frame);
        Vector3f tv = t == null ? new Vector3f() : new Vector3f(t.x, t.y, t.z);
        Quaternionf q = r == null ? new Quaternionf() : new Quaternionf(r.x, r.y, r.z, r.w);
        if (!Float.isFinite(q.lengthSquared()) || q.lengthSquared() < 1e-12f) q.identity(); else q.normalize();
        Vector3f sv = s == null ? new Vector3f(1) : new Vector3f(s.x, s.y, s.z);
        if (!Float.isFinite(sv.x + sv.y + sv.z) || sv.lengthSquared() < 1e-12f) sv.set(1);
        if (!Float.isFinite(tv.x + tv.y + tv.z)) tv.set(0);
        return new Matrix4f().translationRotateScale(tv, q, sv);
    }

    /** World-space joint positions straight from the file (no upright turn). */
    public Vector3f[] computeWorld(int frame)
    {
        Matrix4f[] m = new Matrix4f[bones];
        Vector3f[] out = new Vector3f[bones];
        for (int i = 0; i < bones; i++) resolve(i, frame, m);
        for (int i = 0; i < bones; i++) out[i] = m[i].getTranslation(new Vector3f());
        return out;
    }

    private Matrix4f resolve(int i, int frame, Matrix4f[] m)
    {
        if (m[i] != null) return m[i];
        Matrix4f l = local(i, frame);
        m[i] = parents[i] < 0 ? l : new Matrix4f(resolve(parents[i], frame, m)).mul(l);
        return m[i];
    }

    // ---------------------------------------------------------------- upright

    private int find(String suffix)
    {
        for (int i = 0; i < bones; i++) if (names[i].endsWith(suffix)) return i;
        return -1;
    }

    private void detectOrientation(Vector3f[] rest)
    {
        Vector3f up = null;
        int pelvis = find("Pelvis"), head = find("Head");
        if (pelvis >= 0 && head >= 0 && rest[head].distance(rest[pelvis]) > 1e-5f) up = new Vector3f(rest[head]).sub(rest[pelvis]);
        if (up == null && bones > 1)
        {
            // The widest spread of the joints is the height of a standing character.
            Vector3f lo = new Vector3f(Float.MAX_VALUE), hi = new Vector3f(-Float.MAX_VALUE), c = new Vector3f();
            for (Vector3f v : rest) { lo.min(v); hi.max(v); c.add(v); }
            c.div(bones);
            Vector3f ext = new Vector3f(hi).sub(lo);
            int axis = ext.y >= ext.x && ext.y >= ext.z ? 1 : ext.z >= ext.x ? 2 : 0;
            int root = 0;
            for (int i = 0; i < bones; i++) if (parents[i] < 0) { root = i; break; }
            float centre = c.get(axis), mid = (lo.get(axis) + hi.get(axis)) / 2;
            float sign = Math.abs(centre - rest[root].get(axis)) > 1e-5f ? Math.signum(centre - rest[root].get(axis)) : Math.signum(centre - mid + 1e-6f);
            up = new Vector3f().setComponent(axis, sign == 0 ? 1 : sign);
        }
        if (up == null) up = new Vector3f(0, 1, 0);
        Vector3f u = snap(up);
        upAxis = axisName(u);

        // Facing: the character's left (L bones minus R bones) crossed with up.
        Vector3f left = new Vector3f();
        for (String[] pair : new String[][] { { "L Thigh", "R Thigh" }, { "L Clavicle", "R Clavicle" }, { "L UpperArm", "R UpperArm" }, { "L Foot", "R Foot" } })
        {
            int a = find(pair[0]), b = find(pair[1]);
            if (a >= 0 && b >= 0) left.add(new Vector3f(rest[a]).sub(rest[b]));
        }
        left.sub(new Vector3f(u).mul(left.dot(u)));
        Vector3f x;
        if (left.length() > 1e-5f) x = snapPerp(left, u);
        else x = Math.abs(u.x) > 0.5f ? new Vector3f(0, 0, 1) : new Vector3f(1, 0, 0);
        Vector3f z = new Vector3f(x).cross(u);
        // Rows of orient are the new axes: x' = left, y' = up, z' = forward.
        orient.set(x.x, u.x, z.x, x.y, u.y, z.y, x.z, u.z, z.z);
    }

    private static Vector3f snap(Vector3f v)
    {
        float ax = Math.abs(v.x), ay = Math.abs(v.y), az = Math.abs(v.z);
        if (ay >= ax && ay >= az) return new Vector3f(0, Math.signum(v.y), 0);
        if (az >= ax) return new Vector3f(0, 0, Math.signum(v.z));
        return new Vector3f(Math.signum(v.x), 0, 0);
    }

    private static Vector3f snapPerp(Vector3f v, Vector3f up)
    {
        Vector3f s = snap(v);
        if (Math.abs(s.dot(up)) > 0.5f) return Math.abs(up.x) > 0.5f ? new Vector3f(0, 0, 1) : new Vector3f(1, 0, 0);
        return s;
    }

    private static String axisName(Vector3f u)
    {
        if (u.x != 0) return (u.x > 0 ? "+" : "-") + "X";
        if (u.z != 0) return (u.z > 0 ? "+" : "-") + "Z";
        return (u.y < 0 ? "-" : "+") + "Y";
    }

    // ---------------------------------------------------------------- playback

    /** The next frame index after stepping by delta, wrapping when looping, else clamped. */
    public static int step(int frame, int delta, int frames, boolean loop)
    {
        if (frames <= 0) return 0;
        int f = frame + delta;
        if (loop) return Math.floorMod(f, frames);
        return Math.max(0, Math.min(frames - 1, f));
    }

    // ---------------------------------------------------------------- getters

    public RAnimation getAnimation() { return animation; }
    public int getBoneCount() { return bones; }
    public int getFrameCount() { return frames; }
    public int getFps() { return fps; }
    public String getName(int bone) { return names[bone]; }
    public int getParent(int bone) { return parents[bone]; }
    public Side getSide(int bone) { return sides[bone]; }
    /** Upright joint positions at a frame (clamped into range). */
    public Vector3f[] getFrame(int frame) { return world[Math.max(0, Math.min(frames - 1, frame))]; }
    /** The file's up axis, as +Y, +Z and so on. */
    public String getUpAxis() { return upAxis; }
    /** Turn from the file's axes to the upright preview axes. */
    public Matrix3f getOrientation() { return new Matrix3f(orient); }
    public Vector3f getMin() { return new Vector3f(min); }
    public Vector3f getMax() { return new Vector3f(max); }
    /** Joint positions that weren't finite numbers (drawn at the origin instead). */
    public int getNonFiniteCount() { return nonFinite; }
    /** Bounding box of one frame's joints. */
    public Vector3f getFrameMin(int frame)
    {
        Vector3f m = new Vector3f(Float.MAX_VALUE);
        for (Vector3f v : getFrame(frame)) m.min(v);
        return bones == 0 ? new Vector3f(-1) : m;
    }
    public Vector3f getFrameMax(int frame)
    {
        Vector3f m = new Vector3f(-Float.MAX_VALUE);
        for (Vector3f v : getFrame(frame)) m.max(v);
        return bones == 0 ? new Vector3f(1) : m;
    }
    /** Half the diagonal of the largest single-frame bounding box (the skeleton's size, without root motion). */
    public float getFrameRadius() { return frameRadius; }
    public double getDuration() { return frames / (double) fps; }
}
