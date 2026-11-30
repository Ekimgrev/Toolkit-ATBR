package cwlib.io.audio;

import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.io.serializer.SerializationData;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import org.xiph.speex.Bits;
import org.xiph.speex.Encoder;
import org.xiph.speex.NbDecoder;
import org.xiph.speex.SpeexEncoder;

import java.io.ByteArrayOutputStream;
import java.io.StreamCorruptedException;
import java.util.Arrays;

/**
 * LittleBigPlanet VoIP recordings (VOIP_RECORDING, ".vop"): microphone / custom voice clips.
 * <p>
 * The resource payload is a byte array: a LEB128 (varint) length, then one packet per 20 ms:
 * a flags byte followed by one Speex <b>narrowband</b> frame (8 kHz, mono, 160 samples).
 * <ul>
 *   <li>flags &amp; 0x3F: the Speex NB submode, which fixes the frame size (submode 5 = 300 bits = 38 bytes);</li>
 *   <li>flags &amp; 0x80: "speech detected"; flags &amp; 0x40: unknown (seen on some game-recorded frames).</li>
 * </ul>
 * The game itself records at Speex quality 8 (submode 5, 15 kbit/s). Submodes 6 and 7 (quality 9 and
 * 10) are reported to crash the game, so the encoder never goes above quality 8: voice clips are
 * capped at 8 kHz telephone quality no matter what you import.
 * <p>
 * Format reversed by gibbed; notes and reference implementation: uhwot/voiptool (Rust).
 */
public final class VoipRecording
{
    public static final int SAMPLE_RATE = 8000;
    public static final int FRAME_SAMPLES = 160;
    public static final int MAX_QUALITY = 8;
    public static final int FLAG_SPEECH = 0x80;
    public static final int FLAG_UNKNOWN = 0x40;
    public static final int SUBMODE_MASK = 0x3F;
    /** Bits per frame for Speex NB submodes 0-8 (0 = silence, unused here). */
    private static final int[] SUBMODE_BITS = { 5, 43, 119, 160, 220, 300, 364, 492, 79 };

    private VoipRecording() { }

    /** Bytes in one Speex frame of a submode (1-8). */
    public static int frameBytes(int submode)
    {
        return (SUBMODE_BITS[Math.max(1, Math.min(8, submode))] + 7) >> 3;
    }

    /** Summary of a payload. */
    public record Info(int frames, int[] submodeCounts, int speechFrames, int unknownFlagFrames, int payloadBytes)
    {
        public double seconds() { return frames * (double) FRAME_SAMPLES / SAMPLE_RATE; }
    }

