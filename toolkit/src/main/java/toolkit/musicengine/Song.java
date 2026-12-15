package toolkit.musicengine;

import cwlib.resources.RLevel;
import cwlib.resources.RPlan;
import cwlib.structs.instrument.Note;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PInstrument;
import cwlib.structs.things.parts.PSequencer;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import toolkit.utilities.music.MusicSequencerMidiExport;
import toolkit.utilities.music.MusicSequencerMidiExport.Placement;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A loaded song: the plan or level that holds the Music Sequencer(s), kept as the game's own objects so edits go
 * straight back into them. Nothing is copied into a separate format: tracks are views over the board's
 * instruments ({@link PInstrument}), and notes are views over their {@link Note} lists. The original bytes are kept
 * too, so saving an unedited song writes exactly what was loaded.
 */
public final class Song
{
    public enum Kind { RESOURCE_FILE, MOD, TOOLKIT_ENTRY }

    public static final int PPQ = MusicSequencerMidiExport.PPQ;
    public static final int TICKS_PER_STEP = MusicSequencerMidiExport.TICKS_PER_STEP;
    public static final int TICKS_PER_TRIPLET = MusicSequencerMidiExport.TICKS_PER_TRIPLET;
    /** Note.x is 7 bits: an instrument holds steps 0-127 from its own start. */
    public static final int MAX_NOTE_X = 127;

    public String name = "";
    public Kind kind = Kind.RESOURCE_FILE;
    /** The file it came from (plan / level / mod), or null for a Toolkit entry. */
    public File file;
    /** In a mod: the row of the plan or level. */
    public FileDBRow modRow;
    /** From the Toolkit: the database / archive entry. */
    public FileEntry entry;
    /** The resource's bytes as loaded (lossless save of an unedited song). */
    public byte[] originalData;
    public SerializedResource resource;
    public RPlan plan;
    /** The plan's things, parsed once and edited in place. */
    public Thing[] planThings;
    public RLevel level;
    public List<Thing> things = new ArrayList<>();

    public final List<Thing> sequencerThings = new ArrayList<>();
    public final List<Track> tracks = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();
    /** Changed since loading (or the last save). */
    public boolean edited;

    public float bpm()
    {
        for (Thing t : this.sequencerThings)
        {
            PSequencer s = t.getPart(cwlib.enums.Part.SEQUENCER);
            if (s != null && s.tempo > 0) return s.tempo;
        }
        return MusicSequencerMidiExport.DEFAULT_TEMPO;
    }

    public float swing()
    {
        for (Thing t : this.sequencerThings)
        {
            PSequencer s = t.getPart(cwlib.enums.Part.SEQUENCER);
            if (s != null) return s.swing;
        }
        return 0;
    }

    public boolean loops()
    {
        for (Thing t : this.sequencerThings)
        {
            PSequencer s = t.getPart(cwlib.enums.Part.SEQUENCER);
            if (s != null) return s.loop;
        }
        return false;
    }

    public PSequencer firstSequencer()
    {
        for (Thing t : this.sequencerThings)
        {
            PSequencer s = t.getPart(cwlib.enums.Part.SEQUENCER);
            if (s != null) return s;
        }
        return null;
    }

    public double secondsPerTick() { return 60.0 / (bpm() * PPQ); }

    public long lastTick()
    {
        long last = 0;
        for (Track t : this.tracks)
            for (SongNote n : t.notes()) last = Math.max(last, n.offTick);
        return last;
    }

    public double seconds() { return lastTick() * secondsPerTick(); }

    public int noteCount()
    {
        int n = 0;
        for (Track t : this.tracks) n += t.notes().size();
        return n;
    }

    /** MIDI tick of a board step (triplet notes sit on a 3-per-beat grid). Same rule as the MIDI export. */
    public static long tick(int step, boolean triplet)
    {
        if (!triplet) return (long) step * TICKS_PER_STEP;
        return (long) (step / 4) * PPQ + (long) (step % 4) * TICKS_PER_TRIPLET;
    }

