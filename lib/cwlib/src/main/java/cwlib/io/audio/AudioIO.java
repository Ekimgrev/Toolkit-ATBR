package cwlib.io.audio;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal audio input/output for VoIP clips: reads PCM / float WAV of any rate and channel
 * count (other formats through ffmpeg, if it's installed), mixes to mono, and resamples.
 */
public final class AudioIO
{
    private AudioIO() { }

    /** Mono samples in [-1, 1] and their rate. */
    public record Clip(float[] samples, int sampleRate) { }

    /** Reads a WAV, or anything ffmpeg can read when it's on the PATH. */
    public static Clip read(File file) throws IOException
    {
        byte[] data = Files.readAllBytes(file.toPath());
        if (data.length >= 12 && new String(data, 0, 4, "US-ASCII").equals("RIFF")
            && new String(data, 8, 4, "US-ASCII").equals("WAVE"))
            return readWav(data);
        return readWithFfmpeg(file);
    }

    public static Clip readWav(byte[] data) throws IOException
    {
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        buffer.position(12);
        int format = -1, channels = 0, rate = 0, bits = 0;
        while (buffer.remaining() >= 8)
        {
            String id = new String(data, buffer.position(), 4, "US-ASCII");
            buffer.position(buffer.position() + 4);
            int size = buffer.getInt();
            int start = buffer.position();
            if (size < 0 || start + (long) size > data.length) size = data.length - start;
            if (id.equals("fmt "))
            {
                format = buffer.getShort() & 0xFFFF;
                channels = buffer.getShort() & 0xFFFF;
                rate = buffer.getInt();
                buffer.getInt();
                buffer.getShort();
                bits = buffer.getShort() & 0xFFFF;
                if (format == 0xFFFE && size >= 40) // WAVE_FORMAT_EXTENSIBLE: real format in the sub-format GUID
                    format = buffer.getShort(start + 24) & 0xFFFF;
            }
            else if (id.equals("data"))
            {
                if (format < 0) throw new IOException("WAV has no fmt chunk before its data.");
                return new Clip(toMono(data, start, size, format, channels, bits), rate);
            }
            buffer.position(start + size + (size & 1));
        }
        throw new IOException("WAV has no data chunk.");
    }

    private static float[] toMono(byte[] data, int start, int size, int format, int channels, int bits)
        throws IOException
    {
        if (channels < 1) throw new IOException("WAV has no channels.");
        int bytes = bits / 8;
        if (!(format == 1 && (bits == 8 || bits == 16 || bits == 24 || bits == 32)) && !(format == 3 && (bits == 32 || bits == 64)))
            throw new IOException("Unsupported WAV encoding (format " + format + ", " + bits + " bits); " +
                "use 8/16/24/32-bit PCM or 32/64-bit float.");
        int frames = size / (bytes * channels);
        float[] out = new float[frames];
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        for (int f = 0; f < frames; f++)
        {
            float sum = 0;
            for (int c = 0; c < channels; c++)
            {
                int p = start + (f * channels + c) * bytes;
                float v;
                if (format == 3) v = bits == 32 ? buffer.getFloat(p) : (float) buffer.getDouble(p);
                else if (bits == 8) v = ((data[p] & 0xFF) - 128) / 128f;
                else if (bits == 16) v = buffer.getShort(p) / 32768f;
                else if (bits == 24) v = ((data[p] & 0xFF) | ((data[p + 1] & 0xFF) << 8) | (data[p + 2] << 16)) / 8388608f;
                else v = buffer.getInt(p) / 2147483648f;
                sum += v;
            }
            out[f] = sum / channels;
        }
        return out;
    }

    private static Clip readWithFfmpeg(File file) throws IOException
    {
        List<String> command = new ArrayList<>(List.of("ffmpeg", "-v", "error", "-i", file.getAbsolutePath(),
            "-ac", "1", "-ar", String.valueOf(VoipRecording.SAMPLE_RATE), "-f", "wav", "-acodec", "pcm_f32le", "-"));
        Process process;
        try { process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start(); }
        catch (IOException ex)
        {
            throw new IOException(file.getName() + " isn't a WAV, and ffmpeg isn't installed to convert it. " +
                "Convert it to WAV first.");
        }
        byte[] wav;
        try (InputStream in = process.getInputStream()) { wav = in.readAllBytes(); }
        try
        {
            if (process.waitFor() != 0 || wav.length < 44) throw new IOException("ffmpeg couldn't read " + file.getName());
        }
        catch (InterruptedException ex) { throw new IOException(ex); }
        return readWav(wav);
    }

    /**
     * Resamples with a windowed-sinc low-pass at the lower Nyquist, so downsampling to 8 kHz
     * doesn't alias.
     */
    public static float[] resample(float[] in, int from, int to)
    {
        if (from == to || in.length == 0) return in.clone();
        double ratio = (double) to / from;
        double cutoff = Math.min(1.0, ratio) * 0.95; // relative to the input Nyquist
        int halfWidth = (int) Math.ceil(16 / Math.min(1.0, ratio));
        int length = (int) Math.round(in.length * ratio);
        float[] out = new float[length];
        for (int i = 0; i < length; i++)
        {
            double center = i / ratio;
            int first = (int) Math.floor(center) - halfWidth, last = (int) Math.ceil(center) + halfWidth;
            double sum = 0, weights = 0;
            for (int j = Math.max(0, first); j <= Math.min(in.length - 1, last); j++)
            {
                double x = j - center;
                double sinc = x == 0 ? 1 : Math.sin(Math.PI * cutoff * x) / (Math.PI * cutoff * x);
                double window = 0.5 + 0.5 * Math.cos(Math.PI * x / (halfWidth + 1));
                double w = sinc * window;
                sum += in[j] * w;
                weights += w;
            }
            out[i] = (float) (weights == 0 ? 0 : sum / weights);
        }
        return out;
    }

    /** Scales so the loudest sample hits {@code peak} (only ever turns quiet clips up, and loud ones down). */
    public static float[] normalize(float[] samples, float peak)
    {
        float max = 0;
        for (float s : samples) max = Math.max(max, Math.abs(s));
        if (max < 1e-6f) return samples.clone();
        float[] out = new float[samples.length];
        for (int i = 0; i < samples.length; i++) out[i] = samples[i] * (peak / max);
        return out;
    }

    /** Writes 16-bit PCM mono WAV. */
    public static byte[] writeWav(float[] samples, int rate)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream(44 + samples.length * 2);
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        int dataSize = samples.length * 2;
        header.put("RIFF".getBytes()).putInt(36 + dataSize).put("WAVE".getBytes())
            .put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
            .putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16)
            .put("data".getBytes()).putInt(dataSize);
        out.writeBytes(header.array());
        ByteBuffer body = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN);
        for (float s : samples) body.putShort((short) Math.round(Math.max(-1f, Math.min(1f, s)) * 32767f));
        out.writeBytes(body.array());
        return out.toByteArray();
    }
}
