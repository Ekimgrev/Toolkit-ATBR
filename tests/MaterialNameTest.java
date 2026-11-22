import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshBuilder.ReferenceMatch;
import cwlib.io.imports.MeshImporter;
import cwlib.resources.RMesh;
import cwlib.structs.mesh.Primitive;
import cwlib.types.data.ResourceDescriptor;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Checks that material names are only read as g<guid>/h<sha1> references when a whole
 * token is one, and that invalid ones are ignored instead of failing the import.
 *
 * Run: java -cp toolkit.jar tests/MaterialNameTest.java
 */
public class MaterialNameTest
{
    private static int failures = 0;

    private static void expect(String name, String expected, int expectedWarnings)
    {
        ReferenceMatch match;
        try { match = MeshBuilder.findMaterialReference(name); }
        catch (Exception ex)
        {
            System.out.println("FAIL  " + name + " threw " + ex);
            failures++;
            return;
        }
        String actual = match.descriptor() == null ? null : match.descriptor().toString();
        boolean ok = java.util.Objects.equals(expected, actual) &&
                     match.warnings().size() == expectedWarnings;
        if (!ok) failures++;
        System.out.println((ok ? "ok    " : "FAIL  ") + "\"" + name + "\" -> " + actual +
                           ", " + match.warnings().size() + " warning(s)" +
                           (ok ? "" : " (expected " + expected + ", " + expectedWarnings + ")"));
    }

    private static void expectStrict(String value, boolean valid)
    {
        boolean threw = false;
        try { MeshBuilder.parseMaterialReference(value); }
        catch (IllegalArgumentException ex) { threw = true; }
        boolean ok = threw != valid;
        if (!ok) failures++;
        System.out.println((ok ? "ok    " : "FAIL  ") + "strict \"" + value + "\" valid=" + !threw);
    }

    public static void main(String[] args) throws Exception
    {
        String sha1 = "3ba182106606a884caf069b90189d88978009f76";

        // Names that must not be references, and must not warn.
        expect("g0m0", null, 0);                     // the name that broke the GUI import
        expect("g1m2", null, 0);
        expect("Material", null, 0);
        expect("Material.001", null, 0);             // Blender default
        expect("Material.001_region2", null, 0);
        expect("signage", null, 0);
        expect("glass", null, 0);
        expect("g", null, 0);
        expect("mesh_g123abc", null, 0);
        expect("deadbeef", null, 0);
        expect("h" + sha1 + "0", null, 0);           // 41 hex digits
        expect(sha1.substring(1), null, 0);          // 39 hex digits
        expect("", null, 0);
        expect(null, null, 0);

        // Shaped like references but invalid: ignored with a warning, never thrown.
        expect("g0", null, 1);
        expect("g000", null, 1);
        expect("g4294967296", null, 1);
        expect("g99999999999999999999999999", null, 1);
        expect("mesh_g123456789012", null, 1);
        expect("h0000000000000000000000000000000000000000", null, 1);
        expect("g0_g10803", "g10803", 1);            // bad token skipped, next one used

        // Real references.
        expect("g10803", "g10803", 0);
        expect("G10803", "g10803", 0);
        expect("g4294967295", "g4294967295", 0);
        expect("g00010803", "g10803", 0);
        expect("Body.g10803", "g10803", 0);
        expect("skin_g11166_region3", "g11166", 0);
        expect("h" + sha1, "h" + sha1, 0);
        expect(sha1.toUpperCase(), "h" + sha1, 0);
        expect("mat.h" + sha1 + ".001", "h" + sha1, 0);

        // Command line values must be exactly one valid reference.
        expectStrict("g10803", true);
        expectStrict(" h" + sha1 + " ", true);
        expectStrict("g0", false);
        expectStrict("g4294967296", false);
        expectStrict("g0m0", false);
        expectStrict("Material.001", false);
        expectStrict("", false);

        // Whole import: an OBJ full of awkward names imports without throwing.
        if (args.length > 0)
        {
            Path template = Path.of(args[0]);
            Path obj = Files.createTempFile("names", ".obj");
            StringBuilder text = new StringBuilder("mtllib x.mtl\no g0m0\ng g4294967296\n" +
                "v 0 0 0\nv 1 0 0\nv 0 1 0\nv 1 1 0\nv 2 0 0\nv 2 1 0\n");
            String[] names = { "g0m0", "g99999999999999999999", "Material.001", "h" + sha1 };
            for (int i = 0; i < names.length; ++i)
                text.append("usemtl ").append(names[i]).append("\nf 1 2 3\nf 2 4 3\n");
            Files.writeString(obj, text);
            try
            {
                MeshBuilder builder = new MeshBuilder(new MeshBuilder.Options());
                RMesh mesh = MeshImporter.importModel(obj,
                    MeshImporter.loadMesh(template, null).mesh, builder);
                boolean hasSha1 = false;
                for (Primitive primitive : mesh.getPrimitives())
                    if (new ResourceDescriptor("h" + sha1, primitive.getMaterial().getType())
                        .equals(primitive.getMaterial())) hasSha1 = true;
                boolean ok = mesh.getNumTris() == 8 && hasSha1 && !builder.warnings.isEmpty();
                if (!ok) failures++;
                System.out.println((ok ? "ok    " : "FAIL  ") + "OBJ import with awkward names: " +
                                   mesh.getNumTris() + " tris, " + mesh.getPrimitives().size() +
                                   " primitive(s), " + builder.warnings.size() + " warning(s)");
            }
            catch (Exception ex)
            {
                failures++;
                System.out.println("FAIL  OBJ import threw " + ex);
            }
            finally { Files.deleteIfExists(obj); }
        }

        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILURE(S)");
        System.exit(failures == 0 ? 0 : 1);
    }
}
