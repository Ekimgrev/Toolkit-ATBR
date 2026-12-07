package toolkit.molviewer;

import cwlib.enums.ResourceType;
import cwlib.resources.RMesh;
import cwlib.structs.mesh.Bone;
import cwlib.structs.mesh.Primitive;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Flat, render-ready copy of an {@link RMesh} (bind pose): positions, normals, UV channels,
 * per-primitive triangle lists and the skeleton. Everything the viewer draws comes from here,
 * so odd meshes fail once, with a readable message, instead of inside the paint loop.
 */
public class MolModel
{
    /** Thrown for meshes the viewer can't show; the message is meant for the user. */
    public static class BadMeshException extends Exception
    {
        public BadMeshException(String message) { super(message); }
        public BadMeshException(String message, Throwable cause) { super(message, cause); }
    }

    public static class Part
    {
        public final int index;
        public final ResourceDescriptor material;
        /** Absolute vertex indices, 3 per triangle. */
        public final int[] triangles;

        Part(int index, ResourceDescriptor material, int[] triangles)
        {
            this.index = index;
            this.material = material;
            this.triangles = triangles;
        }
    }

    public final String name;
    public final RMesh mesh;
    public final int vertexCount;
    public final float[] positions;
    /** Null when the mesh has no usable normals (flat shading is used then). */
    public final float[] normals;
    /** uvs[channel][vertex * 2]; empty when the mesh has no texture coordinates. */
    public final float[][] uvs;
    public final List<Part> parts = new ArrayList<>();
    public final String[] boneNames;
    public final int[] boneParents;
    /** Bind-pose joint positions, 3 floats per bone. */
    public final float[] bonePositions;
    public final Vector3f min = new Vector3f(Float.POSITIVE_INFINITY);
    public final Vector3f max = new Vector3f(Float.NEGATIVE_INFINITY);
    public int triangleCount;
    public int skippedTriangles;
    public final List<String> warnings = new ArrayList<>();

    public static MolModel fromBytes(String name, byte[] data) throws BadMeshException
    {
        if (data == null || data.length == 0)
            throw new BadMeshException("The file is empty.");
        SerializedResource resource;
        try { resource = new SerializedResource(data); }
        catch (Exception ex)
        {
            throw new BadMeshException("This isn't an LBP resource file (no valid resource header); " +
                                       "is it really a .mol?", ex);
        }
        if (resource.getResourceType() != ResourceType.MESH)
            throw new BadMeshException("This is a " + resource.getResourceType() +
                                       " resource, not a mesh (.mol).");
        RMesh mesh;
        try { mesh = resource.loadResource(RMesh.class); }
        catch (Exception ex)
        {
            throw new BadMeshException("The mesh couldn't be read; it may be from an unsupported " +
                                       "game revision or damaged (" + describe(ex) + ").", ex);
        }
        return new MolModel(name, mesh);
    }

