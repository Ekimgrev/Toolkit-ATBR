import cwlib.io.audio.AudioIO;
import cwlib.io.audio.VoipRecording;
import cwlib.io.audio.VoipReplace;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.resources.RPlan;
import cwlib.types.SerializedResource;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;

import java.io.File;
import java.util.ArrayList;

/**
 * VoIP Export / Replace round trip on a mod holding a real game recording and the Magic Mouth
 * plan that speaks it:
 *   java -cp toolkit.jar tests/VoipRoundTrip.java <mouth.mod> [other-audio.ogg|mp3|wav]
 * 1. export the clip to 8 kHz samples; 2. replace the clip with them (original's format);
 * 3. export again and compare (same length, aligned, correlated); the plan must still speak
 * the clip with the right length and keep its mesh. With another audio file, replace with it
 * and check the length is updated.
 */
public class VoipRoundTrip
{
    static int failures = 0;

    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        Mod mod = new Mod(new File(args[0]));
        FileDBRow clipRow = null, planRow = null;
        for (FileDBRow row : mod)
        {
            byte[] data = mod.extract(row.getSHA1());
            if (VoipRecording.isResource(data)) clipRow = row;
            else if (new String(data, 0, 3).equals("PLN")) planRow = row;
        }
        byte[] original = mod.extract(clipRow.getSHA1());
        VoipReplace.Format format = VoipReplace.formatOf(original);
        float[] first = VoipRecording.decode(VoipRecording.payloadOf(original));

        ArrayList<String> log = new ArrayList<>();
        byte[] replaced = VoipReplace.encodeLike(original, first, -1, 0);
        final Mod target = mod;
        VoipReplace.replaceInDatabase(mod, clipRow, replaced, (r, b) -> ReferenceUpdater.replaceRow(target, r, b), log);
        byte[] after = mod.extract(clipRow.getSHA1());
        VoipReplace.Format newFormat = VoipReplace.formatOf(after);
        float[] second = VoipRecording.decode(VoipRecording.payloadOf(after));

        check(VoipRecording.isTerminated(VoipRecording.payloadOf(after)),
            "Every frame ends with Speex terminator padding like the game's (0 then 1s)");
        check(newFormat.frames() == format.frames() && second.length == first.length,
            "Same length after the round trip (" + format.frames() + " frames)");
        check(newFormat.resource() == format.resource() && newFormat.revision().getHead() == format.revision().getHead() &&
              newFormat.compressionFlags() == format.compressionFlags() && newFormat.quality() == format.quality(),
            String.format("Same format (rev 0x%x, flags %d, quality %d)", format.revision().getHead(),
                format.compressionFlags(), format.quality()));
        int bestLag = 0;
        double best = -2;
        for (int lag = -200; lag <= 200; lag++)
        {
            double c = correlation(first, second, lag);
            if (c > best) { best = c; bestLag = lag; }
        }
        System.out.printf("  best alignment %d samples, correlation %.3f, at 0: %.3f%n", bestLag, best,
            correlation(first, second, 0));
        check(bestLag == 0, "Re-export lines up with the first export (no codec delay drift)");
        check(best > 0.9, "Re-export matches the first export (correlation > 0.9)");

        RPlan plan = new SerializedResource(mod.extract(planRow.getSHA1())).loadResource(RPlan.class);
        VoipReplace.verify(plan, clipRow.getSHA1(), newFormat.lengthMs());
        check(cwlib.util.PlanCheck.problems(plan).isEmpty(), "Plan speaks the new clip with the right length, mesh intact");

        if (args.length > 1)
        {
            float[] other = VoipReplace.readAudio(new File(args[1]), true, 0);
            byte[] data = VoipReplace.encodeLike(after, other, -1, 0);
            VoipReplace.replaceInDatabase(mod, clipRow, data, (r, b) -> ReferenceUpdater.replaceRow(target, r, b), log);
            int frames = VoipReplace.formatOf(mod.extract(clipRow.getSHA1())).frames();
            plan = new SerializedResource(mod.extract(planRow.getSHA1())).loadResource(RPlan.class);
            VoipReplace.verify(plan, clipRow.getSHA1(), frames * 20);
            check(true, "Replaced with " + args[1] + ": " + frames + " frames, DialogueLengthMs " + frames * 20);
        }
        for (String line : log) System.out.println("  " + line);
        System.out.println(failures == 0 ? "VOIP ROUND TRIP PASSED" : failures + " CHECK(S) FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static double correlation(float[] a, float[] b, int lag)
    {
        double s = 0, ea = 0, eb = 0;
        for (int i = Math.max(0, -lag); i < Math.min(a.length, b.length - lag); i++)
        {
            s += a[i] * b[i + lag];
            ea += a[i] * a[i];
            eb += b[i + lag] * b[i + lag];
        }
        return s / Math.sqrt(ea * eb);
    }
}
