package toolkit.musicengine;

import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.resources.RLevel;
import cwlib.resources.RPlan;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PInstrument;
import cwlib.structs.things.parts.PMicrochip;
import cwlib.structs.things.parts.PSequencer;
import cwlib.structs.things.parts.PWorld;
import cwlib.types.SerializedResource;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import toolkit.utilities.music.InstrumentNames;
import toolkit.utilities.music.MusicSequencerMidiExport;
import toolkit.utilities.music.MusicSequencerMidiExport.Placement;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Opens songs: a .plan / level .bin, a .mod (first plan or level with music), or a Toolkit entry. */
public final class SongLoader
{
    private SongLoader() { }

    public static final class NoMusicException extends Exception
    {
        public NoMusicException(String message) { super(message); }
    }

    public static Song load(File file, InstrumentLibrary library) throws Exception
    {
        byte[] data = Files.readAllBytes(file.toPath());
        boolean zip = data.length > 4 && data[0] == 'P' && data[1] == 'K';
        if (zip || file.getName().toLowerCase(Locale.ROOT).endsWith(".mod"))
        {
            Mod mod = new Mod(file);
            library.addSource(mod, file.getName());
            for (FileDBRow row : mod)
            {
                String path = row.getPath() == null ? "" : row.getPath().toLowerCase(Locale.ROOT);
                if (!(path.endsWith(".plan") || path.endsWith(".bin") || path.endsWith(".lvl"))) continue;
                byte[] bytes;
                try { bytes = mod.extract(row.getSHA1()); } catch (Exception ex) { continue; }
                Song song;
                try { song = parse(bytes); } catch (Exception ex) { continue; }
                if (song == null || !MusicSequencerMidiExport.hasMusic(song.things)) continue;
                song.kind = Song.Kind.MOD;
                song.file = file;
                song.modRow = row;
                song.name = MusicSequencerMidiExport.baseName(file.getName());
                build(song, library);
                return song;
            }
            throw new NoMusicException(file.getName() + " has no plan or level with a Music Sequencer or instruments.");
        }
        Song song;
        try { song = parse(data); }
        catch (Exception ex) { throw new NoMusicException(file.getName() + " isn't a plan or level LBP can load: " + ex.getMessage()); }
        if (song == null) throw new NoMusicException(file.getName() + " isn't a plan or level.");
        if (!MusicSequencerMidiExport.hasMusic(song.things))
            throw new NoMusicException(file.getName() + " has no Music Sequencer or instruments.");
        song.kind = Song.Kind.RESOURCE_FILE;
        song.file = file;
        song.name = MusicSequencerMidiExport.baseName(file.getName());
        build(song, library);
        return song;
    }

    /** A Toolkit database / archive entry (its bytes already extracted). */
    public static Song load(FileEntry entry, byte[] data, InstrumentLibrary library) throws Exception
    {
        Song song = parse(data);
        if (song == null) throw new NoMusicException(entry.getName() + " isn't a plan or level.");
        if (!MusicSequencerMidiExport.hasMusic(song.things))
            throw new NoMusicException(entry.getName() + " has no Music Sequencer or instruments.");
        if (entry.getSource() instanceof FileDB db) library.addSource(db, entry.getName());
        song.kind = Song.Kind.TOOLKIT_ENTRY;
        song.entry = entry;
        song.name = MusicSequencerMidiExport.baseName(entry.getName());
        build(song, library);
        return song;
    }

    /** Parses plan / level bytes; null when it's neither. Keeps the bytes and the parsed objects. */
    public static Song parse(byte[] data)
    {
        SerializedResource res = new SerializedResource(data);
        Song song = new Song();
        song.originalData = data;
        song.resource = res;
        if (res.getResourceType() == ResourceType.PLAN)
        {
            song.plan = res.loadResource(RPlan.class);
            song.planThings = song.plan.getThings();
            song.things = new ArrayList<>(Arrays.asList(song.planThings));
            return song;
        }
        if (res.getResourceType() == ResourceType.LEVEL)
        {
            song.level = res.loadResource(RLevel.class);
            PWorld world = song.level.worldThing == null ? null : song.level.worldThing.getPart(Part.WORLD);
            if (world == null) return null;
            song.things = world.things;
            return song;
        }
        return null;
    }

