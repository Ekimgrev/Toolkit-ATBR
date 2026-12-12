package toolkit.utilities.music;

import cwlib.resources.RInstrument;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Remaps a sequencer drum kit onto General MIDI channel 10 using its .rinst.
 *
 * A .rinst lists up to 8 samples (.smp) and 9 split notes. The split notes are in the same scale as Note.y and the
 * samples' base notes (raw MIDI note numbers, not 88-key piano numbers; checked on baiyon_drums_1: the base notes
 * 12, 24 and 36 sit exactly on splits 12, 24 and 36). They run high to low: zone i plays sample i for notes from
 * splitNotes[i + 1] (included) up to splitNotes[i] (excluded; the top zone includes it). A note in a zone plays that
 * sample re-pitched relative to the sample's base note.
 *
 * Each zone's sample file name picks a GM percussion family; the zones used by the song get distinct notes from it,
 * and a second note value inside one zone gets the next free note of the family so every LBP note stays
 * distinguishable (the mapping is one to one and is written to the MIDI as lbp:drummap text events).
 */
public final class DrumKitMapper
{
    private DrumKitMapper() { }

    /** One LBP note and where it went. */
    public static final class Entry
    {
        public int lbpNote, gmNote, zone;
        public String samplePath, family;
        public boolean remapped;
    }

    public static final class Result
    {
        public String instrumentId = "";
        public int[] splitNotes = new int[0];
        /** Zone to sample path (null when none), for the zones' report. */
        public final List<String> zonePaths = new ArrayList<>();
        public final LinkedHashMap<Integer, Entry> notes = new LinkedHashMap<>();
        public final List<String> warnings = new ArrayList<>();
        /** True when the .rinst's samples all look like drum / percussion samples. */
        public boolean allPercussion;
        /** True when the standard LBP layout was used instead of the kit's own .rinst. */
        public boolean builtIn;

        public int map(int lbpNote)
        {
            Entry e = notes.get(lbpNote);
            return e == null ? lbpNote : e.gmNote;
        }
    }

    /** Family of GM percussion notes, most typical first. */
    public record Family(String name, int... notes) { }

    private static final Family KICK = new Family("Kick", 36, 35);
    private static final Family RIM = new Family("Side Stick", 37);
    private static final Family SNARE = new Family("Snare", 38, 40);
    private static final Family CLAP = new Family("Clap", 39);
    private static final Family TOM = new Family("Tom", 41, 43, 45, 47, 48, 50);
    private static final Family HAT = new Family("Hi-Hat", 42, 44, 46);
    private static final Family HAT_CLOSED = new Family("Closed Hi-Hat", 42, 44);
    private static final Family HAT_PEDAL = new Family("Pedal Hi-Hat", 44, 42);
    private static final Family HAT_OPEN = new Family("Open Hi-Hat", 46);
    private static final Family CRASH = new Family("Crash", 49, 57);
    private static final Family RIDE = new Family("Ride", 51, 59);
    private static final Family RIDE_BELL = new Family("Ride Bell", 53);
    private static final Family CHINA = new Family("China", 52);
    private static final Family TAMB = new Family("Tambourine", 54);
    private static final Family SPLASH = new Family("Splash", 55);
    private static final Family COWBELL = new Family("Cowbell", 56);
    private static final Family BONGO = new Family("Bongo", 60, 61);
    private static final Family CONGA = new Family("Conga", 62, 63, 64);
    private static final Family TIMBALE = new Family("Timbale", 65, 66);
    private static final Family CABASA = new Family("Cabasa", 69);
    private static final Family SHAKER = new Family("Maracas", 70);
    private static final Family CLAVES = new Family("Claves", 75);
    private static final Family WOODBLOCK = new Family("Wood Block", 76, 77);
    private static final Family TRIANGLE = new Family("Triangle", 80, 81);
    private static final Family CYMBAL = new Family("Cymbal", 49, 57, 51, 59);

