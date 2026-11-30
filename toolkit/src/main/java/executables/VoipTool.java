package executables;

import cwlib.enums.ResourceType;
import cwlib.io.audio.AudioIO;
import cwlib.io.audio.VoipRecording;
import cwlib.io.audio.VoipReplace;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.types.SerializedResource;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * VoIP recording (.vop) tool: inspect, decode to WAV, encode from WAV (or anything ffmpeg reads),
 * and replace a VoIP recording inside a Toolkit .mod. See VOIP.md.
 */
public class VoipTool
{
    private static final String USAGE = String.join("\n",
        "usage:",
        "  VoipTool info    <clip.vop>",
        "  VoipTool decode  <clip.vop> <out.wav>",
        "  VoipTool export  <clip.vop> <out.wav>  |  export <in.mod> [vop row] <out.wav>   (decode a clip to WAV)",
        "  VoipTool encode  <in.wav|audio> <out.vop> [options]",
        "  VoipTool wrap    <bare.vop> <out.vop>    bare payload -> VOPb resource (no re-encoding)",
        "  VoipTool unwrap  <clip.vop> <out.vop>    VOPb resource -> bare payload",
        "  VoipTool replace <in.mod> <vop row: path, g<guid> or sha1; optional if only one> <in.wav|audio> -o <out.mod> [options]",
        "                   re-encodes in the original clip's format (container, revision, flags, Speex quality)",
        "                   and repoints what speaks it (Magic Mouth plans, levels): hash and DialogueLengthMs",
        "options:",
        "  --quality 0-8      Speex quality (default: replace keeps the original clip's, else 8,",
        "                     what the game records; >8 crashes the game)",
        "  --complexity 1-10  encoder effort (default 10)",
        "  --gain <dB>        volume change before encoding (default 0)",
        "  --normalize        scale the clip so its peak is -1 dBFS",
        "  --format raw|resource  output a bare payload or a full VOPb resource",
        "                     (default: same as --like, else resource; replace always uses the original's)",
        "  --like <clip.vop>  copy the revision/flags (and raw/resource format) from an existing clip",
        "  --match-length     pad with silence / trim to the --like clip's length, so the output is",
        "                     exactly the same size (frames are fixed-size); for in-place swaps",
        "  --revision <hex>   resource revision when there's no --like (default 0x21803f9 = LBP3)",
        "  --branch <hex>     branch ID/revision as 0xIIIIRRRR (default 0)",
        "input .vop files may be full resources (VOPb...) or bare payloads (varint length + frames).");

    private static int quality = -1, complexity = 10;
    private static float gainDb = 0;
    private static boolean normalize, matchLength;
    private static String format;
    private static File like;
    private static int revision = 0x21803f9, branch = 0;
    private static File output;

    public static void main(String[] args) throws Exception
    {
        List<String> positional = new ArrayList<>();
        try
        {
            for (int i = 0; i < args.length; i++)
            {
                String arg = args[i];
                switch (arg)
                {
                    case "--quality" -> quality = Integer.parseInt(args[++i]);
                    case "--complexity" -> complexity = Integer.parseInt(args[++i]);
                    case "--gain" -> gainDb = Float.parseFloat(args[++i]);
                    case "--normalize" -> normalize = true;
                    case "--match-length" -> matchLength = true;
                    case "--format" -> format = args[++i].toLowerCase();
                    case "--like" -> like = new File(args[++i]);
                    case "--revision" -> revision = (int) Long.decode(args[++i]).longValue();
                    case "--branch" -> branch = (int) Long.decode(args[++i]).longValue();
                    case "-o" -> output = new File(args[++i]);
                    default ->
                    {
                        if (arg.startsWith("--")) throw new IllegalArgumentException("unknown option " + arg);
                        positional.add(arg);
                    }
                }
            }
            if (format != null && !format.equals("raw") && !format.equals("resource"))
                throw new IllegalArgumentException("--format must be raw or resource");
            if (positional.isEmpty()) throw new IllegalArgumentException((String) null);
            String command = positional.remove(0);
            switch (command)
            {
                case "info" -> { need(positional, 1); info(new File(positional.get(0))); }
                case "decode" -> { need(positional, 2); decode(new File(positional.get(0)), new File(positional.get(1))); }
                case "export" -> export(positional);
                case "encode" -> { need(positional, 2); encode(new File(positional.get(0)), new File(positional.get(1))); }
                case "replace" -> replace(positional);
                case "wrap", "unwrap" ->
                {
                    need(positional, 2);
                    byte[] data = Files.readAllBytes(new File(positional.get(0)).toPath());
                    byte[] payload = VoipRecording.payloadOf(data);
                    VoipRecording.inspect(payload);
                    byte[] result = command.equals("unwrap") ? payload : VoipRecording.toResource(payload,
                        like == null ? null : Files.readAllBytes(like.toPath()),
                        new Revision(revision, branch >>> 16, branch & 0xffff), (byte) 7);
                    Files.write(new File(positional.get(1)).toPath(), result);
                    System.out.println("Wrote " + positional.get(1) + " (" + result.length + " bytes)");
                    System.out.println(describe(result));
                }
                default -> throw new IllegalArgumentException("unknown command " + command);
            }
        }
        catch (IllegalArgumentException | ArrayIndexOutOfBoundsException ex)
        {
            if (ex.getMessage() != null && !(ex instanceof ArrayIndexOutOfBoundsException)) System.err.println(ex.getMessage());
            System.err.println(USAGE);
            System.exit(1);
        }
    }

