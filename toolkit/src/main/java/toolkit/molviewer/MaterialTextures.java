package toolkit.molviewer;

import cwlib.enums.BoxType;
import cwlib.resources.RGfxMaterial;
import cwlib.resources.RTexture;
import cwlib.structs.gmat.MaterialBox;
import cwlib.structs.gmat.MaterialWire;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import cwlib.enums.BrdfPort;

/**
 * Finds the diffuse texture of each primitive's material and decodes it to ARGB pixels.
 * The colour path is traced backwards from the output box's diffuse port through every incoming
 * wire (multiply/add/blend/mix nodes), so a sample that fans out into several nodes is still found.
 * When several textures feed the colour, the one that looks most like a colour texture is shown:
 * near-white overlays ("dirt") and grey blend masks lose to a coloured diffuse.
 */
public class MaterialTextures
{
    public static class Texture
    {
        public final int width, height;
        public final int[] pixels;
        public final int channel;
        /** u' = m00*u + m01*v + ou ; v' = m10*u + m11*v + ov */
        public final float m00, m01, m10, m11, ou, ov;

        Texture(BufferedImage image, int channel, float[] transform)
        {
            this.width = image.getWidth();
            this.height = image.getHeight();
            this.pixels = image.getRGB(0, 0, this.width, this.height, null, 0, this.width);
            this.channel = channel;
            this.m00 = transform[0];
            this.m01 = transform[1];
            this.m10 = transform[2];
            this.m11 = transform[3];
            this.ou = transform[4];
            this.ov = transform[5];
        }
    }

    private final TextureSource source;
    private final HashMap<String, Texture> cache = new HashMap<>();
    private final HashSet<String> missing = new HashSet<>();
    public int found, notFound;
    /** Per part (same order as {@link #resolve}): what was textured and why not, for the side panel. */
    private final List<PartInfo> parts = new ArrayList<>();

    public MaterialTextures(TextureSource source)
    {
        this.source = source;
    }

    /** What happened when looking up one primitive's texture. */
    public static class PartInfo
    {
        public enum Status { TEXTURED, NO_MATERIAL, MATERIAL_MISSING, NO_TEXTURE_IN_MATERIAL, TEXTURE_MISSING }
        public final Status status;
        /** The material descriptor, or null. */
        public final String material;
        /** The chosen texture descriptor, when found. */
        public final String texture;
        PartInfo(Status status, String material, String texture)
        {
            this.status = status;
            this.material = material;
            this.texture = texture;
        }
    }

    public List<PartInfo> getPartInfos() { return this.parts; }

    /** Resolves every part up front so the paint loop never touches the disk. */
    public Texture[] resolve(MolModel model)
    {
        Texture[] textures = new Texture[model.parts.size()];
        this.found = 0;
        this.notFound = 0;
        this.parts.clear();
        for (int i = 0; i < textures.length; ++i)
        {
            ResourceDescriptor material = model.parts.get(i).material;
            PartInfo[] info = new PartInfo[1];
            textures[i] = this.get(material, info);
            this.parts.add(info[0]);
            if (textures[i] != null) this.found++;
            else this.notFound++;
        }
        return textures;
    }

    public Texture get(ResourceDescriptor material)
    {
        return this.get(material, new PartInfo[1]);
    }

    private final HashMap<String, PartInfo> infoCache = new HashMap<>();

    private Texture get(ResourceDescriptor material, PartInfo[] out)
    {
        if (material == null)
        {
            out[0] = new PartInfo(PartInfo.Status.NO_MATERIAL, null, null);
            return null;
        }
        if (this.source == null)
        {
            out[0] = new PartInfo(PartInfo.Status.MATERIAL_MISSING, material.toString(), null);
            return null;
        }
        String key = material.toString();
        PartInfo cached = this.infoCache.get(key);
        if (this.cache.containsKey(key))
        {
            out[0] = cached;
            return this.cache.get(key);
        }
        if (this.missing.contains(key) && cached != null)
        {
            out[0] = cached;
            return null;
        }
        PartInfo[] result = new PartInfo[1];
        Texture texture = null;
        try { texture = this.load(material, result); }
        catch (Throwable ignored) { }
        if (result[0] == null)
            result[0] = new PartInfo(texture != null ? PartInfo.Status.TEXTURED : PartInfo.Status.MATERIAL_MISSING,
                key, null);
        this.infoCache.put(key, result[0]);
        out[0] = result[0];
        if (texture == null) this.missing.add(key);
        else this.cache.put(key, texture);
        return texture;
    }

