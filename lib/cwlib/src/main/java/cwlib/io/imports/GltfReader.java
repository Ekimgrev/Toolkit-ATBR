package cwlib.io.imports;

import cwlib.io.imports.MeshGeometry.Group;
import cwlib.io.imports.MeshGeometry.Vertex;
import cwlib.structs.mesh.Bone;
import de.javagl.jgltf.model.*;
import de.javagl.jgltf.model.io.GltfModelReader;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads a glTF 2.0 (.glb / .gltf) file into a {@link MeshGeometry}.
 * <p>
 * Supports POSITION, NORMAL, TEXCOORD_0..2, JOINTS_0/WEIGHTS_0 (joints are stored
 * by node name so they can be remapped onto any skeleton), COLOR_0 (red channel
 * becomes the softbody weight, matching the exporter) and any index component type.
 * Morph targets are ignored.
 */
public class GltfReader
{
    /**
     * Skeleton built from the glTF skin, only used when no template/skeleton is given.
     */
    public Bone[] customBones;
    public final MeshGeometry geometry = new MeshGeometry();
    public boolean hadMorphTargets = false;
    private long vertexCounter = 0;

    public static GltfReader read(Path path) throws IOException
    {
        GltfModel model = new GltfModelReader().read(path.toUri());
        GltfReader reader = new GltfReader();
        reader.process(model);
        return reader;
    }

    private static float readFloat(AccessorModel accessor, AccessorData data, int element,
                                   int component)
    {
        if (data instanceof AccessorFloatData f) return f.get(element, component);
        float value, max;
        if (data instanceof AccessorByteData b)
        {
            value = b.getInt(element, component);
            max = b.isUnsigned() ? 255.0f : 127.0f;
        }
        else if (data instanceof AccessorShortData s)
        {
            value = s.getInt(element, component);
            max = s.isUnsigned() ? 65535.0f : 32767.0f;
        }
        else if (data instanceof AccessorIntData i)
        {
            value = (float) i.getLong(element, component);
            max = 4294967295.0f;
        }
        else throw new IllegalArgumentException("Unsupported accessor data!");
        return accessor.isNormalized() ? Math.max(value / max, -1.0f) : value;
    }

    private static int readInt(AccessorData data, int element, int component)
    {
        if (data instanceof AccessorByteData b) return b.getInt(element, component);
        if (data instanceof AccessorShortData s) return s.getInt(element, component);
        if (data instanceof AccessorIntData i) return (int) i.getLong(element, component);
        if (data instanceof AccessorFloatData f) return Math.round(f.get(element, component));
        throw new IllegalArgumentException("Unsupported accessor data!");
    }

