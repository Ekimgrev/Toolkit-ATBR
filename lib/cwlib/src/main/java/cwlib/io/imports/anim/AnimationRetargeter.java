package cwlib.io.imports.anim;

import cwlib.resources.RAnimation;
import cwlib.structs.animation.Locator;
import org.joml.*;

import java.lang.Math;
import java.util.*;

/**
 * Retargets a source clip onto a {@link TargetSkeleton} with rest-pose alignment:
 * <ol>
 * <li>A rig-wide rotation C maps the source's world axes onto the target's (from each rig's own
 *     up = pelvis to head and left = right thigh to left thigh), so Y-up/Z-up and facing don't matter.</li>
 * <li>Per mapped bone, an alignment R turns the target's rest bone direction (bone to mapped child)
 *     onto the source's rest direction (torso bones also keep the rig's left axis, so they don't twist).</li>
 * <li>Each frame, the source bone's world rotation delta from its rest pose (in target axes) is applied
 *     to the aligned target rest: Qt = (C Qs C^-1)(C Qs_rest C^-1)^-1 R Qt_rest, then made local to the
 *     animated parent. Unmapped bones keep their rest local rotation.</li>
 * <li>Root (Hips) motion is scaled by target hip height / source hip height x the hip-scale option,
 *     optionally with horizontal motion removed (in place).</li>
 * </ol>
 */
public final class AnimationRetargeter
{
    public static final class Options
    {
        public int clip = 0;
        public int fps = 30;
        public boolean loop = true;
        public boolean inPlace = false;
        public double hipScale = 1.0;
    }

    public static final class Result
    {
        public RAnimation animation;
        public boolean mixamo;
        public List<String> mappedTargets = new ArrayList<>(), unmappedTargets = new ArrayList<>(), unusedSource = new ArrayList<>();
        public List<String> warnings = new ArrayList<>();
        public double hipRatio = 1, sourceHipHeight, targetHipHeight;
        public int hipBone = -1;
        public int frames;
        /** World rotation of each target bone per frame (target axes), for checks. */
        public Quaterniond[][] targetWorld;
        public Vector3d[][] targetWorldPos, sourceWorldPos;
        public int[] targetToSource;
        public Quaterniondc axes;

        public String summary()
        {
            return String.format("%d target bones mapped, %d left at rest; %d source bones unused; %d frames; hip scale %.3f",
                mappedTargets.size(), unmappedTargets.size(), unusedSource.size(), frames, hipRatio);
        }
    }

    private AnimationRetargeter() { }

    /**
     * The revision a new .anim is written at when there's no real game .anim to copy it from:
     * r891 (0x37b), compression 7, the revision of a working LBP3 PS4 Animation Tweaker's .anim.
     */
    public static final cwlib.types.data.Revision PS4_ANIM_REVISION = new cwlib.types.data.Revision(0x37b);
    public static final byte PS4_ANIM_COMPRESSION = 7;

    /**
     * The revision to write a new .anim at: the preferred one (taken from a real .anim) when it's a
     * packed-format .anim revision (0x378 to 0x3b1, the layout LBP3 PS4 Animation Tweakers use),
     * otherwise {@link #PS4_ANIM_REVISION}. A mesh's or plan's revision (e.g. 0x21803f9) isn't used.
     */
    public static cwlib.types.data.Revision animRevision(cwlib.types.data.Revision preferred)
    {
        if (preferred != null && preferred.getVersion() >= 0x378 && preferred.getVersion() <= 0x3b1) return preferred;
        return PS4_ANIM_REVISION;
    }

    /** Sackboy's face (morph) rest weights: his 29 morphs, neutral face (morph 0 on, 13/14 at 0.2). */
    public static final int SACKBOY_MORPHS = 29;
    public static float[] sackboyFaceRest()
    {
        float[] w = new float[SACKBOY_MORPHS];
        w[0] = 1.0f; w[13] = 0.2f; w[14] = 0.2f;
        return w;
    }

    /** Whether a skeleton is Sackboy's 43-bone Dummy01/Bip01 rig. */
    public static boolean isSackboy(TargetSkeleton t)
    {
        if (t == null || t.size() != 43) return false;
        return t.hashes[0] == RAnimation.calculateAnimationHash("Dummy01") &&
            Arrays.stream(t.hashes).anyMatch(h -> h == RAnimation.calculateAnimationHash("Bip01 Head"));
    }

