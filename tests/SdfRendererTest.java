import toolkit.windows.utilities.SdfRenderer;
import toolkit.windows.utilities.SdfRenderer.Options;

/**
 * Headless checks of the SDF previewer's rendering math: channel selection (R/G/B/A shape, None/R/G/B/A
 * animation), invert flags, threshold, softness and animation progress clipping.
 *   java -cp toolkit.jar tests/SdfRendererTest.java
 */
public class SdfRendererTest
{
    static int failures = 0;
    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        if (!ok) failures++;
    }
    static boolean near(float a, float b) { return Math.abs(a - b) < 1e-3; }

    static int px(int r, int g, int b, int a) { return (a << 24) | (r << 16) | (g << 8) | b; }

    public static void main(String[] args)
    {
        int p = px(10, 20, 30, 40);
        check(near(SdfRenderer.channel(p, SdfRenderer.CHANNEL_R), 10 / 255f), "channel R");
        check(near(SdfRenderer.channel(p, SdfRenderer.CHANNEL_G), 20 / 255f), "channel G");
        check(near(SdfRenderer.channel(p, SdfRenderer.CHANNEL_B), 30 / 255f), "channel B");
        check(near(SdfRenderer.channel(p, SdfRenderer.CHANNEL_A), 40 / 255f), "channel A");

        // Shape: inside above the threshold, hard edge with softness 0.
        check(SdfRenderer.shapeCoverage(0.6f, 0.5f, 0f, false) == 1f, "shape above threshold is inside");
        check(SdfRenderer.shapeCoverage(0.4f, 0.5f, 0f, false) == 0f, "shape below threshold is outside");
        check(SdfRenderer.shapeCoverage(0.4f, 0.5f, 0f, true) == 1f, "inverted shape below threshold is inside");
        check(SdfRenderer.shapeCoverage(0.6f, 0.5f, 0f, true) == 0f, "inverted shape above threshold is outside");
        check(SdfRenderer.shapeCoverage(0.8f, 0.9f, 0f, false) == 0f, "threshold moves the edge");
        check(SdfRenderer.shapeCoverage(0.95f, 0.9f, 0f, false) == 1f, "threshold moves the edge (inside)");
        // Softness: half coverage at the threshold, partial inside the band, full outside it.
        check(near(SdfRenderer.shapeCoverage(0.5f, 0.5f, 0.1f, false), 0.5f), "soft edge is half at the threshold");
        float mid = SdfRenderer.shapeCoverage(0.55f, 0.5f, 0.1f, false);
        check(mid > 0.5f && mid < 1f, "soft edge is partial inside the band (" + mid + ")");
        check(SdfRenderer.shapeCoverage(0.61f, 0.5f, 0.1f, false) == 1f, "soft edge is full past the band");
        check(SdfRenderer.shapeCoverage(0.39f, 0.5f, 0.1f, false) == 0f, "soft edge is empty before the band");
        float wide = SdfRenderer.shapeCoverage(0.55f, 0.5f, 0.3f, false);
        check(wide < mid, "wider softness gives a gentler edge");

        // Animation progress clipping.
        check(SdfRenderer.animationCoverage(0f, 0f, 0f, false) == 0f, "progress 0 reveals nothing");
        check(SdfRenderer.animationCoverage(0f, 0f, 0.1f, false) == 0f, "progress 0 reveals nothing (soft)");
        check(SdfRenderer.animationCoverage(1f, 1f, 0f, false) == 1f, "progress 1 reveals everything");
        check(SdfRenderer.animationCoverage(1f, 1f, 0.1f, true) == 1f, "progress 1 reveals everything (inverted, soft)");
        check(SdfRenderer.animationCoverage(0.3f, 0.5f, 0f, false) == 1f, "value below progress is revealed");
        check(SdfRenderer.animationCoverage(0.7f, 0.5f, 0f, false) == 0f, "value above progress is hidden");
        check(SdfRenderer.animationCoverage(0.7f, 0.5f, 0f, true) == 1f, "inverted: value above progress is revealed");
        check(SdfRenderer.animationCoverage(0.3f, 0.5f, 0f, true) == 0f, "inverted: value below progress is hidden");
        check(SdfRenderer.animationCoverage(0.5f, -1f, 0f, false) == 0f, "progress below 0 is clipped");
        check(SdfRenderer.animationCoverage(0.5f, 2f, 0f, false) == 1f, "progress above 1 is clipped");

        // Channel selection through coverage(): shape in each channel, animation in each other channel.
        int[] values = { 230, 30, 200, 60 };
        int pixel = px(values[0], values[1], values[2], values[3]);
        for (int shape = 0; shape < 4; shape++)
        {
            Options o = new Options();
            o.shapeChannel = shape;
            o.animationChannel = SdfRenderer.CHANNEL_NONE;
            o.softness = 0f;
            boolean inside = values[shape] / 255f >= 0.5f;
            check((SdfRenderer.coverage(pixel, o) == 1f) == inside, "shape channel " + SdfRenderer.SHAPE_CHANNELS[shape] + " decides the shape");
            o.invertShape = true;
            check((SdfRenderer.coverage(pixel, o) == 1f) != inside, "invert shape flips " + SdfRenderer.SHAPE_CHANNELS[shape]);
        }
        // Shape always inside (R = 230), animation channel varies.
        for (int anim = 0; anim < 4; anim++)
        {
            Options o = new Options();
            o.shapeChannel = SdfRenderer.CHANNEL_R;
            o.animationChannel = anim;
            o.softness = 0f;
            o.progress = 0.5f;
            boolean revealed = values[anim] / 255f <= 0.5f;
            if (anim == SdfRenderer.CHANNEL_R) revealed = false; // R=230 > 0.5 -> hidden
            check((SdfRenderer.coverage(pixel, o) == 1f) == revealed, "animation channel " + SdfRenderer.SHAPE_CHANNELS[anim] + " gates the reveal");
            o.progress = 0f;
            check(SdfRenderer.coverage(pixel, o) == 0f, "progress 0 hides everything with animation " + SdfRenderer.SHAPE_CHANNELS[anim]);
            o.progress = 1f;
            check(SdfRenderer.coverage(pixel, o) == 1f, "progress 1 shows the whole shape with animation " + SdfRenderer.SHAPE_CHANNELS[anim]);
        }
        Options none = new Options();
        none.animationChannel = SdfRenderer.CHANNEL_NONE;
        none.progress = 0f;
        none.softness = 0f;
        check(SdfRenderer.coverage(pixel, none) == 1f, "animation None ignores progress");

        // Render into a buffer: fill colour inside, background outside, opaque output.
        int w = 4, h = 2;
        int[] src = new int[w * h];
        for (int i = 0; i < src.length; i++) src[i] = i < 4 ? px(255, 0, 0, 255) : px(0, 0, 0, 255);
        int[] out = new int[w * h];
        Options o = new Options();
        o.animationChannel = SdfRenderer.CHANNEL_NONE;
        o.softness = 0f;
        o.fill = 0xFF40E0FF;
        SdfRenderer.render(src, w, h, o, out);
        check(out[0] == 0xFF40E0FF, "inside pixels get the fill colour");
        check(out[7] == SdfRenderer.background(3, 1, SdfRenderer.BACKGROUND_DARK), "outside pixels get the background");
        o.background = SdfRenderer.BACKGROUND_LIGHT;
        SdfRenderer.render(src, w, h, o, out);
        check(out[7] == SdfRenderer.background(3, 1, SdfRenderer.BACKGROUND_LIGHT), "light background");
        o.background = SdfRenderer.BACKGROUND_CHECKER;
        SdfRenderer.render(src, w, h, o, out);
        check(out[7] == SdfRenderer.background(3, 1, SdfRenderer.BACKGROUND_CHECKER), "checkerboard background");
        check(((out[0] >>> 24) & 0xFF) == 255, "output is opaque");
        // Partial alpha fill blends.
        o.background = SdfRenderer.BACKGROUND_DARK;
        o.fill = 0x80FFFFFF;
        SdfRenderer.render(src, w, h, o, out);
        int r = (out[0] >> 16) & 0xFF;
        check(r > 0x20 && r < 0xFF, "a translucent fill blends with the background");

        // ---- Edge softness range up to 1.50
        boolean finite = true, monotone = true;
        for (float soft : new float[] { 0f, 0.04f, 0.5f, 0.75f, 1f, 1.25f, 1.5f })
            for (float thr : new float[] { 0f, 0.1f, 0.5f, 0.9f, 1f })
            {
                float prev = -1f;
                for (int k = 0; k <= 100; k++)
                {
                    float v = k / 100f;
                    float c = SdfRenderer.shapeCoverage(v, thr, soft, false);
                    if (Float.isNaN(c) || Float.isInfinite(c) || c < 0f || c > 1f) finite = false;
                    if (c < prev - 1e-6f) monotone = false;
                    prev = c;
                    float a = SdfRenderer.animationCoverage(v, 0.5f, soft, false);
                    if (Float.isNaN(a) || a < 0f || a > 1f) finite = false;
                }
            }
        check(finite, "softness 0.00-1.50 gives finite coverage in 0..1 for thresholds 0..1");
        check(monotone, "coverage rises smoothly with the shape value across softness 0.00-1.50");
        float softWide = SdfRenderer.shapeCoverage(0.2f, 0.5f, 1.5f, false);
        check(softWide > 0f && softWide < 0.5f, "softness 1.50 gives a very wide, gradual edge (" + softWide + ")");
        check(SdfRenderer.shapeCoverage(0.2f, 0.5f, 0.04f, false) == 0f, "...while 0.04 leaves 0.2 outside");
        check(SdfRenderer.shapeCoverage(0f, 0f, 1.5f, false) > 0f && SdfRenderer.shapeCoverage(0f, 0f, 1.5f, false) <= 1f,
            "threshold 0 with softness 1.50 is fine (band starts below 0)");
        check(SdfRenderer.shapeCoverage(1f, 1f, 1.5f, false) > 0f, "threshold 1 with softness 1.50 is fine (band ends above 1)");

        // ---- High-resolution rendering: 32x32 SDF circle rendered at 256x256
        int n = 32, big = 256;
        int[] circle = new int[n * n];
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++)
            {
                double d = Math.sqrt((x - 15.5) * (x - 15.5) + (y - 15.5) * (y - 15.5));
                int rv = (int) Math.round(Math.max(0, Math.min(1, 0.5 + (11 - d) / 8.0)) * 255);
                circle[y * n + x] = 0xFF000000 | (rv << 16);
            }
        Options ho = new Options();
        ho.animationChannel = SdfRenderer.CHANNEL_NONE;
        ho.softness = 0.02f;
        ho.fill = 0xFFFFFFFF;
        int[] low = new int[n * n];
        SdfRenderer.render(circle, n, n, ho, low);
        // Old way: render at source resolution, then nearest-neighbour upscale.
        int[] stairs = new int[big * big];
        for (int y = 0; y < big; y++)
            for (int x = 0; x < big; x++)
                stairs[y * big + x] = low[(y * n / big) * n + (x * n / big)];
        int[] hi = new int[big * big];
        SdfRenderer.ScaledSampler sampler = new SdfRenderer.ScaledSampler(n, n, big, big);
        SdfRenderer.renderScaled(circle, sampler, ho, hi);
        int stairsSteps = longestEdgePlateau(stairs, big), hiSteps = longestEdgePlateau(hi, big);
        check(hiSteps < stairsSteps, "32x32 circle at 256x256 has smooth edges (" + hiSteps + " edge plateau rows) instead of texel stairs (" + stairsSteps + ")");
        int partial = 0;
        for (int v : hi) { int rr = (v >> 16) & 0xFF; if (rr > 0x30 && rr < 0xF0) partial++; }
        check(partial > 0, "the high-res edge is anti-aliased (" + partial + " partial pixels)");
        check(hi[(big / 2) * big + big / 2] == 0xFFFFFFFF && hi[0] == SdfRenderer.background(0, 0, SdfRenderer.BACKGROUND_DARK),
            "high-res render keeps inside filled and outside background");
        // Same size as the source: matches the source-resolution render closely.
        int[] same = new int[n * n];
        SdfRenderer.renderScaled(circle, new SdfRenderer.ScaledSampler(n, n, n, n), ho, same);
        check(java.util.Arrays.equals(same, low), "rendering at source size matches the source-resolution render");

        // ---- Seam-safe animation sampling: animation channel jumps 1 -> 0 between columns 15 and 16.
        int[] seam = new int[n * n];
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++)
                seam[y * n + x] = 0xFF000000 | (255 << 16) | ((x < 16 ? 255 : 0) << 8);
        Options so = new Options();
        so.animationChannel = SdfRenderer.CHANNEL_G;
        so.softness = 0f;
        so.progress = 0.5f;
        so.fill = 0xFFFFFFFF;
        int[] seamOut = new int[big * big];
        SdfRenderer.ScaledSampler seamSampler = new SdfRenderer.ScaledSampler(n, n, big, big);
        SdfRenderer.renderScaled(seam, seamSampler, so, seamOut);
        int bg = SdfRenderer.background(0, 0, SdfRenderer.BACKGROUND_DARK);
        int partialSeam = 0, wrongSide = 0;
        for (int y = 0; y < big; y++)
            for (int x = 0; x < big; x++)
            {
                int v = seamOut[y * big + x];
                if (v != bg && v != 0xFFFFFFFF) partialSeam++;
                // Left half (anim 1) hidden at progress 0.5, right half (anim 0) revealed.
                boolean left = (x + 0.5) * n / (double) big - 0.5 < 15.5;
                if (left ? v != bg : v != 0xFFFFFFFF) wrongSide++;
            }
        check(partialSeam == 0, "no partial seam line across the 1 -> 0 jump of the animation channel (" + partialSeam + " partial pixels)");
        check(wrongSide == 0, "the reveal follows the animation channel on each side of the seam (" + wrongSide + " wrong pixels)");
        // Smooth (no jump) animation gradient is still interpolated: a ramp gives a soft reveal front.
        int[] ramp = new int[n * n];
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++)
                ramp[y * n + x] = 0xFF000000 | (255 << 16) | ((int) Math.round(x * 255.0 / (n - 1)) << 8);
        Options ro = new Options();
        ro.animationChannel = SdfRenderer.CHANNEL_G;
        ro.softness = 0.1f;
        ro.progress = 0.5f;
        int[] rampOut = new int[big * big];
        SdfRenderer.renderScaled(ramp, new SdfRenderer.ScaledSampler(n, n, big, big), ro, rampOut);
        int rampPartial = 0;
        for (int v : rampOut) { int rr = (v >> 16) & 0xFF; if (rr > 0x30 && rr < 0xF0) rampPartial++; }
        check(rampPartial > 0, "a smooth animation gradient still gets a soft reveal front");

        System.out.println(failures == 0 ? "SDF RENDERER TEST PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    /** Longest run of consecutive rows (upper-left quarter) whose shape edge starts at the same x: stairs repeat, smooth curves move. */
    static int longestEdgePlateau(int[] img, int n)
    {
        int best = 0, run = 0, prev = -2;
        for (int y = n / 4; y < n / 2; y++)
        {
            int edge = -1;
            for (int x = 0; x < n / 2; x++) { int r = (img[y * n + x] >> 16) & 0xFF; if (r >= 0x90) { edge = x; break; } }
            run = edge == prev ? run + 1 : 1;
            best = Math.max(best, run);
            prev = edge;
        }
        return best;
    }
}
