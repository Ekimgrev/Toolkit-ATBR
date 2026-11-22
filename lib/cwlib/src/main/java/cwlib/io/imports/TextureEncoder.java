package cwlib.io.imports;

import cwlib.enums.CellGcmEnumForGtf;
import cwlib.io.serializer.SerializationData;
import cwlib.structs.texture.CellGcmTexture;
import cwlib.types.SerializedResource;
import gr.zdimensions.jsquish.Squish;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

/**
 * Turns an image into a game texture ("GTF ") laid out the way retail textures are: DXT1
 * (or DXT5 when the image has transparency), a full mip chain down to 1x1 made with a box
 * filter, blocks linear, the chain padded to 128 bytes. The PS4 build keeps the PS3 layout and
 * marks its textures with flag bit 1, so the same encoder serves both platforms.
 */
public final class TextureEncoder
{
    /** Flag bit set on every texture under gamedata_orbis/ (re-exported for the PS4). */
    public static final int FLAG_PS4 = 0x2;
    /** Largest side written; bigger images are scaled down. */
    public static final int DEFAULT_MAX_SIZE = 1024;

    private TextureEncoder() { }

    /** Result of encoding: the texture resource and what it holds. */
    public record EncodedTexture(byte[] data, int width, int height, int mips,
                                 CellGcmEnumForGtf format, int flags) { }

    public static EncodedTexture encode(BufferedImage image, int flags, int maxSize)
    {
        return encode(image, flags, maxSize, false);
    }

    /** @param forceDXT5 Write DXT5 even for an opaque image (retail stickers are all DXT5). */
    public static EncodedTexture encode(BufferedImage image, int flags, int maxSize, boolean forceDXT5)
    {
        int width = floorPowerOfTwo(Math.min(image.getWidth(), maxSize));
        int height = floorPowerOfTwo(Math.min(image.getHeight(), maxSize));

        float[] level = toLinearRGBA(image, width, height);
        boolean alpha = forceDXT5;
        for (int i = 3; i < level.length; i += 4)
            if (level[i] < 254.5f) { alpha = true; break; }
        Squish.CompressionType type = alpha ? Squish.CompressionType.DXT5 : Squish.CompressionType.DXT1;
        CellGcmEnumForGtf format = alpha ? CellGcmEnumForGtf.DXT5 : CellGcmEnumForGtf.DXT1;

        ByteArrayOutputStream chain = new ByteArrayOutputStream();
        int w = width, h = height, mips = 0;
        while (true)
        {
            chain.writeBytes(Squish.compressImage(toBytes(level), w, h, null, type));
            mips++;
            if (w == 1 && h == 1) break;
            int nw = Math.max(1, w / 2), nh = Math.max(1, h / 2);
            level = downsample(level, w, h, nw, nh);
            w = nw;
            h = nh;
        }
        int padded = (chain.size() + 127) & ~127;
        chain.writeBytes(new byte[padded - chain.size()]);

        CellGcmTexture info = new CellGcmTexture(format, (short) width, (short) height,
            (byte) mips, false);
        info.setFlags(flags);
        byte[] data = SerializedResource.compress(new SerializationData(chain.toByteArray(), info));
        return new EncodedTexture(data, width, height, mips, format, flags);
    }

    private static int floorPowerOfTwo(int value)
    {
        return Integer.highestOneBit(Math.max(1, value));
    }

    /** Scales the image to width x height with a box filter, as RGBA floats. */
    private static float[] toLinearRGBA(BufferedImage image, int width, int height)
    {
        int sw = image.getWidth(), sh = image.getHeight();
        int[] argb = image.getRGB(0, 0, sw, sh, null, 0, sw);
        float[] source = new float[sw * sh * 4];
        for (int i = 0; i < argb.length; ++i)
        {
            source[i * 4] = (argb[i] >> 16) & 0xFF;
            source[i * 4 + 1] = (argb[i] >> 8) & 0xFF;
            source[i * 4 + 2] = argb[i] & 0xFF;
            source[i * 4 + 3] = (argb[i] >>> 24) & 0xFF;
        }
        if (sw == width && sh == height) return source;
        return downsample(source, sw, sh, width, height);
    }

    /** Box filter from sw x sh down to dw x dh (each destination texel averages its area). */
    private static float[] downsample(float[] source, int sw, int sh, int dw, int dh)
    {
        float[] out = new float[dw * dh * 4];
        for (int y = 0; y < dh; ++y)
        {
            int y0 = y * sh / dh, y1 = Math.max(y0 + 1, (y + 1) * sh / dh);
            for (int x = 0; x < dw; ++x)
            {
                int x0 = x * sw / dw, x1 = Math.max(x0 + 1, (x + 1) * sw / dw);
                float r = 0, g = 0, b = 0, a = 0;
                for (int sy = y0; sy < y1; ++sy)
                    for (int sx = x0; sx < x1; ++sx)
                    {
                        int i = (sy * sw + sx) * 4;
                        r += source[i];
                        g += source[i + 1];
                        b += source[i + 2];
                        a += source[i + 3];
                    }
                float n = (x1 - x0) * (y1 - y0);
                int o = (y * dw + x) * 4;
                out[o] = r / n;
                out[o + 1] = g / n;
                out[o + 2] = b / n;
                out[o + 3] = a / n;
            }
        }
        return out;
    }

    private static byte[] toBytes(float[] rgba)
    {
        byte[] out = new byte[rgba.length];
        for (int i = 0; i < rgba.length; ++i)
            out[i] = (byte) Math.max(0, Math.min(255, Math.round(rgba[i])));
        return out;
    }
}