    private void process(GltfModel model)
    {
        int maxUV = 0;
        boolean missingNormal = false, skinned = false;

        java.util.Set<NodeModel> jointNodes = new java.util.HashSet<>();
        for (SkinModel skinModel : model.getSkinModels()) jointNodes.addAll(skinModel.getJoints());

        for (NodeModel node : model.getNodeModels())
        {
            if (node.getMeshModels().isEmpty()) continue;
            SkinModel skin = node.getSkinModel();

            // A rigid mesh parented to a bone (eg. a horn parented to the head bone in Blender).
            NodeModel attach = null;
            Matrix4f attachInverse = null;
            if (skin == null)
                for (NodeModel n = node.getParent(); n != null; n = n.getParent())
                    if (jointNodes.contains(n))
                    {
                        attach = n;
                        attachInverse = new Matrix4f().set(n.computeGlobalTransform(new float[16])).invert();
                        break;
                    }

            Matrix4f transform = new Matrix4f();
            if (skin == null) transform.set(node.computeGlobalTransform(new float[16]));
            Matrix3f normalMatrix = new Matrix3f(transform).invert().transpose();
            // Skip transforming when it's identity so exact values (incl. -0.0) survive.
            boolean identity = transform.equals(new Matrix4f(), 0.0f);

            for (MeshModel mesh : node.getMeshModels())
            {
                for (MeshPrimitiveModel primitive : mesh.getMeshPrimitiveModels())
                {
                    if (primitive.getMode() != 4)
                        throw new IllegalArgumentException("Only triangle list primitives " +
                                                           "are supported!");
                    if (!primitive.getTargets().isEmpty()) this.hadMorphTargets = true;

                    Map<String, AccessorModel> attributes = primitive.getAttributes();
                    AccessorModel position = attributes.get("POSITION");
                    AccessorModel normal = attributes.get("NORMAL");
                    AccessorModel joints = attributes.get("JOINTS_0");
                    AccessorModel weights = attributes.get("WEIGHTS_0");
                    AccessorModel color = attributes.get("COLOR_0");
                    AccessorModel[] uvs = new AccessorModel[3];
                    for (int i = 0; i < 3; ++i)
                    {
                        uvs[i] = attributes.get("TEXCOORD_" + i);
                        if (uvs[i] != null) maxUV = Math.max(maxUV, i + 1);
                    }
                    if (normal == null) missingNormal = true;

                    String material = primitive.getMaterialModel() != null ?
                        primitive.getMaterialModel().getName() : "";
                    Group group = this.geometry.getGroup(material);
                    int base = group.vertices.size();

                    int count = position.getCount();
                    AccessorData pd = position.getAccessorData();
                    AccessorData nd = normal != null ? normal.getAccessorData() : null;
                    AccessorData jd = joints != null ? joints.getAccessorData() : null;
                    AccessorData wd = weights != null ? weights.getAccessorData() : null;
                    AccessorData cd = color != null ? color.getAccessorData() : null;
                    for (int v = 0; v < count; ++v)
                    {
                        Vertex vertex = new Vertex();
                        vertex.sortKey = this.vertexCounter++;
                        vertex.position = new Vector3f(readFloat(position, pd, v, 0),
                            readFloat(position, pd, v, 1), readFloat(position, pd, v, 2));
                        if (!identity) transform.transformPosition(vertex.position);
                        if (attach != null)
                        {
                            vertex.attachBone = attach.getName();
                            vertex.attachPosition = attachInverse.transformPosition(
                                new Vector3f(vertex.position));
                        }
                        if (nd != null)
                        {
                            vertex.normal = new Vector3f(readFloat(normal, nd, v, 0),
                                readFloat(normal, nd, v, 1), readFloat(normal, nd, v, 2));
                            if (!identity) normalMatrix.transform(vertex.normal);
                            vertex.normal = MeshGeometry.cleanNormal(vertex.normal);
                            if (attach != null && vertex.normal != null)
                                vertex.attachNormal = attachInverse.transformDirection(
                                    new Vector3f(vertex.normal)).normalize();
                        }
                        for (int i = 0; i < 3; ++i)
                        {
                            if (uvs[i] == null) continue;
                            AccessorData ud = uvs[i].getAccessorData();
                            vertex.uvs[i] = new Vector2f(readFloat(uvs[i], ud, v, 0),
                                readFloat(uvs[i], ud, v, 1));
                        }
                        if (skin != null && jd != null && wd != null)
                        {
                            skinned = true;
                            vertex.joints = new String[4];
                            vertex.weights = new float[4];
                            for (int i = 0; i < 4; ++i)
                            {
                                int joint = readInt(jd, v, i);
                                vertex.joints[i] = skin.getJoints().get(joint).getName();
                                vertex.weights[i] = readFloat(weights, wd, v, i);
                            }
                        }
                        if (cd != null)
                            vertex.softbodyWeight = readFloat(color, cd, v, 0);
                        group.vertices.add(vertex);
                    }

                    AccessorModel indices = primitive.getIndices();
                    if (indices == null)
                    {
                        for (int i = 0; i + 2 < count; i += 3)
                            group.triangles.add(new int[] { base + i, base + i + 1,
                                base + i + 2 });
                    }
                    else
                    {
                        AccessorData id = indices.getAccessorData();
                        for (int i = 0; i + 2 < indices.getCount(); i += 3)
                            group.triangles.add(new int[] {
                                base + readInt(id, i, 0),
                                base + readInt(id, i + 1, 0),
                                base + readInt(id, i + 2, 0)
                            });
                    }
                }
            }
        }

        this.geometry.groups.values().removeIf(g -> g.triangles.isEmpty());
        this.geometry.uvChannels = maxUV;
        this.geometry.hasNormals = !missingNormal;
        this.geometry.hasSkinning = skinned;

        if (!model.getSkinModels().isEmpty())
            this.customBones = buildSkeleton(model.getSkinModels().get(0));
    }

    /**
     * Builds an LBP bone hierarchy from a glTF skin.
     */
    private static Bone[] buildSkeleton(SkinModel skin)
    {
        List<NodeModel> joints = skin.getJoints();
        ArrayList<Bone> bones = new ArrayList<>();
        HashMap<NodeModel, Integer> lookup = new HashMap<>();
        for (int i = 0; i < joints.size(); ++i)
        {
            NodeModel node = joints.get(i);
            Bone bone = new Bone(node.getName());
            bone.skinPoseMatrix = new Matrix4f().set(node.computeGlobalTransform(new float[16]));
            bone.invSkinPoseMatrix = new Matrix4f().set(skin.getInverseBindMatrix(i,
                new float[16]));
            bone.parent = -1;
            bone.firstChild = -1;
            bone.nextSibling = -1;
            bones.add(bone);
            lookup.put(node, i);
        }

        for (int i = 0; i < joints.size(); ++i)
        {
            ArrayList<Integer> children = new ArrayList<>();
            for (NodeModel child : joints.get(i).getChildren())
                if (lookup.containsKey(child)) children.add(lookup.get(child));
            if (children.isEmpty()) continue;
            bones.get(i).firstChild = children.get(0);
            for (int c = 0; c < children.size(); ++c)
            {
                bones.get(children.get(c)).parent = i;
                if (c + 1 < children.size())
                    bones.get(children.get(c)).nextSibling = children.get(c + 1);
            }
        }

        return bones.toArray(Bone[]::new);
    }
}