    /** The percussion family a sample path stands for, or null (also for silence). */
    public static Family familyOf(String path)
    {
        if (path == null) return null;
        String p = path.toLowerCase(Locale.ROOT).replace('\\', '/');
        String stem = p.substring(p.lastIndexOf('/') + 1);
        int dot = stem.lastIndexOf('.');
        if (dot > 0) stem = stem.substring(0, dot);
        String s = stem.replace('-', '_').replace(' ', '_');
        if (s.startsWith("silence")) return null;
        if (has(s, "ride") && has(s, "bell")) return RIDE_BELL;
        if (has(s, "hihat", "hi_hat", "hat", "hh") || s.matches("h_?\\d+"))
        {
            if (has(s, "open")) return HAT_OPEN;
            if (has(s, "pedal")) return HAT_PEDAL;
            if (has(s, "closed", "hihat", "hi_hat", "hh")) return HAT_CLOSED;
            return HAT;
        }
        if (has(s, "kick") || s.matches("(bd|bassdrum|bass_drum)(_.*|\\d.*)?")) return KICK;
        if (has(s, "snare") || s.matches("sd(_.*|\\d.*)?")) return SNARE;
        if (has(s, "rim", "sidestick", "side_stick")) return RIM;
        if (has(s, "clap")) return CLAP;
        if (has(s, "tom")) return TOM;
        if (has(s, "splash")) return SPLASH;
        if (has(s, "china")) return CHINA;
        if (has(s, "crash")) return CRASH;
        if (has(s, "ride")) return RIDE;
        if (has(s, "cymbal")) return CYMBAL;
        if (has(s, "tamb")) return TAMB;
        if (has(s, "cowbell")) return COWBELL;
        if (has(s, "bongo")) return BONGO;
        if (has(s, "conga")) return CONGA;
        if (has(s, "timbale")) return TIMBALE;
        if (has(s, "cabasa")) return CABASA;
        if (has(s, "maraca", "shaker")) return SHAKER;
        if (has(s, "claves")) return CLAVES;
        if (has(s, "woodblock", "wood_block")) return WOODBLOCK;
        if (has(s, "triangle")) return TRIANGLE;
        return null;
    }

    private static boolean has(String s, String... words)
    {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    /** Zone of a note: splits run high to low, a zone is [splits[i+1], splits[i]), the top zone includes its top. */
    public static int zoneOf(int[] splits, int note)
    {
        int zones = splits.length - 1;
        for (int i = 0; i < zones; i++)
        {
            int hi = splits[i], lo = splits[i + 1];
            if (note >= lo && (note < hi || (i == 0 && note <= hi))) return i;
        }
        return note >= splits[0] ? 0 : zones - 1;
    }

    /**
     * Builds the mapping for the notes a song uses.
     *
     * @param splits   the .rinst's split notes
     * @param paths    sample path per zone (null for none / unknown)
     * @param used     LBP note numbers (Note.y) the song plays on this kit
     */
    public static Result build(String instrumentId, int[] splits, String[] paths, Set<Integer> used)
    {
        Result r = new Result();
        r.instrumentId = instrumentId;
        r.splitNotes = splits.clone();
        int samples = 0, drumSamples = 0;
        for (int z = 0; z < Math.min(paths.length, splits.length - 1); z++)
        {
            r.zonePaths.add(paths[z]);
            if (paths[z] != null && !paths[z].toLowerCase(Locale.ROOT).contains("silence"))
            {
                samples++;
                if (familyOf(paths[z]) != null) drumSamples++;
            }
        }
        r.allPercussion = samples > 0 && drumSamples == samples;

        // Zone order of first use, lowest note first, so the result doesn't depend on the song's order.
        TreeSet<Integer> sorted = new TreeSet<>(used);
        boolean[] taken = new boolean[128];
        Map<Integer, List<Integer>> byZone = new LinkedHashMap<>();
        for (int n : sorted) byZone.computeIfAbsent(zoneOf(splits, n), k -> new ArrayList<>()).add(n);

        // Recognized families: every LBP note of one family (across zones) is spread monotonically over the
        // family's GM notes, low LBP -> low GM. More LBP notes than GM notes share GM notes; never a raw LBP number.
        Map<String, List<Entry>> byFamily = new LinkedHashMap<>();
        Map<String, Family> families = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<Integer>> z : byZone.entrySet())
        {
            String path = z.getKey() < paths.length ? paths[z.getKey()] : null;
            Family fam = familyOf(path);
            for (int n : z.getValue())
            {
                Entry e = new Entry();
                e.lbpNote = n;
                e.zone = z.getKey();
                e.samplePath = path;
                e.family = fam == null ? null : fam.name;
                e.gmNote = n;
                r.notes.put(n, e);
                if (fam != null)
                {
                    byFamily.computeIfAbsent(fam.name, k -> new ArrayList<>()).add(e);
                    families.put(fam.name, fam);
                }
            }
            if (fam == null)
            {
                r.warnings.add(path == null
                    ? "No sample for zone " + z.getKey() + " of " + instrumentId + "; notes " + z.getValue() + " keep their LBP numbers."
                    : "Sample " + path.substring(path.lastIndexOf('/') + 1) + " isn't a known drum name; notes "
                        + z.getValue() + " keep their LBP numbers.");
            }
        }
        for (Map.Entry<String, List<Entry>> f : byFamily.entrySet())
        {
            List<Entry> es = f.getValue();
            es.sort(java.util.Comparator.comparingInt(e -> e.lbpNote));
            int[] gm = families.get(f.getKey()).notes.clone();
            java.util.Arrays.sort(gm);
            int n = es.size(), k = gm.length;
            for (int i = 0; i < n; i++)
            {
                int idx;
                if (k == 1) idx = 0;
                else if (n == 1) idx = typicalIndex(families.get(f.getKey()), gm);
                else if (n <= k) idx = i; // distinct, in ascending order
                else idx = (int) Math.round(i * (k - 1.0) / (n - 1.0));
                Entry e = es.get(i);
                e.gmNote = gm[Math.max(0, Math.min(k - 1, idx))];
                e.remapped = true;
            }
        }
        return r;
    }

