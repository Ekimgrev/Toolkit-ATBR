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

        System.out.println(failures == 0 ? "SDF RENDERER TEST PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
