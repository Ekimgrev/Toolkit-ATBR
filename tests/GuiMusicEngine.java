import configurations.Config;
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
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import org.joml.Vector2f;
import toolkit.functions.OpenMusicEngine;
import toolkit.musicengine.MusicEngineFrame;
import toolkit.musicengine.PianoRoll;
import toolkit.musicengine.Song;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/**
 * Music Engine GUI test under xvfb:
 *   xvfb-run -a -s "-screen 0 1600x1000x24" java -cp toolkit.jar tests/GuiMusicEngine.java [screenshot.png]
 * Tools > Music Engine... opens the window; right-click a plan with a sequencer > Open in Music Engine loads it with
 * the sounds from the loaded data; piano-roll mouse editing + undo; the standalone program (--wav, as a separate
 * process). Uses a synthetic song; Mike's private sequencer.bin + instrument pack are used for the screenshot when
 * present (never copied or committed).
 */
public class GuiMusicEngine
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;
    static final File PRIVATE_SONG = new File("/workspace/music-debug/sequencer.bin");
    static final File PRIVATE_PACK = new File("/workspace/music-debug/sf2/input-full.bin");
    static final Revision REV = new Revision(0x021803f9, 0x4d5a, 0x000c);

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static byte[] sineWav()
    {
        int rate = 48000, n = rate / 2;
        ByteBuffer b = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + n * 2).put("WAVE".getBytes());
        b.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        b.put("data".getBytes()).putInt(n * 2);
        for (int i = 0; i < n; i++) b.putShort((short) Math.round(Math.sin(2 * Math.PI * 440 * i / rate) * 20000 * (1 - i / (double) n)));
        return b.array();
    }

    static Thing instrument(int uid, Note... notes)
    {
        Thing t = new Thing(uid);
        PInstrument p = new PInstrument();
        p.instrument = new ResourceDescriptor(new GUID(990300), ResourceType.INSTRUMENT);
        p.notes.addAll(Arrays.asList(notes));
        t.setPart(Part.INSTRUMENT, p);
        return t;
    }

    static Note note(int x, int y)
    {
        Note n = new Note(x, y);
        n.end = true;
        return n;
    }

    static File syntheticMod(File dir) throws Exception
    {
        RInstrument rinst = new RInstrument();
        rinst.getSampleGUIDs()[0] = new GUID(990301);
        rinst.getSamples()[0].baseNote = 69;
        int[] splits = rinst.getSplitNotes();
        splits[0] = 127;
        for (int i = 1; i < splits.length; i++) splits[i] = 0;
        for (int i = 0; i < RInstrument.MAX_PARAMS; i++) rinst.getParams()[i] = new Vector2f(0, 0);
        rinst.getParams()[24] = new Vector2f(0.5f, 0.5f);
        Thing seq = new Thing(1);
        PSequencer ps = new PSequencer();
        ps.tempo = 140;
        ps.musicSequencer = true;
        seq.setPart(Part.SEQUENCER, ps);
        PMicrochip chip = new PMicrochip();
        chip.name = "GUI Song";
        chip.circuitBoardThing = new Thing(2);
        Thing a = instrument(3, note(0, 60), note(4, 64), note(8, 67), note(12, 72));
        CompactComponent c = new CompactComponent();
        c.thing = a;
        c.x = 52.5f;
        c.y = -52.5f;
        c.scaleX = 1;
        chip.components = new CompactComponent[] { c };
        seq.setPart(Part.MICROCHIP, chip);
        RPlan plan = new RPlan(REV, (byte) 0, new Thing[] { seq, chip.circuitBoardThing, a }, (cwlib.structs.inventory.InventoryItemDetails) null);
        Mod mod = new Mod();
        mod.add("gamedata/audio/music/instruments/synth/sine_wave.rinst", SerializedResource.compress(rinst.build(REV, (byte) 0)), new GUID(990300));
        mod.add("gamedata/audio/music/samples/test/sine.smp", sineWav(), new GUID(990301));
        mod.add("gui-song.plan", SerializedResource.compress(plan.build(REV, (byte) 0)), new GUID(990302));
        File f = new File(dir, "gui-song.mod");
        mod.save(f);
        return f;
    }

    static JMenuItem findNamed(MenuElement e, String name)
    {
        for (MenuElement s : e.getSubElements())
        {
            if (s instanceof JMenuItem i && name.equals(i.getName())) return i;
            JMenuItem r = findNamed(s, name);
            if (r != null) return r;
        }
        return null;
    }

    static FileNode find(FileNode n, String name)
    {
        if (n.getEntry() != null && name.equals(n.getEntry().getName())) return n;
        for (int i = 0; i < n.getChildCount(); i++) { FileNode f = find((FileNode) n.getChildAt(i), name); if (f != null) return f; }
        return null;
    }

    static JMenuItem contextItem(Toolkit tk, FileNode node, String name) throws Exception
    {
        JTree tree = node.getSource().getTree();
        EventQueue.invokeAndWait(() ->
        {
            TreePath path = new TreePath(node.getPath());
            tree.expandPath(path.getParentPath());
            tree.setSelectionPath(path);
        });
        Thread.sleep(800);
        JMenuItem[] found = new JMenuItem[1];
        EventQueue.invokeAndWait(() ->
        {
            try
            {
                var sel = Toolkit.class.getDeclaredField("isTreeRowSelected");
                sel.setAccessible(true);
                sel.setBoolean(tk, true);
                tk.generateEntryContext2(tree);
                var f = Toolkit.class.getDeclaredField("entryContext");
                f.setAccessible(true);
                for (Component comp : ((JPopupMenu) f.get(tk)).getComponents())
                    if (comp instanceof JMenuItem i && name.equals(i.getName())) found[0] = i;
            }
            catch (Exception ex) { throw new RuntimeException(ex); }
        });
        return found[0];
    }

    static void doubleClick(PianoRoll roll, int x, int y) throws Exception
    {
        EventQueue.invokeAndWait(() ->
        {
            long t = System.currentTimeMillis();
            for (MouseEvent e : new MouseEvent[] {
                new MouseEvent(roll, MouseEvent.MOUSE_PRESSED, t, MouseEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1),
                new MouseEvent(roll, MouseEvent.MOUSE_RELEASED, t, 0, x, y, 1, false, MouseEvent.BUTTON1),
                new MouseEvent(roll, MouseEvent.MOUSE_CLICKED, t, 0, x, y, 1, false, MouseEvent.BUTTON1),
                new MouseEvent(roll, MouseEvent.MOUSE_PRESSED, t, MouseEvent.BUTTON1_DOWN_MASK, x, y, 2, false, MouseEvent.BUTTON1),
                new MouseEvent(roll, MouseEvent.MOUSE_RELEASED, t, 0, x, y, 2, false, MouseEvent.BUTTON1),
                new MouseEvent(roll, MouseEvent.MOUSE_CLICKED, t, 0, x, y, 2, false, MouseEvent.BUTTON1) })
                roll.dispatchEvent(e);
        });
    }

    static void drag(PianoRoll roll, int x0, int y0, int x1, int y1) throws Exception
    {
        EventQueue.invokeAndWait(() ->
        {
            long t = System.currentTimeMillis();
            roll.dispatchEvent(new MouseEvent(roll, MouseEvent.MOUSE_PRESSED, t, MouseEvent.BUTTON1_DOWN_MASK, x0, y0, 1, false, MouseEvent.BUTTON1));
            roll.dispatchEvent(new MouseEvent(roll, MouseEvent.MOUSE_DRAGGED, t, MouseEvent.BUTTON1_DOWN_MASK, x1, y1, 1, false, MouseEvent.BUTTON1));
            roll.dispatchEvent(new MouseEvent(roll, MouseEvent.MOUSE_RELEASED, t, 0, x1, y1, 1, false, MouseEvent.BUTTON1));
        });
    }

    public static void main(String[] args) throws Exception
    {
        System.setProperty("musicengine.noprefs", "true");
        File shot = args.length > 0 ? new File(args[0]) : null;
        File work = Files.createTempDirectory("gui-music-engine").toFile();
        File configDir = new File(work, "gui-config");
        configDir.mkdirs();
        Config.path = new File(configDir, "config.json").toPath();
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        File modFile = syntheticMod(work);

        cwlib.singleton.ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Thread.sleep(500);

        // Tools > Music Engine...
        JMenuItem item = findNamed(tk.getJMenuBar(), "musicEngine");
        check(item != null && "Music Engine...".equals(item.getText()), "toolkit: Tools > Music Engine... exists");
        check(item != null && item.getToolTipText() != null && item.getToolTipText().contains("standalone"), "toolkit: menu item has a tooltip");
        if (item != null) EventQueue.invokeAndWait(item::doClick);
        Thread.sleep(500);
        check(OpenMusicEngine.OPEN.size() == 1 && OpenMusicEngine.OPEN.get(0).isShowing(), "toolkit: the Music Engine window opens");
        MusicEngineFrame empty = OpenMusicEngine.OPEN.isEmpty() ? null : OpenMusicEngine.OPEN.get(0);
        check(empty != null && empty.getTitle().contains("Music Engine") && empty.getDefaultCloseOperation() == JFrame.DISPOSE_ON_CLOSE,
            "toolkit: titled Music Engine, closing it doesn't close the Toolkit");
        check(empty != null && empty.library().useToolkitData, "toolkit: uses the Toolkit's loaded game data for instruments");
        if (empty != null) EventQueue.invokeAndWait(empty::dispose);
        Thread.sleep(200);
        check(OpenMusicEngine.OPEN.isEmpty(), "toolkit: closed window is forgotten");

        // Right-click a plan with a sequencer > Open in Music Engine
        Mod[] loaded = new Mod[1];
        EventQueue.invokeAndWait(() -> { loaded[0] = toolkit.functions.ModCallbacks.loadMod(modFile); tk.addTab(loaded[0]); tk.updateWorkspace(); });
        Thread.sleep(500);
        FileNode plan = find(loaded[0].getRoot(), "gui-song.plan");
        FileNode smp = find(loaded[0].getRoot(), "sine.smp");
        JMenuItem open = plan == null ? null : contextItem(tk, plan, "openInMusicEngine");
        check(open != null && open.getToolTipText() != null, "toolkit: right-click plan > Open in Music Engine");
        check(smp == null || contextItem(tk, smp, "openInMusicEngine") == null, "toolkit: not offered on a sample");
        if (open != null)
        {
            contextItem(tk, plan, "openInMusicEngine");
            EventQueue.invokeAndWait(open::doClick);
            Thread.sleep(500);
        }
        MusicEngineFrame fromEntry = OpenMusicEngine.OPEN.isEmpty() ? null : OpenMusicEngine.OPEN.get(0);
        Song s = fromEntry == null ? null : fromEntry.song();
        check(s != null && s.tracks.size() == 1 && s.noteCount() == 4, "open in music engine: song loaded (1 track, 4 notes)");
        check(s != null && s.tracks.get(0).instrument.playable(), "open in music engine: instrument found in the loaded mod");
        check(s != null && fromEntry.render().peak() > 0.05, "open in music engine: renders sound");

        // Piano roll editing with the mouse + undo
        if (s != null)
        {
            MusicEngineFrame f = fromEntry;
            PianoRoll roll = f.pianoRoll();
            JToggleButton edit = (JToggleButton) findComponent(f, "editNotes");
            EventQueue.invokeAndWait(edit::doClick);
            check(roll.editing(), "edit: Edit notes turns on editing");
            int x = roll.xOfTick(20 * Song.TICKS_PER_STEP) + 3, y = roll.yOfPitch(65) + 3;
            doubleClick(roll, x, y);
            check(s.noteCount() == 5 && s.edited, "edit: double-click adds a note (" + s.noteCount() + ")");
            check(f.getTitle().startsWith("*"), "edit: title shows unsaved changes");
            Song.SongNote n = s.tracks.get(0).notes().stream().filter(q -> q.startStep() == 20).findFirst().orElse(null);
            check(n != null && n.pitch == 65, "edit: new note at step 20, F4");
            int nx = roll.xOfTick(n.onTick) + 2, ny = roll.yOfPitch(65) + 3;
            drag(roll, nx, ny, nx + (int) (3 * roll.pixelsPerStep), ny - 2 * PianoRoll.KEY_HEIGHT);
            check(s.tracks.get(0).notes().stream().anyMatch(q -> q.startStep() == 23 && q.pitch == 67), "edit: drag moves it to step 23, G4");
            JMenuItem undo = findNamed(f.getJMenuBar(), "undo");
            EventQueue.invokeAndWait(undo::doClick);
            EventQueue.invokeAndWait(undo::doClick);
            check(s.noteCount() == 4 && !s.edited, "edit: Edit > Undo twice restores the song");
            EventQueue.invokeAndWait(f::dispose);
        }

        // Standalone program as a separate process (no window: --wav)
        File wav = new File(work, "cli.wav");
        Process p = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp", System.getProperty("java.class.path"),
            "executables.MusicEngine", modFile.getPath(), "--wav", wav.getPath(), "--midi", new File(work, "cli.mid").getPath())
            .redirectErrorStream(true).start();
        String outText = new String(p.getInputStream().readAllBytes());
        check(p.waitFor() == 0 && wav.length() > 44 && new File(work, "cli.mid").length() > 0, "standalone: --wav / --midi render without a window: " + outText.trim().replace('\n', ' '));

        // Standalone window + screenshot
        boolean priv = PRIVATE_SONG.isFile() && PRIVATE_PACK.isFile();
        MusicEngineFrame[] sa = new MusicEngineFrame[1];
        EventQueue.invokeAndWait(() ->
        {
            sa[0] = executables.MusicEngine.open(priv ? PRIVATE_SONG : modFile, priv ? List.of(PRIVATE_PACK) : List.of(), false);
            sa[0].setSize(1400, 860);
            sa[0].setLocation(0, 0);
            sa[0].setVisible(true);
        });
        Thread.sleep(800);
        MusicEngineFrame f = sa[0];
        check(f.song() != null && !f.song().tracks.isEmpty(), "standalone: song opened" + (priv ? " (private sequencer.bin)" : " (synthetic)"));
        if (priv)
        {
            int bass = 0;
            for (int i = 0; i < f.song().tracks.size(); i++) if (f.song().tracks.get(i).instrumentName().contains("Bass")) bass = i;
            int sel = bass;
            EventQueue.invokeAndWait(() -> f.selectTrack(sel));
            Thread.sleep(500);
            JTable synth = (JTable) findComponent(f, "synthSettings");
            check(synth != null && synth.getRowCount() == 27, "standalone: Synth settings lists all 27 parameters");
        }
        if (shot != null)
        {
            shot.getAbsoluteFile().getParentFile().mkdirs();
            Rectangle[] r = new Rectangle[1];
            EventQueue.invokeAndWait(() -> { f.toFront(); r[0] = f.getBounds(); });
            Thread.sleep(800);
            ImageIO.write(new Robot().createScreenCapture(r[0]), "png", shot);
            OUT.println("  screenshot " + shot);
        }
        EventQueue.invokeAndWait(f::dispose);
        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static Component findComponent(Container c, String name)
    {
        for (Component k : c.getComponents())
        {
            if (name.equals(k.getName())) return k;
            if (k instanceof Container kc)
            {
                Component r = findComponent(kc, name);
                if (r != null) return r;
            }
        }
        return null;
    }
}