    /**
     * Loads the .rinst of a drum kit and builds its mapping, or returns null (with the reason in warnings) when the
     * instrument or its samples can't be found.
     */
    public static Result forInstrument(InstrumentNames.Info info, FileDB source, Set<Integer> used, List<String> warnings)
    {
        FileEntry entry = info.entry;
        if (entry == null)
        {
            return fallback(info, used, warnings, "isn't in the mod or loaded databases");
        }
        RInstrument rinst;
        try
        {
            byte[] data = null;
            if (source != null)
            {
                try { data = source.extract(entry.getSHA1()); } catch (Exception ignored) { }
            }
            if (data == null) data = ResourceSystem.extract(entry);
            if (data == null) throw new IllegalStateException("no data");
            rinst = new SerializedResource(data).loadResource(RInstrument.class);
        }
        catch (Exception ex)
        {
            return fallback(info, used, warnings, "couldn't be read (" + ex.getMessage() + ")");
        }
        int[] splits = rinst.getSplitNotes();
        GUID[] guids = rinst.getSampleGUIDs();
        String[] paths = new String[splits.length - 1];
        boolean any = false;
        for (int z = 0; z < paths.length && z < guids.length; z++)
        {
            if (guids[z] == null || guids[z].getValue() == 0) continue;
            FileEntry smp = source != null ? source.get(guids[z]) : null;
            if (smp == null)
            {
                try { smp = ResourceSystem.get(guids[z]); } catch (Throwable ignored) { }
            }
            if (smp != null) { paths[z] = smp.getPath(); any = true; }
        }
        if (!any)
        {
            return fallback(info, used, warnings, "has no samples in the loaded databases");
        }
        Result r = build(info.id, splits, paths, used);
        r.warnings.forEach(w -> { if (!warnings.contains(w)) warnings.add(w); });
        return r;
    }

    /** Standard LBP drum layout (from baiyon_drums_1.rinst; most kits share it): splits high to low and the zones' sample roles. */
    public static final int[] STANDARD_SPLITS = { 87, 84, 60, 48, 36, 30, 24, 12, 0 };
    public static final String[] STANDARD_ZONES = { null, "standard/hihat_open.smp", "standard/hh.smp", "standard/h_1.smp",
        "standard/rim.smp", "standard/snare.smp", "standard/kick.smp", "standard/h_2.smp" };

    /** The built-in layout, used when the kit's .rinst or samples aren't available. */
    public static Result fallback(InstrumentNames.Info info, Set<Integer> used, List<String> warnings, String why)
    {
        Result r = build(info.id, STANDARD_SPLITS, STANDARD_ZONES, used);
        r.builtIn = true;
        warnings.add("Drum kit " + info.id + " (" + info.name + ") " + why + "; used the standard LBP drum layout (kick 12, snare 24, hi-hat 36...) instead.");
        for (String w : r.warnings) if (!warnings.contains(w)) warnings.add(w);
        return r;
    }

    /** Index (in the ascending GM list) of the family's usual note, used when the song plays it once. */
    private static int typicalIndex(Family fam, int[] ascending)
    {
        for (int i = 0; i < ascending.length; i++) if (ascending[i] == fam.notes[0]) return i;
        return 0;
    }

    /** Text for lbp:drummap events: one line per LBP note. */
    public static List<String> markers(Result r)
    {
        List<String> out = new ArrayList<>();
        out.add((r.builtIn ? "lbp:drumkit builtin=1 id=" : "lbp:drumkit id=") + r.instrumentId + " splits=" + Arrays.toString(r.splitNotes).replace(" ", "")
            + " zones=high-to-low [split[i+1],split[i])");
        for (Entry e : r.notes.values())
            out.add("lbp:drummap id=" + r.instrumentId + " lbp=" + e.lbpNote + " gm=" + e.gmNote + " zone=" + e.zone
                + " sample=" + (e.samplePath == null ? "" : e.samplePath) + " family=" + (e.family == null ? "" : e.family)
                + (e.remapped ? "" : " kept=1"));
        return out;
    }
}
