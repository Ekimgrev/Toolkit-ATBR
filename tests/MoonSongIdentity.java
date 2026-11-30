import toolkit.templates.MoonSong;
import cwlib.io.audio.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Moon Song template checks: (1) the base's own clip with --keep-details rebuilds data.farc,
 * data.map and config.json byte for byte; (2) the same audio re-encoded changes only the clip
 * (same length, terminator padding) and the clip hash in the plan.
 * Usage: java -cp toolkit.jar tests/MoonSongIdentity.java [base.mod]
 */
public class MoonSongIdentity
{
    static int failures = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) failures++; }

    public static void main(String[] args) throws Exception
    {
        File base = args.length > 0 ? new File(args[0]) : null;
        byte[] baseMod = MoonSong.readBase(base);
        byte[][] original = MoonSong.planAndClip(baseMod);
        Path dir = Files.createTempDirectory("moonsong");
        Path vop = dir.resolve("base.vop");
        Files.write(vop, original[1]);

        MoonSong.Request same = new MoonSong.Request();
        same.base = base; same.audio = vop.toFile(); same.keepDetails = true;
        MoonSong.Result identity = MoonSong.build(same);
        Map<String, byte[]> a = entries(baseMod), b = entries(identity.mod());
        for (String name : a.keySet()) check(Arrays.equals(a.get(name), b.get(name)), name + " identical with the base's own clip");
        check(new ArrayList<>(a.keySet()).equals(new ArrayList<>(b.keySet())), "zip entry order kept");

        float[] samples = VoipRecording.decode(VoipRecording.payloadOf(original[1]));
        Path wav = dir.resolve("base.wav");
        Files.write(wav, AudioIO.writeWav(samples, VoipRecording.SAMPLE_RATE));
        MoonSong.Request reencode = new MoonSong.Request();
        reencode.base = base; reencode.audio = wav.toFile(); reencode.keepDetails = true; reencode.normalize = false;
        MoonSong.Result result = MoonSong.build(reencode);
        byte[][] made = MoonSong.planAndClip(result.mod());
        int frames = VoipRecording.inspect(VoipRecording.payloadOf(original[1])).frames();
        check(result.clipFrames() == frames, "re-encoded clip has the same length (" + frames + " frames)");
        check(VoipRecording.isTerminated(VoipRecording.payloadOf(made[1])), "re-encoded frames end with Speex terminator padding");
        check(result.recordingFrames() == MoonSong.recordingFrames(frames), "recording length unchanged");
        byte[] p0 = new cwlib.types.SerializedResource(original[0]).getStream().getBuffer();
        byte[] p1 = new cwlib.types.SerializedResource(made[0]).getStream().getBuffer();
        byte[] oldHash = cwlib.types.data.SHA1.fromBuffer(original[1]).getHash(), newHash = result.clip().getHash();
        int other = 0;
        for (int i = 0; i < Math.min(p0.length, p1.length); i++) if (p0[i] != p1[i]) other++;
        // only bytes inside the one clip reference may differ
        int at = indexOf(p0, oldHash);
        byte[] restored = p1.clone();
        if (at >= 0) System.arraycopy(oldHash, 0, restored, at, 20);
        check(p0.length == p1.length && Arrays.equals(p0, restored), "plan Thing data differs only in the clip hash (" + other + " bytes)");
        System.out.println(failures == 0 ? "MOON SONG IDENTITY PASSED" : "FAILURES: " + failures);
        if (failures != 0) System.exit(1);
    }

    static int indexOf(byte[] data, byte[] pattern)
    {
        outer: for (int i = 0; i + pattern.length <= data.length; i++)
        {
            for (int j = 0; j < pattern.length; j++) if (data[i + j] != pattern[j]) continue outer;
            return i;
        }
        return -1;
    }

    static Map<String, byte[]> entries(byte[] mod) throws Exception
    {
        LinkedHashMap<String, byte[]> map = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new java.io.ByteArrayInputStream(mod)))
        { for (ZipEntry e; (e = zip.getNextEntry()) != null; ) map.put(e.getName(), zip.readAllBytes()); }
        return map;
    }
}
