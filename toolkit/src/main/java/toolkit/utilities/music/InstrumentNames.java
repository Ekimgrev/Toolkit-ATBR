package toolkit.utilities.music;

import cwlib.singleton.ResourceSystem;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Names and General MIDI guesses for LBP sequencer instruments. Instruments are .rinst resources under
 * gamedata/audio/music/instruments/... (eg. synth/sine_wave.rinst is g129084); a sequencer's PInstrument points at
 * one by GUID or, in packed plans, by SHA1. Paths come from the loaded databases / mod when there is one.
 */
public final class InstrumentNames
{
    private InstrumentNames() { }

    public static final class Info
    {
        /** g&lt;number&gt; when the GUID is known, else h&lt;sha1&gt;. */
        public String id;
        public String name;
        public String path;
        public GUID guid;
        public SHA1 sha1;
        public boolean drums;
        public int gmProgram;
        /** GM2 / Roland GS bank select MSB (CC 0); 0 = plain GM bank. */
        public int gmBankMsb;
        /** The .rinst's database row when it was found. */
        public FileEntry entry;
    }

    /** Built-in names by GUID (LBP2/LBP3 music sequencer instruments). */
    public static final Map<Long, String> NAMES = new HashMap<>();

    static
    {
        Object[][] table = {
            { 143479L, "Baiyon Guildford" }, { 148320L, "Baiyon Kyoto" }, { 125386L, "Record Static" },
            { 186895L, "Clarinet" }, { 132146L, "Concertina" }, { 186892L, "Bassoon" }, { 186893L, "Brasses" },
            { 187921L, "Glass Harmonica" }, { 186899L, "Tubular Bells" }, { 186897L, "Music Box" },
            { 180212L, "Kalimba" }, { 187885L, "Marimba" }, { 129017L, "Glockenspiel" }, { 187877L, "Vibraphone" },
            { 127540L, "8 Bit Kit" }, { 148321L, "Baiyon Drum Kit" }, { 129031L, "Acoustic Kit" },
            { 129040L, "Beatbox Kit 1" }, { 129049L, "Beatbox Kit 2" }, { 129066L, "Synth Drums Kit" },
            { 129057L, "Synth Kit" }, { 182710L, "Guitar" }, { 174236L, "Col Legno" }, { 129021L, "Harp" },
            { 125100L, "Bass Guitar" }, { 138776L, "Powerchord Electric Guitar" }, { 132205L, "Electric Guitar" },
            { 125101L, "Distorted Electric Guitar" }, { 174225L, "Ektara" }, { 182709L, "Koto" },
            { 186898L, "Legato Strings" }, { 187847L, "Pizzicato Strings" }, { 182708L, "Pizzicato Double Bass" },
            { 129087L, "Synth Strings" }, { 129074L, "Harpsichord" }, { 148318L, "Baiyon Bass 1" },
            { 148319L, "Baiyon Bass 2" }, { 148322L, "Baiyon Bright" }, { 129086L, "Synth Bells" },
            { 129076L, "Ghost" }, { 129077L, "Mime" }, { 129083L, "Saw Wave" }, { 129080L, "Pulse Wave" },
            { 129085L, "Square Wave" }, { 129084L, "Sine Wave" }, { 129089L, "Triangle Wave" },
            { 129075L, "Electric Piano" }, { 129015L, "Space Piano" }, { 129090L, "Woodpecker" },
            { 129081L, "Ray Gun" }, { 129082L, "Robot" }, { 129079L, "Noise" }, { 129088L, "Tennis" },
            { 148323L, "Baiyon Trill" }, { 129091L, "Worm" }, { 129078L, "Mosquito" }, { 122737L, "Piano" },
            { 122721L, "Honky Tonk Piano" }, { 186894L, "Aah Choir" },
        };
        for (Object[] row : table) NAMES.put((Long) row[0], (String) row[1]);
    }