    public static Result retarget(SourceRig src, TargetSkeleton tgt, Map<String, String> sourceToTarget, Options opt)
    {
        if (src.clips.isEmpty()) throw new IllegalStateException("The file has no animation clips");
        if (tgt.size() > 255) throw new IllegalStateException("Target skeleton has more than 255 bones");
        SourceRig.Clip clip = src.clips.get(Math.max(0, Math.min(opt.clip, src.clips.size() - 1)));
        Result res = new Result();
        res.mixamo = BoneMapping.isMixamo(src.names());
        int nt = tgt.size(), ns = src.bones.size();

        // Resolve mapping: deepest source drives rotation, shallowest gives the rest direction.
        int[] deep = new int[nt], shallow = new int[nt];
        Arrays.fill(deep, -1); Arrays.fill(shallow, -1);
        for (Map.Entry<String, String> e : sourceToTarget.entrySet())
        {
            int s = src.indexOf(e.getKey());
            if (s < 0 || e.getValue() == null || e.getValue().equals(BoneMapping.UNMAPPED)) continue;
            int t = tgt.indexOf(e.getValue());
            if (t < 0) { res.unusedSource.add(e.getKey()); continue; }
            if (deep[t] < 0 || src.depth(s) > src.depth(deep[t])) deep[t] = s;
            if (shallow[t] < 0 || src.depth(s) < src.depth(shallow[t])) shallow[t] = s;
        }
        Set<Integer> usedSrc = new HashSet<>();
        for (int t = 0; t < nt; t++)
        {
            if (deep[t] >= 0) { res.mappedTargets.add(tgt.names[t]); usedSrc.add(deep[t]); usedSrc.add(shallow[t]); }
            else res.unmappedTargets.add(tgt.names[t]);
        }
        for (int s = 0; s < ns; s++)
            if (!usedSrc.contains(s) && !res.unusedSource.contains(src.bones.get(s).name)) res.unusedSource.add(src.bones.get(s).name);
        res.targetToSource = deep;
        if (res.mappedTargets.isEmpty()) throw new IllegalStateException("No bones are mapped; map at least the hips/pelvis");

        int[] order = tgt.topoOrder();

        // Target rest globals
        Matrix4d[] tRestM = new Matrix4d[nt];
        Quaterniond[] tRestQ = new Quaterniond[nt];
        Quaterniond rootQ = tgt.rootParent.getNormalizedRotation(new Quaterniond());
        for (int i : order)
        {
            Matrix4d local = new Matrix4d().translationRotateScale(tgt.restT[i], tgt.restR[i], tgt.restS[i]);
            int p = tgt.parents[i];
            tRestM[i] = new Matrix4d(p < 0 ? tgt.rootParent : tRestM[p]).mul(local);
            tRestQ[i] = new Quaterniond(p < 0 ? rootQ : tRestQ[p]).mul(tgt.restR[i]).normalize();
        }
        Vector3d[] tRestP = new Vector3d[nt];
        for (int i = 0; i < nt; i++) tRestP[i] = tRestM[i].getTranslation(new Vector3d());

        // Source rest globals
        Quaterniond[] sRestQ = new Quaterniond[ns];
        Matrix4d[] sRestM = src.globals(null, 0, sRestQ);
        Vector3d[] sRestP = new Vector3d[ns];
        for (int i = 0; i < ns; i++) sRestP[i] = sRestM[i].getTranslation(new Vector3d());

        // Rig axes
        int tPelvis = find(tgt, "Pelvis"), tHead = find(tgt, "Head"), tL = find(tgt, "L Thigh"), tR = find(tgt, "R Thigh");
        Quaterniond C = new Quaterniond();
        Vector3d upT = new Vector3d(0, 1, 0), leftT = new Vector3d(1, 0, 0);
        boolean axesOk = tPelvis >= 0 && tHead >= 0 && tL >= 0 && tR >= 0
                         && shallow[tPelvis] >= 0 && shallow[tHead] >= 0 && shallow[tL] >= 0 && shallow[tR] >= 0;
        if (axesOk)
        {
            upT = new Vector3d(tRestP[tHead]).sub(tRestP[tPelvis]);
            leftT = new Vector3d(tRestP[tL]).sub(tRestP[tR]);
            Vector3d upS = new Vector3d(sRestP[shallow[tHead]]).sub(sRestP[shallow[tPelvis]]);
            Vector3d leftS = new Vector3d(sRestP[shallow[tL]]).sub(sRestP[shallow[tR]]);
            Matrix3d mt = basis(upT, leftT), ms = basis(upS, leftS);
            if (mt == null || ms == null) axesOk = false;
            else C = new Matrix3d(mt).mul(new Matrix3d(ms).transpose()).getNormalizedRotation(new Quaterniond());
            upT.normalize();
            leftT.sub(new Vector3d(upT).mul(leftT.dot(upT))).normalize();
        }
        if (!axesOk)
            res.warnings.add("Couldn't find pelvis, head and both thighs in both rigs; assuming both use the same axes (best effort).");
        res.axes = C;
        Quaterniond Cinv = new Quaterniond(C).invert();

        Vector3d[] sRestPc = new Vector3d[ns];
        Quaterniond[] sRestQc = new Quaterniond[ns];
        for (int i = 0; i < ns; i++) { sRestPc[i] = C.transform(new Vector3d(sRestP[i])); sRestQc[i] = new Quaterniond(C).mul(sRestQ[i]); }
        Vector3d leftSc = axesOk ? new Vector3d(sRestPc[shallow[tL]]).sub(sRestPc[shallow[tR]]) : new Vector3d(leftT);

        // Per-bone alignment
        Quaterniond[] align = new Quaterniond[nt];
        for (int b : order)
        {
            int p = tgt.parents[b];
            Quaterniond inherit = p >= 0 && align[p] != null ? align[p] : new Quaterniond();
            if (deep[b] < 0) { align[b] = inherit; continue; }
            int c = mappedChild(tgt, b, deep);
            if (c < 0) { align[b] = new Quaterniond(inherit); continue; }
            Vector3d dT = new Vector3d(tRestP[c]).sub(tRestP[b]);
            Vector3d dS = new Vector3d(sRestPc[shallow[c]]).sub(sRestPc[shallow[b]]);
            if (dT.length() < 1e-6 || dS.length() < 1e-6) { align[b] = new Quaterniond(inherit); continue; }
            dT.normalize(); dS.normalize();
            Quaterniond r = null;
            if (Math.abs(dT.dot(upT)) > 0.7)
            {
                Matrix3d fs = basis(dS, leftSc), ft = basis(dT, leftT);
                if (fs != null && ft != null) r = new Matrix3d(fs).mul(new Matrix3d(ft).transpose()).getNormalizedRotation(new Quaterniond());
            }
            if (r == null) r = new Quaterniond().rotationTo(dT, dS);
            align[b] = r;
        }

        // Hips
        int hip = -1;
        for (int b : order) if (deep[b] >= 0) { hip = b; break; }
        if (tPelvis >= 0 && deep[tPelvis] >= 0) hip = tPelvis;
        res.hipBone = hip;
        int sHip = hip >= 0 ? shallow[hip] : -1;
        double hT = height(tRestP, tRestP[hip], upT, allIdx(nt, deep, true));
        double hS = height(sRestPc, sRestPc[sHip], upT, sourceUsed(deep, shallow));
        res.targetHipHeight = hT; res.sourceHipHeight = hS;
        double ratio = hS > 1e-6 && hT > 1e-6 ? hT / hS : 1;
        if (!(hS > 1e-6 && hT > 1e-6)) res.warnings.add("Couldn't measure hip heights; root motion isn't scaled.");
        ratio *= opt.hipScale;
        res.hipRatio = ratio;

        // Sample
        double fps = Math.max(1, opt.fps);
        int frames = Math.max(2, (int) Math.round(clip.duration * fps) + 1);
        Quaterniond[][] localQ = new Quaterniond[frames][nt];
        Vector3d[] hipPos = new Vector3d[frames];
        res.targetWorld = new Quaterniond[frames][];
        res.targetWorldPos = new Vector3d[frames][];
        res.sourceWorldPos = new Vector3d[frames][];
        for (int f = 0; f < frames; f++)
        {
            double t = Math.min(clip.duration, f / fps);
            Quaterniond[] sQ = new Quaterniond[ns];
            Matrix4d[] sM = src.globals(clip, t, sQ);
            Quaterniond[] tQ = new Quaterniond[nt];
            Matrix4d[] tM = new Matrix4d[nt];
            Vector3d desiredHip = null;
            if (hip >= 0)
            {
                Vector3d d = C.transform(sM[sHip].getTranslation(new Vector3d()).sub(sRestP[sHip])).mul(ratio);
                if (opt.inPlace) d = new Vector3d(upT).mul(d.dot(upT));
                desiredHip = new Vector3d(tRestP[hip]).add(d);
            }
            for (int b : order)
            {
                int p = tgt.parents[b];
                Quaterniond parentQ = p < 0 ? rootQ : tQ[p];
                Matrix4d parentM = p < 0 ? tgt.rootParent : tM[p];
                if (deep[b] >= 0)
                {
                    int s = deep[b];
                    Quaterniond qs = new Quaterniond(C).mul(sQ[s]);
                    Quaterniond delta = qs.mul(new Quaterniond(sRestQc[s]).invert(), new Quaterniond());
                    tQ[b] = delta.mul(align[b]).mul(tRestQ[b]).normalize();
                }
                else tQ[b] = new Quaterniond(parentQ).mul(tgt.restR[b]).normalize();
                Quaterniond lq = new Quaterniond(parentQ).invert().mul(tQ[b]).normalize();
                localQ[f][b] = lq;
                Vector3d lt = tgt.restT[b];
                if (b == hip && desiredHip != null)
                {
                    lt = new Matrix4d(parentM).invert().transformPosition(new Vector3d(desiredHip));
                    hipPos[f] = lt;
                }
                tM[b] = new Matrix4d(parentM).mul(new Matrix4d().translationRotateScale(lt, lq, tgt.restS[b]));
            }
            res.targetWorld[f] = tQ;
            Vector3d[] tp = new Vector3d[nt];
            for (int i = 0; i < nt; i++) tp[i] = tM[i].getTranslation(new Vector3d());
            res.targetWorldPos[f] = tp;
            Vector3d[] sp = new Vector3d[ns];
            for (int i = 0; i < ns; i++) sp[i] = C.transform(sM[i].getTranslation(new Vector3d()));
            res.sourceWorldPos[f] = sp;
        }

        // Loop: drop a duplicated end frame so the loop doesn't hitch.
        if (opt.loop && frames > 2)
        {
            boolean same = true;
            for (int b = 0; b < nt && same; b++)
                if (Math.abs(Math.abs(localQ[0][b].dot(localQ[frames - 1][b])) - 1) > 1e-5) same = false;
            if (same && hip >= 0 && hipPos[0] != null && hipPos[0].distance(hipPos[frames - 1]) > 1e-3 * Math.max(1, hT)) same = false;
            if (same) frames--;
        }
        res.frames = frames;

        // Hemisphere continuity
        for (int b = 0; b < nt; b++)
            for (int f = 1; f < frames; f++)
                if (localQ[f][b].dot(localQ[f - 1][b]) < 0)
                    localQ[f][b].set(-localQ[f][b].x, -localQ[f][b].y, -localQ[f][b].z, -localQ[f][b].w);

        res.animation = build(tgt, localQ, hipPos, hip, frames, (int) fps);
        if (!res.mixamo)
            res.warnings.add(0, "Not a Mixamo rig: retargeting is best effort and may need manual bone mapping.");
        return res;
    }

