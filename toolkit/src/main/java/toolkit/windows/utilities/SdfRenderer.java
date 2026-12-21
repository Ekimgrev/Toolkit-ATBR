package toolkit.windows.utilities;

import java.awt.image.BufferedImage;

/**
 * Rendering math for the SDF Texture Previewer, kept free of Swing so it can be tested headlessly.
 * <p>
 * A pixel's shape channel is compared with a threshold: values above it (or below, if inverted) are inside the
 * shape, with a soft edge of the given softness for anti-aliasing. When an animation/reveal channel is chosen,
 * a pixel is only drawn once the animation progress has passed its value in that channel (from 0 to 1, or from
 * 1 to 0 if the animation is inverted), so the shape is revealed progressively.
 */
public final class SdfRenderer
{
    public static final int CHANNEL_NONE = -1;
    public static final int CHANNEL_R = 0, CHANNEL_G = 1, CHANNEL_B = 2, CHANNEL_A = 3;
    public static final String[] SHAPE_CHANNELS = { "Red (R)", "Green (G)", "Blue (B)", "Alpha (A)" };
    public static final String[] ANIMATION_CHANNELS = { "None", "Red (R)", "Green (G)", "Blue (B)", "Alpha (A)" };

    public static final int BACKGROUND_DARK = 0, BACKGROUND_LIGHT = 1, BACKGROUND_CHECKER = 2;
    public static final String[] BACKGROUNDS = { "Dark", "Light", "Checkerboard" };

    public static final float DEFAULT_THRESHOLD = 0.5f;
    public static final float DEFAULT_SOFTNESS = 0.04f;

    private SdfRenderer() { }

    /** All settings that affect the rendered SDF. */
    public static final class Options
    {
        public int shapeChannel = CHANNEL_R;
        public int animationChannel = CHANNEL_G;
        public boolean invertShape;
        public boolean invertAnimation;
        public float threshold = DEFAULT_THRESHOLD;
        public float softness = DEFAULT_SOFTNESS;
        /** 0..1 */
        public float progress = 1f;
        /** ARGB fill colour. */
        public int fill = 0xFFFFFFFF;
        public int background = BACKGROUND_DARK;

        public Options copy()
        {
            Options o = new Options();
            o.shapeChannel = shapeChannel; o.animationChannel = animationChannel;
            o.invertShape = invertShape; o.invertAnimation = invertAnimation;
            o.threshold = threshold; o.softness = softness; o.progress = progress;
            o.fill = fill; o.background = background;
            return o;
        }
    }

    /** Value (0..1) of a channel of an ARGB pixel. */
    public static float channel(int argb, int channel)
    {
        int v = switch (channel)
        {
            case CHANNEL_R -> (argb >> 16) & 0xFF;
            case CHANNEL_G -> (argb >> 8) & 0xFF;
            case CHANNEL_B -> argb & 0xFF;
            case CHANNEL_A -> (argb >>> 24) & 0xFF;
            default -> 0;
        };
        return v / 255f;
    }

    /** Copies an image's pixels as ARGB ints. */
    public static int[] argb(BufferedImage image)
    {
        int w = image.getWidth(), h = image.getHeight();
        int[] out = new int[w * h];
        image.getRGB(0, 0, w, h, out, 0, w);
        return out;
    }

