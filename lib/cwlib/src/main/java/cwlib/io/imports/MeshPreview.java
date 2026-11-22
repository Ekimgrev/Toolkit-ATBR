package cwlib.io.imports;

import cwlib.resources.RMesh;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Draws a mesh as an item icon: seen from the front the way decorations and objects are
 * imported (+Z up, the model's -Y towards the camera), turned a little so its depth shows,
 * textured with the diffuse image (if any), lit from the camera's upper left, on a transparent
 * background. Software rasterised, supersampled, no GPU needed.
 */
public final class MeshPreview
{
    private MeshPreview() { }

    public static BufferedImage render(RMesh mesh, BufferedImage texture, int size)
    {
        int ss = 3, w = size * ss;
        Vector3f[] vertices = mesh.getVertices();
        Vector2f[] uvs = mesh.getAttributeCount() > 0 ? mesh.getUVs(0) : null;
        int[] triangles = mesh.getTriangles();

        // View: yaw 25 degrees about Z, pitch 15 degrees down, then x right, z up, y into the screen.
        double yaw = Math.toRadians(-25), pitch = Math.toRadians(15);
        float cy = (float) Math.cos(yaw), sy = (float) Math.sin(yaw);
        float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
        Vector3f[] view = new Vector3f[vertices.length];
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < vertices.length; ++i)
        {
            Vector3f p = vertices[i];
            float x = p.x * cy - p.y * sy, y = p.x * sy + p.y * cy, z = p.z;
            float vy = y * cp - z * sp, vz = y * sp + z * cp; // depth, up
            view[i] = new Vector3f(x, vz, vy);
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, vz); maxY = Math.max(maxY, vz);
        }
        float extent = Math.max(maxX - minX, maxY - minY);
        if (!(extent > 0)) extent = 1;
        float scale = (w * 0.9f) / extent;
        float ox = w / 2.0f - (minX + maxX) / 2.0f * scale, oy = w / 2.0f + (minY + maxY) / 2.0f * scale;

        int[] colour = new int[w * w];
        float[] depth = new float[w * w];
        Arrays.fill(depth, Float.MAX_VALUE);
        Vector3f light = new Vector3f(-0.4f, -0.8f, 0.45f).normalize(); // towards the light, view space (x, depth, up)

        for (int t = 0; t + 2 < triangles.length; t += 3)
        {
            int a = triangles[t], b = triangles[t + 1], c = triangles[t + 2];
            if (a >= view.length || b >= view.length || c >= view.length) continue;
            float[] sx = { view[a].x * scale + ox, view[b].x * scale + ox, view[c].x * scale + ox };
            float[] syy = { oy - view[a].y * scale, oy - view[b].y * scale, oy - view[c].y * scale };
            float[] d = { view[a].z, view[b].z, view[c].z };
            float den = (syy[1] - syy[2]) * (sx[0] - sx[2]) + (sx[2] - sx[1]) * (syy[0] - syy[2]);
            if (Math.abs(den) < 1e-9f) continue;

            // Face normal in (x, depth, up) space for flat-ish lighting, two-sided.
            Vector3f e1 = new Vector3f(view[b]).sub(view[a]), e2 = new Vector3f(view[c]).sub(view[a]);
            Vector3f n = new Vector3f(e1.x, e1.z, e1.y).cross(new Vector3f(e2.x, e2.z, e2.y));
            if (n.lengthSquared() > 0) n.normalize();
            float diffuse = Math.abs(n.dot(light));
            float shade = 0.45f + 0.55f * diffuse;

            int x0 = Math.max(0, (int) Math.floor(Math.min(sx[0], Math.min(sx[1], sx[2]))));
            int x1 = Math.min(w - 1, (int) Math.ceil(Math.max(sx[0], Math.max(sx[1], sx[2]))));
            int y0 = Math.max(0, (int) Math.floor(Math.min(syy[0], Math.min(syy[1], syy[2]))));
            int y1 = Math.min(w - 1, (int) Math.ceil(Math.max(syy[0], Math.max(syy[1], syy[2]))));
            for (int y = y0; y <= y1; ++y)
            {
                for (int x = x0; x <= x1; ++x)
                {
                    float px = x + 0.5f, py = y + 0.5f;
                    float w0 = ((syy[1] - syy[2]) * (px - sx[2]) + (sx[2] - sx[1]) * (py - syy[2])) / den;
                    float w1 = ((syy[2] - syy[0]) * (px - sx[2]) + (sx[0] - sx[2]) * (py - syy[2])) / den;
                    float w2 = 1 - w0 - w1;
                    if (w0 < 0 || w1 < 0 || w2 < 0) continue;
                    float z = w0 * d[0] + w1 * d[1] + w2 * d[2];
                    int index = y * w + x;
                    if (z >= depth[index]) continue;
                    depth[index] = z;
                    int rgb = 0xC8C8C8;
                    if (texture != null && uvs != null && a < uvs.length && b < uvs.length && c < uvs.length)
                    {
                        float u = w0 * uvs[a].x + w1 * uvs[b].x + w2 * uvs[c].x;
                        float v = w0 * uvs[a].y + w1 * uvs[b].y + w2 * uvs[c].y;
                        u -= (float) Math.floor(u);
                        v -= (float) Math.floor(v);
                        rgb = texture.getRGB(Math.min(texture.getWidth() - 1, (int) (u * texture.getWidth())),
                            Math.min(texture.getHeight() - 1, (int) (v * texture.getHeight())));
                    }
                    int r = Math.min(255, (int) (((rgb >> 16) & 0xFF) * shade));
                    int g = Math.min(255, (int) (((rgb >> 8) & 0xFF) * shade));
                    int bl = Math.min(255, (int) ((rgb & 0xFF) * shade));
                    colour[index] = 0xFF000000 | (r << 16) | (g << 8) | bl;
                }
            }
        }

        // Downsample with premultiplied averaging.
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; ++y)
        {
            for (int x = 0; x < size; ++x)
            {
                int ra = 0, ga = 0, ba = 0, aa = 0;
                for (int j = 0; j < ss; ++j)
                    for (int i = 0; i < ss; ++i)
                    {
                        int p = colour[(y * ss + j) * w + (x * ss + i)];
                        int alpha = p >>> 24;
                        aa += alpha;
                        ra += ((p >> 16) & 0xFF) * alpha / 255;
                        ga += ((p >> 8) & 0xFF) * alpha / 255;
                        ba += (p & 0xFF) * alpha / 255;
                    }
                int n = ss * ss, alpha = aa / n;
                int r = aa == 0 ? 0 : Math.min(255, ra * 255 / aa), g = aa == 0 ? 0 : Math.min(255, ga * 255 / aa),
                    b = aa == 0 ? 0 : Math.min(255, ba * 255 / aa);
                image.setRGB(x, y, (alpha << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return image;
    }
}