    /** Finds the sequencers and groups their instruments into tracks (same rules as the MIDI export). */
    public static void build(Song song, InstrumentLibrary library)
    {
        song.tracks.clear();
        song.sequencerThings.clear();
        Set<Thing> used = new HashSet<>();
        List<List<Placement>> groups = new ArrayList<>();
        List<String> groupNames = new ArrayList<>();
        for (Thing t : song.things)
        {
            if (t == null) continue;
            PSequencer s = t.getPart(Part.SEQUENCER);
            PMicrochip chip = t.getPart(Part.MICROCHIP);
            if (s == null || chip == null) continue;
            List<Placement> list = MusicSequencerMidiExport.placements(t, chip, song.things);
            if (!s.musicSequencer && list.isEmpty()) continue;
            song.sequencerThings.add(t);
            if (list.isEmpty()) continue;
            for (Placement p : list) used.add(p.thing());
            groups.add(list);
            groupNames.add(MusicSequencerMidiExport.chipName(t));
        }
        List<Placement> loose = new ArrayList<>();
        for (Thing t : song.things)
        {
            if (t == null || used.contains(t)) continue;
            PInstrument inst = t.getPart(Part.INSTRUMENT);
            if (inst != null) loose.add(new Placement(t, inst, 0, 0, 1, 0, 0));
        }
        if (!loose.isEmpty())
        {
            groups.add(loose);
            groupNames.add("Loose instruments");
        }
        float bpm = song.bpm();
        for (Thing t : song.sequencerThings)
        {
            PSequencer s = t.getPart(Part.SEQUENCER);
            if (s.tempo > 0 && s.tempo != bpm)
                song.warnings.add("Sequencer \"" + MusicSequencerMidiExport.chipName(t) + "\" is at " + s.tempo + " BPM; played at " + bpm + " BPM.");
        }
        if (groupNames.size() == 1 && !groupNames.get(0).startsWith("Sequencer ") && !groupNames.get(0).equals("Loose instruments"))
            song.name = groupNames.get(0);

        for (int g = 0; g < groups.size(); g++)
        {
            LinkedHashMap<String, Song.Track> lanes = new LinkedHashMap<>();
            for (Placement p : groups.get(g))
            {
                InstrumentNames.Info info = library.describe(p.instrument().instrument);
                String key = g + "|" + p.row() + "|" + info.id;
                Song.Track track = lanes.get(key);
                if (track == null)
                {
                    track = new Song.Track(key);
                    int row = Math.round(-p.row());
                    track.row = row > 0 ? (row + 1) / 2 : 1;
                    lanes.put(key, track);
                }
                track.placements.add(p);
            }
            for (Song.Track track : lanes.values())
            {
                track.instrument = library.load(track.descriptor());
                track.name = (groups.size() > 1 ? groupNames.get(g) + " - " : "") + track.instrumentName() + " (row " + track.row + ")";
                if (track.instrument.error != null)
                    song.warnings.add(track.instrumentName() + ": " + track.instrument.error + "; it plays silently.");
                song.tracks.add(track);
            }
        }
    }

    /** Re-resolves every track's instrument (after adding an instrument pack). */
    public static void reloadInstruments(Song song, InstrumentLibrary library)
    {
        song.warnings.removeIf(w -> w.endsWith("it plays silently."));
        for (Song.Track track : song.tracks)
        {
            track.instrument = library.load(track.descriptor());
            if (track.instrument.error != null)
                song.warnings.add(track.instrumentName() + ": " + track.instrument.error + "; it plays silently.");
        }
    }
}
