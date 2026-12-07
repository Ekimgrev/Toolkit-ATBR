package toolkit.molviewer;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * Small pure-Java z-buffered rasterizer, so the viewer runs anywhere Swing does (no OpenGL,
 * no native libraries). Handles tens of thousands of triangles at interactive rates.
 */
public class MolRenderer
{
    public enum Mode { SOLID, WIREFRAME, TEXTURED }

    public static final float FOV_Y = (float) Math.toRadians(45.0);
    private int backgroundTop = 0x3c3f41, backgroundBottom = 0x2b2b2b;

    private MolModel model;
    private MaterialTextures.Texture[] textures = new MaterialTextures.Texture[0];
    private int[] partColors = new int[0];

    public Mode mode = Mode.SOLID;
    public boolean showBones = false;
    public boolean showNormals = false;
    /** Character/costume meshes are Z-up; rotate them so they stand upright. */
    public boolean zUp = false;

    /** Orbit camera. */
    public float yaw, pitch, distance = 100.0f;
    public final Vector3f target = new Vector3f();

    private BufferedImage image;
    private int[] pixels;
    private float[] depth;
    private int[] background;

    // Per-frame vertex cache
    private float[] sx = new float[0], sy = new float[0], sw = new float[0], light = new float[0];
    private boolean[] visible = new boolean[0];
    private Matrix4f view = new Matrix4f(), viewProjection = new Matrix4f();
    private float near;
    private int width, height;
    public long lastFrameMillis;

    public synchronized void setModel(MolModel model, MaterialTextures.Texture[] textures)
    {
        this.model = model;
        this.textures = textures == null ? new MaterialTextures.Texture[model == null ? 0 : model.parts.size()] : textures;
        int parts = model == null ? 0 : model.parts.size();
        this.partColors = new int[parts];
        for (int i = 0; i < parts; ++i)
            this.partColors[i] = Color.HSBtoRGB((float) ((model.parts.get(i).index * 0.618034) % 1.0), 0.35f, 0.92f) & 0xffffff;
        if (model != null)
        {
            int n = model.vertexCount;
            this.sx = new float[n];
            this.sy = new float[n];
            this.sw = new float[n];
            this.light = new float[n];
            this.visible = new boolean[n];
        }
        this.resetView();
    }

    /** Swaps the textures (eg. after adding a texture folder) without moving the camera. */
    public synchronized void setModelKeepingView(MolModel model, MaterialTextures.Texture[] textures)
    {
        float yaw = this.yaw, pitch = this.pitch, distance = this.distance;
        Vector3f target = new Vector3f(this.target);
        this.setModel(model, textures);
        this.yaw = yaw;
        this.pitch = pitch;
        this.distance = distance;
        this.target.set(target);
    }

    public MolModel getModel() { return this.model; }

    /** Viewport gradient, top to bottom (the frame passes the look-and-feel's panel colours). */
    public void setBackground(Color top, Color bottom)
    {
        if (top != null) this.backgroundTop = top.getRGB() & 0xffffff;
        if (bottom != null) this.backgroundBottom = bottom.getRGB() & 0xffffff;
        this.image = null;
    }

    public int getPartColor(int part) { return part < this.partColors.length ? this.partColors[part] : 0xcccccc; }

    public boolean hasTexture(int part) { return part < this.textures.length && this.textures[part] != null; }

    public void resetView()
    {
        this.yaw = (float) Math.toRadians(30);
        this.pitch = (float) Math.toRadians(15);
        if (this.model == null)
        {
            this.target.zero();
            this.distance = 100.0f;
            return;
        }
        this.target.set(this.modelMatrix().transformPosition(this.model.getCenter()));
        this.distance = this.model.getRadius() / (float) Math.sin(FOV_Y / 2) * 0.85f;
    }

    public void orbit(float dx, float dy)
    {
        this.yaw -= dx * 0.01f;
        this.pitch += dy * 0.01f;
        float limit = (float) Math.toRadians(89);
        this.pitch = Math.max(-limit, Math.min(limit, this.pitch));
    }

