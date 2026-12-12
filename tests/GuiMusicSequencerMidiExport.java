import cwlib.enums.Part;
import cwlib.types.databases.FileDBRow;
import cwlib.enums.ResourceType;
import cwlib.structs.instrument.Note;
import cwlib.structs.things.Thing;
import cwlib.structs.things.components.CompactComponent;
import cwlib.structs.things.parts.PInstrument;
import cwlib.structs.things.parts.PMicrochip;
import cwlib.structs.things.parts.PSequencer;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.resources.RPlan;
import cwlib.types.swing.FileNode;
import javax.swing.tree.TreePath;
import javax.swing.*;
import java.awt.Component;
import java.awt.EventQueue;
import toolkit.windows.Toolkit;
import configurations.Config;
import toolkit.utilities.music.DrumKitMapper;
import toolkit.utilities.music.MusicSequencerMidiExport;
import cwlib.resources.RInstrument;
import cwlib.types.SerializedResource;
import cwlib.types.data.Revision;
import cwlib.types.mods.Mod;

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
    static final java.io.PrintStream OUT = System.out;
    static final File PRIVATE = new File("/workspace/music-debug/sequencer.bin");


    // ---- right-click menu only on plans with a Music Sequencer
    static byte[] planBytes(Thing... things) throws Exception
    {
        RPlan plan = new RPlan(new Revision(0x021803f9, 0x4d5a, 0x000c), (byte) 0, things, (cwlib.structs.inventory.InventoryItemDetails) null);
        return SerializedResource.compress(plan.build(new Revision(0x021803f9, 0x4d5a, 0x000c), (byte) 0));
    }

    static FileNode find(FileNode n, String name)
    {
        if (n.getEntry() != null && name.equals(n.getEntry().getName())) return n;
        for (int i = 0; i < n.getChildCount(); i++) { FileNode f = find((FileNode) n.getChildAt(i), name); if (f != null) return f; }
        return null;
    }

    static boolean menuHasMidi(Toolkit tk, FileNode node) throws Exception
    {
        JTree tree = node.getSource().getTree();
        EventQueue.invokeAndWait(() ->
        {
            TreePath path = new TreePath(node.getPath());
            tree.expandPath(path.getParentPath());
            tree.setSelectionPath(path);
        });
        Thread.sleep(800);
        boolean[] has = new boolean[1];
        EventQueue.invokeAndWait(() ->
        {
            java.lang.reflect.Field sel;
            try { sel = Toolkit.class.getDeclaredField("isTreeRowSelected"); } catch (Exception ex) { throw new RuntimeException(ex); }
            sel.setAccessible(true);
            try { sel.setBoolean(tk, true); } catch (Exception ex) { throw new RuntimeException(ex); }
            tk.generateEntryContext2(tree);
            try { has[0] = findItem(tk) != null; } catch (Exception ex) { throw new RuntimeException(ex); }
        });
        return has[0];
    }

    static JMenuItem findItem(Toolkit tk) throws Exception
    {
        var f = Toolkit.class.getDeclaredField("entryContext");
        f.setAccessible(true);
        JPopupMenu menu = (JPopupMenu) f.get(tk);
        return walk(menu.getComponents());
    }

    static JMenuItem walk(Component[] cs)
    {
        for (Component c : cs)
        {
            if (c instanceof JMenu m) { JMenuItem r = walk(m.getMenuComponents()); if (r != null) return r; }
            else if (c instanceof JMenuItem i && i.getText() != null && i.getText().startsWith("Music Sequencer to MIDI")) return i;
        }
        return null;
    }

    static boolean toolsMidiVisible(Toolkit tk) throws Exception
    {
        boolean[] v = new boolean[1];
        EventQueue.invokeAndWait(() ->
        {
            for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
            {
                JMenu m = tk.getJMenuBar().getMenu(i);
                if (m == null || !"Tools".equals(m.getText())) continue;
                for (Component c : m.getMenuComponents())
                    if (c instanceof JMenuItem it && "exportMusicSequencerMidi".equals(it.getName())) v[0] = it.isVisible();
            }
        });
        return v[0];
    }

    /** Ticks/unticks File > Settings > Enable Experimental Features and closes the dialog with OK. */
    static void setExperimentalViaSettings(boolean on) throws Exception
    {
        toolkit.windows.managers.SettingsManager[] dlg = new toolkit.windows.managers.SettingsManager[1];
        EventQueue.invokeLater(() -> { dlg[0] = new toolkit.windows.managers.SettingsManager(Toolkit.INSTANCE); dlg[0].setVisible(true); });
        JCheckBox[] box = new JCheckBox[1];
        JButton[] ok = new JButton[1];
        for (int tries = 0; tries < 40 && dlg[0] == null; tries++) Thread.sleep(100);
        Thread.sleep(500);
        EventQueue.invokeAndWait(() -> { box[0] = (JCheckBox) findNamed(dlg[0], "settingExperimentalFeatures"); ok[0] = (JButton) findNamed(dlg[0], "settingsOk"); });
        check(box[0] != null && "Enable Experimental Features".equals(box[0].getText()), "experimental: Settings has the Enable Experimental Features checkbox");
        if (box[0] == null || ok[0] == null) return;
        EventQueue.invokeAndWait(() -> { box[0].setSelected(on); ok[0].doClick(); });
        Thread.sleep(300);
    }

    static Component findNamed(Component c, String name)
    {
        if (c == null) return null;
        if (name.equals(c.getName())) return c;
        if (c instanceof java.awt.Container k) for (Component ch : k.getComponents()) { Component f = findNamed(ch, name); if (f != null) return f; }
        return null;
    }

    static void guiChecks(String[] args) throws Exception
    {
        File work = java.nio.file.Files.createTempDirectory("gui-music").toFile();
        File configDir = new File(work, "gui-config");
        configDir.mkdirs();
        Config.path = new File(configDir, "config.json").toPath();
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;

        Thing plain = new Thing(1);
        Thing seq = new Thing(1);
        PSequencer ps = new PSequencer(); ps.tempo = 120; ps.musicSequencer = true;
        seq.setPart(Part.SEQUENCER, ps);
        Thing anim = new Thing(1);
        PSequencer pa = new PSequencer(); pa.animationSequencer = true; anim.setPart(Part.SEQUENCER, pa);
        Mod mod = new Mod();
        mod.add("plain.plan", planBytes(plain), new GUID(5001));
        mod.add("music.plan", planBytes(seq, instrument(2, 129084, note(0, 60, 96, true))), new GUID(5002));
        mod.add("animation-sequencer.plan", planBytes(anim), new GUID(5003));
        mod.add("broken.plan", new byte[] { 1, 2, 3, 4, 5 }, new GUID(5004));
        File modFile = new File(work, "plans.mod");
        mod.save(modFile);

        cwlib.singleton.ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Mod[] loaded = new Mod[1];
        EventQueue.invokeAndWait(() -> { loaded[0] = toolkit.functions.ModCallbacks.loadMod(modFile); tk.addTab(loaded[0]); tk.updateWorkspace(); });
        Thread.sleep(500);
        FileNode root = loaded[0].getRoot();
        FileNode nPlain = find(root, "plain.plan"), nMusic = find(root, "music.plan"),
            nAnim = find(root, "animation-sequencer.plan"), nBroken = find(root, "broken.plan");
        check(nPlain != null && nMusic != null, "gui: test plans in the tree");
        check(!MusicSequencerMidiExport.hasMusicSequencer(nPlain.getEntry()), "detect: plain plan -> false");
        check(MusicSequencerMidiExport.hasMusicSequencer(nMusic.getEntry()), "detect: music sequencer plan -> true");
        check(!MusicSequencerMidiExport.hasMusicSequencer(nAnim.getEntry()), "detect: animation sequencer only -> false");
        check(!MusicSequencerMidiExport.hasMusicSequencer(nBroken.getEntry()), "detect: broken plan -> false, no exception");
        // Experimental gating: off by default, so both MIDI export entries are hidden.
        check(!Config.instance.enableExperimentalFeatures, "experimental: off by default");
        check(!toolsMidiVisible(tk), "experimental off: Tools > Export Music Sequencer to MIDI... is hidden");
        check(!menuHasMidi(tk, nMusic), "experimental off: music sequencer plan has no right-click Music Sequencer to MIDI");
        check(!menuHasMidi(tk, nPlain), "experimental off: plain plan has no right-click Music Sequencer to MIDI");
        setExperimentalViaSettings(true);
        check(Config.instance.enableExperimentalFeatures, "experimental: Settings toggle turns it on");
        check(java.nio.file.Files.readString(Config.path).contains("\"enableExperimentalFeatures\": true"), "experimental: saved in config.json");
        check(toolsMidiVisible(tk), "experimental on: Tools > Export Music Sequencer to MIDI... is shown");
        check(!menuHasMidi(tk, nPlain), "menu: plain plan has no Music Sequencer to MIDI");
        check(menuHasMidi(tk, nMusic), "menu: music sequencer plan has Music Sequencer to MIDI");
        check(!menuHasMidi(tk, nAnim), "menu: animation sequencer plan has no Music Sequencer to MIDI");
        check(!menuHasMidi(tk, nBroken), "menu: broken plan has no Music Sequencer to MIDI and no error");
        if (PRIVATE.isFile())
        {
            Mod[] pm = new Mod[1];
            EventQueue.invokeAndWait(() -> { pm[0] = toolkit.functions.ModCallbacks.loadMod(PRIVATE); tk.addTab(pm[0]); tk.updateWorkspace(); });
            Thread.sleep(500);
            FileNode pn = null;
            for (FileDBRow row : pm[0]) if (row.getPath().endsWith(".plan")) pn = find(pm[0].getRoot(), row.getName());
            check(pn != null && menuHasMidi(tk, pn), "menu: sequencer.bin's plan has Music Sequencer to MIDI");
        }
    }


    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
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

    static String[] ARGS;

    public static void main(String[] args) throws Exception
    {
        ARGS = args;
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
            new ArrayList<>(java.util.List.of(seq, chip.circuitBoardThing, sine, sine2, kit, overlap, loose)), "synthetic", null);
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
                    if (m.getCommand() == ShortMessage.NOTE_ON && m.getData1() == 42 && m.getChannel() == 9) drumCh9 = true;
                    if (m.getCommand() == ShortMessage.PITCH_BEND && m.getData2() != 64) bend = true;
                    if (m.getCommand() == ShortMessage.NOTE_OFF && m.getData1() == 40 && bassOff < 0) bassOff = tk;
                }
        check(firstAt0, "synthetic: column 1 starts at tick 0");
        check(at768, "synthetic: board X offset (column 3 = bar 3, tick 768)");
        check(drumCh9, "synthetic: drum kit on channel 10 (standard layout: LBP 36 hi-hat -> GM 42)");
        check(bend, "synthetic: chained pitch change exported as pitch bend");
        check(bassOff == 48, "synthetic: overlapping same pitch cut at the new note-on (tick " + bassOff + ")");
        check(r.lastTick == 768 + 24, "synthetic: duration ends at last note-off (" + r.lastTick + ")");

        // ---- .rinst drum remapping (synthetic kit in an in-memory mod)
        {
            Mod mod = new Mod();
            String base = "gamedata/audio/music/samples/test/";
            String[] smp = { "silence.smp", "crash_1.smp", "tom_low.smp", "tom_high.smp", "snare_1.smp", "kick_1.smp", "snare_2.smp", "weird_thing.smp" };
            RInstrument kitR = new RInstrument();
            int[] splits = kitR.getSplitNotes();
            int[] want = { 87, 84, 60, 48, 36, 30, 24, 12, 0 };
            System.arraycopy(want, 0, splits, 0, 9);
            for (int i = 0; i < 8; i++)
            {
                mod.add(base + smp[i], new byte[] { 1 }, new GUID(900 + i));
                kitR.getSampleGUIDs()[i] = new GUID(900 + i);
            }
            mod.add("gamedata/audio/music/instruments/test/test_kit.rinst",
                SerializedResource.compress(kitR.build(new Revision(0x272), (byte) 0)), new GUID(950));
            // zone 6 [12,24) = snare_2, zone 5 [24,30) = kick_1, zone 4 [30,36) = snare_1, zone 3 [36,48) = tom_high, zone 7 [0,12) = weird
            Thing kitT = instrument(20, 950, note(12, 12, 96, true), note(14, 24, 96, true), note(15, 31, 96, true),
                note(16, 31, 96, true), note(17, 40, 96, true), note(18, 3, 96, true));
            Thing seqK = new Thing(21);
            PSequencer pk = new PSequencer(); pk.tempo = 120; pk.musicSequencer = true; seqK.setPart(Part.SEQUENCER, pk);
            PMicrochip ck = new PMicrochip(); ck.name = "kit"; ck.circuitBoardThing = new Thing(22);
            ck.components = new CompactComponent[] { comp(kitT, 1, -1, 1.4667f) };
            seqK.setPart(Part.MICROCHIP, ck);
            MusicSequencerMidiExport.Result kr = MusicSequencerMidiExport.export(new ArrayList<>(java.util.List.of(seqK, ck.circuitBoardThing, kitT)), "kit", mod);
            DrumKitMapper.Result dm = kr.drumMaps.get("g950");
            System.out.println("kit map: " + (dm == null ? null : dm.notes.keySet() + " -> " + dm.notes.values().stream().map(e -> e.gmNote + "/" + e.family).toList()) + " warnings=" + kr.warnings);
            check(dm != null, "rinst: kit loaded from the mod");
            check(DrumKitMapper.zoneOf(want, 12) == 6 && DrumKitMapper.zoneOf(want, 11) == 7 && DrumKitMapper.zoneOf(want, 87) == 0
                && DrumKitMapper.zoneOf(want, 36) == 3 && DrumKitMapper.zoneOf(want, 35) == 4, "rinst: zones are [lower split, upper split), high to low");
            check(dm != null && dm.map(12) == 38 && dm.map(31) == 40, "rinst: two snare zones -> 38 and 40 (distinct) " + (dm == null ? "" : dm.map(12) + "," + dm.map(31)));
            check(dm != null && dm.map(24) == 36, "rinst: kick zone -> 36");
                        check(dm != null && dm.map(31) != dm.map(12) && dm.map(40) != dm.map(31), "rinst: zones of one family stay distinct");
            check(dm != null && dm.map(40) == 41, "rinst: tom zone -> 41");
            check(dm != null && dm.map(3) == 3, "rinst: unknown sample name keeps its LBP note");
            check(kr.warnings.stream().anyMatch(w -> w.contains("weird_thing")), "rinst: warning for the unknown sample");
            Sequence ks = MidiSystem.getSequence(new ByteArrayInputStream(kr.toBytes()));
            Set<Integer> chNotes = new TreeSet<>();
            StringBuilder marks = new StringBuilder();
            for (Track t : ks.getTracks())
                for (int i = 0; i < t.size(); i++)
                {
                    if (t.get(i).getMessage() instanceof ShortMessage m && m.getCommand() == ShortMessage.NOTE_ON && m.getData2() > 0 && m.getChannel() == 9) chNotes.add(m.getData1());
                    if (t.get(i).getMessage() instanceof MetaMessage mm && mm.getType() == 1) marks.append(new String(mm.getData())).append('\n');
                }
            check(chNotes.equals(new TreeSet<>(java.util.List.of(3, 36, 38, 40, 41))), "rinst: channel 10 notes in the MIDI " + chNotes);
            check(marks.toString().contains("lbp:drummap id=g950 lbp=24 gm=36") && marks.toString().contains("lbp:drumkit id=g950 splits=[87,84,60,48,36,30,24,12,0]"),
                "rinst: drum remap table written as text events");
            // no databases: falls back to the LBP numbers with a warning
            Thing kitB = instrument(23, 148321, note(12, 12, 96, true), note(14, 24, 96, true), note(16, 31, 96, true), note(18, 40, 96, true));
            Thing seqB = new Thing(24);
            seqB.setPart(Part.SEQUENCER, pk);
            PMicrochip cb = new PMicrochip(); cb.name = "kit2"; cb.circuitBoardThing = new Thing(25);
            cb.components = new CompactComponent[] { comp(kitB, 1, -1, 1.4667f) };
            seqB.setPart(Part.MICROCHIP, cb);
            MusicSequencerMidiExport.Result nr = MusicSequencerMidiExport.export(new ArrayList<>(java.util.List.of(seqB, cb.circuitBoardThing, kitB)), "kit2", null);
            DrumKitMapper.Result fb = nr.drumMaps.get("g148321");
            check(fb != null && fb.builtIn && fb.map(12) == 36 && fb.map(24) == 38 && fb.map(40) == 42 && fb.map(31) == 37 && nr.warnings.stream().anyMatch(w -> w.contains("standard LBP drum layout")),
                "rinst: without the .rinst the standard LBP drum layout is used, with a warning");
        }

        // ---- drum kit with many pitches inside one zone (Acoustic Kit style)
        {
            Mod mod = new Mod();
            String base = "gamedata/audio/music/samples/test/";
            String[] smp = { "silence.smp", "crash_1.smp", "hh_closed.smp", "tom_mid.smp", "rim.smp", "snare_1.smp", "kick_1.smp", "h_2.smp" };
            int[] splits = { 87, 84, 60, 48, 36, 30, 24, 12, 0 };
            RInstrument kitR = new RInstrument();
            System.arraycopy(splits, 0, kitR.getSplitNotes(), 0, 9);
            for (int i = 0; i < 8; i++)
            {
                mod.add(base + smp[i], new byte[] { 1 }, new GUID(960 + i));
                kitR.getSampleGUIDs()[i] = new GUID(960 + i);
            }
            mod.add("gamedata/audio/music/instruments/percussion/a_kit_test.rinst",
                SerializedResource.compress(kitR.build(new Revision(0x272), (byte) 0)), new GUID(970));
            int[] kicks = { 12, 14, 16, 17, 20, 21, 23 };
            int[] toms = { 36, 38, 40, 42, 43, 45, 46, 47 };
            int[] hats = { 48, 49, 50, 51 };
            java.util.List<Note> ns = new ArrayList<>();
            int x = 0;
            for (int[] grp : new int[][] { kicks, toms, hats, { 78 } })
                for (int y : grp) ns.add(note(x++, y, 100, true));
            Thing kitT = instrument(30, 970, ns.toArray(new Note[0]));
            Thing seqK = new Thing(31);
            PSequencer pk = new PSequencer(); pk.tempo = 132; pk.musicSequencer = true; seqK.setPart(Part.SEQUENCER, pk);
            PMicrochip ck = new PMicrochip(); ck.name = "big kit"; ck.circuitBoardThing = new Thing(32);
            ck.components = new CompactComponent[] { comp(kitT, 1, -1, 1.4667f) };
            seqK.setPart(Part.MICROCHIP, ck);
            MusicSequencerMidiExport.Result br = MusicSequencerMidiExport.export(new ArrayList<>(java.util.List.of(seqK, ck.circuitBoardThing, kitT)), "bigkit", mod);
            DrumKitMapper.Result bm = br.drumMaps.get("g970");
            StringBuilder kb = new StringBuilder(), tb = new StringBuilder(), hb = new StringBuilder();
            boolean kickOk = bm != null, tomOk = bm != null, hatOk = bm != null, mono = true;
            int prev = -1;
            if (bm != null)
            {
                for (int y : kicks) { int g = bm.map(y); kb.append(y).append("->").append(g).append(' '); if (g != 35 && g != 36) kickOk = false; }
                for (int y : toms)
                {
                    int g = bm.map(y); tb.append(y).append("->").append(g).append(' ');
                    if (!java.util.List.of(41, 43, 45, 47, 48, 50).contains(g)) tomOk = false;
                    if (g == 42 || g == 44 || g < prev) mono = false;
                    prev = g;
                }
                for (int y : hats) { int g = bm.map(y); hb.append(y).append("->").append(g).append(' '); if (g != 42 && g != 44) hatOk = false; }
            }
            OUT.println("big kit kicks: " + kb + "| toms: " + tb + "| hats: " + hb + "| crash 78->" + (bm == null ? "?" : bm.map(78)) + " warnings=" + br.warnings);
            check(kickOk, "big kit: every kick pitch -> GM 35/36, never raw 12-23");
            check(tomOk && mono, "big kit: every tom pitch -> a GM tom, monotonic, never 42/44");
            check(hatOk, "big kit: closed hi-hat pitches -> GM 42/44");
            check(bm != null && (bm.map(78) == 49 || bm.map(78) == 57), "big kit: crash -> GM crash");
            check(br.warnings.stream().noneMatch(w -> w.contains("No free GM") || w.contains("shares it")), "big kit: no overflow or collision warnings " + br.warnings);
            Sequence bs = MidiSystem.getSequence(new ByteArrayInputStream(br.toBytes()));
            boolean rawLeft = false;
            for (Track t : bs.getTracks())
                for (int i = 0; i < t.size(); i++)
                    if (t.get(i).getMessage() instanceof ShortMessage m && m.getCommand() == ShortMessage.NOTE_ON && m.getData2() > 0 && m.getChannel() == 9
                        && !java.util.List.of(35, 36, 38, 40, 41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 57).contains(m.getData1())) rawLeft = true;
            check(!rawLeft, "big kit: channel 10 has only GM drum notes");
            check(bm != null && bm.notes.size() == 20, "big kit: every LBP note is in the drummap table");
        }

        try
        {
            MusicSequencerMidiExport.export(new ArrayList<>(java.util.List.of(new Thing(9))), "empty", null);
            check(false, "no music: error");
        }
        catch (MusicSequencerMidiExport.NoMusicException ex) { check(true, "no music: clean error (" + ex.getMessage() + ")"); }

        // ---- GM program assignments from the user's review
        {
            String[][] want = { { "ray gun", "81" }, { "mosquito", "51" }, { "mime", "38" }, { "worm", "39" },
                { "triangle wave", "82" }, { "sine wave", "80" }, { "pulse wave", "80" }, { "square wave", "80" }, { "robot", "103" } };
            for (String[] w : want)
                check(toolkit.utilities.music.InstrumentNames.gmProgram(w[0]) == Integer.parseInt(w[1]),
                    "gm: " + w[0] + " -> " + w[1] + " (got " + toolkit.utilities.music.InstrumentNames.gmProgram(w[0]) + ")");
            // sine wave instrument exported: CC0 = 8 before program 80
            Thing sineT = instrument(40, 129084, note(0, 60, 96, true));
            Thing triT = instrument(41, 129089, note(0, 62, 96, true));
            Thing seqS = new Thing(42);
            PSequencer psS = new PSequencer(); psS.tempo = 120; psS.musicSequencer = true; seqS.setPart(Part.SEQUENCER, psS);
            PMicrochip ckS = new PMicrochip(); ckS.name = "waves"; ckS.circuitBoardThing = new Thing(43);
            ckS.components = new CompactComponent[] { comp(sineT, 1, -1, 1.4667f), comp(triT, 1, -3, 1.4667f) };
            seqS.setPart(Part.MICROCHIP, ckS);
            MusicSequencerMidiExport.Result sr = MusicSequencerMidiExport.export(new ArrayList<>(java.util.List.of(seqS, ckS.circuitBoardThing, sineT, triT)), "waves", null);
            Sequence ss = MidiSystem.getSequence(new ByteArrayInputStream(sr.toBytes()));
            boolean sineBank = false, triOk = false;
            for (Track t : ss.getTracks())
            {
                int bank = -1, bankTick = -1, prog = -1, progTick = -1;
                for (int i = 0; i < t.size(); i++)
                    if (t.get(i).getMessage() instanceof ShortMessage m)
                    {
                        if (m.getCommand() == ShortMessage.CONTROL_CHANGE && m.getData1() == 0) { bank = m.getData2(); bankTick = (int) t.get(i).getTick(); }
                        if (m.getCommand() == ShortMessage.PROGRAM_CHANGE) { prog = m.getData1(); progTick = (int) t.get(i).getTick(); }
                    }
                String nm = "";
                for (int i = 0; i < t.size(); i++)
                    if (t.get(i).getMessage() instanceof MetaMessage mm && mm.getType() == 3) nm = new String(mm.getData());
                if (nm.contains("g129084")) sineBank = bank == 8 && prog == 80 && bankTick <= progTick;
                if (nm.contains("g129089")) triOk = prog == 82 && bank == -1;
            }
            check(sineBank, "gm: sine wave track has CC0 = 8 before program 80");
            check(triOk, "gm: triangle wave track program 82, no bank select");
        }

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
            DrumKitMapper.Result bm = pr.drumMaps.get("g148321");
            check(bm != null && bm.map(12) == 36 && bm.map(24) == 38 && bm.map(36) == 42 && bm.map(40) == 44,
                "private: baiyon_drums_1 -> kick 36, snare 38, hi-hats 42/44");
            long[] drumCount = new long[128];
            for (Track t : ps2.getTracks())
                for (int i = 0; i < t.size(); i++)
                    if (t.get(i).getMessage() instanceof ShortMessage m && m.getCommand() == ShortMessage.NOTE_ON && m.getData2() > 0 && m.getChannel() == 9) drumCount[m.getData1()]++;
            check(drumCount[36] == 47 && drumCount[38] > 0 && drumCount[42] == 296 && drumCount[44] == 6 && drumCount[12] + drumCount[24] + drumCount[40] == 0,
                "private: channel 10 uses only GM notes 36/38/42/44");
            check(pr.seconds() > 10 && pr.seconds() <= 3360 / 52.5 * 4 * 60 / 240 + 1, "private: duration within the board");
        }
        else OUT.println("SKIP private sequencer (not on disk)");

        try { guiChecks(args); } catch (Throwable tt) { tt.printStackTrace(OUT); check(false, "gui checks ran"); }

        OUT.println(failures == 0 ? "ALL PASS" : failures + " FAILURE(S)");
        System.exit(failures == 0 ? 0 : 1);
    }
}