    private static RAnimation build(TargetSkeleton tgt, Quaterniond[][] q, Vector3d[] hipPos, int hip, int frames, int fps)
    {
        int nt = tgt.size();
        List<Integer> rot = new ArrayList<>(), pos = new ArrayList<>();
        for (int b = 0; b < nt; b++)
        {
            for (int f = 1; f < frames; f++)
                if (Math.abs(Math.abs(q[f][b].dot(q[0][b])) - 1) > 1e-7) { rot.add(b); break; }
        }
        if (hip >= 0 && hipPos[0] != null)
            for (int f = 1; f < frames; f++) if (hipPos[f].distance(hipPos[0]) > 1e-5) { pos.add(hip); break; }

        RAnimation a = new RAnimation();
        a.bones = tgt.animBones();
        a.numFrames = (short) frames;
        a.fps = (short) fps;
        a.loopStart = 0;
        // Sackboy's mesh has 29 face morphs: hold a neutral face instead of leaving the morphs out.
        boolean sackboy = isSackboy(tgt);
        a.morphCount = (byte) (sackboy ? SACKBOY_MORPHS : 0);
        a.fat = false;
        a.posOffset = new Vector4f(0, 0, 0, 1);
        a.posScale = new Vector4f(1, 1, 1, 1);
        a.locators = new Locator[0];
        a.rotBonesAnimated = bytes(rot);
        a.posBonesAnimated = bytes(pos);
        a.scaledBonesAnimated = new byte[0];
        a.morphsAnimated = new byte[0];
        a.packedMorph = sackboy ? sackboyFaceRest() : new float[0];
        a.packedRotation = new Vector4f[nt + rot.size() * (frames - 1)];
        a.packedPosition = new Vector4f[nt + pos.size() * (frames - 1)];
        a.packedScale = new Vector4f[nt];
        for (int b = 0; b < nt; b++)
        {
            a.packedRotation[b] = v(q[0][b]);
            Vector3d t = b == hip && hipPos[0] != null ? hipPos[0] : tgt.restT[b];
            a.packedPosition[b] = new Vector4f((float) t.x, (float) t.y, (float) t.z, 1);
            a.packedScale[b] = new Vector4f((float) tgt.restS[b].x, (float) tgt.restS[b].y, (float) tgt.restS[b].z, 1);
        }
        for (int f = 1; f < frames; f++)
        {
            for (int i = 0; i < rot.size(); i++) a.packedRotation[nt + (f - 1) * rot.size() + i] = v(q[f][rot.get(i)]);
            for (int i = 0; i < pos.size(); i++)
            {
                Vector3d t = hipPos[f];
                a.packedPosition[nt + (f - 1) * pos.size() + i] = new Vector4f((float) t.x, (float) t.y, (float) t.z, 1);
            }
        }
        return a;
    }

