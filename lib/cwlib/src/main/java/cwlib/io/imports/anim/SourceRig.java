package cwlib.io.imports.anim;

import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * A source skeleton with animation clips, read from an .fbx or .glb/.gltf file. Local transforms are
 * produced by the format's {@link Sampler}, so FBX pre/post rotations and Euler orders stay exact.
 */
public final class SourceRig
{
    public record Trs(Vector3d t, Quaterniond r, Vector3d s)
    {
        public Matrix4d matrix() { return new Matrix4d().translationRotateScale(t, r, s); }
    }

    public static final class Bone
    {
        public final String name;
        public int parent = -1;
        public Bone(String name) { this.name = name; }
    }

    public static final class Clip
    {
        public final String name;
        public final double start, duration, fps;
        public Clip(String name, double start, double duration, double fps)
        {
            this.name = name; this.start = start; this.duration = duration; this.fps = fps;
        }
        @Override public String toString()
        {
            return String.format("%s (%.2f s%s)", name.isEmpty() ? "clip" : name, duration,
                fps > 0 ? String.format(", %.0f fps", fps) : "");
        }
    }

    /** Local transform of a bone in a clip at a time in seconds (clip == null gives the rest pose). */
    public interface Sampler { Trs local(int bone, Clip clip, double time); }

    public final String format;
    public final List<Bone> bones = new ArrayList<>();
    public final List<Clip> clips = new ArrayList<>();
    public Sampler sampler;

    public SourceRig(String format) { this.format = format; }

    public int indexOf(String name)
    {
        for (int i = 0; i < bones.size(); i++) if (bones.get(i).name.equals(name)) return i;
        return -1;
    }

    public List<String> names()
    {
        List<String> out = new ArrayList<>();
        for (Bone b : bones) out.add(b.name);
        return out;
    }

    public int depth(int bone)
    {
        int d = 0;
        while (bone >= 0 && (bone = bones.get(bone).parent) >= 0) d++;
        return d;
    }

    /** Global matrices of every bone (parents are resolved recursively, any order). */
    public Matrix4d[] globals(Clip clip, double time, Quaterniond[] rotations)
    {
        int n = bones.size();
        Matrix4d[] g = new Matrix4d[n];
        Trs[] local = new Trs[n];
        for (int i = 0; i < n; i++) local[i] = sampler.local(i, clip, time);
        for (int i = 0; i < n; i++) resolve(i, g, local, rotations);
        return g;
    }

    private void resolve(int i, Matrix4d[] g, Trs[] local, Quaterniond[] rot)
    {
        if (g[i] != null) return;
        int p = bones.get(i).parent;
        if (p >= 0)
        {
            resolve(p, g, local, rot);
            g[i] = new Matrix4d(g[p]).mul(local[i].matrix());
            if (rot != null) rot[i] = new Quaterniond(rot[p]).mul(local[i].r()).normalize();
        }
        else
        {
            g[i] = local[i].matrix();
            if (rot != null) rot[i] = new Quaterniond(local[i].r()).normalize();
        }
    }

    /** Piecewise-linear key curve (time in seconds). */
    public static final class Curve
    {
        public final double[] times, values;
        public Curve(double[] times, double[] values) { this.times = times; this.values = values; }
        public double at(double t)
        {
            int n = times.length;
            if (n == 0) return 0;
            if (t <= times[0]) return values[0];
            if (t >= times[n - 1]) return values[n - 1];
            int lo = 0, hi = n - 1;
            while (hi - lo > 1) { int mid = (lo + hi) >>> 1; if (times[mid] <= t) lo = mid; else hi = mid; }
            double span = times[hi] - times[lo];
            double f = span <= 0 ? 0 : (t - times[lo]) / span;
            return values[lo] + (values[hi] - values[lo]) * f;
        }
    }
}
