package cwlib.io.imports.anim;

import cwlib.resources.RAnimation;
import cwlib.resources.RMesh;
import cwlib.structs.animation.AnimBone;
import cwlib.structs.mesh.Bone;
import de.javagl.jgltf.model.GltfModel;
import de.javagl.jgltf.model.NodeModel;
import de.javagl.jgltf.model.SkinModel;
import org.joml.*;

import java.io.IOException;
import java.lang.Math;
import java.nio.file.Path;
import java.util.*;

/**
 * The skeleton an animation is retargeted onto: bone hashes and hierarchy (what goes into the .anim)
 * and the rest pose. Comes from the .anim being replaced, a .mol, or a .glb (eg. one exported here).
 */
public final class TargetSkeleton
{
    /** Standard Sackboy Bip01 bone names (names only; the rest pose always comes from a target you supply). */
    public static final List<String> BIP01 = List.of(
        "Dummy01", "Bip01", "Bip01 Footsteps", "Bip01 Pelvis", "Bip01 Spine", "Bip01 Spine1", "Bip01 Neck", "Bip01 Head",
        "Bip01 L Clavicle", "Bip01 L UpperArm", "Bip01 L Forearm", "Bip01 L Hand",
        "Bip01 L Finger0", "Bip01 L Finger1", "Bip01 L Finger2", "Bip01 L Finger3", "Bip01 L Finger4",
        "Bip01 R Clavicle", "Bip01 R UpperArm", "Bip01 R Forearm", "Bip01 R Hand",
        "Bip01 R Finger0", "Bip01 R Finger1", "Bip01 R Finger2", "Bip01 R Finger3", "Bip01 R Finger4",
        "Bip01 L Thigh", "Bip01 L Calf", "Bip01 L Foot", "Bip01 L Toe0",
        "Bip01 R Thigh", "Bip01 R Calf", "Bip01 R Foot", "Bip01 R Toe0",
        "Bone_jaw", "bone_tongue01", "bone_tongue02", "bone_eye_pos_left", "bone_eye_left", "bone_eye_pos_right",
        "bone_eye_right", "bone_zip_pull01", "bone_zip_pull02");

    public final String source;
    public final String[] names;
    public final int[] hashes, parents;
    public final Vector3d[] restT, restS;
    public final Quaterniond[] restR;
    /** Global transform above the root bones (glTF nodes that aren't joints); identity otherwise. */
    public Matrix4d rootParent = new Matrix4d();
    public int fps = 30;

    public TargetSkeleton(String source, int count)
    {
        this.source = source;
        names = new String[count]; hashes = new int[count]; parents = new int[count];
        restT = new Vector3d[count]; restS = new Vector3d[count]; restR = new Quaterniond[count];
    }

    public int size() { return names.length; }

    public int indexOf(String name)
    {
        for (int i = 0; i < names.length; i++) if (names[i].equals(name)) return i;
        int hash = RAnimation.calculateAnimationHash(name);
        for (int i = 0; i < hashes.length; i++) if (hashes[i] == hash) return i;
        return -1;
    }

    public static String nameForHash(int hash)
    {
        for (String n : BIP01) if (RAnimation.calculateAnimationHash(n) == hash) return n;
        return String.format("bone_%08x", hash);
    }

    public static TargetSkeleton fromAnimation(RAnimation anim, String source)
    {
        AnimBone[] bones = anim.bones;
        TargetSkeleton t = new TargetSkeleton(source, bones.length);
        for (int i = 0; i < bones.length; i++)
        {
            t.hashes[i] = bones[i].animHash;
            t.names[i] = nameForHash(bones[i].animHash);
            int p = bones[i].parent;
            t.parents[i] = p < 0 || p >= bones.length || p == 0xff ? -1 : p;
            Vector4f pos = anim.packedPosition[i], rot = anim.packedRotation[i], sc = anim.packedScale[i];
            t.restT[i] = new Vector3d(pos.x, pos.y, pos.z);
            t.restR[i] = new Quaterniond(rot.x, rot.y, rot.z, rot.w).normalize();
            t.restS[i] = new Vector3d(sc.x, sc.y, sc.z);
        }
        if (anim.fps > 0) t.fps = anim.fps;
        return t;
    }