    public void pan(float dx, float dy, int viewHeight)
    {
        float worldPerPixel = 2.0f * this.distance * (float) Math.tan(FOV_Y / 2) / Math.max(1, viewHeight);
        Vector3f right = new Vector3f((float) Math.cos(this.yaw), 0, (float) -Math.sin(this.yaw));
        Vector3f eye = this.eyeDirection();
        Vector3f up = new Vector3f(eye).cross(right).normalize().negate();
        this.target.add(right.mul(-dx * worldPerPixel)).add(up.mul(dy * worldPerPixel));
    }

    public void zoom(double notches)
    {
        this.distance *= (float) Math.pow(1.15, notches);
        float radius = this.model == null ? 1 : this.model.getRadius();
        this.distance = Math.max(radius * 0.02f, Math.min(radius * 200.0f, this.distance));
    }

    private Matrix4f modelMatrix()
    {
        return this.zUp ? new Matrix4f().rotateX((float) Math.toRadians(-90)) : new Matrix4f();
    }

    /** Switches the up axis and re-frames the model. */
    public void setZUp(boolean zUp)
    {
        this.zUp = zUp;
        this.resetView();
    }

    /** Characters/costumes (a full skeleton) are authored Z-up; props are Y-up. */
    public static boolean guessZUp(MolModel model)
    {
        if (model == null || model.getBoneCount() < 10) return false;
        Vector3f size = new Vector3f(model.max).sub(model.min);
        return size.z >= size.y * 0.75f;
    }

    private Vector3f eyeDirection()
    {
        return new Vector3f(
            (float) (Math.cos(this.pitch) * Math.sin(this.yaw)),
            (float) Math.sin(this.pitch),
            (float) (Math.cos(this.pitch) * Math.cos(this.yaw)));
    }

    private void ensureBuffers(int width, int height)
    {
        if (this.image != null && this.width == width && this.height == height) return;
        this.width = width;
        this.height = height;
        this.image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        this.pixels = ((DataBufferInt) this.image.getRaster().getDataBuffer()).getData();
        this.depth = new float[width * height];
        this.background = new int[width * height];
        for (int y = 0; y < height; ++y)
        {
            int c = lerpColor(this.backgroundTop, this.backgroundBottom, y / (float) Math.max(1, height - 1));
            java.util.Arrays.fill(this.background, y * width, (y + 1) * width, c);
        }
    }