    static String describe(Throwable ex)
    {
        String message = ex.getMessage();
        return ex.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    public MolModel(String name, RMesh mesh) throws BadMeshException
    {
        if (mesh == null) throw new BadMeshException("No mesh to show.");
        this.name = name;
        this.mesh = mesh;
        this.vertexCount = mesh.getNumVerts();
        if (this.vertexCount <= 0)
            throw new BadMeshException("This mesh has no vertices, so there's nothing to draw.");

        try
        {
            Vector3f[] vertices = mesh.getVertices();
            this.positions = new float[this.vertexCount * 3];
            for (int i = 0; i < this.vertexCount; ++i)
            {
                Vector3f v = vertices[i];
                if (!Float.isFinite(v.x) || !Float.isFinite(v.y) || !Float.isFinite(v.z))
                    v = new Vector3f();
                this.positions[i * 3] = v.x;
                this.positions[i * 3 + 1] = v.y;
                this.positions[i * 3 + 2] = v.z;
            }
        }
        catch (Exception ex)
        {
            throw new BadMeshException("The vertex data is damaged (" + describe(ex) + ").", ex);
        }

        float[] normals = null;
        try
        {
            Vector3f[] n = mesh.getNormals();
            normals = new float[this.vertexCount * 3];
            for (int i = 0; i < this.vertexCount; ++i)
            {
                Vector3f v = n[i];
                float length = v.length();
                if (!Float.isFinite(length) || length < 1e-6f) continue;
                normals[i * 3] = v.x / length;
                normals[i * 3 + 1] = v.y / length;
                normals[i * 3 + 2] = v.z / length;
            }
        }
        catch (Exception ex)
        {
            normals = null;
            this.warnings.add("No vertex normals; using flat shading.");
        }
        this.normals = normals;

        int channels = Math.max(0, mesh.getAttributeCount());
        float[][] uvs = new float[channels][];
        try
        {
            for (int c = 0; c < channels; ++c)
            {
                Vector2f[] uv = mesh.getUVs(c);
                float[] flat = new float[this.vertexCount * 2];
                for (int i = 0; i < this.vertexCount; ++i)
                {
                    flat[i * 2] = Float.isFinite(uv[i].x) ? uv[i].x : 0;
                    flat[i * 2 + 1] = Float.isFinite(uv[i].y) ? uv[i].y : 0;
                }
                uvs[c] = flat;
            }
        }
        catch (Exception ex)
        {
            uvs = new float[0][];
            this.warnings.add("Texture coordinates are unreadable; textures are off.");
        }
        this.uvs = uvs;

        ArrayList<Primitive> primitives = mesh.getPrimitives();
        if (primitives == null || primitives.isEmpty())
        {
            int[] all = safeTriangles(mesh, null);
            if (all != null) this.parts.add(new Part(0, null, this.clean(all)));
        }
        else
        {
            for (int i = 0; i < primitives.size(); ++i)
            {
                Primitive primitive = primitives.get(i);
                int[] tris = safeTriangles(mesh, primitive);
                if (tris == null)
                {
                    this.warnings.add("Primitive " + i + " has a damaged index range and was skipped.");
                    continue;
                }
                this.parts.add(new Part(i, primitive.getMaterial(), this.clean(tris)));
            }
        }
        for (Part part : this.parts) this.triangleCount += part.triangles.length / 3;
        if (this.skippedTriangles != 0)
            this.warnings.add(this.skippedTriangles + " triangle(s) point past the vertex list and were skipped.");
        if (this.triangleCount == 0)
            throw new BadMeshException("This mesh has " + this.vertexCount + " vertices but no " +
                                       "drawable triangles.");

        for (Part part : this.parts)
            for (int index : part.triangles)
            {
                this.min.min(new Vector3f(this.positions[index * 3], this.positions[index * 3 + 1], this.positions[index * 3 + 2]));
                this.max.max(new Vector3f(this.positions[index * 3], this.positions[index * 3 + 1], this.positions[index * 3 + 2]));
            }

        Bone[] bones = mesh.getBones();
        if (bones == null) bones = new Bone[0];
        this.boneNames = new String[bones.length];
        this.boneParents = new int[bones.length];
        this.bonePositions = new float[bones.length * 3];
        for (int i = 0; i < bones.length; ++i)
        {
            Bone bone = bones[i];
            this.boneNames[i] = bone == null || bone.getName() == null ? "bone" + i : bone.getName();
            int parent = bone == null ? -1 : bone.parent;
            this.boneParents[i] = parent >= 0 && parent < bones.length && parent != i ? parent : -1;
            Vector3f p = new Vector3f();
            if (bone != null)
            {
                Matrix4f m = bone.skinPoseMatrix;
                if (m != null) m.getTranslation(p);
                if ((p.lengthSquared() == 0 || !Float.isFinite(p.x)) && bone.invSkinPoseMatrix != null)
                {
                    try { new Matrix4f(bone.invSkinPoseMatrix).invert().getTranslation(p); }
                    catch (Exception ignored) { }
                }
            }
            if (!Float.isFinite(p.x) || !Float.isFinite(p.y) || !Float.isFinite(p.z)) p.zero();
            this.bonePositions[i * 3] = p.x;
            this.bonePositions[i * 3 + 1] = p.y;
            this.bonePositions[i * 3 + 2] = p.z;
        }
    }

    private static int[] safeTriangles(RMesh mesh, Primitive primitive)
    {
        try { return primitive == null ? mesh.getTriangles() : mesh.getTriangles(primitive); }
        catch (Exception ex) { return null; }
    }

    private int[] clean(int[] tris)
    {
        int[] out = new int[tris.length - tris.length % 3];
        int n = 0;
        for (int i = 0; i + 2 < tris.length; i += 3)
        {
            int a = tris[i], b = tris[i + 1], c = tris[i + 2];
            if (a < 0 || b < 0 || c < 0 || a >= this.vertexCount || b >= this.vertexCount || c >= this.vertexCount)
            {
                this.skippedTriangles++;
                continue;
            }
            if (a == b || b == c || a == c) continue; // strip degenerates
            out[n++] = a;
            out[n++] = b;
            out[n++] = c;
        }
        return java.util.Arrays.copyOf(out, n);
    }

    public int getBoneCount() { return this.boneNames.length; }

    public int getMaterialCount()
    {
        java.util.HashSet<String> set = new java.util.HashSet<>();
        for (Part part : this.parts)
            set.add(part.material == null ? "<none>" : part.material.toString());
        return set.size();
    }

    public Vector3f getCenter() { return new Vector3f(this.min).add(this.max).mul(0.5f); }

    public float getRadius()
    {
        float r = new Vector3f(this.max).sub(this.min).length() * 0.5f;
        return r > 1e-4f && Float.isFinite(r) ? r : 1.0f;
    }
}