    /** Where the packets of a payload start, after its varint length; throws if the length is wrong. */
    private static int packetStart(byte[] payload)
    {
        long length = 0;
        int shift = 0, offset = 0;
        while (true)
        {
            if (offset >= payload.length || shift > 28) throw new IllegalArgumentException("Bad VoIP length prefix.");
            int b = payload[offset++] & 0xFF;
            length |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) break;
            shift += 7;
        }
        if (length != payload.length - offset)
            throw new IllegalArgumentException("VoIP length prefix says " + length + " bytes, but " +
                (payload.length - offset) + " follow: not a VoIP payload, or it's damaged.");
        return offset;
    }

    public static Info inspect(byte[] payload)
    {
        int offset = packetStart(payload), frames = 0, speech = 0, unknown = 0;
        int[] counts = new int[9];
        while (offset < payload.length)
        {
            int flags = payload[offset++] & 0xFF;
            int submode = Math.max(1, Math.min(8, flags & SUBMODE_MASK));
            counts[submode]++;
            if ((flags & FLAG_SPEECH) != 0) speech++;
            if ((flags & FLAG_UNKNOWN) != 0) unknown++;
            offset += frameBytes(submode);
            frames++;
        }
        if (offset != payload.length) throw new IllegalArgumentException("The last VoIP frame is cut short.");
        return new Info(frames, counts, speech, unknown, payload.length);
    }

    /** Decodes a payload to 8 kHz mono samples in [-1, 1]. */
    public static float[] decode(byte[] payload)
    {
        Info info = inspect(payload);
        NbDecoder decoder = new NbDecoder();
        decoder.nbinit();
        decoder.setPerceptualEnhancement(true);
        float[] out = new float[info.frames() * FRAME_SAMPLES];
        float[] frame = new float[FRAME_SAMPLES];
        int offset = packetStart(payload);
        for (int i = 0; i < info.frames(); i++)
        {
            int submode = payload[offset++] & SUBMODE_MASK;
            int size = frameBytes(submode);
            Bits bits = new Bits();
            bits.init();
            bits.read_from(payload, offset, size);
            offset += size;
            try { decoder.decode(bits, frame); }
            catch (StreamCorruptedException ex) { Arrays.fill(frame, 0); }
            for (int s = 0; s < FRAME_SAMPLES; s++)
                out[i * FRAME_SAMPLES + s] = Math.max(-1f, Math.min(1f, frame[s] / 32768f));
        }
        return out;
    }

    /**
     * Encodes 8 kHz mono samples in [-1, 1] the way the game records: constant bitrate,
     * one Speex NB frame per packet, speech flag set.
     *
     * @param quality    0-8 (8 = what the game uses; higher would crash it)
     * @param complexity 1-10 (encoder effort; doesn't change the format)
     */
    public static byte[] encode(float[] samples, int quality, int complexity)
    {
        if (quality < 0 || quality > MAX_QUALITY)
            throw new IllegalArgumentException("Quality must be 0-" + MAX_QUALITY + " (higher crashes the game).");
        SpeexEncoder speex = new SpeexEncoder();
        speex.init(0, quality, SAMPLE_RATE, 1);
        Encoder encoder = speex.getEncoder();
        encoder.setComplexity(Math.max(1, Math.min(10, complexity)));

        // The decoder's output lags the encoder's input by the encoder's lookahead (80 samples,
        // 10 ms): feed the input that much early so a decoded clip lines up with the audio it
        // came from (export -> replace -> export doesn't drift), keeping the same frame count.
        int delay = encoder.getLookAhead();
        int frames = (samples.length + FRAME_SAMPLES - 1) / FRAME_SAMPLES;
        ByteArrayOutputStream packets = new ByteArrayOutputStream();
        float[] frame = new float[FRAME_SAMPLES];
        for (int f = 0; f < frames; f++)
        {
            int start = f * FRAME_SAMPLES + delay;
            Arrays.fill(frame, 0);
            for (int s = 0; s < FRAME_SAMPLES && start + s < samples.length; s++)
                frame[s] = Math.max(-1f, Math.min(1f, samples[start + s])) * 32767f;
            Bits bits = new Bits();
            bits.init();
            encoder.encode(bits, frame);
            int submode = encoder.getMode();
            int size = frameBytes(submode);
            byte[] buffer = bits.getBuffer();
            if (bits.getBufferSize() > size)
                throw new IllegalStateException("Speex frame larger than submode " + submode + " allows.");
            byte[] packet = Arrays.copyOf(buffer, size);
            terminate(packet, SUBMODE_BITS[submode]);
            packets.write(FLAG_SPEECH | submode);
            packets.write(packet, 0, size);
        }
        return withLength(packets.toByteArray());
    }

    /**
     * Pads a frame's unused trailing bits the way libspeex's speex_bits_insert_terminator does
     * (a 0, then 1s to the byte boundary). Every frame the game recorded is padded like this
     * (25,178 frames in 72 clips: "0111" after submode 5's 300 bits, "0" after submode 8's 79);
     * JSpeex leaves zeros, and LBP3 crashed placing Magic Mouths whose clips had them (suspected cause).
     */
    static void terminate(byte[] frame, int frameBits)
    {
        for (int bit = frameBits; bit < frame.length * 8; bit++)
        {
            int mask = 0x80 >> (bit & 7);
            if (bit == frameBits) frame[bit >> 3] &= (byte) ~mask;
            else frame[bit >> 3] |= (byte) mask;
        }
    }

    /** True if every frame of a payload ends with the terminator padding the game writes. */
    public static boolean isTerminated(byte[] payload)
    {
        int offset = packetStart(payload);
        while (offset < payload.length)
        {
            int submode = Math.max(1, Math.min(8, payload[offset++] & SUBMODE_MASK));
            int size = frameBytes(submode), bits = SUBMODE_BITS[submode];
            for (int bit = bits; bit < size * 8; bit++)
            {
                int value = (payload[offset + (bit >> 3)] >> (7 - (bit & 7))) & 1;
                if (value != (bit == bits ? 0 : 1)) return false;
            }
            offset += size;
        }
        return true;
    }

    private static byte[] withLength(byte[] packets)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream(packets.length + 5);
        int length = packets.length;
        do
        {
            int b = length & 0x7F;
            length >>>= 7;
            out.write(length != 0 ? b | 0x80 : b);
        }
        while (length != 0);
        out.write(packets, 0, packets.length);
        return out.toByteArray();
    }

    /** True if the data is a full resource ("VOPb"/"VOPe" header) rather than a bare payload. */
    public static boolean isResource(byte[] data)
    {
        return data.length >= 4 && data[0] == 'V' && data[1] == 'O' && data[2] == 'P';
    }

    /** The payload of a .vop: unwraps a full resource, or returns a bare payload as-is. */
    public static byte[] payloadOf(byte[] data)
    {
        if (!isResource(data)) return data;
        SerializedResource resource = new SerializedResource(data);
        if (resource.getResourceType() != ResourceType.VOIP_RECORDING)
            throw new IllegalArgumentException("Not a VoIP recording: " + resource.getResourceType());
        return resource.getStream().getBuffer();
    }

    /**
     * Wraps a payload in a VOIP_RECORDING resource.
     *
     * @param like an existing VoIP resource to copy the revision and flags from, or null for
     *             {@code revision}/{@code compressionFlags}
     */
    public static byte[] toResource(byte[] payload, byte[] like, Revision revision, byte compressionFlags)
    {
        if (like != null && isResource(like))
            return new SerializedResource(like).compress(payload);
        return SerializedResource.compress(new SerializationData(payload, revision, compressionFlags,
            ResourceType.VOIP_RECORDING, SerializationType.BINARY, new ResourceDescriptor[0]));
    }
}
