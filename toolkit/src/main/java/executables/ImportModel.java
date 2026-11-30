package executables;

import cwlib.enums.SkeletonType;
import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshImporter;
import cwlib.io.imports.MeshImporter.LoadedMesh;
import cwlib.resources.RMesh;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Command line model importer.
 * <p>
 * Converts OBJ / glTF (.glb, .gltf) / toolkit JSON into an LBP mesh (.mol).
 */
public class ImportModel
{
    private static void usage()
    {
        System.out.println("""
            Usage: java -cp toolkit.jar executables.ImportModel <input> [options]

              <input>                  .obj, .glb, .gltf, or a toolkit MESH .json export
                                       (.json is converted losslessly, no template needed)

            Options:
              -o, --output <file>      Output .mol (default: <input>.mol)
              -t, --template <file>    Original mesh to take skeleton/materials/flags from:
                                       a toolkit .json export, a .mol resource, or a
                                       decompressed .mol (needs --revision)
              -r, --revision <rev>     Revision, eg 0x272, 569 or 0x272:0x4c44:0x2
                                       (head:branchId:branchRevision). Used for headerless
                                       templates and when there's no template; overrides a
                                       template's own revision. Default 0x272
              --raw                    Write a headerless decompressed payload (for
                                       Replace > Decompressed). Default when the template
                                       is headerless
              --full                   Write a full resource with header (default otherwise)
              --scale <f>              Multiply all positions by f
              --rotate <x,y,z>         Rotate the model by Euler angles in degrees first
                                       (eg. 90,0,0 stands a Y-up model upright as a
                                       decoration on a front face: there model +Z is
                                       world up and -Y faces the camera)
              --center                 Centre the model's bounding box on the origin
              --sit <axis>             Shift it to one side of an axis, eg. -y (retail
                                       decorations like screws.mol stick out along -Y)
              --no-pad                 Don't pad the vertex count to a multiple of 8
              --no-edges               Don't write the edge list
              --remap-material <old>=<new>  Replace a primitive material reference in the
                                       output (eg. h<sha1>=g<guid>), repeatable
              --fit-size <units>       Rescale so the largest dimension is <units> (Sackboy ~80)
              --fit-template           Rescale to the template mesh's size
              --no-uv-gen              Don't box-project UVs when the file has none
              --material <name>=<ref>  Map an OBJ/glTF material name to a GFX_MATERIAL
                                       (ref is g<guid> or h<sha1>), repeatable
              --default-material <ref> Material for faces that can't be resolved
              --bone <src>=<dst>       Rename a source bone onto a skeleton bone, repeatable
              --skeleton <type>        Built-in skeleton when there's no template:
                                       SACKBOY, GIANT, DWARF, BIRD, QUAD
              --no-material-transfer   Don't assign materials from the nearest template face
              --no-skin-transfer       Don't copy weights from the nearest template vertex
              --recalc-normals         Ignore normals in the file and recompute them
            """);
    }

    private static Revision parseRevision(String value)
    {
        String[] parts = value.split(":");
        int[] numbers = new int[parts.length];
        for (int i = 0; i < parts.length; ++i)
            numbers[i] = Integer.decode(parts[i].trim());
        if (numbers.length == 1) return new Revision(numbers[0]);
        if (numbers.length == 3) return new Revision(numbers[0], numbers[1], numbers[2]);
        throw new IllegalArgumentException("Invalid revision: " + value);
    }

    static ResourceDescriptor parseMaterial(String value)
    {
        return MeshBuilder.parseMaterialReference(value);
    }