    /** One lane: every instrument placed on the same board row with the same instrument. */
    public static final class Track
    {
        public final String key;
        public String name;
        public int row;
        public final List<Placement> placements = new ArrayList<>();
        public LoadedInstrument instrument;
        public boolean muted;
        private List<SongNote> notes;

        public Track(String key) { this.key = key; }

        public ResourceDescriptor descriptor()
        {
            return this.placements.isEmpty() ? null : this.placements.get(0).instrument().instrument;
        }

        public float level() { return this.placements.isEmpty() ? 1 : this.placements.get(0).instrument().level; }

        public float pan() { return this.placements.isEmpty() ? 0.5f : this.placements.get(0).instrument().pan; }

        public String instrumentName()
        {
            return this.instrument == null || this.instrument.info == null ? "?" : this.instrument.info.name;
        }

        /** Call after changing any Note of this track. */
        public void invalidate() { this.notes = null; }

        /** The notes, rebuilt from the placements' Note lists when something changed. */
        public List<SongNote> notes()
        {
            if (this.notes == null) this.notes = buildNotes(this);
            return this.notes;
        }
    }

    /** A point of a (possibly chained) note. */
    public record Point(long tick, int pitch, int volume, int timbre) { }

    /**
     * A played note: one or more chained Note points of one placement, from the first point to one step after the
     * point with the end flag. {@link #indices} are the points' positions in the placement's Note list.
     */
    public static final class SongNote
    {
        public final Track track;
        public final Placement placement;
        public final List<Integer> indices;
        public final List<Point> points;
        public final long onTick, offTick;
        public final int pitch, volume, timbre;
        public final boolean terminated;

        SongNote(Track track, Placement placement, List<Integer> indices, List<Point> points, long off, boolean terminated)
        {
            this.track = track;
            this.placement = placement;
            this.indices = indices;
            this.points = points;
            Point first = points.get(0);
            this.onTick = first.tick;
            this.offTick = off;
            this.pitch = first.pitch;
            this.volume = first.volume;
            this.timbre = first.timbre;
            this.terminated = terminated;
        }

        public Note first() { return this.placement.instrument().notes.get(this.indices.get(0)); }

        public Note last() { return this.placement.instrument().notes.get(this.indices.get(this.indices.size() - 1)); }

        public int startStep() { return this.placement.startStep() + (first().x & 0x7f); }

        public int lengthSteps() { return (last().x & 0x7f) - (first().x & 0x7f) + 1; }
    }

    static List<SongNote> buildNotes(Track track)
    {
        List<SongNote> out = new ArrayList<>();
        for (Placement p : track.placements)
        {
            List<Note> notes = p.instrument().notes;
            List<Integer> idx = new ArrayList<>();
            List<Point> chain = new ArrayList<>();
            boolean lastTrip = false;
            for (int i = 0; i < notes.size(); i++)
            {
                Note n = notes.get(i);
                int step = p.startStep() + (n.x & 0x7f);
                chain.add(new Point(tick(step, n.triplet), n.y & 0x7f, n.volume & 0xff, n.timbre & 0xff));
                idx.add(i);
                lastTrip = n.triplet;
                if (!n.end) continue;
                List<Point> pts = new ArrayList<>(chain);
                pts.sort(Comparator.comparingLong(Point::tick));
                long off = pts.get(pts.size() - 1).tick + (lastTrip ? TICKS_PER_TRIPLET : TICKS_PER_STEP);
                out.add(new SongNote(track, p, new ArrayList<>(idx), pts, off, true));
                chain.clear();
                idx.clear();
            }
            if (!chain.isEmpty())
            {
                List<Point> pts = new ArrayList<>(chain);
                pts.sort(Comparator.comparingLong(Point::tick));
                out.add(new SongNote(track, p, new ArrayList<>(idx), pts, pts.get(pts.size() - 1).tick + TICKS_PER_STEP, false));
            }
        }
        out.sort(Comparator.comparingLong((SongNote n) -> n.onTick).thenComparingInt(n -> n.pitch));
        return out;
    }
}
