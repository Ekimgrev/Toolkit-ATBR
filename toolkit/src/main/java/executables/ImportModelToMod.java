package executables;

import cwlib.enums.ResourceType;
import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshImporter;
import cwlib.io.imports.MeshTexturer;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.io.imports.TextureEncoder;
import cwlib.resources.RMesh;
import cwlib.structs.mesh.Primitive;
import cwlib.types.SerializedResource;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Command line version of Replace > Model on a mod: replaces a mesh in a Toolkit .mod with an
 * OBJ/glTF model (the old mesh is the template), optionally gives it its own texture, points
 * everything that referenced the old mesh at the new one, and saves a new .mod.
 */
public class ImportModelToMod
{
    private static void usage()
    {
        System.out.println("""
            Usage: java -cp toolkit.jar executables.ImportModelToMod <in.mod> <model> -o <out.mod> [options]

              <model>                  .obj, .glb or .gltf
              -o, --output <file>      Output .mod (required, never overwrites <in.mod>)
              --mesh <ref>             Mesh row to replace: g<guid>, a GUID, or its path.
                                       Default: the mod's only mesh
              --texture <image>        Give the model its own texture (PNG/JPG, top-left UV
                                       origin). The mesh's material is copied with its diffuse
                                       texture replaced; both are added to the mod as new rows
              --texture-size <n>       Largest texture side (default 1024)
              --title <text>           Mod title

            Every ImportModel option that shapes the mesh works here too (--fit-size, --rotate,
            --center, --sit, --scale, --material, ...).
            """);
    }

    public static void main(String[] args) throws Exception
    {
        if (args.length < 2 || args[0].equals("-h") || args[0].equals("--help"))
        {
            usage();
            return;
        }
        try { run(args); }
        catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException ex)
        {
            System.err.println("Error: " + ex.getMessage());
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception
    {
        File input = new File(args[0]);
        Path model = Path.of(args[1]);
        File output = null, texture = null;
        String meshRef = null, title = null;
        int textureSize = TextureEncoder.DEFAULT_MAX_SIZE;
        MeshBuilder.Options options = new MeshBuilder.Options();

        for (int i = 2; i < args.length; ++i)
        {
            int consumed = ImportModel.parseBuilderOption(args, i, options);
            if (consumed != -1)
            {
                i = consumed;
                continue;
            }
            switch (args[i])
            {
                case "-o", "--output" -> output = new File(args[++i]);
                case "--mesh" -> meshRef = args[++i];
                case "--texture" -> texture = new File(args[++i]);
                case "--texture-size" -> textureSize = Integer.parseInt(args[++i]);
                case "--title" -> title = args[++i];
                default -> throw new IllegalArgumentException("Unknown argument: " + args[i]);
            }
        }
        if (output == null) throw new IllegalArgumentException("-o <out.mod> is required");
        if (output.getCanonicalFile().equals(input.getCanonicalFile()))
            throw new IllegalArgumentException("-o must be a different file from the input mod");

        Mod mod = new Mod(input);
        FileDBRow meshRow = findMesh(mod, meshRef);
        byte[] original = mod.extract(meshRow.getSHA1());
        if (original == null) throw new IllegalArgumentException(meshRow.getPath() + " has no data in the mod");
        SerializedResource resource = new SerializedResource(original);
        RMesh template = resource.loadResource(RMesh.class);
        System.out.println("Template: " + meshRow.getPath() + " (g" + meshRow.getGUID().getValue() +
                           "), " + template.getNumVerts() + " verts, " + template.getNumTris() + " tris");

        MeshBuilder builder = new MeshBuilder(options);
        RMesh mesh = MeshImporter.importModel(model, template, builder);

        if (texture != null)
        {
            BufferedImage image = ImageIO.read(texture);
            if (image == null) throw new IllegalArgumentException("Couldn't read texture image " + texture);
            String base = model.getFileName().toString().replaceFirst("\\.[^.]*$", "");
            MeshTexturer.Result result = MeshTexturer.apply(mod, mesh, image, base, textureSize);
            result.log().forEach(line -> System.out.println("  " + line));
            System.out.println("  Added " + result.texture().getPath() + " (g" +
                               result.texture().getGUID().getValue() + ") and " +
                               result.material().getPath() + " (g" + result.material().getGUID().getValue() + ")");
        }

        byte[] data = MeshImporter.toResource(mesh, resource.getRevision(), resource.getCompressionFlags());
        SHA1 oldSHA1 = meshRow.getSHA1();
        ReferenceUpdater.replaceRow(mod, meshRow, data);
        List<String> updated = ReferenceUpdater.update(mod, oldSHA1, meshRow.getSHA1(), ResourceType.MESH,
            (row, bytes) -> ReferenceUpdater.replaceRow(mod, row, bytes));
        for (String path : updated) System.out.println("  Updated reference in " + path);
        if (title != null) mod.getConfig().title = title;
        mod.save(output);

        System.out.println(String.format("Wrote %s: mesh %d verts, %d tris, %d primitive(s)", output,
            mesh.getNumVerts(), mesh.getNumTris(), mesh.getPrimitives().size()));
        for (Primitive primitive : mesh.getPrimitives())
            System.out.println("  primitive " + primitive.getMaterial() + " region " + primitive.getRegion());
        for (String warning : builder.warnings) System.out.println("  warning: " + warning);

        // Re-open what was written and check every row has its data.
        Mod check = new Mod(output);
        int missing = 0;
        for (FileDBRow row : check) if (check.extract(row.getSHA1()) == null) missing++;
        System.out.println("  " + check.getEntryCount() + " rows, " + missing + " missing data");
        if (missing != 0) throw new IllegalStateException(missing + " row(s) lost their data");
    }

    private static FileDBRow findMesh(Mod mod, String ref)
    {
        if (ref != null)
        {
            FileDBRow row;
            if (ref.matches("(?i)g?\\d{1,10}")) row = mod.get(Long.parseLong(ref.replaceFirst("(?i)^g", "")));
            else row = mod.get(ref);
            if (row == null) throw new IllegalArgumentException("No row " + ref + " in the mod");
            return row;
        }
        ArrayList<FileDBRow> meshes = new ArrayList<>();
        for (FileDBRow row : mod)
            if (row.getPath() != null && row.getPath().toLowerCase().endsWith(".mol")) meshes.add(row);
        if (meshes.size() == 1) return meshes.get(0);
        StringBuilder message = new StringBuilder(meshes.isEmpty() ? "The mod has no mesh (.mol) rows" :
            "The mod has several meshes, pick one with --mesh:");
        for (FileDBRow row : meshes) message.append("\n  g").append(row.getGUID().getValue()).append("  ").append(row.getPath());
        throw new IllegalArgumentException(message.toString());
    }
}