    public static void main(String[] args) throws Exception
    {
        try { run(args); }
        catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException ex)
        {
            System.err.println("Error: " + ex.getMessage());
            System.exit(1);
        }
    }

    /** Splits an option value of the form a=b, naming the option if it's malformed. */
    static String[] splitPair(String option, String value)
    {
        String[] kv = value.split("=", 2);
        if (kv.length != 2 || kv[0].isEmpty() || kv[1].isEmpty())
            throw new IllegalArgumentException(option + " expects <a>=<b>, got \"" + value + "\"");
        return kv;
    }

    /**
     * Parses one of the options that configure the {@link MeshBuilder} (shared with
     * ImportModelToMod).
     *
     * @return Index of the last argument used, or -1 if args[i] isn't a builder option
     */
    static int parseBuilderOption(String[] args, int i, MeshBuilder.Options options)
    {
        String arg = args[i];
        switch (arg)
        {
            case "--scale" -> options.scale = Float.parseFloat(args[++i]);
            case "--material" ->
            {
                String[] kv = splitPair(arg, args[++i]);
                options.materialOverrides.put(kv[0], parseMaterial(kv[1]));
            }
            case "--default-material" -> options.defaultMaterial = parseMaterial(args[++i]);
            case "--bone" ->
            {
                String[] kv = splitPair(arg, args[++i]);
                options.boneRemap.put(kv[0], kv[1]);
            }
            case "--skeleton" -> options.skeleton =
                SkeletonType.valueOf(args[++i].toUpperCase(Locale.ROOT));
            case "--no-material-transfer" -> options.transferMaterials = false;
            case "--no-skin-transfer" -> options.transferSkin = false;
            case "--recalc-normals" -> options.recalculateNormals = true;
            case "--fit-size" -> options.fitSize = Float.parseFloat(args[++i]);
            case "--fit-template" -> options.fitToTemplate = true;
            case "--rotate" ->
            {
                String[] r = args[++i].split(",");
                if (r.length != 3)
                    throw new IllegalArgumentException("--rotate expects x,y,z, got \"" + args[i] + "\"");
                options.rotation.set(Float.parseFloat(r[0]), Float.parseFloat(r[1]), Float.parseFloat(r[2]));
            }
            case "--no-pad" -> options.padVertices = false;
            case "--center" -> options.center = true;
            case "--sit" -> options.sit = args[++i];
            case "--no-edges" -> options.generateEdges = false;
            case "--no-uv-gen" -> options.generateUVs = false;
            default -> { return -1; }
        }
        return i;
    }

    private static void run(String[] args) throws Exception
    {
        if (args.length == 0 || args[0].equals("-h") || args[0].equals("--help"))
        {
            usage();
            return;
        }

        Path input = Path.of(args[0]);
        Path output = null, templatePath = null;
        Revision revision = null;
        java.util.HashMap<ResourceDescriptor, ResourceDescriptor> materialRemap = new java.util.HashMap<>();
        Boolean raw = null;
        MeshBuilder.Options options = new MeshBuilder.Options();

        for (int i = 1; i < args.length; ++i)
        {
            String arg = args[i];
            int consumed = parseBuilderOption(args, i, options);
            if (consumed != -1)
            {
                i = consumed;
                continue;
            }
            switch (arg)
            {
                case "-o", "--output" -> output = Path.of(args[++i]);
                case "-t", "--template" -> templatePath = Path.of(args[++i]);
                case "-r", "--revision" -> revision = parseRevision(args[++i]);
                case "--raw" -> raw = true;
                case "--full" -> raw = false;
                case "--remap-material" ->
                {
                    String[] kv = splitPair(arg, args[++i]);
                    materialRemap.put(parseMaterial(kv[0]), parseMaterial(kv[1]));
                }
                default ->
                {
                    System.err.println("Unknown argument: " + arg);
                    usage();
                    System.exit(1);
                }
            }
        }

        if (output == null)
        {
            String name = input.getFileName().toString();
            int dot = name.lastIndexOf('.');
            output = input.resolveSibling((dot == -1 ? name : name.substring(0, dot)) + ".mol");
        }

        RMesh mesh;
        Revision outRevision;
        byte flags;
        boolean writeRaw;

        String lower = input.getFileName().toString().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".json"))
        {
            // Lossless path, the JSON already describes the whole resource.
            LoadedMesh loaded = MeshImporter.loadMesh(input, null);
            mesh = loaded.mesh;
            outRevision = revision != null ? revision : loaded.revision;
            flags = MeshImporter.getCompressionFlags(outRevision);
            writeRaw = raw != null && raw;
        }
        else
        {
            LoadedMesh template = null;
            if (templatePath != null)
            {
                template = MeshImporter.loadMesh(templatePath, revision);
                System.out.println("Template: " + template.mesh.getNumVerts() + " verts, " +
                                   template.mesh.getNumTris() + " tris, " +
                                   template.mesh.getPrimitives().size() + " primitives, " +
                                   template.mesh.getBones().length + " bones, revision 0x" +
                                   Integer.toHexString(template.revision.getHead()));
            }

            MeshBuilder builder = new MeshBuilder(options);
            mesh = MeshImporter.importModel(input, template != null ? template.mesh : null,
                builder);

            if (template != null)
            {
                writeRaw = raw != null ? raw : template.raw;
                if (revision != null && !template.raw)
                {
                    // Explicit revision overrides the template's (eg. upgrade to LBP3).
                    outRevision = revision;
                    flags = MeshImporter.getCompressionFlags(revision);
                }
                else
                {
                    outRevision = template.revision;
                    flags = template.compressionFlags;
                }
            }
            else
            {
                outRevision = revision != null ? revision : new Revision(Revision.LBP1_FINAL_REVISION);
                flags = MeshImporter.getCompressionFlags(outRevision);
                writeRaw = raw != null && raw;
            }
        }

        for (cwlib.structs.mesh.Primitive primitive : mesh.getPrimitives())
        {
            ResourceDescriptor replacement = materialRemap.get(primitive.getMaterial());
            if (replacement != null) primitive.setMaterial(replacement);
        }

        byte[] data = writeRaw ? MeshImporter.toRaw(mesh, outRevision, flags) :
            MeshImporter.toResource(mesh, outRevision, flags);
        Files.write(output, data);

        System.out.println(String.format("Wrote %s (%s, revision 0x%x): %d verts, %d tris, " +
                                         "%d primitives, %d bones, %d UV channel(s)",
            output, writeRaw ? "decompressed payload" : "full resource",
            outRevision.getHead(), mesh.getNumVerts(), mesh.getNumTris(),
            mesh.getPrimitives().size(), mesh.getBones().length, mesh.getAttributeCount()));
        for (var primitive : mesh.getPrimitives())
            System.out.println(String.format("  primitive %s region %d: verts %d-%d, %d tris",
                primitive.getMaterial(), primitive.getRegion(), primitive.getMinVert(),
                primitive.getMaxVert(), primitive.getNumIndices() / 3));
    }
}
