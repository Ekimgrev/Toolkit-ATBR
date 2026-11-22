package cwlib.io.imports;

import cwlib.enums.CompressionFlags;
import cwlib.enums.ResourceType;
import cwlib.io.serializer.Serializer;
import cwlib.resources.RMesh;
import cwlib.structs.mesh.Bone;
import cwlib.types.SerializedResource;
import cwlib.types.data.Revision;
import cwlib.types.data.WrappedResource;
import cwlib.util.GsonUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * High level entry point for importing models (OBJ / glTF / toolkit JSON) as RMesh resources.
 */
public class MeshImporter
{
    /**
     * A parsed mesh along with the revision/compression it was stored with.
     */
    public static class LoadedMesh
    {
        public RMesh mesh;
        public Revision revision;
        public byte compressionFlags;
        /** True if the source was a headerless ("Decompressed") payload. */
        public boolean raw;
    }

    /**
     * Gets the compression flags the game expects for a revision
     * (same rules the toolkit uses when building JSON resources).
     */
    public static byte getCompressionFlags(Revision revision)
    {
        int version = revision.getVersion();
        if (version >= 0x297 || (version == 0x272 && (revision.getBranchID() == 0x4c44) && ((revision.getBranchRevision() & 0xffff) > 1)))
            return CompressionFlags.USE_ALL_COMPRESSION;
        return CompressionFlags.USE_NO_COMPRESSION;
    }

    /**
     * Loads a mesh from a toolkit JSON export, a full resource (.mol with MSHb header),
     * or a headerless decompressed payload (requires rawRevision).
     */
    public static LoadedMesh loadMesh(Path path, Revision rawRevision) throws IOException
    {
        byte[] data = Files.readAllBytes(path);
        LoadedMesh loaded = new LoadedMesh();

        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        String head = new String(data, 0, Math.min(data.length, 64), StandardCharsets.ISO_8859_1).trim();
        if (name.endsWith(".json") || head.startsWith("{"))
        {
            WrappedResource wrapper = GsonUtils.fromJSON(new String(data,
                StandardCharsets.UTF_8), WrappedResource.class);
            if (wrapper.type != ResourceType.MESH)
                throw new IllegalArgumentException("JSON file is a " + wrapper.type + ", not a MESH!");
            loaded.mesh = (RMesh) wrapper.resource;
            loaded.revision = wrapper.revision;
            loaded.compressionFlags = getCompressionFlags(wrapper.revision);
            return loaded;
        }

        if (data.length >= 4 && head.startsWith("MSH"))
        {
            SerializedResource resource = new SerializedResource(data);
            loaded.mesh = resource.loadResource(RMesh.class);
            loaded.revision = resource.getRevision();
            loaded.compressionFlags = resource.getCompressionFlags();
            return loaded;
        }

        if (rawRevision == null)
            throw new IllegalArgumentException(path.getFileName() + " has no resource header " +
                                               "(it's a decompressed payload), so the " +
                                               "revision must be given!");
        loaded.raw = true;
        loaded.revision = rawRevision;
        loaded.compressionFlags = getCompressionFlags(rawRevision);
        loaded.mesh = new Serializer(data, rawRevision, loaded.compressionFlags).struct(null,
            RMesh.class);
        return loaded;
    }

    /**
     * Reads an OBJ/glTF/GLB file and builds a mesh from it.
     *
     * @param model    Path to .obj, .glb or .gltf
     * @param template Optional template mesh supplying skeleton/materials/etc
     * @param builder  Builder (holds options and collects warnings)
     */
    public static RMesh importModel(Path model, RMesh template, MeshBuilder builder)
    throws IOException
    {
        String name = model.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".obj"))
            return builder.build(ObjReader.read(model), template, null);
        if (name.endsWith(".glb") || name.endsWith(".gltf"))
        {
            GltfReader reader = GltfReader.read(model);
            if (reader.hadMorphTargets)
                System.err.println("[MeshImporter] Morph targets are not supported and were " +
                                   "ignored.");
            Bone[] custom = reader.geometry.hasSkinning ? reader.customBones : null;
            return builder.build(reader.geometry, template, custom);
        }
        throw new IllegalArgumentException("Unsupported model format: " + name + " (expected " +
                                           ".obj, .glb or .gltf)");
    }

    /**
     * Serializes a mesh into a full game resource (with header, compressed where supported).
     */
    public static byte[] toResource(RMesh mesh, Revision revision, byte compressionFlags)
    {
        return SerializedResource.compress(mesh.build(revision, compressionFlags));
    }

    /**
     * Serializes a mesh into a headerless decompressed payload, same as the toolkit's
     * "Extract > Decompress", usable with "Replace > Decompressed".
     */
    public static byte[] toRaw(RMesh mesh, Revision revision, byte compressionFlags)
    {
        return mesh.build(revision, compressionFlags).getBuffer();
    }
}