    private static int lerpColor(int a, int b, float t)
    {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    public synchronized BufferedImage render(int width, int height)
    {
        long start = System.nanoTime();
        width = Math.max(1, width);
        height = Math.max(1, height);
        this.ensureBuffers(width, height);
        System.arraycopy(this.background, 0, this.pixels, 0, this.pixels.length);
        java.util.Arrays.fill(this.depth, 0.0f);
        if (this.model == null)
        {
            this.lastFrameMillis = (System.nanoTime() - start) / 1000000;
            return this.image;
        }

        float radius = this.model.getRadius();
        Vector3f eye = this.eyeDirection().mul(this.distance).add(this.target);
        this.near = Math.max(this.distance * 0.002f, radius * 0.0005f);
        float far = this.distance + radius * 4.0f;
        this.view = new Matrix4f().lookAt(eye, this.target, new Vector3f(0, 1, 0)).mul(this.modelMatrix());
        Matrix4f projection = new Matrix4f().perspective(FOV_Y, width / (float) height, this.near, far);
        this.viewProjection = new Matrix4f(projection).mul(this.view);
        this.projectVertices();

        switch (this.mode)
        {
            case WIREFRAME: this.drawWireframe(); break;
            default: this.drawSolid(this.mode == Mode.TEXTURED); break;
        }
        if (this.showNormals) this.drawNormals(radius);
        if (this.showBones) this.drawBones();
        this.lastFrameMillis = (System.nanoTime() - start) / 1000000;
        return this.image;
    }

    private void projectVertices()
    {
        float[] p = this.model.positions;
        float[] n = this.model.normals;
        Matrix4f m = this.viewProjection, v = this.view;
        // Headlight slightly above/left of the camera, in view space.
        float lx = -0.3f, ly = 0.45f, lz = 0.84f;
        float hw = this.width * 0.5f, hh = this.height * 0.5f;
        for (int i = 0; i < this.model.vertexCount; ++i)
        {
            float x = p[i * 3], y = p[i * 3 + 1], z = p[i * 3 + 2];
            float cx = m.m00() * x + m.m10() * y + m.m20() * z + m.m30();
            float cy = m.m01() * x + m.m11() * y + m.m21() * z + m.m31();
            float cw = m.m03() * x + m.m13() * y + m.m23() * z + m.m33();
            this.visible[i] = cw > this.near;
            float iw = cw > 1e-9f ? 1.0f / cw : 0;
            this.sw[i] = iw;
            this.sx[i] = hw + cx * iw * hw;
            this.sy[i] = hh - cy * iw * hh;
            if (n != null)
            {
                float nx = n[i * 3], ny = n[i * 3 + 1], nz = n[i * 3 + 2];
                float vx = v.m00() * nx + v.m10() * ny + v.m20() * nz;
                float vy = v.m01() * nx + v.m11() * ny + v.m21() * nz;
                float vz = v.m02() * nx + v.m12() * ny + v.m22() * nz;
                this.light[i] = 0.3f + 0.7f * Math.abs(vx * lx + vy * ly + vz * lz);
            }
        }
    }

    private void drawSolid(boolean textured)
    {
        float[] p = this.model.positions;
        boolean smooth = this.model.normals != null;
        for (int partIndex = 0; partIndex < this.model.parts.size(); ++partIndex)
        {
            MolModel.Part part = this.model.parts.get(partIndex);
            MaterialTextures.Texture texture = textured && partIndex < this.textures.length ? this.textures[partIndex] : null;
            float[] uv = null;
            if (texture != null)
            {
                if (this.model.uvs.length == 0) texture = null;
                else uv = this.model.uvs[Math.min(texture.channel, this.model.uvs.length - 1)];
            }
            int color = this.partColors[partIndex];
            int[] tris = part.triangles;
            for (int t = 0; t < tris.length; t += 3)
            {
                int a = tris[t], b = tris[t + 1], c = tris[t + 2];
                if (!this.visible[a] || !this.visible[b] || !this.visible[c]) continue;
                float la, lb, lc;
                if (smooth) { la = this.light[a]; lb = this.light[b]; lc = this.light[c]; }
                else
                {
                    la = lb = lc = this.faceLight(p, a, b, c);
                }
                this.fillTriangle(a, b, c, la, lb, lc, color, texture, uv);
            }
        }
    }

    private float faceLight(float[] p, int a, int b, int c)
    {
        float ux = p[b * 3] - p[a * 3], uy = p[b * 3 + 1] - p[a * 3 + 1], uz = p[b * 3 + 2] - p[a * 3 + 2];
        float vx = p[c * 3] - p[a * 3], vy = p[c * 3 + 1] - p[a * 3 + 1], vz = p[c * 3 + 2] - p[a * 3 + 2];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        Matrix4f v = this.view;
        float wx = v.m00() * nx + v.m10() * ny + v.m20() * nz;
        float wy = v.m01() * nx + v.m11() * ny + v.m21() * nz;
        float wz = v.m02() * nx + v.m12() * ny + v.m22() * nz;
        float len = (float) Math.sqrt(wx * wx + wy * wy + wz * wz);
        if (len < 1e-12f) return 0.6f;
        return 0.3f + 0.7f * Math.abs((-0.3f * wx + 0.45f * wy + 0.84f * wz) / len);
    }

    private void fillTriangle(int a, int b, int c, float la, float lb, float lc, int color,
                              MaterialTextures.Texture texture, float[] uv)
    {
        float x0 = this.sx[a], y0 = this.sy[a], x1 = this.sx[b], y1 = this.sy[b], x2 = this.sx[c], y2 = this.sy[c];
        float area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
        if (area == 0 || !Float.isFinite(area)) return;
        int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = Math.min(this.width - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = Math.min(this.height - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        if (minX > maxX || minY > maxY) return;
        float invArea = 1.0f / area;
        float w0 = this.sw[a], w1 = this.sw[b], w2 = this.sw[c];

        float u0 = 0, v0 = 0, u1 = 0, v1 = 0, u2 = 0, v2 = 0;
        if (texture != null)
        {
            u0 = tu(texture, uv, a); v0 = tv(texture, uv, a);
            u1 = tu(texture, uv, b); v1 = tv(texture, uv, b);
            u2 = tu(texture, uv, c); v2 = tv(texture, uv, c);
            // perspective-correct: interpolate attribute / w
            u0 *= w0; v0 *= w0; u1 *= w1; v1 *= w1; u2 *= w2; v2 *= w2;
        }
        int cr = (color >> 16) & 255, cg = (color >> 8) & 255, cb = color & 255;

        // Edge function increments
        float e0dx = (y1 - y2) * invArea;
        float e1dx = (y2 - y0) * invArea;
        for (int y = minY; y <= maxY; ++y)
        {
            float py = y + 0.5f;
            float px = minX + 0.5f;
            float b0 = ((x2 - x1) * (py - y1) - (y2 - y1) * (px - x1)) * invArea;
            float b1 = ((x0 - x2) * (py - y2) - (y0 - y2) * (px - x2)) * invArea;
            boolean entered = false;
            int row = y * this.width;
            for (int x = minX; x <= maxX; ++x)
            {
                float bb0 = b0, bb1 = b1;
                float bb2 = 1.0f - bb0 - bb1;
                if (bb0 >= -1e-5f && bb1 >= -1e-5f && bb2 >= -1e-5f)
                {
                    entered = true;
                    float iw = bb0 * w0 + bb1 * w1 + bb2 * w2;
                    int index = row + x;
                    if (iw > this.depth[index])
                    {
                        this.depth[index] = iw;
                        float l = bb0 * la + bb1 * lb + bb2 * lc;
                        int r = cr, g = cg, bl = cb;
                        if (texture != null)
                        {
                            float w = 1.0f / iw;
                            float u = (bb0 * u0 + bb1 * u1 + bb2 * u2) * w;
                            float v = (bb0 * v0 + bb1 * v1 + bb2 * v2) * w;
                            int tx = (int) Math.floor(u * texture.width) % texture.width;
                            int ty = (int) Math.floor(v * texture.height) % texture.height;
                            if (tx < 0) tx += texture.width;
                            if (ty < 0) ty += texture.height;
                            int texel = texture.pixels[ty * texture.width + tx];
                            r = (texel >> 16) & 255;
                            g = (texel >> 8) & 255;
                            bl = texel & 255;
                        }
                        r = Math.min(255, (int) (r * l));
                        g = Math.min(255, (int) (g * l));
                        bl = Math.min(255, (int) (bl * l));
                        this.pixels[index] = (r << 16) | (g << 8) | bl;
                    }
                }
                else if (entered) break;
                b0 += e0dx;
                b1 += e1dx;
            }
        }
    }

    private static float tu(MaterialTextures.Texture t, float[] uv, int i)
    {
        float u = uv[i * 2], v = uv[i * 2 + 1];
        return t.m00 * u + t.m01 * v + t.ou;
    }

    private static float tv(MaterialTextures.Texture t, float[] uv, int i)
    {
        float u = uv[i * 2], v = uv[i * 2 + 1];
        return t.m10 * u + t.m11 * v + t.ov;
    }

    private void drawWireframe()
    {
        for (int partIndex = 0; partIndex < this.model.parts.size(); ++partIndex)
        {
            int color = lerpColor(this.partColors[partIndex], 0xffffff, 0.35f);
            int[] tris = this.model.parts.get(partIndex).triangles;
            for (int t = 0; t < tris.length; t += 3)
            {
                int a = tris[t], b = tris[t + 1], c = tris[t + 2];
                if (!this.visible[a] || !this.visible[b] || !this.visible[c]) continue;
                this.line(this.sx[a], this.sy[a], this.sx[b], this.sy[b], color);
                this.line(this.sx[b], this.sy[b], this.sx[c], this.sy[c], color);
                this.line(this.sx[c], this.sy[c], this.sx[a], this.sy[a], color);
            }
        }
    }

    private void drawNormals(float radius)
    {
        if (this.model.normals == null) return;
        float length = radius * 0.04f;
        float[] p = this.model.positions, n = this.model.normals;
        int step = Math.max(1, this.model.vertexCount / 40000);
        Matrix4f m = this.viewProjection;
        float hw = this.width * 0.5f, hh = this.height * 0.5f;
        for (int i = 0; i < this.model.vertexCount; i += step)
        {
            if (!this.visible[i]) continue;
            float x = p[i * 3] + n[i * 3] * length, y = p[i * 3 + 1] + n[i * 3 + 1] * length, z = p[i * 3 + 2] + n[i * 3 + 2] * length;
            float cw = m.m03() * x + m.m13() * y + m.m23() * z + m.m33();
            if (cw <= this.near) continue;
            float cx = m.m00() * x + m.m10() * y + m.m20() * z + m.m30();
            float cy = m.m01() * x + m.m11() * y + m.m21() * z + m.m31();
            this.line(this.sx[i], this.sy[i], hw + cx / cw * hw, hh - cy / cw * hh, 0x5ad2ff);
        }
    }

    private void drawBones()
    {
        int count = this.model.getBoneCount();
        if (count == 0) return;
        float[] bx = new float[count], by = new float[count];
        boolean[] ok = new boolean[count];
        Matrix4f m = this.viewProjection;
        float hw = this.width * 0.5f, hh = this.height * 0.5f;
        float[] p = this.model.bonePositions;
        for (int i = 0; i < count; ++i)
        {
            float x = p[i * 3], y = p[i * 3 + 1], z = p[i * 3 + 2];
            float cw = m.m03() * x + m.m13() * y + m.m23() * z + m.m33();
            ok[i] = cw > this.near;
            if (!ok[i]) continue;
            bx[i] = hw + (m.m00() * x + m.m10() * y + m.m20() * z + m.m30()) / cw * hw;
            by[i] = hh - (m.m01() * x + m.m11() * y + m.m21() * z + m.m31()) / cw * hh;
        }
        Graphics2D g = this.image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(2.0f));
        g.setColor(new Color(0xffb347));
        for (int i = 0; i < count; ++i)
        {
            int parent = this.model.boneParents[i];
            if (parent < 0 || !ok[i] || !ok[parent]) continue;
            g.drawLine(Math.round(bx[i]), Math.round(by[i]), Math.round(bx[parent]), Math.round(by[parent]));
        }
        for (int i = 0; i < count; ++i)
        {
            if (!ok[i]) continue;
            g.setColor(this.model.boneParents[i] < 0 ? new Color(0xff5c5c) : new Color(0xffe08a));
            g.fillOval(Math.round(bx[i]) - 3, Math.round(by[i]) - 3, 7, 7);
        }
        g.dispose();
    }

    /** Liang-Barsky clipped DDA line straight into the pixel buffer. */
    private void line(float x0, float y0, float x1, float y1, int color)
    {
        float t0 = 0, t1 = 1, dx = x1 - x0, dy = y1 - y0;
        float[] pv = { -dx, dx, -dy, dy };
        float[] qv = { x0, this.width - 1 - x0, y0, this.height - 1 - y0 };
        for (int i = 0; i < 4; ++i)
        {
            if (pv[i] == 0) { if (qv[i] < 0) return; continue; }
            float r = qv[i] / pv[i];
            if (pv[i] < 0) { if (r > t1) return; if (r > t0) t0 = r; }
            else { if (r < t0) return; if (r < t1) t1 = r; }
        }
        float ax = x0 + t0 * dx, ay = y0 + t0 * dy, bx = x0 + t1 * dx, by = y0 + t1 * dy;
        int steps = (int) Math.ceil(Math.max(Math.abs(bx - ax), Math.abs(by - ay)));
        if (steps <= 0) steps = 1;
        float sxs = (bx - ax) / steps, sys = (by - ay) / steps;
        float x = ax, y = ay;
        for (int i = 0; i <= steps; ++i, x += sxs, y += sys)
        {
            int px = (int) (x + 0.5f), py = (int) (y + 0.5f);
            if (px >= 0 && py >= 0 && px < this.width && py < this.height)
                this.pixels[py * this.width + px] = color;
        }
    }
}
