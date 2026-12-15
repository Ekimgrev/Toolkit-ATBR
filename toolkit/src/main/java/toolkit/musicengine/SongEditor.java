package toolkit.musicengine;

import cwlib.enums.Part;
import cwlib.structs.instrument.Note;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PInstrument;
import cwlib.structs.things.parts.PSequencer;
import cwlib.types.data.ResourceDescriptor;
import toolkit.utilities.music.MusicSequencerMidiExport.Placement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Edits a song in place (the game's own Note lists, instrument references, levels, pans and tempo) with undo / redo.
 * Every edit method returns null on success or a short reason it couldn't be done.
 */
public final class SongEditor
{
    public static final int MAX_UNDO = 200;

    private final Song song;
    private final Deque<Snapshot> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final List<Runnable> listeners = new ArrayList<>();

    private record PartState(List<Note> notes, ResourceDescriptor instrument, float level, float pan) { }

    private record Snapshot(Map<PInstrument, PartState> parts, Map<PSequencer, Float> tempos, Map<Song.Track, LoadedInstrument> instruments,
                            boolean edited) { }

    public SongEditor(Song song) { this.song = song; }

    public Song song() { return this.song; }

    public void addListener(Runnable r) { this.listeners.add(r); }

    public boolean canUndo() { return !this.undo.isEmpty(); }

    public boolean canRedo() { return !this.redo.isEmpty(); }

    private static Note copy(Note n)
    {
        Note c = new Note(n.x, n.y);
        c.volume = n.volume;
        c.timbre = n.timbre;
        c.triplet = n.triplet;
        c.end = n.end;
        return c;
    }

    private Snapshot snapshot()
    {
        Map<PInstrument, PartState> parts = new IdentityHashMap<>();
        Map<Song.Track, LoadedInstrument> instruments = new IdentityHashMap<>();
        for (Song.Track t : this.song.tracks)
        {
            instruments.put(t, t.instrument);
            for (Placement p : t.placements)
            {
                PInstrument i = p.instrument();
                List<Note> notes = new ArrayList<>();
                for (Note n : i.notes) notes.add(copy(n));
                parts.put(i, new PartState(notes, i.instrument, i.level, i.pan));
            }
        }
        Map<PSequencer, Float> tempos = new IdentityHashMap<>();
        for (Thing t : this.song.sequencerThings)
        {
            PSequencer s = t.getPart(Part.SEQUENCER);
            if (s != null) tempos.put(s, s.tempo);
        }
        return new Snapshot(parts, tempos, instruments, this.song.edited);
    }

    private void restore(Snapshot s)
    {
        for (Map.Entry<PInstrument, PartState> e : s.parts.entrySet())
        {
            PInstrument i = e.getKey();
            i.notes.clear();
            for (Note n : e.getValue().notes) i.notes.add(copy(n));
            i.instrument = e.getValue().instrument;
            i.level = e.getValue().level;
            i.pan = e.getValue().pan;
        }
        for (Map.Entry<PSequencer, Float> e : s.tempos.entrySet()) e.getKey().tempo = e.getValue();
        for (Map.Entry<Song.Track, LoadedInstrument> e : s.instruments.entrySet()) e.getKey().instrument = e.getValue();
        this.song.edited = s.edited;
        changed(false);
    }

    /** Call before each edit: one undo step. */
    private void begin()
    {
        this.undo.push(snapshot());
        while (this.undo.size() > MAX_UNDO) this.undo.removeLast();
        this.redo.clear();
    }

    private void changed(boolean edit)
    {
        if (edit) this.song.edited = true;
        for (Song.Track t : this.song.tracks) t.invalidate();
        for (Runnable r : this.listeners) r.run();
    }

    public boolean undo()
    {
        if (this.undo.isEmpty()) return false;
        this.redo.push(snapshot());
        restore(this.undo.pop());
        return true;
    }

    public boolean redo()
    {
        if (this.redo.isEmpty()) return false;
        this.undo.push(snapshot());
        restore(this.redo.pop());
        return true;
    }

    // ------------------------------------------------------------------ notes

    /** The placement of a track that a board step falls in (the latest one starting at or before it). */
    public static Placement placementFor(Song.Track track, int step)
    {
        Placement best = null;
        for (Placement p : track.placements)
            if (p.startStep() <= step && step - p.startStep() <= Song.MAX_NOTE_X
                && (best == null || p.startStep() > best.startStep())) best = p;
        return best;
    }

    /** Adds a one-step note (volume 96, timbre 64, like a fresh note in game). */
    public String addNote(Song.Track track, int step, int pitch, int lengthSteps)
    {
        if (pitch < 0 || pitch > 127) return "Pitch out of range.";
        Placement p = placementFor(track, step);
        if (p == null) return "No instrument of this track covers step " + step + " (an instrument holds 128 steps from its start).";
        int x = step - p.startStep();
        int len = Math.max(1, Math.min(lengthSteps, Song.MAX_NOTE_X - x + 1));
        begin();
        List<Note> notes = p.instrument().notes;
        int at = insertionIndex(notes, x);
        Note first = new Note(x, pitch);
        first.end = len == 1;
        notes.add(at, first);
        if (len > 1)
        {
            Note last = new Note(x + len - 1, pitch);
            last.end = true;
            notes.add(at + 1, last);
        }
        changed(true);
        return null;
    }

    /** Index to insert a new chain at so chains stay in step order. */
    private static int insertionIndex(List<Note> notes, int x)
    {
        boolean chainStart = true;
        for (int i = 0; i < notes.size(); i++)
        {
            Note n = notes.get(i);
            if (chainStart && (n.x & 0x7f) > x) return i;
            chainStart = n.end;
        }
        return notes.size();
    }

    public String deleteNote(Song.SongNote note)
    {
        begin();
        List<Note> notes = note.placement.instrument().notes;
        List<Integer> idx = new ArrayList<>(note.indices);
        idx.sort((a, b) -> b - a);
        for (int i : idx) if (i < notes.size()) notes.remove(i);
        changed(true);
        return null;
    }

    /** Moves every point of a note by whole steps and semitones (stays inside its instrument). */
    public String moveNote(Song.SongNote note, int dSteps, int dPitch)
    {
        if (dSteps == 0 && dPitch == 0) return null;
        List<Note> notes = note.placement.instrument().notes;
        int minX = 127, maxX = 0, minY = 127, maxY = 0;
        for (int i : note.indices)
        {
            Note n = notes.get(i);
            minX = Math.min(minX, n.x & 0x7f); maxX = Math.max(maxX, n.x & 0x7f);
            minY = Math.min(minY, n.y & 0x7f); maxY = Math.max(maxY, n.y & 0x7f);
        }
        dSteps = Math.max(-minX, Math.min(Song.MAX_NOTE_X - maxX, dSteps));
        dPitch = Math.max(-minY, Math.min(127 - maxY, dPitch));
        if (dSteps == 0 && dPitch == 0) return "The note can't move further (it stays inside its instrument's 128 steps).";
        begin();
        for (int i : note.indices)
        {
            Note n = notes.get(i);
            n.x = (n.x & 0x7f) + dSteps;
            n.y = (n.y & 0x7f) + dPitch;
        }
        if (dSteps != 0) resort(notes);
        changed(true);
        return null;
    }

    /** Re-orders chains by their first step (keeps each chain's points together). */
    private static void resort(List<Note> notes)
    {
        List<List<Note>> chains = new ArrayList<>();
        List<Note> cur = new ArrayList<>();
        for (Note n : notes)
        {
            cur.add(n);
            if (n.end) { chains.add(cur); cur = new ArrayList<>(); }
        }
        if (!cur.isEmpty()) chains.add(cur);
        chains.sort((a, b) -> Integer.compare(a.get(0).x & 0x7f, b.get(0).x & 0x7f));
        notes.clear();
        for (List<Note> c : chains) notes.addAll(c);
    }

    /** Sets a note's length in steps by moving (or adding / removing) its end point. */
    public String resizeNote(Song.SongNote note, int lengthSteps)
    {
        List<Note> notes = note.placement.instrument().notes;
        Note first = notes.get(note.indices.get(0));
        int fx = first.x & 0x7f;
        int len = Math.max(1, Math.min(lengthSteps, Song.MAX_NOTE_X - fx + 1));
        if (len == note.lengthSteps()) return null;
        int count = note.indices.size();
        if (count >= 2)
        {
            int prevX = notes.get(note.indices.get(count - 2)).x & 0x7f;
            if (count > 2 && fx + len - 1 <= prevX)
                return "This chained note has points in the way; shorten it in game, or delete and redraw it.";
        }
        begin();
        int lastIndex = note.indices.get(count - 1);
        if (count == 1)
        {
            if (len > 1)
            {
                first.end = false;
                Note end = copy(first);
                end.x = fx + len - 1;
                end.end = true;
                end.triplet = false;
                notes.add(note.indices.get(0) + 1, end);
            }
        }
        else if (len == 1 && count == 2)
        {
            notes.remove(lastIndex);
            first.end = true;
        }
        else
        {
            Note last = notes.get(lastIndex);
            last.x = fx + len - 1;
        }
        changed(true);
        return null;
    }

    // ------------------------------------------------------------------ track / song settings

    public String setTempo(float bpm)
    {
        if (!(bpm > 0 && bpm <= 1000)) return "Tempo must be between 1 and 1000 BPM.";
        if (this.song.sequencerThings.isEmpty()) return "This song has no sequencer to hold a tempo.";
        begin();
        for (Thing t : this.song.sequencerThings)
        {
            PSequencer s = t.getPart(Part.SEQUENCER);
            if (s != null) s.tempo = bpm;
        }
        changed(true);
        return null;
    }

    public String setInstrument(Song.Track track, ResourceDescriptor descriptor, LoadedInstrument loaded)
    {
        if (descriptor == null) return "No instrument chosen.";
        begin();
        for (Placement p : track.placements) p.instrument().instrument = descriptor;
        track.instrument = loaded;
        changed(true);
        return null;
    }

    public String setLevel(Song.Track track, float level)
    {
        begin();
        for (Placement p : track.placements) p.instrument().level = Math.max(0, Math.min(1, level));
        changed(true);
        return null;
    }

    public String setPan(Song.Track track, float pan)
    {
        begin();
        for (Placement p : track.placements) p.instrument().pan = Math.max(0, Math.min(1, pan));
        changed(true);
        return null;
    }
}