    private Texture load(ResourceDescriptor descriptor, PartInfo[] info) throws Exception
    {
        String name = descriptor.toString();
        byte[] data = this.source.extract(descriptor);
        if (data == null)
        {
            info[0] = new PartInfo(PartInfo.Status.MATERIAL_MISSING, name, null);
            return null;
        }
        RGfxMaterial gmat = new SerializedResource(data).loadResource(RGfxMaterial.class);
        if (gmat == null || gmat.boxes == null)
        {
            info[0] = new PartInfo(PartInfo.Status.MATERIAL_MISSING, name, null);
            return null;
        }

        // Walk BACKWARDS from the output box's diffuse port through every incoming wire, passing
        // multiply/add/blend/mix nodes, so fan-out (one sample feeding several nodes) is followed.
        // Textures that only act as a blend mask (port 2 of BLEND/MIX) are marked as masks.
        int output = gmat.getOutputBox();
        List<Integer> colour = new ArrayList<>(), masks = new ArrayList<>();
        if (output >= 0)
        {
            for (MaterialWire wire : gmat.wires)
                if (wire != null && wire.boxTo == output && (wire.portTo & 0xff) == BrdfPort.DIFFUSE)
                    collect(gmat, wire.boxFrom, false, colour, masks, new HashSet<>(), 0);
        }
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < gmat.boxes.size(); ++i)
            if (isSample(gmat, i)) all.add(i);

        // 1) The graph structure decides first: follow the "base colour" input of each node back
        // from the output's diffuse port (port 1 of MULTIPLY/ADD, the main inputs of BLEND/MIX),
        // which is where LBP materials put the diffuse texture; overlays like "dirt" sit on port 0.
        // This doesn't look at the pixels, so a user's replacement of any colour wins.
        MaterialBox chosen = null;
        BufferedImage image = null;
        if (output >= 0)
        {
            for (MaterialWire wire : gmat.wires)
            {
                if (wire == null || wire.boxTo != output || (wire.portTo & 0xff) != BrdfPort.DIFFUSE) continue;
                int primary = primarySample(gmat, wire.boxFrom, new HashSet<>(), 0);
                if (primary >= 0)
                {
                    BufferedImage decoded = decode(gmat, primary);
                    if (decoded != null) { chosen = gmat.boxes.get(primary); image = decoded; }
                }
                if (chosen != null) break;
            }
        }

