
import cwlib.types.archives.SaveArchive;
import cwlib.types.data.SHA1;
import cwlib.types.save.LittleProfile;
import cwlib.types.save.LittleProfile.Colour;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Little profile transparency: alpha round-trips through save/reload for every colour,
 * the archive stays intact, and saving several times on the same LittleProfile works.
 *
 *   java -cp toolkit.jar LittleProfileAlphaTest.java [sample little profile] [outdir]
 *
 * Without a sample argument, the LITTLE_PROFILE_SAMPLE environment variable is used;
 * if neither is given the test is skipped (the repo ships no profile saves).
 */
public class LittleProfileAlphaTest
{
    static int failures = 0;
    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }
    static String h(int v) { return String.format("%08X", v); }

    static int[] colours(LittleProfile p)
    {
        Colour[] cs = p.storedColours();
        int[] r = new int[cs.length];
        for (int i = 0; i < cs.length; i++) r[i] = p.getColour(cs[i]);
        return r;
    }
    static String fmt(int[] c) { StringBuilder s = new StringBuilder(); for (int v : c) s.append(h(v)).append(' '); return s.toString().trim(); }

    /** Every entry's stored hash matches its body, and the file re-opens as a little profile. */
    static boolean intact(File f) throws Exception
    {
        byte[] d = Files.readAllBytes(f.toPath());
        SaveArchive s = new SaveArchive(d);
        for (var e : s)
            if (!SHA1.fromBuffer(s.extract(e.getSHA1())).equals(e.getSHA1())) return false;
        try { LittleProfile.verifySaved(f); } catch (Throwable t) { return false; }
        return true;
    }

    public static void main(String[] args) throws Exception
    {
        String samplePath = args.length > 0 ? args[0] : System.getenv("LITTLE_PROFILE_SAMPLE");
        if (samplePath == null || !new File(samplePath).isFile())
        {
            System.out.println("SKIPPED LittleProfileAlphaTest: no sample little profile given");
            return;
        }
        File sample = new File(samplePath).getAbsoluteFile();
        File out = new File(args.length > 1 ? args[1] : Files.createTempDirectory("little-alpha").toString()).getAbsoluteFile();
        out.mkdirs();
        byte[] original = Files.readAllBytes(sample.toPath());

        LittleProfile base = new LittleProfile(sample);
        Colour[] cs = base.storedColours();
        int[] oc = colours(base);
        System.out.println("sample " + sample.getName() + " colours " + fmt(oc));

        // --- alpha round trip for each colour ---
        int[] alphas = { 0x00, 0x01, 0x40, 0x7F, 0x80, 0xBF, 0xFE, 0xFF };
        for (Colour c : cs)
            for (int a : alphas)
            {
                File work = new File(out, "alpha_" + c + "_" + a + ".bin");
                Files.write(work.toPath(), original);
                LittleProfile p = new LittleProfile(work);
                int v = (a << 24) | (oc[c.ordinal()] & 0x00ffffff);
                p.setColour(c, v);
                p.save(work);
                int[] rc = colours(new LittleProfile(work));
                boolean others = true;
                for (int i = 0; i < rc.length; i++) if (i != c.ordinal() && rc[i] != oc[i]) others = false;
                check(rc[c.ordinal()] == v && others && intact(work),
                    c + " alpha " + String.format("%02X", a) + ": wrote " + h(v) + ", reloaded " + h(rc[c.ordinal()]) +
                    ", other colours kept=" + others);
            }

        // all colours transparent at once
        for (int a : new int[] { 0x00, 0x80 })
        {
            File work = new File(out, "all_" + a + ".bin");
            Files.write(work.toPath(), original);
            LittleProfile p = new LittleProfile(work);
            int[] want = oc.clone();
            for (Colour c : cs) { want[c.ordinal()] = (a << 24) | (oc[c.ordinal()] & 0x00ffffff); p.setColour(c, want[c.ordinal()]); }
            p.save(work);
            int[] rc = colours(new LittleProfile(work));
            check(Arrays.equals(want, rc) && intact(work), "all colours alpha " + String.format("%02X", a) + ": " + fmt(rc));
        }

        // --- repeated saves on the same instance ---
        File work = new File(out, "repeat.bin");
        Files.write(work.toPath(), original);
        LittleProfile p = new LittleProfile(work);
        int[] seq = { 0x80, 0x40, 0x00, 0xBF };
        boolean allOk = true;
        for (int i = 0; i < seq.length; i++)
        {
            int v = (seq[i] << 24) | (oc[0] & 0x00ffffff);
            p.setColour(Colour.PRIMARY, v);
            try
            {
                p.save(work);
                int got = new LittleProfile(work).getColour(Colour.PRIMARY);
                boolean ok = got == v && intact(work);
                check(ok, "save #" + (i + 1) + " on the same instance: primary " + h(got) + " (want " + h(v) + ")");
                allOk &= ok;
            }
            catch (Throwable t)
            {
                check(false, "save #" + (i + 1) + " on the same instance threw " + t);
                allOk = false;
            }
        }

        // the result of the repeated saves equals a single save of the same colours from a fresh load
        File single = new File(out, "single.bin");
        Files.write(single.toPath(), original);
        LittleProfile q = new LittleProfile(single);
        q.setColour(Colour.PRIMARY, (0xBF << 24) | (oc[0] & 0x00ffffff));
        q.save(single);
        check(allOk && Arrays.equals(Files.readAllBytes(single.toPath()), Files.readAllBytes(work.toPath())),
            "after repeated saves the file equals one save of the same colours");

        // restoring the original colours on the same instance reproduces the original file
        try
        {
            for (Colour c : cs) p.setColour(c, oc[c.ordinal()]);
            p.save(work);
            check(Arrays.equals(original, Files.readAllBytes(work.toPath())),
                "restoring the original colours on the same instance reproduces the original bytes");
        }
        catch (Throwable t) { check(false, "restoring original colours on the same instance threw " + t); }

        // saving the same instance to several different files
        try
        {
            LittleProfile m = new LittleProfile(sample);
            m.setColour(Colour.SECONDARY, 0x80000000 | (oc[1] & 0x00ffffff));
            File a1 = new File(out, "multi1.bin"), a2 = new File(out, "multi2.bin");
            m.save(a1);
            m.setColour(Colour.TERTIARY, 0x00ffffff & oc[2]);
            m.save(a2);
            int[] r2 = colours(new LittleProfile(a2));
            check(r2[1] == (0x80000000 | (oc[1] & 0x00ffffff)) && r2[2] == (oc[2] & 0x00ffffff) && intact(a1) && intact(a2),
                "two Save As calls on one instance: " + fmt(r2));
        }
        catch (Throwable t) { check(false, "Save As twice on one instance threw " + t); }

        System.out.println(failures == 0 ? "LITTLE PROFILE ALPHA TESTS OK" : failures + " FAILED");
        if (failures != 0) System.exit(1);
    }
}
