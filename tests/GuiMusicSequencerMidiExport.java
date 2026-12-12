import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.structs.instrument.Note;
import cwlib.structs.things.Thing;
import cwlib.structs.things.components.CompactComponent;
import cwlib.structs.things.parts.PInstrument;
import cwlib.structs.things.parts.PMicrochip;
import cwlib.structs.things.parts.PSequencer;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import toolkit.utilities.music.MusicSequencerMidiExport;

import javax.sound.midi.*;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.*;

/**
 * Music Sequencer to MIDI export:
 *   java -cp toolkit.jar tests/GuiMusicSequencerMidiExport.java [out.mid]
 * Synthetic sequencer Things always run. The private /workspace/music-debug/sequencer.bin (a mod with a
 * sequencer plan) is checked when present; it is never copied or committed.
 */
public class GuiMusicSequencerMidiExport
{
    static int failures = 0;
    static final File PRIVATE = new File("/workspace/music-debug/sequencer.bin");

    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static Note note(int x, int y, int vol, boolean end)
    {
        Note n = new Note(x, y);
        n.volume = vol;
        n.end = end;
        return n;
    }

    static Thing instrument(int uid, long guid, Note... notes)
    {
        Thing t = new Thing(uid);
        PInstrument p = new PInstrument();
        p.instrument = new ResourceDescriptor(new GUID(guid), ResourceType.INSTRUMENT);
        p.notes.addAll(Arrays.asList(notes));
        t.setPart(Part.INSTRUMENT, p);
        return t;
    }

    static CompactComponent comp(Thing t, float col, float row, float sx)
    {
        CompactComponent c = new CompactComponent();
        c.thing = t;
        c.x = col * 52.5f;
        c.y = row * 52.5f;
        c.scaleX = sx;
        return c;
    }

    /** Per channel/pitch on-off pairing; returns {notes, hanging, minPitch, maxPitch, lastTick}. */
    static long[] scan(Sequence s)
    {
        long notes = 0, hanging = 0, lo = 127, hi = 0, last = 0;
        for (Track t : s.getTracks())
        {
            Map<Integer, Integer> open = new HashMap<>();
            for (int i = 0; i < t.size(); i++)
            {
                MidiEvent e = t.get(i);
                if (!(e.getMessage() instanceof ShortMessage m)) continue;
                int key = m.getChannel() * 128 + m.getData1();
                boolean on = m.getCommand() == ShortMessage.NOTE_ON && m.getData2() > 0;
                boolean off = m.getCommand() == ShortMessage.NOTE_OFF || (m.getCommand() == ShortMessage.NOTE_ON && m.getData2() == 0);
                if (on)
                {
                    if (open.getOrDefault(key, 0) > 0) hanging++;
                    open.merge(key, 1, Integer::sum);
                    notes++;
                    lo = Math.min(lo, m.getData1());
                    hi = Math.max(hi, m.getData1());
                }
                else if (off)
                {
                    if (open.getOrDefault(key, 0) == 0) hanging++;
                    else open.merge(key, -1, Integer::sum);
                    last = Math.max(last, e.getTick());
                }
            }
            for (int v : open.values()) hanging += v;
        }
        return new long[] { notes, hanging, lo, hi, last };
    }

    static float bpmOf(Sequence s)
    {
        Track t = s.getTracks()[0];
        for (int i = 0; i < t.size(); i++)
            if (t.get(i).getMessage() instanceof MetaMessage m && m.getType() == 0x51)
            {
                byte[] d = m.getData();
                int mpq = ((d[0] & 0xff) << 16) | ((d[1] & 0xff) << 8) | (d[2] & 0xff);
                return 60_000_000f / mpq;
            }
        return -1;
    }

    static String names(Sequence s)
    {
        StringBuilder sb = new StringBuilder();
        for (Track t : s.getTracks())
            for (int i = 0; i < t.size(); i++)
                if (t.get(i).getMessage() instanceof MetaMessage m && m.getType() == 0x03)
                    sb.append(new String(m.getData())).append('\n');
        return sb.toString();
    }