    public static TargetSkeleton fromMesh(RMesh mesh, String source)
    {
        Bone[] bones = mesh.getBones();
        TargetSkeleton t = new TargetSkeleton(source, bones.length);
        for (int i = 0; i < bones.length; i++)
        {
            t.hashes[i] = bones[i].animHash;
            t.names[i] = bones[i].getName() == null ? nameForHash(bones[i].animHash) : bones[i].getName();
            t.parents[i] = bones[i].parent < 0 || bones[i].parent >= bones.length ? -1 : bones[i].parent;
        }
        for (int i = 0; i < bones.length; i++)
        {
            Matrix4d g = new Matrix4d(bones[i].skinPoseMatrix);
            Matrix4d local = t.parents[i] < 0 ? g : new Matrix4d(bones[t.parents[i]].skinPoseMatrix).invert().mul(g);
            t.restT[i] = local.getTranslation(new Vector3d());
            t.restR[i] = local.getNormalizedRotation(new Quaterniond());
            t.restS[i] = local.getScale(new Vector3d());
        }
        return t;
    }

    public static TargetSkeleton fromGltf(Path path) throws IOException
    {
        GltfModel model = GltfAnimationReader.load(path);
        if (model.getSkinModels().isEmpty()) throw new IOException(path.getFileName() + " has no skin/skeleton");
        SkinModel skin = model.getSkinModels().get(0);
        List<NodeModel> joints = skin.getJoints();
        TargetSkeleton t = new TargetSkeleton(path.getFileName().toString(), joints.size());
        NodeModel rootJoint = null;
        for (int i = 0; i < joints.size(); i++)
        {
            NodeModel n = joints.get(i);
            t.names[i] = n.getName() == null ? "joint" + i : n.getName();
            t.hashes[i] = RAnimation.calculateAnimationHash(t.names[i]);
            t.parents[i] = joints.indexOf(n.getParent());
            if (t.parents[i] < 0 && rootJoint == null) rootJoint = n;
            SourceRig.Trs r = GltfAnimationReader.restOf(n);
            t.restT[i] = r.t(); t.restR[i] = r.r(); t.restS[i] = r.s();
        }
        if (rootJoint != null)
            for (NodeModel p = rootJoint.getParent(); p != null; p = p.getParent())
                t.rootParent = GltfAnimationReader.restOf(p).matrix().mul(t.rootParent);
        return t;
    }

    /** AnimBones with parent / first child / next sibling links (in the game's order). */
    public AnimBone[] animBones()
    {
        AnimBone[] out = new AnimBone[names.length];
        for (int i = 0; i < out.length; i++) out[i] = new AnimBone(hashes[i], parents[i], -1, -1);
        // Linked like the game's own .anim files: first child = the highest-index child, and each
        // child's next sibling = the child before it (e.g. Bip01 Spine > Spine1 (7) > R Thigh (6) > L Thigh (5)).
        for (int i = 0; i < out.length; i++)
        {
            int p = parents[i];
            if (p < 0) continue;
            out[i].nextSibling = out[p].firstChild;
            out[p].firstChild = i;
        }
        return out;
    }

    /** Bones ordered parents-first. */
    public int[] topoOrder()
    {
        List<Integer> order = new ArrayList<>();
        boolean[] done = new boolean[names.length];
        while (order.size() < names.length)
        {
            int before = order.size();
            for (int i = 0; i < names.length; i++)
                if (!done[i] && (parents[i] < 0 || done[parents[i]])) { done[i] = true; order.add(i); }
            if (order.size() == before) // cycle: break it
                for (int i = 0; i < names.length; i++) if (!done[i]) { parents[i] = -1; break; }
        }
        return order.stream().mapToInt(Integer::intValue).toArray();
    }
}