        // 2) Otherwise the colour path first; if none of its textures can be decoded, the blend
        // masks, then any texture sample in the graph. Within a group keep the sample that looks
        // most like a colour texture; on a tie the earlier box wins.
        for (List<Integer> group : chosen != null ? List.<List<Integer>>of() : List.of(colour, masks, all))
        {
            float best = Float.NEGATIVE_INFINITY;
            for (int i : group)
            {
                BufferedImage decoded = decode(gmat, i);
                if (decoded == null) continue;
                float score = colourfulness(decoded);
                if (score > best + 0.02f)
                {
                    best = score;
                    chosen = gmat.boxes.get(i);
                    image = decoded;
                }
            }
            if (chosen != null) break;
        }
        if (chosen == null)
        {
            info[0] = new PartInfo(all.isEmpty() ? PartInfo.Status.NO_TEXTURE_IN_MATERIAL : PartInfo.Status.TEXTURE_MISSING,
                name, null);
            return null;
        }
        int[] params = chosen.getParameters();
        info[0] = new PartInfo(PartInfo.Status.TEXTURED, name, String.valueOf(gmat.textures[params[5]]));
        float[] transform;
        if (chosen.subType == 1)
            transform = new float[] {
                f(params[0]), f(params[3]), f(params[1]), f(params[6]), f(params[2]), f(params[7])
            };
        else
            transform = new float[] { f(params[0]), 0, 0, f(params[1]), f(params[2]), f(params[3]) };
        for (int i = 0; i < transform.length; ++i)
            if (!Float.isFinite(transform[i])) transform = new float[] { 1, 0, 0, 1, 0, 0 };
        if (transform[0] == 0 && transform[1] == 0 && transform[2] == 0 && transform[3] == 0)
            transform = new float[] { 1, 0, 0, 1, transform[4], transform[5] };
        return new Texture(image, Math.max(0, params[4]), transform);
    }

    private static float f(int bits) { return Float.intBitsToFloat(bits); }

    /** True for a texture-sample box whose texture index points at a texture of this material. */
    private static boolean isSample(RGfxMaterial gmat, int box)
    {
        MaterialBox b = gmat.boxes.get(box);
        if (b == null || b.type != BoxType.TEXTURE_SAMPLE || b.getParameters().length < 6) return false;
        int texture = b.getParameters()[5];
        return gmat.textures != null && texture >= 0 && texture < gmat.textures.length && gmat.textures[texture] != null;
    }

    /**
     * Walks backwards from a box, collecting texture samples that feed it. {@code mask} is true
     * when the path went through the blend-factor input (port 2) of a BLEND/MIX node.
     * A sample reachable both as colour and as mask counts as colour.
     */
    private static void collect(RGfxMaterial gmat, int box, boolean mask, List<Integer> colour,
                                List<Integer> masks, Set<Long> visited, int depth)
    {
        if (box < 0 || box >= gmat.boxes.size() || depth > 64) return;
        if (!visited.add(((long) box << 1) | (mask ? 1 : 0))) return;
        if (isSample(gmat, box))
        {
            if (!mask) { masks.remove((Integer) box); if (!colour.contains(box)) colour.add(box); }
            else if (!colour.contains(box) && !masks.contains(box)) masks.add(box);
            return;
        }
        for (MaterialWire wire : gmat.wires)
        {
            if (wire == null || wire.boxTo != box) continue;
            int type = gmat.boxes.get(box) == null ? -1 : gmat.boxes.get(box).type;
            boolean viaMask = mask || ((type == BoxType.BLEND || type == BoxType.MIX) && (wire.portTo & 0xff) == 2);
            collect(gmat, wire.boxFrom, viaMask, colour, masks, visited, depth + 1);
        }
    }

    /**
     * Follows the base-colour input backwards from a box and returns the texture-sample box it
     * reaches, or -1. MULTIPLY/ADD: port 1 (the colour being overlaid), then port 0.
     * BLEND/MIX: port 0, then port 1 (port 2 is the mask). Other nodes: any input, in port order.
     */
    private int primarySample(RGfxMaterial gmat, int box, Set<Integer> visited, int depth)
    {
        if (box < 0 || box >= gmat.boxes.size() || depth > 64 || !visited.add(box)) return -1;
        if (isSample(gmat, box)) return box;
        MaterialBox b = gmat.boxes.get(box);
        int type = b == null ? -1 : b.type;
        int[] order;
        if (type == BoxType.MULTIPLY || type == BoxType.ADD || type == BoxType.MULTIPLY_ADD) order = new int[] { 1, 0 };
        else if (type == BoxType.BLEND || type == BoxType.MIX) order = new int[] { 0, 1 };
        else order = new int[] { 0, 1, 2, 3 };
        for (int port : order)
        {
            for (MaterialWire wire : gmat.wires)
            {
                if (wire == null || wire.boxTo != box || (wire.portTo & 0xff) != port) continue;
                int found = primarySample(gmat, wire.boxFrom, visited, depth + 1);
                if (found >= 0 && decode(gmat, found) != null) return found;
            }
        }
        return -1;
    }

    private BufferedImage decode(RGfxMaterial gmat, int box)
    {
        try
        {
            int texture = gmat.boxes.get(box).getParameters()[5];
            byte[] data = this.source.extract(gmat.textures[texture]);
            if (data == null) return null;
            BufferedImage image = new RTexture(data).getImage();
            if (image != null && (image.getWidth() > 2048 || image.getHeight() > 2048))
                image = image.getSubimage(0, 0, Math.min(2048, image.getWidth()), Math.min(2048, image.getHeight()));
            return image;
        }
        catch (Throwable ex) { return null; }
    }

    /**
     * How much a texture looks like a colour (diffuse) texture: average per-pixel saturation,
     * lowered for very bright images (white overlays such as "dirt", which only darken the
     * colour they're multiplied with) and for very dark ones.
     */
    static float colourfulness(BufferedImage image)
    {
        int w = image.getWidth(), h = image.getHeight();
        int step = Math.max(1, (int) Math.sqrt((double) w * h / 4096));
        double sat = 0, lum = 0;
        int n = 0;
        for (int y = 0; y < h; y += step)
            for (int x = 0; x < w; x += step)
            {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xff, g = (rgb >> 8) & 0xff, b = rgb & 0xff;
                int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
                sat += max == 0 ? 0 : (max - min) / (double) max;
                lum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
                n++;
            }
        if (n == 0) return 0;
        sat /= n;
        lum /= n;
        double score = sat + 0.35 * lum - 0.35 * Math.max(0, lum - 0.85) * 4;
        return (float) score;
    }
}
