package toolkit.utilities.music;

import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.resources.RLevel;
import cwlib.resources.RPlan;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.instrument.Note;
import cwlib.structs.things.Thing;
import cwlib.structs.things.components.CompactComponent;
import cwlib.structs.things.parts.PInstrument;
import cwlib.structs.things.parts.PMicrochip;
import cwlib.structs.things.parts.PPos;
import cwlib.structs.things.parts.PSequencer;
import cwlib.structs.things.parts.PWorld;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import org.joml.Vector3f;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Music Sequencer to MIDI (Format 1).
 *
 * Layout of an LBP music sequencer, verified on a PS4 LBP3 sequencer plan:
 * <ul>
 * <li>The sequencer Thing has PSequencer (tempo in BPM, swing, loop) and PMicrochip. With the circuit board closed,
 * each instrument is a PMicrochip component: x/y are board units (52.5 per grid square, board x = 0 at the left
 * edge), scaleX is the instrument's length. The component x sits one grid square (16 steps) right of the
 * instrument's left edge whatever its length, so start step = (round(x / 52.5) - 1) * 16. Rows are 2 squares apart
 * (y = -1, -3, -5... squares).</li>
 * <li>PInstrument.instrument is a ResourceDescriptor (type INSTRUMENT) to an .rinst under
 * gamedata/audio/music/instruments/..., by GUID or (in packed plans) by SHA1.</li>
 * <li>A Note is 4 bytes: x (step, 7 bits) + triplet flag, y (pitch = MIDI note number, 7 bits) + end flag, volume,
 * timbre. Points are chained until one has the end flag; the note lasts until the end point's step + 1. A chain
 * whose points change pitch, volume or timbre is a glide / automation. Chains aren't always in time order.</li>
 * <li>One step is a 16th note (16 steps per grid square = one 4/4 bar).</li>
 * </ul>
 */
public final class MusicSequencerMidiExport
{
    public static final int PPQ = 96;
    public static final int TICKS_PER_STEP = PPQ / 4;
    public static final int TICKS_PER_TRIPLET = PPQ / 3;
    public static final float GRID_UNIT = 52.5f;
    public static final int STEPS_PER_UNIT = 16;
    public static final float DEFAULT_TEMPO = 120.0f;
    public static final int DRUM_CHANNEL = 9;
    /** Pitch bend range set with RPN 0 on every channel that glides. */
    public static final int BEND_RANGE = 24;
    private static final int AUTOMATION_TICKS = 6;

    private MusicSequencerMidiExport() { }

    /** What was exported. */
    public static final class Result
    {
        public Sequence sequence;
        public String name = "";
        public float bpm = DEFAULT_TEMPO;
        public int sequencers, instrumentThings, tracks, notes;
        public long lastTick;
        /** Instrument ID (g123 or h...) to friendly name. */
        public final LinkedHashMap<String, String> instruments = new LinkedHashMap<>();
        public final List<String> warnings = new ArrayList<>();
        /** Drum kit instrument ID to its .rinst based GM drum remap. */
        public final LinkedHashMap<String, DrumKitMapper.Result> drumMaps = new LinkedHashMap<>();

        public double seconds() { return lastTick / (double) PPQ * 60.0 / bpm; }

        public byte[] toBytes() throws IOException
        {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MidiSystem.write(sequence, 1, out);
            return out.toByteArray();
        }

        public void write(File file) throws IOException { Files.write(file.toPath(), toBytes()); }

