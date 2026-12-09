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

    /**
     * @param material  GUID the copy has in the mod (every entry has one)
     * @param reference How the part refers to the copy: by hash unless asked for a GUID
     * @param updated   Resources that were rewritten (the plan that uses the mesh, ...)
     */
    public record Result(GUID material, FileDBRow materialRow, SHA1 oldMesh, SHA1 newMesh,
                         int swappedVertices, List<String> updated, ResourceDescriptor reference) { }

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
        return apply(mod, meshRow, primitive, materialData, materialPath, swapA, swapB, false,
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
        return apply(mod, meshRow, primitive, materialData, materialPath, swapA, swapB, false, replacer);
    }

    /**
     * Retail meshes, plans and materials refer to each other by hash, and a GUID that is only in
     * this mod may not be known to the game (a part whose material doesn't load isn't drawn), so
     * the copy is referenced by hash unless useGUID is set. The plans that use the mesh also list
     * the copy as a dependency (next to the materials they already list), as the retail plan does.
     *
     * @param useGUID Refer to the copy by its GUID instead of its hash (not recommended)
     */
    public static Result apply(Mod mod, FileDBRow meshRow, int primitive, byte[] materialData,
                               String materialPath, int swapA, int swapB, boolean useGUID,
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
        ResourceDescriptor reference = useGUID ? new ResourceDescriptor(guid, ResourceType.GFX_MATERIAL) :
            new ResourceDescriptor(materialRow.getSHA1(), ResourceType.GFX_MATERIAL);
        mesh.getPrimitives().get(primitive).setMaterial(reference);

        byte[] rebuilt = SerializedResource.compress(mesh, resource.getRevision(), resource.getCompressionFlags());
        replacer.accept(meshRow, rebuilt);
        // The Toolkit's replace hook may already have re-pointed the plan; this finds what's left.
        List<String> updated = new ArrayList<>(ReferenceUpdater.update(mod, oldMesh, meshRow.getSHA1(), ResourceType.MESH, replacer));
        // Plans list the materials of the mesh they use: list the copy too.
        ResourceDescriptor meshDescriptor = new ResourceDescriptor(meshRow.getSHA1(), ResourceType.MESH);
        ArrayList<FileDBRow> rows = new ArrayList<>();
        for (FileDBRow row : mod) rows.add(row);
        for (FileDBRow row : rows)
        {
            byte[] data = mod.extract(row.getSHA1());
            if (data == null || data.length < 4) continue;
            SerializedResource other;
            try { other = new SerializedResource(data); }
            catch (Exception ex) { continue; }
            if (other.getResourceType() != ResourceType.PLAN) continue;
            if (!java.util.Arrays.asList(other.getDependencies()).contains(meshDescriptor)) continue;
            ResourceDescriptor after = null;
            for (ResourceDescriptor d : other.getDependencies())
                if (d.getType() == ResourceType.GFX_MATERIAL) after = d;
            other.addDependency(reference, after);
            SHA1 before = row.getSHA1();
            replacer.accept(row, other.compress());
            if (!updated.contains(row.getPath())) updated.add(row.getPath());
            if (!before.equals(row.getSHA1()))
                ReferenceUpdater.update(mod, before, row.getSHA1(), ResourceType.PLAN, replacer);
        }
        return new Result(guid, materialRow, oldMesh, meshRow.getSHA1(), swapped, updated, reference);
    }
}