    public static void main(String[] args) throws Exception
    {
        // ---- synthetic sequencer: closed board, 2 rows, chained/glide note, a drum kit, overlap of same pitch
        Thing seq = new Thing(1);
        PSequencer ps = new PSequencer();
        ps.tempo = 150;
        ps.musicSequencer = true;
        seq.setPart(Part.SEQUENCER, ps);
        PMicrochip chip = new PMicrochip();
        chip.name = "Test Song";
        chip.circuitBoardThing = new Thing(2);
        Thing sine = instrument(3, 129084, note(0, 60, 96, false), note(1, 60, 96, true), note(4, 64, 100, true),
            note(8, 67, 80, false), note(11, 72, 80, true)); // last chain glides 67 -> 72
        Thing sine2 = instrument(4, 129084, note(0, 62, 96, true));
        Thing kit = instrument(5, 148321, note(2, 36, 127, true), note(0, 36, 0, true));
        Thing overlap = instrument(6, 125100, note(0, 40, 96, false), note(7, 40, 96, true), note(2, 40, 96, true));
        chip.components = new CompactComponent[] {
            comp(sine2, 3, -1, 22f / 15), comp(sine, 1, -1, 22f / 15), comp(kit, 1, -3, 22f / 15), comp(overlap, 1, -5, 22f / 15) };
        seq.setPart(Part.MICROCHIP, chip);
        Thing loose = instrument(7, 129085, note(0, 50, 96, true));

        MusicSequencerMidiExport.Result r = MusicSequencerMidiExport.export(
            new ArrayList<>(List.of(seq, chip.circuitBoardThing, sine, sine2, kit, overlap, loose)), "synthetic", null);
        Sequence s = MidiSystem.getSequence(new ByteArrayInputStream(r.toBytes()));
        MidiFileFormat fmt = MidiSystem.getMidiFileFormat(new ByteArrayInputStream(r.toBytes()));
        long[] sc = scan(s);
        String n = names(s);
        System.out.println(r.summary());
        check(fmt.getType() == 1, "synthetic: Format 1");
        check(s.getResolution() == 96, "synthetic: 96 PPQ");
        check(Math.abs(bpmOf(s) - 150) < 0.01, "synthetic: tempo 150 BPM");
        check(r.sequencers == 1 && r.instrumentThings == 5, "synthetic: 1 sequencer, 4 board + 1 loose instrument");
        check(r.tracks == 4, "synthetic: lanes (sine row1, kit row2, bass row3, loose square) = " + r.tracks);
        check(r.notes == 9 && sc[0] == 9, "synthetic: 9 notes (chains merged) = " + r.notes + "/" + sc[0]);
        check(sc[1] == 0, "synthetic: no hanging or unpaired notes");
        check(n.contains("[g129084]") && n.contains("[g148321]") && n.contains("[g125100]") && n.contains("[g129085]"),
            "synthetic: instrument GUIDs in track names");
        check(n.contains("Sine Wave") && n.contains("Baiyon Drum Kit"), "synthetic: built-in names");
        // second sine starts at column 3 -> left edge 2 squares -> step 32 -> tick 768
        boolean at768 = false, drumCh9 = false, bend = false, firstAt0 = false;
        long bassOff = -1;
        for (Track t : s.getTracks())
            for (int i = 0; i < t.size(); i++)
                if (t.get(i).getMessage() instanceof ShortMessage m)
                {
                    long tk = t.get(i).getTick();
                    if (m.getCommand() == ShortMessage.NOTE_ON && m.getData1() == 62 && tk == 768) at768 = true;
                    if (m.getCommand() == ShortMessage.NOTE_ON && m.getData1() == 60 && tk == 0) firstAt0 = true;
                    if (m.getCommand() == ShortMessage.NOTE_ON && m.getData1() == 36 && m.getChannel() == 9) drumCh9 = true;
                    if (m.getCommand() == ShortMessage.PITCH_BEND && m.getData2() != 64) bend = true;
                    if (m.getCommand() == ShortMessage.NOTE_OFF && m.getData1() == 40 && bassOff < 0) bassOff = tk;
                }
        check(firstAt0, "synthetic: column 1 starts at tick 0");
        check(at768, "synthetic: board X offset (column 3 = bar 3, tick 768)");
        check(drumCh9, "synthetic: drum kit on channel 10");
        check(bend, "synthetic: chained pitch change exported as pitch bend");
        check(bassOff == 48, "synthetic: overlapping same pitch cut at the new note-on (tick " + bassOff + ")");
        check(r.lastTick == 768 + 24, "synthetic: duration ends at last note-off (" + r.lastTick + ")");

        try
        {
            MusicSequencerMidiExport.export(new ArrayList<>(List.of(new Thing(9))), "empty", null);
            check(false, "no music: error");
        }
        catch (MusicSequencerMidiExport.NoMusicException ex) { check(true, "no music: clean error (" + ex.getMessage() + ")"); }

        // ---- private sequencer mod
        if (PRIVATE.isFile())
        {
            MusicSequencerMidiExport.Result pr = MusicSequencerMidiExport.exportFile(PRIVATE);
            File out = new File(args.length > 0 ? args[0] : "/workspace/music-debug/sequencer-export.mid");
            pr.write(out);
            Sequence ps2 = MidiSystem.getSequence(out);
            long[] p = scan(ps2);
            System.out.println(pr.summary());
            System.out.printf(Locale.ROOT, "private: %d tracks, %d notes, pitch %d..%d, %d ticks, %.1f s, warnings=%s%n",
                ps2.getTracks().length, p[0], p[2], p[3], p[4], p[4] / 96.0 * 60 / bpmOf(ps2), pr.warnings);
            System.out.print(names(ps2));
            check(MidiSystem.getMidiFileFormat(out).getType() == 1, "private: Format 1");
            check(pr.tracks > 0 && p[0] > 0, "private: tracks and notes");
            check(p[1] == 0, "private: no hanging notes");
            check(Math.abs(bpmOf(ps2) - 240) < 0.01, "private: 240 BPM");
            check(p[2] >= 0 && p[3] <= 127 && p[2] < p[3], "private: pitch range");
            check(pr.instruments.size() == 9 && pr.instruments.keySet().stream().allMatch(k -> k.startsWith("g")),
                "private: 9 instrument GUIDs resolved through the mod " + pr.instruments.keySet());
            check(pr.seconds() > 10 && pr.seconds() <= 3360 / 52.5 * 4 * 60 / 240 + 1, "private: duration within the board");
        }
        else System.out.println("SKIP private sequencer (not on disk)");

        System.out.println(failures == 0 ? "ALL PASS" : failures + " FAILURE(S)");
        System.exit(failures == 0 ? 0 : 1);
    }
}