    public static Info resolve(ResourceDescriptor descriptor, FileDB source)
    {
        Info info = new Info();
        if (descriptor != null)
        {
            info.guid = descriptor.isGUID() ? descriptor.getGUID() : null;
            info.sha1 = descriptor.isHash() ? descriptor.getSHA1() : null;
        }
        FileEntry entry = null;
        if (source != null)
        {
            for (FileDBRow row : source)
            {
                if ((info.guid != null && info.guid.equals(row.getGUID()))
                    || (info.guid == null && info.sha1 != null && info.sha1.equals(row.getSHA1())))
                {
                    entry = row;
                    break;
                }
            }
        }
        if (entry == null)
        {
            try
            {
                if (info.guid != null) entry = ResourceSystem.get(info.guid);
                else if (info.sha1 != null) entry = ResourceSystem.get(info.sha1);
            }
            catch (Throwable ignored) { }
        }
        info.entry = entry;
        if (entry != null)
        {
            info.path = entry.getPath();
            if (info.guid == null && entry instanceof FileDBRow row && row.getGUID() != null) info.guid = row.getGUID();
        }
        info.id = info.guid != null ? info.guid.toString() : info.sha1 != null ? "h" + info.sha1 : "none";
        String name = info.guid != null ? NAMES.get(info.guid.getValue()) : null;
        if (name == null && info.path != null) name = fromPath(info.path);
        if (name == null) name = "Unknown Instrument";
        info.name = name;
        String key = (name + " " + (info.path == null ? "" : info.path)).toLowerCase(Locale.ROOT);
        info.drums = key.contains("drum") || key.matches(".*\\bkit\\b.*");
        info.gmProgram = gmProgram(key);
        info.gmBankMsb = key.contains("sine") && !info.drums ? 8 : 0; // GM2/GS Sine Wave: bank 8, program 80
        // The checked table (same numbers as the LBP3-Instruments-GM soundfont): wins over the name rules.
        int[] mapped = info.path == null ? null : GM_TABLE.get(stem(info.path));
        if (mapped != null)
        {
            info.gmProgram = mapped[0];
            if (mapped[1] == 128) info.drums = true;
            else info.gmBankMsb = mapped[1];
        }
        return info;
    }

    /**
     * LBP instrument (.rinst file stem) to {GM program (0-based), bank}: resources/music/gm-mapping.csv, the same
     * mapping as the LBP3-Instruments-GM soundfont. Bank 0 is plain General MIDI, 1/2/8 are variations, 127 is the
     * soundfont's extras bank and 128 means a drum kit (MIDI channel 10).
     */
    public static final Map<String, int[]> GM_TABLE = loadGmTable();

    private static Map<String, int[]> loadGmTable()
    {
        Map<String, int[]> map = new HashMap<>();
        try (java.io.InputStream in = InstrumentNames.class.getResourceAsStream("/music/gm-mapping.csv"))
        {
            if (in == null) return map;
            String text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            for (String line : text.split("\r?\n"))
            {
                String[] f = line.split(",");
                if (f.length < 3 || line.startsWith("#") || f[0].equals("instrument")) continue;
                try { map.put(f[0].trim().toLowerCase(Locale.ROOT), new int[] { Integer.parseInt(f[1].trim()), Integer.parseInt(f[2].trim()) }); }
                catch (NumberFormatException ignored) { }
            }
        }
        catch (java.io.IOException ignored) { }
        return map;
    }

    /** "gamedata/audio/music/instruments/synth/sine_wave.rinst" to "sine_wave". */
    public static String stem(String path)
    {
        String p = path.replace('\\', '/');
        p = p.substring(p.lastIndexOf('/') + 1);
        int dot = p.lastIndexOf('.');
        return (dot > 0 ? p.substring(0, dot) : p).toLowerCase(Locale.ROOT);
    }

    /** "gamedata/audio/music/instruments/synth/sine_wave.rinst" to "Sine Wave". */
    public static String fromPath(String path)
    {
        String stem = MusicSequencerMidiExport.baseName(path).replace('_', ' ').trim();
        if (stem.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (String w : stem.split("\\s+"))
            if (!w.isEmpty()) sb.append(sb.length() == 0 ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return sb.toString();
    }

    /** Best General MIDI program (0-based) for an instrument name / path. */
    public static int gmProgram(String key)
    {
        String[][] rules = {
            { "honky", "3" }, { "electric piano", "4" }, { "space piano", "4" }, { "harpsichord", "6" },
            { "piano", "0" }, { "glockenspiel", "9" }, { "music box", "10" }, { "vibraphone", "11" },
            { "marimba", "12" }, { "kalimba", "108" }, { "tubular", "14" }, { "synth bells", "98" },
            { "concertina", "21" }, { "distorted", "30" }, { "powerchord", "29" }, { "electric guitar", "27" },
            { "pizzicato double bass", "45" }, { "bass guitar", "33" }, { "bass", "38" }, { "guitar", "24" },
            { "koto", "107" }, { "ektara", "104" }, { "harp", "46" }, { "legato strings", "48" },
            { "pizzicato", "45" }, { "col legno", "45" }, { "synth strings", "50" }, { "strings", "48" },
            { "choir", "52" }, { "brass", "61" }, { "clarinet", "71" }, { "bassoon", "70" },
            { "glass harmonica", "92" }, { "saw", "81" }, { "square", "80" }, { "pulse", "80" },
            { "sine", "80" }, { "triangle", "82" }, { "ghost", "91" }, { "mime", "38" }, { "static", "126" },
            { "noise", "122" }, { "ray gun", "81" }, { "robot", "103" }, { "woodpecker", "115" },
            { "worm", "39" }, { "mosquito", "51" }, { "tennis", "116" }, { "baiyon", "88" },
        };
        for (String[] r : rules) if (key.contains(r[0])) return Integer.parseInt(r[1]);
        return 0;
    }
}
