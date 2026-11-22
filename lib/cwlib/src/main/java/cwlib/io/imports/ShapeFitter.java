package cwlib.io.imports;

import cwlib.resources.RMesh;
import cwlib.structs.things.components.shapes.Polygon;
import cwlib.structs.things.parts.PShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Makes a placeable object's collision outline (its PShape) fit a new mesh, following what the
 * retail PS4 sandwich (obj_sandwich.plan) shows about hand-made object shapes:
 * <ul>
 *   <li>the outline is the mesh's silhouette seen from the front, in the Thing's space (the
 *   mesh bone's inverse skin pose maps mesh x/z/-y to Thing x/y/z), drawn clockwise with z 0
 *   and requiresZ off, a little inside the silhouette (about 90%);</li>
 *   <li>the thickness is half the mesh's depth (166.019 = 332.04 / 2 on the sandwich).</li>
 * </ul>
 * Everything else on the shape (physics material, mass depth, sound, flags) is left as the
 * template has it.
 */
public final class ShapeFitter
{
    public static final int DEFAULT_MAX_POINTS = 12;
    public static final float DEFAULT_INSET = 0.92f;
    /** Thinnest shape written, so flat models still collide. */
    public static final float MIN_THICKNESS = 10.0f;

    private ShapeFitter() { }

    public record Fit(Vector3f[] outline, float thickness, Vector3f min, Vector3f max) { }

    public static Fit fit(RMesh mesh, Matrix4f meshToThing, int maxPoints, float inset)
    {
        Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);
        ArrayList<float[]> points = new ArrayList<>();
        for (Vector3f vertex : mesh.getVertices())
        {
            Vector3f p = meshToThing.transformPosition(new Vector3f(vertex));
            min.min(p);
            max.max(p);
            points.add(new float[] { p.x, p.y });
        }
        if (points.size() < 3) throw new IllegalArgumentException("The mesh has too few vertices for a shape.");

        List<float[]> hull = convexHull(points);
        while (hull.size() > Math.max(3, maxPoints)) removeSmallest(hull);

        float cx = 0, cy = 0;
        for (float[] p : hull) { cx += p[0]; cy += p[1]; }
        cx /= hull.size();
        cy /= hull.size();

        // convexHull gives counter-clockwise; the retail outline runs clockwise (y up).
        Vector3f[] outline = new Vector3f[hull.size()];
        for (int i = 0; i < hull.size(); ++i)
        {
            float[] p = hull.get(hull.size() - 1 - i);
            outline[i] = new Vector3f(cx + (p[0] - cx) * inset, cy + (p[1] - cy) * inset, 0.0f);
        }
        float thickness = Math.max(MIN_THICKNESS, (max.z - min.z) / 2.0f);
        return new Fit(outline, thickness, min, max);
    }

    /** Applies a fit to a shape, keeping its other settings. */
    public static void apply(PShape shape, Fit fit)
    {
        Polygon polygon = new Polygon();
        polygon.vertices = fit.outline();
        polygon.loops = new int[] { fit.outline().length };
        polygon.requiresZ = false;
        shape.polygon = polygon;
        shape.thickness = fit.thickness();
    }

    private static List<float[]> convexHull(List<float[]> input)
    {
        ArrayList<float[]> points = new ArrayList<>(input);
        points.sort(Comparator.<float[]>comparingDouble(p -> p[0]).thenComparingDouble(p -> p[1]));
        ArrayList<float[]> hull = new ArrayList<>();
        for (int pass = 0; pass < 2; ++pass)
        {
            int start = hull.size();
            for (float[] p : points)
            {
                while (hull.size() >= start + 2 && cross(hull.get(hull.size() - 2), hull.get(hull.size() - 1), p) <= 0)
                    hull.remove(hull.size() - 1);
                hull.add(p);
            }
            hull.remove(hull.size() - 1);
            java.util.Collections.reverse(points);
        }
        return hull;
    }

    private static float cross(float[] o, float[] a, float[] b)
    {
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
    }

    /** Drops the hull point whose removal loses the least area (the hull stays convex). */
    private static void removeSmallest(List<float[]> hull)
    {
        int n = hull.size(), best = 0;
        float bestArea = Float.MAX_VALUE;
        for (int i = 0; i < n; ++i)
        {
            float area = Math.abs(cross(hull.get((i + n - 1) % n), hull.get(i), hull.get((i + 1) % n)));
            if (area < bestArea) { bestArea = area; best = i; }
        }
        hull.remove(best);
    }
}
