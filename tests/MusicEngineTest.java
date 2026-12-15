import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.resources.RInstrument;
import cwlib.resources.RPlan;
import cwlib.structs.instrument.Note;
import cwlib.structs.things.Thing;
import cwlib.structs.things.components.CompactComponent;
import cwlib.structs.things.parts.PInstrument;
import cwlib.structs.things.parts.PMicrochip;
import cwlib.structs.things.parts.PSequencer;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.types.mods.ModPlatform;
import org.joml.Vector2f;
import toolkit.musicengine.*;
import toolkit.utilities.music.InstrumentNames;
import toolkit.utilities.music.MusicSequencerMidiExport;

import javax.sound.midi.*;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.*;

/**
 * Music Engine (no window):
 *   java -cp toolkit.jar tests/MusicEngineTest.java [out-dir]
 * A synthetic song (sine sample, plan with a sequencer, packed in a mod; no game files) always runs: render
 * (pitch, length, pan, no clipping), edits + undo, Save As, lossless round trip, Export to Game, MIDI.
 * Mike's private sequencer.bin and instrument pack are used when present (never copied or committed); out-dir gets
 * engine-render.wav from them.
 */
public class MusicEngineTest
{
    static int failures = 0, skipped = 0;
    static final File PRIVATE_SONG = new File("/workspace/music-debug/sequencer.bin");
    static final File PRIVATE_PACK = new File("/workspace/music-debug/sf2/input-full.bin");
    static final Revision REV = new Revision(0x021803f9, 0x4d5a, 0x000c);
    static final long RINST = 990200, SMP = 990201;

    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static byte[] sineWav(double hz, double seconds, int rate, boolean loop)
    {
        int n = (int) (seconds * rate);
        int extra = loop ? 68 : 0;
        ByteBuffer b = ByteBuffer.allocate(44 + n * 2 + extra).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + n * 2 + extra).put("WAVE".getBytes());
        b.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        if (loop)
        {
            // loop the last 100 whole cycles
            int period = (int) Math.round(rate / hz);
            int loopEnd = n - 1, loopStart = n - 100 * period;
            b.put("smpl".getBytes()).putInt(60);
            for (int i = 0; i < 7; i++) b.putInt(0);
            b.putInt(1).putInt(0);
            b.putInt(0).putInt(0).putInt(loopStart).putInt(loopEnd).putInt(0).putInt(0);
        }
        b.put("data".getBytes()).putInt(n * 2);
        for (int i = 0; i < n; i++) b.putShort((short) Math.round(Math.sin(2 * Math.PI * hz * i / rate) * 20000));
        return b.array();
    }

    static Note note(int x, int y, int vol, boolean end)
    {
        Note n = new Note(x, y);
        n.volume = vol;
        n.end = end;
        return n;
    }

    static Thing instrument(int uid, long guid, float pan, Note... notes)
    {
        Thing t = new Thing(uid);
        PInstrument p = new PInstrument();
        p.instrument = new ResourceDescriptor(new GUID(guid), ResourceType.INSTRUMENT);
        p.pan = pan;
        p.notes.addAll(Arrays.asList(notes));
        t.setPart(Part.INSTRUMENT, p);
        return t;
    }

    static CompactComponent comp(Thing t, float col, float row)
    {
        CompactComponent c = new CompactComponent();
        c.thing = t;
        c.x = col * 52.5f;
        c.y = row * 52.5f;
        c.scaleX = 22f / 15;
        return c;
    }

    /**
     * A 120 BPM song: row 1 (centre) plays A4 (one step at 0), A5 (4 steps at step 16); row 2 (hard left) one A4 at
     * step 32. Last note ends at step 33 = 33 * 0.125 s = 4.125 s.
     */
    static File syntheticSong(File dir) throws Exception
    {
        RInstrument rinst = new RInstrument();
        rinst.getSampleGUIDs()[0] = new GUID(SMP);
        rinst.getSamples()[0].baseNote = 69;
        int[] splits = rinst.getSplitNotes();
        splits[0] = 127;
        for (int i = 1; i < splits.length; i++) splits[i] = 0;
        for (int i = 0; i < RInstrument.MAX_PARAMS; i++) rinst.getParams()[i] = new Vector2f(0, 0);
        rinst.getParams()[24] = new Vector2f(0.5f, 0.5f);
        byte[] rinstBytes = SerializedResource.compress(rinst.build(REV, (byte) 0));

        Thing seq = new Thing(1);
        PSequencer ps = new PSequencer();
        ps.tempo = 120;
        ps.musicSequencer = true;
        seq.setPart(Part.SEQUENCER, ps);
        PMicrochip chip = new PMicrochip();
        chip.name = "Synthetic Song";
        chip.circuitBoardThing = new Thing(2);
        Thing a = instrument(3, RINST, 0.5f, note(0, 69, 96, true), note(16, 81, 96, false), note(19, 81, 96, true));
        Thing b = instrument(4, RINST, 0f, note(0, 69, 96, true));
        chip.components = new CompactComponent[] { comp(a, 1, -1), comp(b, 3, -3) };
        seq.setPart(Part.MICROCHIP, chip);
        RPlan plan = new RPlan(REV, (byte) 0, new Thing[] { seq, chip.circuitBoardThing, a, b }, (cwlib.structs.inventory.InventoryItemDetails) null);
        byte[] planBytes = SerializedResource.compress(plan.build(REV, (byte) 0));

        Mod mod = new Mod();
        mod.add("gamedata/audio/music/instruments/synth/sine_wave.rinst", rinstBytes, new GUID(RINST));
        mod.add("gamedata/audio/music/samples/test/sine_a4.smp", sineWav(440, 1.0, 48000, true), new GUID(SMP));
        mod.add("gamedata/test/synthetic_song.plan", planBytes, new GUID(990202));
        File f = new File(dir, "synthetic-song.mod");
        mod.save(f);
        return f;
    }

    /** Zero-crossing frequency of a mono window. */
    static double freq(float[] x, int from, int len)
    {
        int crossings = 0;
        for (int i = from + 1; i < from + len; i++) if (x[i - 1] < 0 && x[i] >= 0) crossings++;
        return crossings * 48000.0 / len;
    }

    static double rms(float[] x, int from, int len)
    {
        double s = 0;
        for (int i = from; i < from + len; i++) s += x[i] * x[i];
        return Math.sqrt(s / len);
    }

    static byte[] payload(byte[] resource) { return new SerializedResource(resource).getStream().getBuffer(); }

    static Map<Integer, Integer> programs(Sequence s)
    {
        Map<Integer, Integer> map = new HashMap<>();
        for (Track t : s.getTracks())
            for (int i = 0; i < t.size(); i++)
                if (t.get(i).getMessage() instanceof ShortMessage m && m.getCommand() == ShortMessage.PROGRAM_CHANGE) map.put(m.getChannel(), m.getData1());
        return map;
    }

    public static void main(String[] args) throws Exception
    {
        File out = args.length > 0 ? new File(args[0]) : Files.createTempDirectory("music-engine").toFile();
        out.mkdirs();
        File work = Files.createTempDirectory("music-engine-work").toFile();
        synthetic(work);
        privateFiles(out, work);
        System.out.println(failures == 0 ? "ALL PASSED" + (skipped > 0 ? " (" + skipped + " skipped)" : "") : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static void synthetic(File work) throws Exception
    {
        File modFile = syntheticSong(work);
        InstrumentLibrary lib = new InstrumentLibrary();
        Song song = SongLoader.load(modFile, lib);
        check(song.tracks.size() == 2, "synthetic: 2 tracks = " + song.tracks.size());
        check(song.noteCount() == 3, "synthetic: 3 notes (chain merged) = " + song.noteCount());
        check(song.bpm() == 120f, "synthetic: tempo 120");
        check(Math.abs(song.seconds() - 4.125) < 1e-6, "synthetic: song length 4.125 s = " + song.seconds());
        check(song.tracks.get(0).instrument.playable(), "synthetic: instrument + sample resolved from the song's mod");
        check(song.tracks.get(0).instrument.zones[0].loops(), "synthetic: sample loop points read from smpl");
        check(InstrumentNames.GM_TABLE.get("sine_wave")[0] == 80, "gm table: sine_wave -> program 80");

        Renderer.Result r = Renderer.render(song);
        check(r.rate == 48000, "render: 48 kHz");
        check(r.seconds() >= 4.125 && r.seconds() < 4.125 + 1.0, "render: length matches tempo (" + r.seconds() + " s)");
        check(r.peak() > 0.05, "render: not silent (peak " + r.peak() + ")");
        check(r.peak() <= Renderer.CEILING + 1e-6, "render: no clipping (peak " + r.peak() + ")");
        // note 1: A4 at 0 s for 0.125 s; note 2: A5 from step 16 = 2.0 s, 4 steps (0.5 s, held on the loop)
        double f1 = freq(r.left, 1000, 4000), f2 = freq(r.left, (int) (2.05 * 48000), 19200);
        check(Math.abs(f1 - 440) < 15, "render: A4 plays at 440 Hz (" + f1 + ")");
        check(Math.abs(f2 - 880) < 15, "render: A5 re-pitched an octave up from the A4 sample (" + f2 + ")");
        check(rms(r.left, (int) (2.4 * 48000), 4800) > 0.05, "render: a note longer than the sample's start keeps sounding on the loop");
        check(rms(r.left, (int) (1.0 * 48000), 4800) < 1e-4, "render: silence between notes (release done)");
        int s3 = (int) (4.0 * 48000) + 500;
        check(rms(r.left, s3, 2000) > 0.05 && rms(r.right, s3, 2000) < 1e-3, "render: pan 0 is hard left");
        File wav = new File(work, "synthetic.wav");
        r.writeWav(wav);
        javax.sound.sampled.AudioInputStream ais = javax.sound.sampled.AudioSystem.getAudioInputStream(wav);
        check(ais.getFormat().getChannels() == 2 && ais.getFormat().getSampleRate() == 48000 && ais.getFrameLength() == r.frames(),
            "wav: stereo 48 kHz, every frame written");
        ais.close();

        // MIDI
        MusicSequencerMidiExport.Result m = MusicSequencerMidiExport.export(song.things, song.name, lib.mergedForExport());
        Sequence seq = MidiSystem.getSequence(new ByteArrayInputStream(m.toBytes()));
        check(m.notes == 3 && m.tracks == 2, "midi: 2 tracks, 3 notes");
        check(programs(seq).containsValue(80), "midi: sine_wave gets GM program 80 from gm-mapping.csv");

        // Lossless round trip
        byte[] original = song.originalData;
        check(Arrays.equals(payload(SongSaver.reserialize(song)), payload(original)), "round trip: re-serialized unedited plan is byte-identical (decompressed)");
        File same = new File(work, "unedited.mod");
        SongSaver.saveAs(song, same);
        Mod reopened = new Mod(same);
        byte[] again = null;
        for (FileDBRow row : reopened) if (row.getPath().endsWith(".plan")) again = reopened.extract(row.getSHA1());
        check(Arrays.equals(again, original), "round trip: Save As of an unedited song keeps the plan's exact bytes");

        // Edits + undo
        SongEditor ed = new SongEditor(song);
        Song.Track t0 = song.tracks.get(0);
        check(ed.addNote(t0, 8, 72, 2) == null && t0.notes().size() == 3, "edit: add a 2-step note");
        Song.SongNote added = null;
        for (Song.SongNote n : t0.notes()) if (n.startStep() == 8) added = n;
        check(added != null && added.lengthSteps() == 2 && added.pitch == 72, "edit: added note is at step 8, C5, 2 steps");
        check(ed.moveNote(added, 2, -1) == null, "edit: move");
        Song.SongNote moved = null;
        for (Song.SongNote n : t0.notes()) if (n.startStep() == 10) moved = n;
        check(moved != null && moved.pitch == 71, "edit: moved to step 10, pitch 71");
        check(ed.resizeNote(moved, 5) == null, "edit: resize");
        Song.SongNote resized = null;
        for (Song.SongNote n : t0.notes()) if (n.startStep() == 10) resized = n;
        check(resized != null && resized.lengthSteps() == 5, "edit: now 5 steps");
        check(ed.resizeNote(resized, 1) == null && t0.notes().stream().anyMatch(n -> n.startStep() == 10 && n.lengthSteps() == 1),
            "edit: resize back to 1 step");
        Song.SongNote first = t0.notes().get(0);
        check(ed.deleteNote(first) == null && t0.notes().size() == 2, "edit: delete");
        check(ed.setTempo(150) == null && song.bpm() == 150f, "edit: tempo 150");
        check(ed.addNote(t0, 300, 60, 1) != null, "edit: a step outside every instrument is refused");
        int undos = 0;
        while (ed.undo()) undos++;
        check(undos == 6 && t0.notes().size() == 2 && song.bpm() == 120f && !song.edited, "undo: back to the loaded song (" + undos + " steps)");
        check(Arrays.equals(payload(SongSaver.reserialize(song)), payload(original)), "undo: re-serializes to the original bytes again");
        ed.redo();
        check(t0.notes().size() == 3, "redo: the added note is back");
        ed.addNote(song.tracks.get(1), 40, 76, 1);

        // Save As (edited) and reload
        File edited = new File(work, "edited.mod");
        SongSaver.saveAs(song, edited);
        Song back = SongLoader.load(edited, new InstrumentLibrary());
        check(back.noteCount() == 5, "save as: reloaded edited mod has 5 notes = " + back.noteCount());
        check(back.tracks.get(1).notes().stream().anyMatch(n -> n.pitch == 76 && n.startStep() == 40), "save as: the new note is in the saved plan");
        check(modFile.length() > 0 && !Arrays.equals(Files.readAllBytes(modFile.toPath()), Files.readAllBytes(edited.toPath())), "save as: original mod untouched");

        // Export to game
        File game = new File(work, "export.mod");
        GUID guid = SongSaver.exportToGame(back, game, "My Song");
        Mod gm = new Mod(game);
        check(gm.getConfig().getPlatform() == ModPlatform.PS4, "export to game: platform PS4");
        FileDBRow planRow = gm.get(guid);
        check(planRow != null && guid.getValue() != 990202, "export to game: plan has a fresh GUID " + guid);
        check(gm.get(new GUID(SMP)) != null && gm.get(new GUID(RINST)) != null, "export to game: the song mod's instrument and sample come along");
        Song fromGame = SongLoader.load(game, new InstrumentLibrary());
        check(fromGame.noteCount() == 5 && fromGame.tracks.get(0).instrument.playable(), "export to game: the exported mod opens and plays");
    }

    static void privateFiles(File out, File work) throws Exception
    {
        if (!PRIVATE_SONG.isFile() || !PRIVATE_PACK.isFile())
        {
            System.out.println("SKIP private sequencer.bin / instrument pack not present");
            skipped++;
            return;
        }
        InstrumentLibrary lib = new InstrumentLibrary();
        lib.addFile(PRIVATE_PACK);
        Song song = SongLoader.load(PRIVATE_SONG, lib);
        check(song.tracks.size() == 10, "private: 10 tracks = " + song.tracks.size());
        int noSound = 0;
        for (Song.Track t : song.tracks) if (!t.instrument.playable()) noSound++;
        check(noSound == 0, "private: every track's instrument has samples from the pack");
        double expected = song.lastTick() * 60.0 / (song.bpm() * Song.PPQ);
        check(Math.abs(song.seconds() - 64.0) < 0.01, "private: 240 BPM song is 64 s = " + song.seconds());
        long t0 = System.currentTimeMillis();
        Renderer.Result r = Renderer.render(song);
        System.out.println("  rendered in " + (System.currentTimeMillis() - t0) + " ms, " + r.seconds() + " s, rms " + r.rms() + ", raw peak " + r.rawPeak);
        check(r.seconds() >= expected && r.seconds() <= expected + Renderer.MAX_VOICE_SECONDS / 3 + 1, "private: audio length matches the tempo (" + r.seconds() + " s)");
        check(r.rms() > 0.01, "private: not silent (rms " + r.rms() + ")");
        check(r.peak() <= Renderer.CEILING + 1e-6, "private: no clipping (peak " + r.peak() + ")");
        check(r.silentNotes <= r.notes / 100, "private: at most 1% silent notes (" + r.silentNotes + "/" + r.notes + ")");
        r.writeWav(new File(out, "engine-render.wav"));

        MusicSequencerMidiExport.Result m = MusicSequencerMidiExport.export(song.things, song.name, lib.mergedForExport());
        Sequence seq = MidiSystem.getSequence(new ByteArrayInputStream(m.toBytes()));
        check(m.tracks == 10 && m.notes > 1800, "private midi: 10 tracks, " + m.notes + " notes");
        Set<Integer> progs = new HashSet<>(programs(seq).values());
        boolean allMapped = true;
        for (Song.Track t : song.tracks)
        {
            int[] want = t.instrument.info.path == null ? null : InstrumentNames.GM_TABLE.get(InstrumentNames.stem(t.instrument.info.path));
            if (want == null) { allMapped = false; continue; }
            if (want[1] != 128 && !progs.contains(want[0])) allMapped = false;
        }
        check(allMapped, "private midi: every track's GM program matches gm-mapping.csv");
        m.write(new File(out, "engine-export.mid"));

        check(Arrays.equals(payload(SongSaver.reserialize(song)), payload(song.originalData)),
            "private round trip: re-serialized sequencer.bin plan is byte-identical (decompressed)");
        File copy = new File(work, "private-copy.mod");
        SongSaver.saveAs(song, copy);
        Mod reopened = new Mod(copy);
        boolean same = false;
        for (FileDBRow row : reopened) if (row.getGUID() != null && row.getGUID().equals(song.modRow.getGUID())) same = Arrays.equals(reopened.extract(row.getSHA1()), song.originalData);
        check(same, "private round trip: Save As unedited keeps the plan's exact bytes");
        copy.delete();
    }
}