    private static Vector4f v(Quaterniond q)
    {
        Quaterniond n = new Quaterniond(q).normalize();
        return new Vector4f((float) n.x, (float) n.y, (float) n.z, (float) n.w);
    }

    private static byte[] bytes(List<Integer> l)
    {
        byte[] b = new byte[l.size()];
        for (int i = 0; i < b.length; i++) b[i] = (byte) (int) l.get(i);
        return b;
    }

    private static int find(TargetSkeleton t, String suffix)
    {
        for (int i = 0; i < t.size(); i++) if (t.names[i].endsWith(" " + suffix) || t.names[i].equals(suffix)) return i;
        return -1;
    }

    /** Orthonormal frame with columns (side, primary, forward) from a primary and a rough side vector. */
    static Matrix3d basis(Vector3d primary, Vector3d side)
    {
        Vector3d u = new Vector3d(primary);
        if (u.length() < 1e-9) return null;
        u.normalize();
        Vector3d x = new Vector3d(side).sub(new Vector3d(u).mul(side.dot(u)));
        if (x.length() < 1e-9) return null;
        x.normalize();
        Vector3d z = new Vector3d(x).cross(u);
        return new Matrix3d(x, u, z);
    }

    private static final String[] CHILD_PRIORITY = { "spine", "neck", "head", "finger2", "middle", "calf", "foot", "toe", "upperarm", "forearm", "hand" };

    private static int mappedChild(TargetSkeleton t, int b, int[] deep)
    {
        List<Integer> kids = new ArrayList<>();
        for (int i = 0; i < t.size(); i++) if (t.parents[i] == b && deep[i] >= 0) kids.add(i);
        if (kids.isEmpty()) return -1;
        if (kids.size() == 1) return kids.get(0);
        for (String k : CHILD_PRIORITY)
            for (int c : kids) if (t.names[c].toLowerCase(Locale.ROOT).replace(" ", "").contains(k)) return c;
        return kids.get(0);
    }

    private static List<Integer> allIdx(int n, int[] deep, boolean mappedOnly)
    {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < n; i++) if (!mappedOnly || deep[i] >= 0) l.add(i);
        return l;
    }

    private static List<Integer> sourceUsed(int[] deep, int[] shallow)
    {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < deep.length; i++) if (shallow[i] >= 0) l.add(shallow[i]);
        return l;
    }

    /** Height of the hip above the lowest mapped joint, along up. */
    private static double height(Vector3d[] pos, Vector3d hip, Vector3d up, List<Integer> joints)
    {
        double min = Double.MAX_VALUE;
        for (int i : joints) min = Math.min(min, pos[i].dot(up));
        return hip.dot(up) - min;
    }
}
