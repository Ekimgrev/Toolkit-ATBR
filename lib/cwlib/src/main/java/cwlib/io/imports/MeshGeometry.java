package cwlib.io.imports;

import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;

/**
 * Format-agnostic intermediate mesh used by the model importers.
 * <p>
 * Geometry is stored as a list of groups (one per source material),
 * each with its own de-duplicated vertex list and a triangle list
 * of local indices into that vertex list.
 */
public class MeshGeometry
{
    public static class Vertex
    {
        public Vector3f position = new Vector3f();
        /** May be null if the source file has no normals. */
        public Vector3f normal;
        /** Up to 3 UV channels, entries may be null. Already in LBP (top-left origin) space. */
        public Vector2f[] uvs = new Vector2f[3];
        /** Bone NAMES influencing this vertex (null if the source has no skinning). */
        public String[] joints;
        public float[] weights;
        /** Softbody weight stored in the last byte of the vertex stream (0..1). */
        public float softbodyWeight = 1.0f;
        /** Source order (eg. OBJ position index), used to keep the original vertex order. */
        public long sortKey;
        /**
         * For a rigid (unskinned) piece parented to a skeleton bone in the source file: that bone's
         * name and the vertex position/normal in the bone's space in the file. With a template
         * the vertex is re-placed on the template's own bone, so a piece positioned against the
         * file's skeleton keeps its place on the template's skeleton even when the two skeletons
         * are offset from each other (eg. one that went through Blender).
         */
        public String attachBone;
        public Vector3f attachPosition, attachNormal;
    }

    public static class Group
    {
        public final String material;
        public final ArrayList<Vertex> vertices = new ArrayList<>();
        public final ArrayList<int[]> triangles = new ArrayList<>();

        public Group(String material)
        {
            this.material = material == null ? "" : material;
        }
    }

    /**
     * Normalizes a normal only if it's noticeably off unit length, so already-normalized
     * (eg. exported) normals keep their exact quantized values. Returns null for NaN/zero.
     */
    public static Vector3f cleanNormal(Vector3f normal)
    {
        if (normal == null || !Float.isFinite(normal.x) || !Float.isFinite(normal.y) || !Float.isFinite(normal.z))
            return null;
        float length = normal.length();
        if (length < 1e-6f) return null;
        if (Math.abs(length - 1.0f) > 0.01f) normal.div(length);
        return normal;
    }

    public final LinkedHashMap<String, Group> groups = new LinkedHashMap<>();
    public int uvChannels = 0;
    public boolean hasNormals = true;
    public boolean hasSkinning = false;

    public Group getGroup(String material)
    {
        String key = material == null ? "" : material;
        return this.groups.computeIfAbsent(key, Group::new);
    }

    public int getVertexCount()
    {
        int count = 0;
        for (Group group : this.groups.values()) count += group.vertices.size();
        return count;
    }

    public int getTriangleCount()
    {
        int count = 0;
        for (Group group : this.groups.values()) count += group.triangles.size();
        return count;
    }
}
