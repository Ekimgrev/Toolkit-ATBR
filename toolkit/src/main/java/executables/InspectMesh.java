package executables;

import cwlib.io.imports.MeshImporter;
import cwlib.io.imports.MeshImporter.LoadedMesh;
import cwlib.resources.RMesh;
import cwlib.structs.mesh.Bone;
import cwlib.structs.mesh.Primitive;
import cwlib.types.data.Revision;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.nio.file.Path;

/**
 * Prints a summary of a mesh (.mol resource, headerless payload or toolkit JSON) and checks
 * it for problems that make a mesh invisible or crash the game: bad indices, NaN data,
 * degenerate tangents, collapsed UVs, and a size that's tiny in game units.
 */
public class InspectMesh
{
    public static void main(String[] args) throws Exception
    {
        if (args.length == 0)
        {
            System.out.println("""
                Usage: java -cp toolkit.jar executables.InspectMesh <mesh> [<mesh> ...] [-r <revision>]

                  <mesh>   .mol resource, toolkit MESH .json export, or a headerless payload
                           (give its revision with -r, eg. -r 0x272)
                """);
            return;
        }

        Revision revision = null;
        for (int i = 0; i < args.length; ++i)
            if (args[i].equals("-r") && i + 1 < args.length)
                revision = new Revision(Integer.decode(args[i + 1]));

        for (int i = 0; i < args.length; ++i)
        {
            if (args[i].equals("-r")) { ++i; continue; }
            inspect(Path.of(args[i]), revision);
        }
    }

    private static void inspect(Path path, Revision revision)
    {
        System.out.println(path);
        LoadedMesh loaded;
        try { loaded = MeshImporter.loadMesh(path, revision); }
        catch (Exception ex)
        {
            System.out.println("  FAILED to load: " + ex.getMessage());
            return;
        }

        RMesh mesh = loaded.mesh;
        Revision rev = loaded.revision;
        int problems = 0;

        System.out.println(String.format("  revision 0x%x (head 0x%x, branch 0x%x/%d, subVersion 0x%x), compression flags %d%s",
            rev.getHead(), rev.getVersion(), rev.getBranchID(), rev.getBranchRevision(),
            rev.getSubVersion(), loaded.compressionFlags, loaded.raw ? ", headerless" : ""));
        System.out.println(String.format("  %d verts, %d tris, %d indices + %d edge indices, %s, %d UV channel(s), %d morph(s)",
            mesh.getNumVerts(), mesh.getNumTris(), mesh.getNumIndices(), mesh.getNumEdgeIndices(),
            mesh.getPrimitiveType(), mesh.getAttributeCount(), mesh.getMorphCount()));

        Vector3f[] vertices = mesh.getVertices();
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        int nan = 0;
        for (Vector3f v : vertices)
        {
            if (!Float.isFinite(v.x + v.y + v.z)) { nan++; continue; }
            min.min(v);
            max.max(v);
        }
        Vector3f size = new Vector3f(max).sub(min);
        float largest = Math.max(size.x, Math.max(size.y, size.z));
        System.out.println(String.format("  bounds (%.2f, %.2f, %.2f) .. (%.2f, %.2f, %.2f), largest dimension %.2f units",
            min.x, min.y, min.z, max.x, max.y, max.z, largest));
        if (nan != 0) { System.out.println("  PROBLEM: " + nan + " vertices with NaN/infinite positions"); problems++; }
        if (largest < 10.0f)
            System.out.println("  WARNING: under 10 game units across (Sackboy is ~80); it may be too small to see");

        int[] triangles = mesh.getTriangles();
        int badIndices = 0;
        for (int index : triangles)
            if (index < 0 || index >= mesh.getNumVerts()) badIndices++;
        if (badIndices != 0) { System.out.println("  PROBLEM: " + badIndices + " indices out of range"); problems++; }

        for (Primitive primitive : mesh.getPrimitives())
        {
            System.out.println(String.format("  primitive %s region %d: verts %d-%d, indices %d+%d",
                primitive.getMaterial(), primitive.getRegion(), primitive.getMinVert(),
                primitive.getMaxVert(), primitive.getFirstIndex(), primitive.getNumIndices()));
            if (primitive.getMaterial() == null) { System.out.println("  PROBLEM: primitive without a material"); problems++; }
        }

        for (Bone bone : mesh.getBones())
        {
            System.out.println(String.format("  bone %s parent %d box (%.2f, %.2f, %.2f) .. (%.2f, %.2f, %.2f)",
                bone.getName(), bone.parent, bone.boundBoxMin.x, bone.boundBoxMin.y, bone.boundBoxMin.z,
                bone.boundBoxMax.x, bone.boundBoxMax.y, bone.boundBoxMax.z));
        }
        System.out.println("  skeleton type " + mesh.getSkeletonType());

        // The tangent is the pack at byte 12 of the skinning stream (LBP3 retail meshes).
        Vector3f[] normals = mesh.getNormals();
        Vector4f[] tangents = mesh.getTangents();
        int degenerateTangents = 0;
        for (int i = 0; i < normals.length; ++i)
        {
            float dot = Math.abs(normals[i].x * tangents[i].x + normals[i].y * tangents[i].y +
                                 normals[i].z * tangents[i].z);
            if (dot > 0.9f) degenerateTangents++;
        }
        if (degenerateTangents > normals.length / 10)
        {
            System.out.println("  PROBLEM: " + degenerateTangents + " tangents (skin stream byte 12) are parallel " +
                               "to their normals; normal-mapped materials will render wrong");
            problems++;
        }

        if (mesh.getAttributeCount() != 0)
        {
            Vector3f uvMin = new Vector3f(Float.POSITIVE_INFINITY), uvMax = new Vector3f(Float.NEGATIVE_INFINITY);
            for (var uv : mesh.getUVs(0))
            {
                uvMin.min(new Vector3f(uv.x, uv.y, 0));
                uvMax.max(new Vector3f(uv.x, uv.y, 0));
            }
            System.out.println(String.format("  UV0 range (%.3f, %.3f) .. (%.3f, %.3f)", uvMin.x, uvMin.y, uvMax.x, uvMax.y));
            if (uvMin.x == uvMax.x && uvMin.y == uvMax.y)
            {
                System.out.println("  PROBLEM: every UV is the same, the whole mesh samples one texel");
                problems++;
            }
        }

        System.out.println(problems == 0 ? "  OK" : "  " + problems + " problem(s)");
    }
}
