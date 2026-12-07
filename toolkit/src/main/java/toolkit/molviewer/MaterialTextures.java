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
import java.util.HashSet;

/**
 * Finds the diffuse texture of each primitive's material (the texture sample wired into the
 * output box's colour port, like the glTF exporter does) and decodes it to ARGB pixels.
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

    public MaterialTextures(TextureSource source)
    {
        this.source = source;
    }

    /** Resolves every part up front so the paint loop never touches the disk. */
    public Texture[] resolve(MolModel model)
    {
        Texture[] textures = new Texture[model.parts.size()];
        this.found = 0;
        this.notFound = 0;
        for (int i = 0; i < textures.length; ++i)
        {
            ResourceDescriptor material = model.parts.get(i).material;
            textures[i] = this.get(material);
            if (textures[i] != null) this.found++;
            else this.notFound++;
        }
        return textures;
    }

    public Texture get(ResourceDescriptor material)
    {
        if (material == null || this.source == null) return null;
        String key = material.toString();
        if (this.cache.containsKey(key)) return this.cache.get(key);
        if (this.missing.contains(key)) return null;
        Texture texture = null;
        try { texture = this.load(material); }
        catch (Throwable ignored) { }
        if (texture == null) this.missing.add(key);
        else this.cache.put(key, texture);
        return texture;
    }

    private Texture load(ResourceDescriptor descriptor) throws Exception
    {
        byte[] data = this.source.extract(descriptor);
        if (data == null) return null;
        RGfxMaterial gmat = new SerializedResource(data).loadResource(RGfxMaterial.class);
        if (gmat == null || gmat.boxes == null) return null;

        int output = gmat.getOutputBox();
        MaterialBox chosen = null;
        MaterialBox fallback = null;
        for (int i = 0; i < gmat.boxes.size(); ++i)
        {
            MaterialBox box = gmat.boxes.get(i);
            if (box == null || box.type != BoxType.TEXTURE_SAMPLE) continue;
            int texture = box.getParameters()[5];
            if (texture < 0 || texture >= gmat.textures.length || gmat.textures[texture] == null) continue;
            if (fallback == null) fallback = box;
            if (output >= 0 && portIntoOutput(gmat, i, output) == 0)
            {
                chosen = box;
                break;
            }
        }
        if (chosen == null) chosen = fallback;
        if (chosen == null) return null;

        int[] params = chosen.getParameters();
        byte[] textureData = this.source.extract(gmat.textures[params[5]]);
        if (textureData == null) return null;
        BufferedImage image = new RTexture(textureData).getImage();
        if (image == null) return null;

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

    /** Follows the wires from a box to the output box; returns the output port, or -1. */
    private static int portIntoOutput(RGfxMaterial gmat, int box, int output)
    {
        MaterialWire wire = gmat.findWireFrom(box);
        for (int guard = 0; wire != null && guard < 64; ++guard)
        {
            if (wire.boxTo == output) return wire.portTo;
            wire = gmat.findWireFrom(wire.boxTo);
        }
        return -1;
    }
}
