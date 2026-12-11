import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshImporter;
import cwlib.resources.RMesh;
import cwlib.structs.mesh.Bone;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/**
 * Regression test: a rigid piece parented to a bone in a glTF/GLB (eg. a horn parented to the
 * head bone in Blender) is placed relative to that bone of the template, not at its absolute
 * position. A Sackboy skeleton that went through Blender had its head 44 units above the
 * template's, so a horn lined up against it floated above the head.
 *
 * Run: java -cp toolkit/target/toolkit-0.1.jar tests/AttachedToBoneTest.java
 */
public class AttachedToBoneTest
{
    private static int failures = 0;

    private static void check(String name, boolean ok, String detail)
    {
        if (!ok) failures++;
        System.out.println((ok ? "ok    " : "FAIL  ") + name + " " + detail);
    }

    private static Bone bone(String name, int parent, float z)
    {
        Bone b = new Bone(name);
        b.parent = parent;
        b.firstChild = -1;
        b.nextSibling = -1;
        b.skinPoseMatrix = new Matrix4f().translation(0, 0, z);
        b.invSkinPoseMatrix = new Matrix4f(b.skinPoseMatrix).invert();
        return b;
    }

    private static Bone[] skeleton(float headZ)
    {
        Bone[] bones = { bone("Root", -1, 0), bone("Head", 0, headZ) };
        bones[0].firstChild = 1;
        return bones;
    }

    private static Path gltf(boolean attached) throws Exception
    {
        ByteBuffer buffer = ByteBuffer.allocate(164).order(ByteOrder.LITTLE_ENDIAN);
        float[] positions = { 0, 0, 0, 10, 0, 0, 0, 10, 0 };
        for (float f : positions) buffer.putFloat(f);
        for (int m = 0; m < 2; ++m)
            for (int i = 0; i < 16; ++i) buffer.putFloat(i % 5 == 0 ? 1.0f : 0.0f);
        String data = Base64.getEncoder().encodeToString(buffer.array());
        // The file's skeleton has its head at z=150, 42 above the template's (108); the piece is
        // 10 above the head in the file.
        String nodes = attached ?
            "{\"name\":\"Root\",\"children\":[1]}," +
            "{\"name\":\"Head\",\"translation\":[0,0,150],\"children\":[2]}," +
            "{\"name\":\"Piece\",\"mesh\":0,\"translation\":[0,0,10]}" :
            "{\"name\":\"Root\",\"children\":[1]}," +
            "{\"name\":\"Head\",\"translation\":[0,0,150]}," +
            "{\"name\":\"Piece\",\"mesh\":0,\"translation\":[0,0,160]}";
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0" +
            (attached ? "" : ",2") + "]}]," +
            "\"nodes\":[" + nodes + "],\"skins\":[{\"joints\":[0,1],\"inverseBindMatrices\":1}]," +
            "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"mode\":4}]}]," +
            "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"," +
            "\"min\":[0,0,0],\"max\":[10,10,0]},{\"bufferView\":1,\"componentType\":5126,\"count\":2,\"type\":\"MAT4\"}]," +
            "\"bufferViews\":[{\"buffer\":0,\"byteLength\":36},{\"buffer\":0,\"byteOffset\":36,\"byteLength\":128}]," +
            "\"buffers\":[{\"byteLength\":164,\"uri\":\"data:application/octet-stream;base64," + data + "\"}]}";
        Path path = Files.createTempFile("attached", ".gltf");
        Files.writeString(path, json);
        path.toFile().deleteOnExit();
        return path;
    }

    private static float[] zRange(RMesh mesh)
    {
        float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
        for (Vector3f v : mesh.getVertices()) { min = Math.min(min, v.z); max = Math.max(max, v.z); }
        return new float[] { min, max };
    }

    public static void main(String[] args) throws Exception
    {
        // A template whose head is at z=108 (its skeleton comes from the custom bones).
        Bone[] bones = skeleton(108.0f);
        RMesh target = new MeshBuilder(new MeshBuilder.Options()).build(
            cwlib.io.imports.GltfReader.read(gltf(true)).geometry, null, bones);

        RMesh placed = MeshImporter.importModel(gltf(true), target, new MeshBuilder(new MeshBuilder.Options()));
        float[] z = zRange(placed);
        check("piece parented to the head bone follows the template's head (108 + 10)",
            Math.abs(z[0] - 118.0f) < 0.01f && Math.abs(z[1] - 118.0f) < 0.01f, z[0] + ".." + z[1]);

        RMesh loose = MeshImporter.importModel(gltf(false), target, new MeshBuilder(new MeshBuilder.Options()));
        z = zRange(loose);
        check("piece not parented to a bone keeps its absolute position (160)",
            Math.abs(z[0] - 160.0f) < 0.01f && Math.abs(z[1] - 160.0f) < 0.01f, z[0] + ".." + z[1]);

        if (failures != 0) { System.out.println(failures + " failure(s)"); System.exit(1); }
        System.out.println("All passed");
    }
}

