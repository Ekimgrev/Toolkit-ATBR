package toolkit.musicengine;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * A decoded instrument sample (.smp). LBP's .smp files are plain RIFF WAVE files (16-bit mono PCM at 48 or
 * 44.1 kHz) with an optional {@code smpl} chunk holding the loop. Decoded to mono floats in -1..1.
 */
public final class SampleData
{
    public final float[] pcm;
    public final int rate;
    /** Loop start (inclusive) and end (exclusive) in frames, or -1 when the sample doesn't loop. */
    public final int loopStart, loopEnd;

    public SampleData(float[] pcm, int rate, int loopStart, int loopEnd)
    {
        this.pcm = pcm;
        this.rate = rate;
        boolean ok = loopStart >= 0 && loopEnd <= pcm.length && loopEnd - loopStart >= 4;
        this.loopStart = ok ? loopStart : -1;
        this.loopEnd = ok ? loopEnd : -1;
    }

    public boolean loops() { return this.loopStart >= 0; }

    public double seconds() { return this.pcm.length / (double) this.rate; }

    /** Decodes a RIFF WAVE (PCM 8/16/24/32-bit or 32-bit float, any channel count, mixed to mono). */
    public static SampleData decode(byte[] data) throws IOException
    {
        if (data == null || data.length < 12 || data[0] != 'R' || data[1] != 'I' || data[2] != 'F' || data[3] != 'F'
            || data[8] != 'W' || data[9] != 'A' || data[10] != 'V' || data[11] != 'E')
            throw new IOException("not a RIFF WAVE sample");
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int format = -1, channels = 1, rate = 48000, bits = 16;
        int dataOffset = -1, dataSize = 0;
        int loopStart = -1, loopEnd = -1;
        int i = 12;
        while (i + 8 <= data.length)
        {
            String id = new String(data, i, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int size = b.getInt(i + 4);
            int body = i + 8;
            if (size < 0 || body + size > data.length) size = Math.max(0, data.length - body);
            switch (id)
            {
                case "fmt " ->
                {
                    format = b.getShort(body) & 0xffff;
                    channels = Math.max(1, b.getShort(body + 2) & 0xffff);
                    rate = b.getInt(body + 4);
                    bits = b.getShort(body + 14) & 0xffff;
                    if (format == 0xfffe && size >= 26) format = b.getShort(body + 24) & 0xffff; // WAVE_FORMAT_EXTENSIBLE
                }
                case "data" -> { dataOffset = body; dataSize = size; }
                case "smpl" ->
                {
                    if (size >= 52 && b.getInt(body + 28) > 0)
                    {
                        loopStart = b.getInt(body + 44);
                        loopEnd = b.getInt(body + 48) + 1; // the smpl end is inclusive
                    }
                }
                default -> { }
            }
            i = body + size + (size & 1);
        }
        if (dataOffset < 0) throw new IOException("sample has no data chunk");
        if (format != 1 && format != 3) throw new IOException("unsupported sample format " + format);
        int bytes = bits / 8;
        if (bytes < 1 || (format == 3 && bits != 32)) throw new IOException("unsupported sample size " + bits + " bits");
        int frames = dataSize / (bytes * channels);
        float[] pcm = new float[frames];
        for (int f = 0; f < frames; f++)
        {
            float sum = 0;
            for (int c = 0; c < channels; c++)
            {
                int o = dataOffset + (f * channels + c) * bytes;
                float v;
                if (format == 3) v = b.getFloat(o);
                else v = switch (bytes)
                {
                    case 1 -> ((data[o] & 0xff) - 128) / 128f;
                    case 2 -> b.getShort(o) / 32768f;
                    case 3 -> (((data[o] & 0xff) | ((data[o + 1] & 0xff) << 8) | (data[o + 2] << 16))) / 8388608f;
                    default -> b.getInt(o) / 2147483648f;
                };
                sum += v;
            }
            pcm[f] = sum / channels;
        }
        if (rate <= 0) rate = 48000;
        return new SampleData(pcm, rate, loopStart, Math.min(loopEnd, frames));
    }
}
