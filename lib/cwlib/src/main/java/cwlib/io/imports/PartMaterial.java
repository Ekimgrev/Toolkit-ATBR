package cwlib.io.imports;

import cwlib.enums.ResourceType;
import cwlib.resources.RMesh;
import cwlib.structs.mesh.Primitive;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Gives one part (primitive) of a mesh in a mod its own copy of a material, referenced by GUID,
 * and optionally swaps two of that part's UV channels.
 * <p>
 * A material's compiled shaders (PSSL/Cg) have its UV channel choice baked in, so sampling a
 * different channel can't be done by editing the material's node graph: the game would keep
 * running the old shader. Moving the UVs in the mesh is what makes another material line up,
 * eg. a body material (everything on UV0) on wings that were laid out on UV1.
 */
public final class PartMaterial
{
    private PartMaterial() { }

    public record Result(GUID material, FileDBRow materialRow, SHA1 oldMesh, SHA1 newMesh,
                         int swappedVertices, List<String> updated) { }

    /** Vertex indices used by a primitive's triangles. */
    public static Set<Integer> vertices(RMesh mesh, int primitive)
    {
        HashSet<Integer> set = new HashSet<>();
        for (int index : mesh.getTriangles(mesh.getPrimitives().get(primitive))) set.add(index);
        return set;
    }

    /** Number of a primitive's vertices that other primitives also use. */
    public static int sharedVertices(RMesh mesh, int primitive)
    {
        Set<Integer> mine = vertices(mesh, primitive);
        HashSet<Integer> shared = new HashSet<>();
        ArrayList<Primitive> primitives = mesh.getPrimitives();
        for (int i = 0; i < primitives.size(); ++i)
        {
            if (i == primitive) continue;
            for (int index : mesh.getTriangles(primitives.get(i)))
                if (mine.contains(index)) shared.add(index);
        }
        return shared.size();
    }

    /**
     * Swaps UV channels a and b of the vertices one primitive uses.
     *
     * @return Number of vertices changed
     */
    public static int swapUVs(RMesh mesh, int primitive, int a, int b)
    {
        int channels = mesh.getAttributeCount();
        if (a == b) return 0;
        if (a < 0 || b < 0 || a >= channels || b >= channels)
            throw new IllegalArgumentException("The mesh has " + channels + " UV channel(s), can't swap " + a + " and " + b);
        byte[] uvs = mesh.getAttributeStream();
        int stride = channels * 0x8;
        int count = 0;
        for (int vertex : vertices(mesh, primitive))
        {
            int pa = vertex * stride + a * 0x8, pb = vertex * stride + b * 0x8;
            for (int i = 0; i < 0x8; ++i)
            {
                byte t = uvs[pa + i];
                uvs[pa + i] = uvs[pb + i];
                uvs[pb + i] = t;
            }
            count++;
        }
        return count;
    }

    /**
     * @param mod          Mod holding the mesh
     * @param meshRow      The mesh's row in the mod
     * @param primitive    Index of the part in the mesh
     * @param materialData Data of the material to copy (eg. another part's material)
     * @param materialPath Path of the new material in the mod
     * @param swapA        UV channel to swap with swapB for this part's vertices, or -1 for none
     * @param swapB        See swapA
     */
    public static Result apply(Mod mod, FileDBRow meshRow, int primitive, byte[] materialData,
                               String materialPath, int swapA, int swapB)
    {
        return apply(mod, meshRow, primitive, materialData, materialPath, swapA, swapB,
            (row, data) -> ReferenceUpdater.replaceRow(mod, row, data));
    }

    /**
     * @param replacer Stores new data for a row (the Toolkit passes ResourceSystem::replace so
     *                 the editor and workspace refresh)
     */
    public static Result apply(Mod mod, FileDBRow meshRow, int primitive, byte[] materialData,
                               String materialPath, int swapA, int swapB,
                               BiConsumer<FileDBRow, byte[]> replacer)
    {
        SHA1 oldMesh = meshRow.getSHA1();
        byte[] meshData = mod.extract(oldMesh);
        if (meshData == null) throw new IllegalStateException("The mesh's data isn't in the mod");
        SerializedResource resource = new SerializedResource(meshData);
        RMesh mesh = resource.loadResource(RMesh.class);
        if (primitive < 0 || primitive >= mesh.getPrimitives().size())
            throw new IllegalArgumentException("The mesh has no part " + primitive);

        int swapped = 0;
        if (swapA >= 0 && swapB >= 0 && swapA != swapB)
        {
            int shared = sharedVertices(mesh, primitive);
            if (shared != 0)
                throw new IllegalStateException(shared + " of this part's vertices are shared with other parts, " +
                    "swapping its UVs would move theirs too");
            swapped = swapUVs(mesh, primitive, swapA, swapB);
        }

        GUID guid = mod.getNextGUID();
        FileDBRow materialRow = mod.add(materialPath, materialData, guid);
        mesh.getPrimitives().get(primitive).setMaterial(new ResourceDescriptor(guid, ResourceType.GFX_MATERIAL));

        byte[] rebuilt = SerializedResource.compress(mesh, resource.getRevision(), resource.getCompressionFlags());
        replacer.accept(meshRow, rebuilt);
        // The Toolkit's replace hook may already have re-pointed the plan; this finds what's left.
        List<String> updated = ReferenceUpdater.update(mod, oldMesh, meshRow.getSHA1(), ResourceType.MESH, replacer);
        return new Result(guid, materialRow, oldMesh, meshRow.getSHA1(), swapped, updated);
    }
}