    private static void need(List<String> args, int count)
    {
        if (args.size() != count) throw new IllegalArgumentException("expected " + count + " file argument(s)");
    }

    private static void info(File file) throws Exception
    {
        byte[] data = Files.readAllBytes(file.toPath());
        System.out.println(describe(data));
    }

    private static String describe(byte[] data)
    {
        StringBuilder text = new StringBuilder();
        if (VoipRecording.isResource(data))
        {
            SerializedResource resource = new SerializedResource(data);
            Revision rev = resource.getRevision();
            text.append(String.format("Container   VOIP_RECORDING resource, rev 0x%x branch 0x%x/0x%x, flags %d, %d dependencies%n",
                rev.getHead(), rev.getBranchID() & 0xffff, rev.getBranchRevision() & 0xffff,
                resource.getCompressionFlags(), resource.getDependencies().length));
        }
        else text.append("Container   none (bare payload: varint length + frames)\n");
        VoipRecording.Info info = VoipRecording.inspect(VoipRecording.payloadOf(data));
        text.append(String.format("Codec       Speex narrowband, %d Hz mono, %d samples (20 ms) per frame%n",
            VoipRecording.SAMPLE_RATE, VoipRecording.FRAME_SAMPLES));
        text.append(String.format("Length      %d frames = %.2f s, payload %d bytes%n", info.frames(), info.seconds(), info.payloadBytes()));
        StringBuilder modes = new StringBuilder();
        for (int m = 1; m <= 8; m++)
            if (info.submodeCounts()[m] > 0)
                modes.append(String.format("%ssubmode %d (%d bytes/frame) x%d", modes.isEmpty() ? "" : ", ", m,
                    VoipRecording.frameBytes(m), info.submodeCounts()[m]));
        text.append("Frames      ").append(modes).append('\n');
        text.append(String.format("Flags       speech 0x80 on %d, unknown 0x40 on %d", info.speechFrames(), info.unknownFlagFrames()));
        return text.toString();
    }

    private static void decode(File in, File out) throws Exception
    {
        float[] samples = VoipRecording.decode(VoipRecording.payloadOf(Files.readAllBytes(in.toPath())));
        Files.write(out.toPath(), AudioIO.writeWav(samples, VoipRecording.SAMPLE_RATE));
        System.out.printf("Wrote %s: %.2f s, 8 kHz mono 16-bit%n", out, samples.length / (double) VoipRecording.SAMPLE_RATE);
    }

    /** Reads, resamples to 8 kHz, applies gain/normalize, and encodes to a payload. */
    private static byte[] encodePayload(File audio, int frames) throws Exception
    {
        AudioIO.Clip clip = AudioIO.read(audio);
        float[] samples = AudioIO.resample(clip.samples(), clip.sampleRate(), VoipRecording.SAMPLE_RATE);
        if (normalize) samples = AudioIO.normalize(samples, (float) Math.pow(10, -1 / 20.0));
        if (gainDb != 0)
        {
            float gain = (float) Math.pow(10, gainDb / 20.0);
            for (int i = 0; i < samples.length; i++) samples[i] *= gain;
        }
        int clipped = 0;
        for (float s : samples) if (Math.abs(s) > 1f) clipped++;
        if (clipped > 0) System.out.println("  warning: " + clipped + " samples clip; lower --gain");
        System.out.printf("  input %s: %d Hz, %.2f s -> 8000 Hz mono%n", audio.getName(), clip.sampleRate(),
            clip.samples().length / (double) clip.sampleRate());
        if (frames > 0)
        {
            int length = frames * VoipRecording.FRAME_SAMPLES;
            if (samples.length != length)
                System.out.printf("  %s to %.2f s to match the original%n", samples.length > length ? "trimmed" : "padded",
                    length / (double) VoipRecording.SAMPLE_RATE);
            samples = java.util.Arrays.copyOf(samples, length);
        }
        return VoipRecording.encode(samples, quality >= 0 ? quality : VoipRecording.MAX_QUALITY, complexity);
    }

