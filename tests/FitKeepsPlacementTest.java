import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshGeometry;
import cwlib.resources.RMesh;
import org.joml.Vector3f;

/**
 * Regression test: "Fit to the original mesh" / --fit-size must scale a model about its own
 * centre. It used to scale about the origin, so a small piece placed on a costume's head and
 * fitted to the helmet's size ended up twice as big and floating far above the head.
 *
 * Run: java -cp toolkit/target/toolkit-0.1.jar tests/FitKeepsPlacementTest.java
 */
public class FitKeepsPlacementTest
{
    private static int failures = 0;

    private static MeshGeometry box(Vector3f center, float size)
    {
        MeshGeometry geometry = new MeshGeometry();
        MeshGeometry.Group group = geometry.getGroup("");
        float h = size / 2.0f;
        float[][] corners = { { -1, -1, -1 }, { 1, -1, -1 }, { 1, 1, -1 }, { -1, 1, -1 },
                              { -1, -1, 1 }, { 1, -1, 1 }, { 1, 1, 1 }, { -1, 1, 1 } };
        for (float[] c : corners)
        {
            MeshGeometry.Vertex v = new MeshGeometry.Vertex();
            v.position = new Vector3f(center).add(c[0] * h, c[1] * h, c[2] * h);
            v.normal = new Vector3f(c[0], c[1], c[2]).normalize();
            group.vertices.add(v);
        }
        int[][] tris = { { 0, 1, 2 }, { 0, 2, 3 }, { 4, 6, 5 }, { 4, 7, 6 }, { 0, 4, 5 }, { 0, 5, 1 },
                         { 1, 5, 6 }, { 1, 6, 2 }, { 2, 6, 7 }, { 2, 7, 3 }, { 3, 7, 4 }, { 3, 4, 0 } };
        for (int[] t : tris) group.triangles.add(t);
        geometry.uvChannels = 0;
        geometry.hasNormals = true;
        return geometry;
    }

    private static void check(String name, boolean ok, String detail)
    {
        if (!ok) failures++;
        System.out.println((ok ? "ok    " : "FAIL  ") + name + " " + detail);
    }

    private static Vector3f[] bounds(RMesh mesh)
    {
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        for (Vector3f v : mesh.getVertices()) { min.min(v); max.max(v); }
        return new Vector3f[] { min, max };
    }

    public static void main(String[] args)
    {
        RMesh template = new MeshBuilder(new MeshBuilder.Options()).build(
            box(new Vector3f(0, 0, 150), 120.0f), null, null);

        Vector3f center = new Vector3f(0, 19, 125);

        MeshBuilder.Options options = new MeshBuilder.Options();
        options.fitToTemplate = true;
        MeshBuilder builder = new MeshBuilder(options);
        Vector3f[] b = bounds(builder.build(box(center, 60.0f), template, null));
        Vector3f size = new Vector3f(b[1]).sub(b[0]), c = new Vector3f(b[0]).add(b[1]).mul(0.5f);
        check("fit-to-template matches the template's size", Math.abs(size.x - 120.0f) < 0.01f, size.toString());
        check("fit-to-template keeps the model's centre", c.distance(center) < 0.01f, c.toString());
        check("fit-to-template warns about a >1.5x rescale", !builder.warnings.isEmpty(), builder.warnings.toString());

        options = new MeshBuilder.Options();
        options.fitSize = 30.0f;
        b = bounds(new MeshBuilder(options).build(box(center, 60.0f), null, null));
        size = new Vector3f(b[1]).sub(b[0]);
        c = new Vector3f(b[0]).add(b[1]).mul(0.5f);
        check("fit-size sets the size", Math.abs(size.x - 30.0f) < 0.01f, size.toString());
        check("fit-size keeps the model's centre", c.distance(center) < 0.01f, c.toString());

        options = new MeshBuilder.Options();
        b = bounds(new MeshBuilder(options).build(box(center, 60.0f), template, null));
        size = new Vector3f(b[1]).sub(b[0]);
        c = new Vector3f(b[0]).add(b[1]).mul(0.5f);
        check("no fit leaves size and position alone", Math.abs(size.x - 60.0f) < 0.01f && c.distance(center) < 0.01f, size + " " + c);

        if (failures != 0) { System.out.println(failures + " failure(s)"); System.exit(1); }
        System.out.println("All passed");
    }
}