        public String summary()
        {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format(Locale.ROOT, "%d sequencer(s), %d instrument(s) on the board%n", sequencers, instrumentThings));
            sb.append(String.format(Locale.ROOT, "%d MIDI track(s), %d note(s), %s BPM, %.1f s%n", tracks, notes,
                bpm == Math.round(bpm) ? String.valueOf(Math.round(bpm)) : String.valueOf(bpm), seconds()));
            sb.append("Instrument IDs:");
            for (Map.Entry<String, String> e : instruments.entrySet())
                sb.append("\n  ").append(e.getKey()).append("  ").append(e.getValue());
            return sb.toString();
        }
    }

    /** Thrown when there's no music to export. */
    public static final class NoMusicException extends Exception
    {
        public NoMusicException(String message) { super(message); }
    }

    // ------------------------------------------------------------------ loading


    private static final Map<String, Boolean> DETECTED = new ConcurrentHashMap<>();

    /**
     * Whether an entry is (or contains) a Music Sequencer or instruments: for the right-click menu. Uses the loaded
     * resource when there is one, else extracts and parses the entry; the answer is cached by content hash.
     * Never throws: anything unreadable counts as "no music".
     */
    public static boolean hasMusicSequencer(FileEntry entry)
    {
        try
        {
            if (entry == null) return false;
            String key = entry.getSHA1() == null ? null : entry.getSHA1().toString();
            if (key != null)
            {
                Boolean cached = DETECTED.get(key);
                if (cached != null) return cached;
            }
            List<Thing> things = null;
            Object loaded = entry.getInfo() == null ? null : entry.getInfo().getResource();
            if (loaded != null) things = thingsOf(loaded);
            if (things == null)
            {
                byte[] data = null;
                try { data = ResourceSystem.extract(entry); } catch (Throwable ignored) { }
                if (data == null && entry.getSource() != null)
                {
                    try { data = entry.getSource().extract(entry.getSHA1()); } catch (Throwable ignored) { }
                }
                if (data != null) things = thingsOf(data);
            }
            boolean result = hasMusic(things);
            if (key != null) DETECTED.put(key, result);
            return result;
        }
        catch (Throwable ex)
        {
            return false;
        }
    }

    /** Things of a serialized plan or level, or null when it's neither. */
    public static List<Thing> thingsOf(byte[] data)
    {
        SerializedResource res = new SerializedResource(data);
        if (res.getResourceType() == ResourceType.PLAN)
            return thingsOf(res.loadResource(RPlan.class));
        if (res.getResourceType() == ResourceType.LEVEL)
            return thingsOf(res.loadResource(RLevel.class));
        return null;
    }

    public static List<Thing> thingsOf(Object resource)
    {
        if (resource instanceof RPlan plan)
            return new ArrayList<>(Arrays.asList(plan.getThings()));
        if (resource instanceof RLevel level && level.worldThing != null)
        {
            PWorld world = level.worldThing.getPart(Part.WORLD);
            if (world != null) return new ArrayList<>(world.things);
        }
        return null;
    }

    public static boolean hasMusic(List<Thing> things)
    {
        if (things == null) return false;
        for (Thing t : things)
            if (t != null && (t.hasPart(Part.INSTRUMENT) || isMusicSequencer(t))) return true;
        return false;
    }

    private static boolean isMusicSequencer(Thing t)
    {
        PSequencer s = t.getPart(Part.SEQUENCER);
        return s != null && s.musicSequencer;
    }

    /**
     * Exports a .plan / .bin (plan or level) / .mod from disk. In a mod, the first plan or level with music is used
     * and the mod's own rows resolve instrument hashes.
     */
    public static Result exportFile(File file) throws Exception
    {
        byte[] data = Files.readAllBytes(file.toPath());
        boolean zip = data.length > 4 && data[0] == 'P' && data[1] == 'K';
        if (zip || file.getName().toLowerCase(Locale.ROOT).endsWith(".mod"))
        {
            Mod mod = new Mod(file);
            for (FileDBRow row : mod)
            {
                String path = row.getPath().toLowerCase(Locale.ROOT);
                if (!(path.endsWith(".plan") || path.endsWith(".bin") || path.endsWith(".lvl"))) continue;
                List<Thing> things;
                try { things = thingsOf(mod.extract(row.getSHA1())); }
                catch (Exception ex) { continue; }
                if (hasMusic(things)) return export(things, baseName(file.getName()), mod);
            }
            throw new NoMusicException(file.getName() + " has no plan or level with a Music Sequencer or instruments.");
        }
        List<Thing> things;
        try { things = thingsOf(data); }
        catch (Exception ex) { throw new NoMusicException(file.getName() + " isn't a plan or level LBP can load: " + ex.getMessage()); }
        if (things == null) throw new NoMusicException(file.getName() + " isn't a plan or level.");
        return export(things, baseName(file.getName()), null);
    }

    /** Exports a database / mod entry (eg. the selected .plan). */
    public static Result exportEntry(FileEntry entry, byte[] data) throws Exception
    {
        List<Thing> things = thingsOf(data);
        if (things == null) throw new NoMusicException(entry.getName() + " isn't a plan or level.");
        FileDB source = entry.getSource() instanceof FileDB db ? db : null;
        return export(things, baseName(entry.getName()), source);
    }

    // ------------------------------------------------------------------ model

    /** One placed instrument with its absolute start step. */
    private record Placement(Thing thing, PInstrument instrument, int startStep, float row, float scaleX, float x, float y) { }

    private static final class Lane
    {
        final String key, id, name;
        final InstrumentNames.Info info;
        final List<Placement> placements = new ArrayList<>();
        int channel;
        DrumKitMapper.Result drumMap;
        Lane(String key, String id, InstrumentNames.Info info) { this.key = key; this.id = id; this.info = info; this.name = info.name; }
    }

    private record Point(long tick, int pitch, int volume, int timbre) { }

    private record MidiNote(long on, long off, int pitch, int velocity, List<Point> points) { }

    // ------------------------------------------------------------------ export

    public static Result export(List<Thing> things, String name, FileDB source) throws Exception
    {
        Result result = new Result();
        result.name = name == null ? "" : name;
        Set<Thing> used = new HashSet<>();
        List<Thing> sequencers = new ArrayList<>();
        for (Thing t : things)
        {
            if (t == null) continue;
            PSequencer s = t.getPart(Part.SEQUENCER);
            PMicrochip chip = t.getPart(Part.MICROCHIP);
            if (s == null || chip == null) continue;
            if (!s.musicSequencer && placements(t, chip, things).isEmpty()) continue;
            sequencers.add(t);
        }

        List<List<Lane>> groups = new ArrayList<>();
        List<String> groupNames = new ArrayList<>();
        boolean tempoSet = false;
        for (Thing seqThing : sequencers)
        {
            PSequencer s = seqThing.getPart(Part.SEQUENCER);
            PMicrochip chip = seqThing.getPart(Part.MICROCHIP);
            List<Placement> list = placements(seqThing, chip, things);
            if (list.isEmpty()) continue;
            if (!tempoSet && s.tempo > 0)
            {
                result.bpm = s.tempo;
                tempoSet = true;
            }
            else if (tempoSet && s.tempo > 0 && s.tempo != result.bpm)
                result.warnings.add("Sequencer \"" + chipName(seqThing) + "\" is at " + s.tempo + " BPM; exported at " + result.bpm + " BPM.");
            for (Placement p : list) used.add(p.thing);
            result.sequencers++;
            groups.add(lanes(list, source, result));
            groupNames.add(chipName(seqThing));
        }

        // Instruments that aren't on any sequencer's board: each one a lane starting at 0.
        List<Placement> loose = new ArrayList<>();
        for (Thing t : things)
        {
            if (t == null || used.contains(t)) continue;
            PInstrument inst = t.getPart(Part.INSTRUMENT);
            if (inst != null) loose.add(new Placement(t, inst, 0, 0, 1, 0, 0));
        }
        if (!loose.isEmpty())
        {
            groups.add(lanes(loose, source, result));
            groupNames.add("Loose instruments");
        }

        if (groups.isEmpty())
            throw new NoMusicException("No Music Sequencer or instruments in " + (name == null ? "this resource" : name) + ".");
        if (result.sequencers == 1 || result.name.isEmpty()) result.name = groupNames.get(0);

        // Drum kits: remap each kit's notes onto GM percussion from its .rinst, once per kit for the whole song.
        Map<String, InstrumentNames.Info> kitInfo = new LinkedHashMap<>();
        Map<String, Set<Integer>> kitNotes = new LinkedHashMap<>();
        for (List<Lane> lanes : groups)
            for (Lane lane : lanes)
            {
                if (!lane.info.drums) continue;
                kitInfo.putIfAbsent(lane.id, lane.info);
                Set<Integer> ys = kitNotes.computeIfAbsent(lane.id, k -> new java.util.TreeSet<>());
                for (Placement p : lane.placements)
                    for (Note n : p.instrument.notes) ys.add(n.y & 0x7f);
            }
        for (Map.Entry<String, InstrumentNames.Info> k : kitInfo.entrySet())
        {
            DrumKitMapper.Result map = DrumKitMapper.forInstrument(k.getValue(), source, kitNotes.get(k.getKey()), result.warnings);
            if (map != null) result.drumMaps.put(k.getKey(), map);
        }
        for (List<Lane> lanes : groups)
            for (Lane lane : lanes) lane.drumMap = result.drumMaps.get(lane.id);

        // Channels: drums on 10 (index 9), the rest round robin over the other 15.
        int next = 0;
        for (List<Lane> lanes : groups)
            for (Lane lane : lanes)
            {
                if (lane.info.drums) { lane.channel = DRUM_CHANNEL; continue; }
                lane.channel = next;
                next = (next + 1) % 16;
                if (next == DRUM_CHANNEL) next++;
            }
        int lanesTotal = groups.stream().mapToInt(List::size).sum();
        if (lanesTotal > 15) result.warnings.add(lanesTotal + " tracks share the 16 MIDI channels.");

        Sequence seq = new Sequence(Sequence.PPQ, PPQ);
        Track conductor = seq.createTrack();
        meta(conductor, 0, 0x03, result.name.isEmpty() ? "LBP Music Sequencer" : result.name);
        int mpq = Math.round(60_000_000f / result.bpm);
        meta(conductor, 0, 0x51, new byte[] { (byte) (mpq >> 16), (byte) (mpq >> 8), (byte) mpq });
        meta(conductor, 0, 0x58, new byte[] { 4, 2, 24, 8 });
        meta(conductor, 0, 0x01, "lbp:sequencer tempo=" + result.bpm + " steps/quarter=4 exported by Toolkit-ATBR");
        for (int g = 0; g < groups.size(); g++)
        {
            Thing seqThing = g < sequencers.size() ? sequencers.get(g) : null;
            if (seqThing != null)
            {
                PSequencer s = seqThing.getPart(Part.SEQUENCER);
                meta(conductor, 0, 0x01, String.format(Locale.ROOT, "lbp:sequencer name=%s tempo=%s swing=%s loop=%s",
                    groupNames.get(g), s.tempo, s.swing, s.loop));
            }
            for (Lane lane : groups.get(g)) writeLane(seq, lane, groups.size() > 1 ? groupNames.get(g) : null, result);
        }
        result.tracks = seq.getTracks().length - 1;
        result.sequence = seq;
        return result;
    }

    private static String chipName(Thing t)
    {
        PMicrochip chip = t.getPart(Part.MICROCHIP);
        String n = chip == null || chip.name == null ? "" : chip.name.trim();
        return n.isEmpty() ? "Sequencer " + t.UID : n;
    }

    /** Instruments on a sequencer's board (closed: components; open: children of the board Thing). */
    private static List<Placement> placements(Thing seqThing, PMicrochip chip, List<Thing> things)
    {
        List<Placement> list = new ArrayList<>();
        if (chip.components != null)
        {
            for (CompactComponent c : chip.components)
            {
                if (c == null || c.thing == null) continue;
                PInstrument inst = c.thing.getPart(Part.INSTRUMENT);
                if (inst == null) continue;
                int col = Math.round(c.x / GRID_UNIT);
                list.add(new Placement(c.thing, inst, Math.max(0, (col - 1) * STEPS_PER_UNIT),
                    Math.round(c.y / GRID_UNIT), c.scaleX, c.x, c.y));
            }
        }
        Thing board = chip.circuitBoardThing;
        if (list.isEmpty() && board != null && board.hasPart(Part.POS))
        {
            // Open board: positions relative to the board Thing, whose origin is the board's centre.
            PPos boardPos = board.getPart(Part.POS);
            Vector3f origin = boardPos.worldPosition.getTranslation(new Vector3f());
            for (Thing t : things)
            {
                if (t == null || t.parent == null || t.parent.UID != board.UID) continue;
                PInstrument inst = t.getPart(Part.INSTRUMENT);
                PPos pos = t.getPart(Part.POS);
                if (inst == null || pos == null) continue;
                Vector3f p = pos.worldPosition.getTranslation(new Vector3f()).sub(origin);
                float x = p.x + chip.circuitBoardSizeX / 2f, y = p.y - chip.circuitBoardSizeY / 2f;
                int col = Math.round(x / GRID_UNIT);
                list.add(new Placement(t, inst, Math.max(0, (col - 1) * STEPS_PER_UNIT), Math.round(y / GRID_UNIT), 1, x, y));
            }
        }
        list.sort(Comparator.comparingDouble((Placement p) -> -p.row).thenComparingInt(p -> p.startStep));
        return list;
    }

    /** Groups placements into lanes: same row and same instrument. */
    private static List<Lane> lanes(List<Placement> list, FileDB source, Result result)
    {
        LinkedHashMap<String, Lane> lanes = new LinkedHashMap<>();
        for (Placement p : list)
        {
            result.instrumentThings++;
            InstrumentNames.Info info = InstrumentNames.resolve(p.instrument.instrument, source);
            result.instruments.putIfAbsent(info.id, info.name + (info.path != null ? " (" + info.path + ")" : ""));
            String key = p.row + "|" + info.id;
            lanes.computeIfAbsent(key, k -> new Lane(k, info.id, info)).placements.add(p);
        }
        return new ArrayList<>(lanes.values());
    }

    private static long tick(int step, boolean triplet)
    {
        if (!triplet) return (long) step * TICKS_PER_STEP;
        return (long) (step / 4) * PPQ + (long) (step % 4) * TICKS_PER_TRIPLET;
    }

    private static void writeLane(Sequence seq, Lane lane, String prefix, Result result) throws InvalidMidiDataException
    {
        Track track = seq.createTrack();
        int ch = lane.channel;
        int row = lane.placements.isEmpty() ? 0 : Math.round(-lane.placements.get(0).row);
        int rowNumber = row > 0 ? (row + 1) / 2 : 1;
        String trackName = (prefix != null ? prefix + " - " : "") + lane.name + " [" + lane.id + "] row " + rowNumber;
        meta(track, 0, 0x03, trackName);
        meta(track, 0, 0x04, lane.name);
        meta(track, 0, 0x01, "lbp:instrument id=" + lane.id + (lane.info.path != null ? " path=" + lane.info.path : "")
            + " row=" + rowNumber);
        if (lane.info.drums && lane.drumMap != null)
        {
            meta(track, 0, 0x01, "lbp:drum kit - notes remapped to General MIDI percussion (channel 10) from the .rinst's samples; lbp:drummap lines give LBP note to GM note");
            for (String m : DrumKitMapper.markers(lane.drumMap)) meta(track, 0, 0x01, m);
        }
        else if (lane.info.drums)
            meta(track, 0, 0x01, "lbp:drum kit - pitches are the kit's own LBP note numbers, not General MIDI drums");
        else
            if (lane.info.gmBankMsb != 0)
            {
                shortMsg(track, 0, ShortMessage.CONTROL_CHANGE, ch, 0, lane.info.gmBankMsb);
                shortMsg(track, 0, ShortMessage.CONTROL_CHANGE, ch, 32, 0);
            }
            shortMsg(track, 0, ShortMessage.PROGRAM_CHANGE, ch, lane.info.gmProgram, 0);

        // Collect notes.
        List<MidiNote> notes = new ArrayList<>();
        int lastLevel = -1, lastPan = -1;
        boolean bends = false;
        for (Placement p : lane.placements)
        {
            long start = tick(p.startStep, false);
            int level = clamp(Math.round(p.instrument.level * 127f), 0, 127);
            int pan = clamp(Math.round(p.instrument.pan * 127f), 0, 127);
            if (level != lastLevel) { shortMsg(track, start, ShortMessage.CONTROL_CHANGE, ch, 7, level); lastLevel = level; }
            if (pan != lastPan) { shortMsg(track, start, ShortMessage.CONTROL_CHANGE, ch, 10, pan); lastPan = pan; }
            meta(track, start, 0x01, String.format(Locale.ROOT,
                "lbp:placement id=%s x=%.3f y=%.3f step=%d scaleX=%.4f level=%s pan=%s key=%d scale=%d loops=%d color=%d",
                lane.id, p.x, p.y, p.startStep, p.scaleX, p.instrument.level, p.instrument.pan,
                p.instrument.key, p.instrument.scale, p.instrument.loops, p.instrument.color));

            List<Point> chain = new ArrayList<>();
            List<Boolean> trip = new ArrayList<>();
            for (Note n : p.instrument.notes)
            {
                int step = p.startStep + (n.x & 0x7f);
                chain.add(new Point(tick(step, n.triplet), n.y & 0x7f, n.volume & 0xff, n.timbre & 0xff));
                trip.add(n.triplet);
                if (!n.end) continue;
                Point last = chain.get(chain.size() - 1);
                boolean lastTrip = trip.get(trip.size() - 1);
                List<Point> pts = new ArrayList<>(chain);
                pts.sort(Comparator.comparingLong(Point::tick));
                long off = pts.get(pts.size() - 1).tick + (lastTrip ? TICKS_PER_TRIPLET : TICKS_PER_STEP);
                Point first = pts.get(0);
                notes.add(new MidiNote(first.tick, off, gmPitch(lane, first.pitch), clamp(first.volume, 1, 127), pts));
                for (Point q : pts) if (q.pitch != first.pitch) bends = true;
                chain.clear();
                trip.clear();
            }
            if (!chain.isEmpty())
            {
                // Unterminated chain: end it one step after its last point.
                chain.sort(Comparator.comparingLong(Point::tick));
                Point first = chain.get(0);
                notes.add(new MidiNote(first.tick, chain.get(chain.size() - 1).tick + TICKS_PER_STEP,
                    gmPitch(lane, first.pitch), clamp(first.volume, 1, 127), new ArrayList<>(chain)));
                result.warnings.add("An unterminated note in " + lane.name + " was closed after its last point.");
            }
        }
        notes.sort(Comparator.comparingLong(MidiNote::on).thenComparingInt(MidiNote::pitch));

        if (bends)
        {
            shortMsg(track, 0, ShortMessage.CONTROL_CHANGE, ch, 101, 0);
            shortMsg(track, 0, ShortMessage.CONTROL_CHANGE, ch, 100, 0);
            shortMsg(track, 0, ShortMessage.CONTROL_CHANGE, ch, 6, BEND_RANGE);
            shortMsg(track, 0, ShortMessage.CONTROL_CHANGE, ch, 38, 0);
            shortMsg(track, 0, ShortMessage.CONTROL_CHANGE, ch, 101, 127);
            shortMsg(track, 0, ShortMessage.CONTROL_CHANGE, ch, 100, 127);
        }

        // A second note-on of a sounding pitch ends the first one there (keeps on/off pairs clean).
        List<long[]> events = new ArrayList<>(); // tick, order (0 off, 1 control, 2 on), a, b, c
        long[] offs = new long[notes.size()];
        for (int i = 0; i < notes.size(); i++) offs[i] = notes.get(i).off;
        Map<Integer, Long> openUntil = new LinkedHashMap<>();
        Map<Integer, Integer> openIndex = new LinkedHashMap<>();
        for (int i = 0; i < notes.size(); i++)
        {
            MidiNote n = notes.get(i);
            Integer prev = openIndex.get(n.pitch);
            if (prev != null && openUntil.get(n.pitch) > n.on) offs[prev] = n.on;
            openIndex.put(n.pitch, i);
            openUntil.put(n.pitch, n.off);
        }
        int lastTimbre = 64;
        int count = 0;
        for (int i = 0; i < notes.size(); i++)
        {
            MidiNote n = notes.get(i);
            long off = offs[i];
            if (off <= n.on) continue;
            Point first = n.points.get(0);
            if (first.timbre != lastTimbre)
            {
                events.add(new long[] { n.on, 1, ShortMessage.CONTROL_CHANGE, 74, clamp(first.timbre, 0, 127) });
                lastTimbre = first.timbre;
            }
            events.add(new long[] { n.on, 2, ShortMessage.NOTE_ON, n.pitch, n.velocity });
            events.add(new long[] { off, 0, ShortMessage.NOTE_OFF, n.pitch, 0 });
            count++;
            result.lastTick = Math.max(result.lastTick, off);
            // Glides and volume / timbre automation between chained points.
            boolean bent = false, expr = false;
            for (int k = 1; k < n.points.size(); k++)
            {
                Point a = n.points.get(k - 1), b = n.points.get(k);
                long span = Math.max(1, b.tick - a.tick);
                for (long t = a.tick; t <= b.tick && t < off; t += AUTOMATION_TICKS)
                {
                    double f = (t - a.tick) / (double) span;
                    if (a.pitch != b.pitch || a.pitch != first.pitch)
                    {
                        double semis = (a.pitch + (b.pitch - a.pitch) * f) - first.pitch;
                        int bend = clamp(8192 + (int) Math.round(semis * 8192.0 / BEND_RANGE), 0, 16383);
                        events.add(new long[] { t, 1, ShortMessage.PITCH_BEND, bend & 0x7f, (bend >> 7) & 0x7f });
                        bent = true;
                    }
                    if (a.volume != b.volume)
                    {
                        double v = a.volume + (b.volume - a.volume) * f;
                        int e = clamp((int) Math.round(127.0 * v / Math.max(1, first.volume)), 0, 127);
                        events.add(new long[] { t, 1, ShortMessage.CONTROL_CHANGE, 11, e });
                        expr = true;
                    }
                    if (a.timbre != b.timbre)
                    {
                        int tv = clamp((int) Math.round(a.timbre + (b.timbre - a.timbre) * f), 0, 127);
                        events.add(new long[] { t, 1, ShortMessage.CONTROL_CHANGE, 74, tv });
                        lastTimbre = -1;
                    }
                }
            }
            if (bent) events.add(new long[] { off, 0, ShortMessage.PITCH_BEND, 0, 64 });
            if (expr) events.add(new long[] { off, 0, ShortMessage.CONTROL_CHANGE, 11, 127 });
        }
        events.sort(Comparator.comparingLong((long[] e) -> e[0]).thenComparingLong(e -> e[1]));
        for (long[] e : events) shortMsg(track, e[0], (int) e[2], ch, (int) e[3], (int) e[4]);
        result.notes += count;
    }

    // ------------------------------------------------------------------ MIDI helpers

    private static int gmPitch(Lane lane, int pitch) { return lane.drumMap == null ? pitch : lane.drumMap.map(pitch); }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private static void shortMsg(Track track, long tick, int command, int channel, int a, int b) throws InvalidMidiDataException
    {
        track.add(new MidiEvent(new ShortMessage(command, channel, a, b), tick));
    }

    private static void meta(Track track, long tick, int type, String text) throws InvalidMidiDataException
    {
        meta(track, tick, type, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void meta(Track track, long tick, int type, byte[] data) throws InvalidMidiDataException
    {
        track.add(new MidiEvent(new MetaMessage(type, data, data.length), tick));
    }

    public static String baseName(String name)
    {
        if (name == null) return "";
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = name.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