    private static void encode(File audio, File out) throws Exception
    {
        byte[] likeData = like == null ? null : Files.readAllBytes(like.toPath());
        String chosen = format != null ? format : likeData != null && !VoipRecording.isResource(likeData) ? "raw" : "resource";
        int frames = 0;
        if (matchLength)
        {
            if (likeData == null) throw new IllegalArgumentException("--match-length needs --like <clip.vop>");
            frames = VoipRecording.inspect(VoipRecording.payloadOf(likeData)).frames();
        }
        byte[] payload = encodePayload(audio, frames);
        byte[] data = chosen.equals("raw") ? payload : VoipRecording.toResource(payload, likeData,
            new Revision(revision, branch >>> 16, branch & 0xffff), (byte) 7);
        Files.write(out.toPath(), data);
        System.out.println("Wrote " + out + " (" + data.length + " bytes, " + chosen + ")");
        System.out.println(describe(data));
    }

    private static void replace(List<String> args) throws Exception
    {
        if (output == null) throw new IllegalArgumentException("replace needs -o <out.mod>");
        if (args.size() != 2 && args.size() != 3) throw new IllegalArgumentException("replace <in.mod> [vop row] <audio> -o <out.mod>");
        File input = new File(args.get(0));
        File audio = new File(args.get(args.size() - 1));
        if (output.getCanonicalFile().equals(input.getCanonicalFile()))
            throw new IllegalArgumentException("-o must be a different file from the input mod");

        Mod mod = new Mod(input);
        FileDBRow row = findVoip(mod, args.size() == 3 ? args.get(1) : null);
        byte[] original = mod.extract(row.getSHA1());
        VoipReplace.Format like = VoipReplace.formatOf(original);
        float[] samples = VoipReplace.readAudio(audio, normalize, gainDb);
        System.out.printf("  input %s -> 8000 Hz mono, %.2f s%n", audio.getName(), samples.length / 8000.0);
        System.out.printf("  original: %s, %d frames, Speex quality %d%n", like.resource() ? String.format(
            "resource rev 0x%x flags %d", like.revision().getHead(), like.compressionFlags()) : "bare payload",
            like.frames(), like.quality());
        byte[] data = VoipReplace.encodeLike(original, samples, quality, matchLength ? like.frames() : 0);
        SHA1 oldSHA1 = row.getSHA1();
        ArrayList<String> log = new ArrayList<>();
        List<String> updated = VoipReplace.replaceInDatabase(mod, row, data,
            (r, bytes) -> ReferenceUpdater.replaceRow(mod, r, bytes), log);
        for (String line : log) System.out.println("  " + line);
        for (String path : updated) System.out.println("  Updated reference in " + path);
        mod.save(output);
        System.out.println("Replaced " + row.getPath() + " (" + oldSHA1 + " -> " + row.getSHA1() + "), wrote " + output);
        System.out.println(describe(data));
    }

    private static void export(List<String> args) throws Exception
    {
        if (args.size() == 2 && !args.get(0).toLowerCase().endsWith(".mod"))
        {
            decode(new File(args.get(0)), new File(args.get(1)));
            return;
        }
        if (args.size() != 2 && args.size() != 3) throw new IllegalArgumentException("export <in.mod> [vop row] <out.wav>");
        Mod mod = new Mod(new File(args.get(0)));
        FileDBRow row = findVoip(mod, args.size() == 3 ? args.get(1) : null);
        File out = new File(args.get(args.size() - 1));
        float[] samples = VoipRecording.decode(VoipRecording.payloadOf(mod.extract(row.getSHA1())));
        Files.write(out.toPath(), AudioIO.writeWav(samples, VoipRecording.SAMPLE_RATE));
        System.out.printf("Wrote %s from %s: %.2f s, 8 kHz mono 16-bit%n", out, row.getPath(),
            samples.length / (double) VoipRecording.SAMPLE_RATE);
    }

    private static boolean isVoip(Mod mod, FileDBRow row)
    {
        if (row.getPath() != null && row.getPath().toLowerCase().endsWith(".vop")) return true;
        byte[] data = mod.extract(row.getSHA1());
        return data != null && VoipRecording.isResource(data);
    }

    private static FileDBRow findVoip(Mod mod, String ref)
    {
        if (ref != null)
        {
            FileDBRow row = null;
            if (ref.matches("(?i)[0-9a-f]{40}"))
            {
                for (FileDBRow r : mod) if (r.getSHA1().toString().equalsIgnoreCase(ref)) row = r;
            }
            else if (ref.matches("(?i)g?\\d{1,10}")) row = mod.get(Long.parseLong(ref.replaceFirst("(?i)^g", "")));
            else row = mod.get(ref);
            if (row == null) throw new IllegalArgumentException("No row " + ref + " in the mod");
            return row;
        }
        List<FileDBRow> rows = new ArrayList<>();
        for (FileDBRow row : mod) if (isVoip(mod, row)) rows.add(row);
        if (rows.size() == 1) return rows.get(0);
        StringBuilder message = new StringBuilder(rows.isEmpty() ? "The mod has no VoIP recording rows" :
            "The mod has several VoIP recordings, name one:");
        for (FileDBRow row : rows) message.append("\n  ").append(row.getSHA1()).append("  ").append(row.getPath());
        throw new IllegalArgumentException(message.toString());
    }
}