    private static float clamp01(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    private static float smoothstep(float e0, float e1, float x)
    {
        if (e1 <= e0) return x >= e1 ? 1f : 0f;
        float t = clamp01((x - e0) / (e1 - e0));
        return t * t * (3 - 2 * t);
    }

    /** Coverage (0..1) of the shape for a shape-channel value. */
    public static float shapeCoverage(float value, float threshold, float softness, boolean invert)
    {
        float v = invert ? 1f - value : value;
        float s = Math.max(0f, softness);
        if (s <= 0f) return v >= threshold ? 1f : 0f;
        return smoothstep(threshold - s, threshold + s, v);
    }

    /**
     * How much of a pixel is revealed (0..1) at the given progress for an animation-channel value.
     * Normal: revealed as progress passes the value (0 first, 1 last). Inverted: 1 first, 0 last.
     * Progress 0 reveals nothing; progress 1 reveals everything.
     */
    public static float animationCoverage(float value, float progress, float softness, boolean invert)
    {
        float p = clamp01(progress);
        if (p >= 1f) return 1f;
        if (p <= 0f) return 0f;
        float v = invert ? 1f - value : value;
        float s = Math.max(0f, softness);
        if (s <= 0f) return p >= v ? 1f : 0f;
        return smoothstep(v - s, v + s, p);
    }

    /** Coverage of one source pixel with the given options. */
    public static float coverage(int argb, Options o)
    {
        float c = shapeCoverage(channel(argb, o.shapeChannel), o.threshold, o.softness, o.invertShape);
        if (c > 0f && o.animationChannel != CHANNEL_NONE)
            c *= animationCoverage(channel(argb, o.animationChannel), o.progress, o.softness, o.invertAnimation);
        return c;
    }

    /** Background colour at a pixel. */
    public static int background(int x, int y, int kind)
    {
        return switch (kind)
        {
            case BACKGROUND_LIGHT -> 0xFFE6E6E6;
            case BACKGROUND_CHECKER -> (((x >> 3) + (y >> 3)) & 1) == 0 ? 0xFFCCCCCC : 0xFF888888;
            default -> 0xFF202020;
        };
    }

    static int blend(int bg, int fg, float alpha)
    {
        alpha *= ((fg >>> 24) & 0xFF) / 255f;
        if (alpha <= 0f) return bg;
        if (alpha >= 1f) return 0xFF000000 | (fg & 0xFFFFFF);
        int r = Math.round(((bg >> 16) & 0xFF) * (1 - alpha) + ((fg >> 16) & 0xFF) * alpha);
        int g = Math.round(((bg >> 8) & 0xFF) * (1 - alpha) + ((fg >> 8) & 0xFF) * alpha);
        int b = Math.round((bg & 0xFF) * (1 - alpha) + (fg & 0xFF) * alpha);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /**
     * Renders the SDF into {@code out} (length width*height, reused between frames).
     */
    public static void render(int[] src, int width, int height, Options o, int[] out)
    {
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
            {
                int i = y * width + x;
                out[i] = blend(background(x, y, o.background), o.fill, coverage(src[i], o));
            }
    }

    /** The raw texture composited over the background (so transparency is visible). */
    public static void renderRaw(int[] src, int width, int height, int backgroundKind, int[] out)
    {
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
            {
                int i = y * width + x;
                out[i] = blend(background(x, y, backgroundKind), src[i], ((src[i] >>> 24) & 0xFF) / 255f);
            }
    }

    /** Neighbour span above which the animation channel is treated as a seam (jump) and sampled nearest. */
    public static final float SEAM_SPAN = 0.25f;

    /**
     * Precomputed sampling of a source texture at a fixed output size: for every output column/row the two
     * neighbouring source texels and the fractional weight. Built once when the output size or source changes,
     * so each frame is a tight loop with no allocations.
     */
    public static final class ScaledSampler
    {
        public final int srcW, srcH, outW, outH;
        final int[] x0, x1, y0, y1;
        final float[] fx, fy;
        final float[] shape, anim;
        int shapeChannel = Integer.MIN_VALUE, animChannel = Integer.MIN_VALUE;

        public ScaledSampler(int srcW, int srcH, int outW, int outH)
        {
            this.srcW = srcW; this.srcH = srcH;
            this.outW = Math.max(1, outW); this.outH = Math.max(1, outH);
            x0 = new int[this.outW]; x1 = new int[this.outW]; fx = new float[this.outW];
            y0 = new int[this.outH]; y1 = new int[this.outH]; fy = new float[this.outH];
            axis(this.outW, srcW, x0, x1, fx);
            axis(this.outH, srcH, y0, y1, fy);
            shape = new float[srcW * srcH];
            anim = new float[srcW * srcH];
        }

        private static void axis(int outN, int srcN, int[] i0, int[] i1, float[] f)
        {
            for (int i = 0; i < outN; i++)
            {
                float u = (i + 0.5f) * srcN / outN - 0.5f;
                int a = (int) Math.floor(u);
                float t = u - a;
                if (a < 0) { a = 0; t = 0f; }
                if (a >= srcN - 1) { a = srcN - 1; t = 0f; }
                i0[i] = a;
                i1[i] = Math.min(a + 1, srcN - 1);
                f[i] = t;
            }
        }

        public boolean matches(int srcW, int srcH, int outW, int outH)
        {
            return this.srcW == srcW && this.srcH == srcH && this.outW == outW && this.outH == outH;
        }

        void prepare(int[] src, Options o)
        {
            if (shapeChannel != o.shapeChannel)
            {
                for (int i = 0; i < shape.length; i++) shape[i] = channel(src[i], o.shapeChannel);
                shapeChannel = o.shapeChannel;
            }
            if (animChannel != o.animationChannel)
            {
                if (o.animationChannel != CHANNEL_NONE)
                    for (int i = 0; i < anim.length; i++) anim[i] = channel(src[i], o.animationChannel);
                animChannel = o.animationChannel;
            }
        }

        /** Forgets cached channel planes (call if the source pixels changed). */
        public void invalidate() { shapeChannel = Integer.MIN_VALUE; animChannel = Integer.MIN_VALUE; }
    }

    static float bilerp(float[] p, int w, int ax0, int ax1, int ay0, int ay1, float fx, float fy)
    {
        float a = p[ay0 * w + ax0], b = p[ay0 * w + ax1];
        float c = p[ay1 * w + ax0], d = p[ay1 * w + ax1];
        float top = a + (b - a) * fx;
        float bottom = c + (d - c) * fx;
        return top + (bottom - top) * fy;
    }

    /**
     * Seam-aware sampling: bilinear unless the four neighbours span more than {@link #SEAM_SPAN}
     * (a 0 to 1 jump where a stroke starts or ends), in which case the nearest texel is used so the
     * jump isn't averaged into a seam line.
     */
    static float seamAware(float[] p, int w, int ax0, int ax1, int ay0, int ay1, float fx, float fy)
    {
        float a = p[ay0 * w + ax0], b = p[ay0 * w + ax1];
        float c = p[ay1 * w + ax0], d = p[ay1 * w + ax1];
        float min = Math.min(Math.min(a, b), Math.min(c, d));
        float max = Math.max(Math.max(a, b), Math.max(c, d));
        if (max - min > SEAM_SPAN) return p[(fy < 0.5f ? ay0 : ay1) * w + (fx < 0.5f ? ax0 : ax1)];
        float top = a + (b - a) * fx;
        float bottom = c + (d - c) * fx;
        return top + (bottom - top) * fy;
    }

    /**
     * Renders the SDF at the sampler's output resolution: the shape channel is bilinearly interpolated at
     * subpixel texel coordinates and the threshold/softness evaluated there, so small textures stay sharp when
     * shown enlarged. The animation channel uses seam-aware sampling. {@code out} has length outW*outH.
     */
    public static void renderScaled(int[] src, ScaledSampler s, Options o, int[] out)
    {
        s.prepare(src, o);
        int w = s.srcW, outW = s.outW, outH = s.outH;
        boolean animate = o.animationChannel != CHANNEL_NONE;
        float threshold = o.threshold, softness = Math.max(0f, o.softness);
        boolean invertShape = o.invertShape;
        for (int y = 0; y < outH; y++)
        {
            int ay0 = s.y0[y], ay1 = s.y1[y];
            float fy = s.fy[y];
            int row = y * outW;
            for (int x = 0; x < outW; x++)
            {
                int ax0 = s.x0[x], ax1 = s.x1[x];
                float fx = s.fx[x];
                float v = bilerp(s.shape, w, ax0, ax1, ay0, ay1, fx, fy);
                float c = shapeCoverage(v, threshold, softness, invertShape);
                if (c > 0f && animate)
                {
                    float av = seamAware(s.anim, w, ax0, ax1, ay0, ay1, fx, fy);
                    c *= animationCoverage(av, o.progress, softness, o.invertAnimation);
                }
                out[row + x] = blend(background(x, y, o.background), o.fill, c);
            }
        }
    }

    /**
     * The raw texture scaled to outW*outH with nearest-neighbour sampling (texels stay visible), composited
     * over the background.
     */
    public static void renderRawScaled(int[] src, ScaledSampler s, int backgroundKind, int[] out)
    {
        int w = s.srcW;
        for (int y = 0; y < s.outH; y++)
        {
            int sy = s.fy[y] < 0.5f ? s.y0[y] : s.y1[y];
            for (int x = 0; x < s.outW; x++)
            {
                int sx = s.fx[x] < 0.5f ? s.x0[x] : s.x1[x];
                int px = src[sy * w + sx];
                out[y * s.outW + x] = blend(background(x, y, backgroundKind), px, ((px >>> 24) & 0xFF) / 255f);
            }
        }
    }
}
