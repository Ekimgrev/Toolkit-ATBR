package toolkit.musicengine;

import cwlib.resources.RInstrument;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.databases.FileEntry;
import toolkit.utilities.music.MusicSequencerMidiExport;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.prefs.Preferences;

/**
 * The LBP Music Engine window. Used by the standalone {@code executables.MusicEngine} program and by the Toolkit's
 * Tools > Music Engine... / right-click > Open in Music Engine (then the Toolkit's loaded game data is also searched
 * for instruments and samples).
 */
public class MusicEngineFrame extends JFrame
{
    public static final String TITLE = "Music Engine";

    public static final String MIDI_LOSSES = String.join("\n",
        "What a MIDI file can't keep:",
        "- The game's own instrument sounds: MIDI only names a General MIDI program, so a soundfont or synth makes the",
        "  sound (use the LBP3-Instruments-GM soundfont for the closest match; bank numbers select its variants).",
        "- The 27 synth settings of each instrument (attack, filter, stack, drive...).",
        "- Per-note timbre: written as CC74 (brightness), which most synths treat differently.",
        "- Glides: written as pitch bend with a 24-semitone range; overlapping glides on one track share one bend.",
        "- Swing, echo and reverb settings (kept only as text events).",
        "- Drum kits are remapped to General MIDI drum notes on channel 10.",
        "- More than 15 melodic tracks have to share MIDI channels.",
        "Board positions, instrument IDs, levels and pans are kept as text events so nothing is lost for a later import.");

    private final boolean standalone;
    private final InstrumentLibrary library = new InstrumentLibrary();
    private Song song;
    private SongEditor editor;
    private Renderer.Result audio;
    private final Player player = new Player();
    private final javax.swing.Timer playTimer;

    private final PianoRoll roll = new PianoRoll();
    private final TrackModel trackModel = new TrackModel();
    private final JTable tracks = new JTable(this.trackModel);
    private final DefaultTableModel synthModel = new DefaultTableModel(new Object[] { "#", "Setting", "Timbre 0", "Timbre 127", "Used", "Evidence" }, 0)
    {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable synthTable = new JTable(this.synthModel);
    private final DefaultTableModel infoModel = new DefaultTableModel(new Object[] { "Setting", "Value", "Used" }, 0)
    {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable infoTable = new JTable(this.infoModel);
    private final JTextArea warnings = new JTextArea();
    private final JLabel status = new JLabel(" ");
    private final JLabel time = new JLabel("0:00.0 / 0:00.0");
    private final JSlider position = new JSlider(0, 1000, 0);
    private final JSpinner tempo = new JSpinner(new SpinnerNumberModel(120.0, 1.0, 1000.0, 1.0));
    private final JToggleButton editNotes = new JToggleButton("Edit notes");
    private final JCheckBox loop = new JCheckBox("Loop");
    private final JButton play = new JButton("Play"), stop = new JButton("Stop");
    private final JButton exportWav = new JButton("Export WAV..."), exportMidi = new JButton("Export MIDI...");
    private JMenuItem undoItem, redoItem, saveItem, exportGameItem;
    private boolean updating;
    private File lastDir;

    public MusicEngineFrame(boolean standalone, boolean useToolkitData)
    {
        super(TITLE + " - " + toolkit.Launcher.APP_TITLE);
        this.standalone = standalone;
        this.library.useToolkitData = useToolkitData;
        Image icon = toolkit.Launcher.getAppIcon();
        if (icon != null) setIconImage(icon);
        setName("musicEngine");
        setDefaultCloseOperation(standalone ? JFrame.EXIT_ON_CLOSE : JFrame.DISPOSE_ON_CLOSE);
        setJMenuBar(createMenus());

        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        JButton open = button("Open...", "openSong", "Open a plan, level (.bin) or .mod with a Music Sequencer", e -> chooseSong());
        bar.add(open);
        bar.addSeparator();
        setup(this.play, "play", "Play from the position slider (renders the song first)", e -> play());
        setup(this.stop, "stop", "Stop playback", e -> stopPlayback());
        bar.add(this.play);
        bar.add(this.stop);
        this.loop.setName("loop");
        this.loop.setToolTipText("Loop playback (on by default when the sequencer is set to loop)");
        this.loop.addActionListener(e -> this.player.loop = this.loop.isSelected());
        bar.add(this.loop);
        this.position.setName("position");
        this.position.setToolTipText("Playback position");
        this.position.setPreferredSize(new Dimension(220, 24));
        this.position.addChangeListener(e ->
        {
            if (this.updating || this.audio == null) return;
            int frame = (int) ((long) this.position.getValue() * this.audio.frames() / 1000);
            this.player.seek(frame);
            updateTime(frame / (double) this.audio.rate);
        });
        bar.add(this.position);
        this.time.setName("time");
        bar.add(Box.createHorizontalStrut(6));
        bar.add(this.time);
        bar.addSeparator();
        bar.add(new JLabel("Tempo "));
        this.tempo.setName("tempo");
        this.tempo.setToolTipText("Sequencer tempo in BPM (4 steps per beat). Changing it is an edit you can undo");
        this.tempo.setMaximumSize(new Dimension(80, 28));
        this.tempo.addChangeListener(e ->
        {
            if (this.updating || this.editor == null) return;
            String err = this.editor.setTempo(((Number) this.tempo.getValue()).floatValue());
            if (err != null) setStatus(err);
        });
        bar.add(this.tempo);
        bar.addSeparator();
        setup(this.editNotes, "editNotes", "Edit the piano roll: double-click to add a note, drag to move, drag the right edge to " +
            "resize, Delete or right-click to remove", e -> this.roll.setEditing(this.editNotes.isSelected()));
        bar.add(this.editNotes);
        bar.addSeparator();
        setup(this.exportWav, "exportWav", "Render the song to a 48 kHz stereo WAV file (exactly what Play plays)", e -> chooseWav());
        setup(this.exportMidi, "exportMidi", "Export a Standard MIDI file with General MIDI programs (see Help > What MIDI Export Loses)", e -> chooseMidi());
        bar.add(this.exportWav);
        bar.add(this.exportMidi);

        this.tracks.setName("tracks");
        this.tracks.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        this.tracks.setFillsViewportHeight(true);
        this.tracks.getSelectionModel().addListSelectionListener(e ->
        {
            if (e.getValueIsAdjusting()) return;
            Song.Track t = selectedTrack();
            this.roll.setTrack(t);
            showTrackSettings(t);
            if (t != null) SwingUtilities.invokeLater(this.roll::scrollToNotes);
        });
        this.tracks.getColumnModel().getColumn(0).setMaxWidth(46);
        this.tracks.getColumnModel().getColumn(3).setMaxWidth(60);
        this.tracks.getColumnModel().getColumn(4).setMaxWidth(60);
        this.tracks.getColumnModel().getColumn(5).setMaxWidth(60);
        JScrollPane trackScroll = new JScrollPane(this.tracks);
        trackScroll.setPreferredSize(new Dimension(380, 300));

        JScrollPane rollScroll = new JScrollPane(this.roll);
        rollScroll.getVerticalScrollBar().setUnitIncrement(PianoRoll.KEY_HEIGHT * 2);
        this.roll.setStatusSink(this::setStatus);

        this.synthTable.setName("synthSettings");
        this.synthTable.getColumnModel().getColumn(0).setMaxWidth(32);
        this.synthTable.getColumnModel().getColumn(2).setMaxWidth(70);
        this.synthTable.getColumnModel().getColumn(3).setMaxWidth(80);
        this.synthTable.getColumnModel().getColumn(4).setMaxWidth(60);
        this.infoTable.setName("trackSettings");
        this.warnings.setName("warnings");
        this.warnings.setEditable(false);
        JTextArea midi = new JTextArea(MIDI_LOSSES);
        midi.setName("midiLosses");
        midi.setEditable(false);
        JTabbedPane tabs = new JTabbedPane();
        tabs.setName("settingsTabs");
        tabs.addTab("Synth settings", new JScrollPane(this.synthTable));
        tabs.addTab("Track & song", new JScrollPane(this.infoTable));
        tabs.addTab("Warnings", new JScrollPane(this.warnings));
        tabs.addTab("MIDI export", new JScrollPane(midi));
        tabs.setPreferredSize(new Dimension(700, 230));

        JSplitPane right = new JSplitPane(JSplitPane.VERTICAL_SPLIT, rollScroll, tabs);
        right.setResizeWeight(0.65);
        JSplitPane main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, trackScroll, right);
        main.setResizeWeight(0.25);

        this.status.setName("status");
        this.status.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
        JPanel content = new JPanel(new BorderLayout());
        content.add(bar, BorderLayout.NORTH);
        content.add(main, BorderLayout.CENTER);
        content.add(this.status, BorderLayout.SOUTH);
        setContentPane(content);

        this.playTimer = new javax.swing.Timer(50, e -> tick());
        Dimension screen = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
        setSize(Math.min(1280, screen.width - 40), Math.min(820, screen.height - 60));
        setMinimumSize(new Dimension(760, 480));
        setLocationRelativeTo(null);
        updateEnabled();
        setStatus(useToolkitData
            ? "Open a song (File > Open...). Instruments come from the Toolkit's loaded game data and any packs you add."
            : "Open a song (File > Open...). Add your instrument pack with File > Add Instrument Pack... so it has sounds.");
        addWindowListener(new java.awt.event.WindowAdapter()
        {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { player.stop(); }
            @Override public void windowClosed(java.awt.event.WindowEvent e) { player.stop(); playTimer.stop(); }
        });
    }

    // ------------------------------------------------------------------ UI helpers

    private static JButton button(String text, String name, String tip, java.awt.event.ActionListener a)
    {
        JButton b = new JButton(text);
        setup(b, name, tip, a);
        return b;
    }

    private static void setup(AbstractButton b, String name, String tip, java.awt.event.ActionListener a)
    {
        b.setName(name);
        b.setToolTipText(tip);
        b.addActionListener(a);
    }

    private static JMenuItem item(String text, String name, String tip, java.awt.event.ActionListener a)
    {
        JMenuItem i = new JMenuItem(text);
        setup(i, name, tip, a);
        return i;
    }

    private JMenuBar createMenus()
    {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("File");
        file.add(item("Open...", "menuOpen", "Open a plan, level (.bin) or .mod with a Music Sequencer", e -> chooseSong()));
        file.add(item("Add Instrument Pack...", "addInstruments",
            "Add a .mod (eg. from Tools > Pack Game Plans into Mod... in the Toolkit) or .map whose instruments and samples the songs use; remembered for next time",
            e -> chooseInstruments()));
        file.addSeparator();
        this.saveItem = item("Save As...", "saveAs", "Save the edited song as a new file (a copy of its .mod, or a .plan / .bin); the original is never overwritten without asking",
            e -> chooseSaveAs());
        this.saveItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, java.awt.event.InputEvent.CTRL_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        file.add(this.saveItem);
        this.exportGameItem = item("Export to Game (.mod)...", "exportToGame",
            "Write the sequencer as a new PS4 mod (new GUID, platform PS4) to install like any other mod", e -> chooseExportToGame());
        file.add(this.exportGameItem);
        file.addSeparator();
        file.add(item("Export WAV...", "menuExportWav", "Render the song to a 48 kHz stereo WAV file", e -> chooseWav()));
        file.add(item("Export MIDI...", "menuExportMidi", "Export a Standard MIDI file with General MIDI programs", e -> chooseMidi()));
        file.addSeparator();
        file.add(item("Close", "close", "Close the Music Engine", e -> dispose()));
        bar.add(file);

        JMenu edit = new JMenu("Edit");
        this.undoItem = item("Undo", "undo", "Undo the last edit", e -> { if (this.editor != null) this.editor.undo(); });
        this.undoItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Z, java.awt.event.InputEvent.CTRL_DOWN_MASK));
        this.redoItem = item("Redo", "redo", "Redo the last undone edit", e -> { if (this.editor != null) this.editor.redo(); });
        this.redoItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Y, java.awt.event.InputEvent.CTRL_DOWN_MASK));
        edit.add(this.undoItem);
        edit.add(this.redoItem);
        edit.addSeparator();
        edit.add(item("Delete Note", "deleteNote", "Delete the selected note (Edit notes must be on)", e -> this.roll.deleteSelected()));
        edit.add(item("Change Instrument...", "changeInstrument", "Give the selected track a different instrument from the loaded instruments",
            e -> chooseInstrument()));
        bar.add(edit);

        JMenu help = new JMenu("Help");
        help.add(item("What MIDI Export Loses", "midiHelp", "What a MIDI file can't keep from an LBP sequencer",
            e -> JOptionPane.showMessageDialog(this, MIDI_LOSSES, TITLE, JOptionPane.INFORMATION_MESSAGE)));
        help.add(item("About the Synth Settings", "synthHelp", "Which instrument settings the engine plays so far",
            e -> JOptionPane.showMessageDialog(this, synthHelp(), TITLE, JOptionPane.INFORMATION_MESSAGE)));
        bar.add(help);
        return bar;
    }

    private static String synthHelp()
    {
        StringBuilder sb = new StringBuilder("Each instrument stores 27 synth settings (a pair per setting: at timbre 0 and at timbre 127).\n");
        sb.append("Used now: ");
        for (SynthModel.Param p : SynthModel.PARAMS) if (p.applied()) sb.append(p.name()).append(", ");
        sb.append("stack count, samples, key splits, base notes, loops.\n");
        sb.append("The names marked (guess) are educated guesses to be checked against PS4 recordings;\n");
        sb.append("the other settings are shown in the Synth settings tab but not heard yet.");
        return sb.toString();
    }

    public void setStatus(String text)
    {
        this.status.setText(text == null || text.isEmpty() ? " " : text);
    }

    public String statusText() { return this.status.getText(); }

    private void updateEnabled()
    {
        boolean has = this.song != null;
        this.play.setEnabled(has);
        this.stop.setEnabled(has);
        this.exportWav.setEnabled(has);
        this.exportMidi.setEnabled(has);
        this.tempo.setEnabled(has && !this.song.sequencerThings.isEmpty());
        this.editNotes.setEnabled(has);
        this.saveItem.setEnabled(has);
        this.exportGameItem.setEnabled(has);
        this.undoItem.setEnabled(this.editor != null && this.editor.canUndo());
        this.redoItem.setEnabled(this.editor != null && this.editor.canRedo());
        String title = TITLE + " - " + toolkit.Launcher.APP_TITLE;
        if (has) title = (this.song.edited ? "*" : "") + this.song.name + " - " + title;
        setTitle(title);
    }

    // ------------------------------------------------------------------ instrument packs

    public InstrumentLibrary library() { return this.library; }

    private static Preferences prefs()
    {
        if (Boolean.getBoolean("musicengine.noprefs")) return null;
        try { return Preferences.userNodeForPackage(MusicEngineFrame.class); }
        catch (Throwable ex) { return null; }
    }

    /** Re-adds the instrument packs from last time (standalone program). */
    public void loadRememberedPacks()
    {
        Preferences p = prefs();
        if (p == null) return;
        for (String path : p.get("instrumentPacks", "").split("\n"))
        {
            if (path.isBlank() || !new File(path).isFile()) continue;
            try { this.library.addFile(new File(path)); } catch (Exception ignored) { }
        }
    }

    private void rememberPack(File file)
    {
        Preferences p = prefs();
        if (p == null) return;
        List<String> list = new ArrayList<>();
        for (String s : p.get("instrumentPacks", "").split("\n")) if (!s.isBlank() && !s.equals(file.getAbsolutePath())) list.add(s);
        list.add(file.getAbsolutePath());
        while (list.size() > 8) list.remove(0);
        p.put("instrumentPacks", String.join("\n", list));
    }

    /** Adds an instrument pack (.mod / .map); returns null or an error message. */
    public String addInstrumentPack(File file)
    {
        try
        {
            this.library.addFile(file);
            rememberPack(file);
            if (this.song != null)
            {
                SongLoader.reloadInstruments(this.song, this.library);
                this.audio = null;
                refreshAll();
            }
            setStatus("Added instruments from " + file.getName() + ".");
            return null;
        }
        catch (Exception ex)
        {
            String msg = "Couldn't read " + file.getName() + ": " + ex.getMessage();
            setStatus(msg);
            return msg;
        }
    }

    private File choose(String title, String[] exts, String desc, boolean save, String suggested)
    {
        JFileChooser fc = new JFileChooser(this.lastDir);
        fc.setDialogTitle(title);
        fc.setFileFilter(new FileNameExtensionFilter(desc, exts));
        if (suggested != null) fc.setSelectedFile(new File(this.lastDir, suggested));
        int r = save ? fc.showSaveDialog(this) : fc.showOpenDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return null;
        File f = fc.getSelectedFile();
        this.lastDir = f.getParentFile();
        if (save && exts.length > 0 && !f.getName().contains(".")) f = new File(f.getParentFile(), f.getName() + "." + exts[0]);
        return f;
    }

    private void chooseInstruments()
    {
        File f = choose("Add Instrument Pack", new String[] { "mod", "map" }, "Instrument pack (.mod, .map)", false, null);
        if (f == null) return;
        String err = addInstrumentPack(f);
        if (err != null) JOptionPane.showMessageDialog(this, err, TITLE, JOptionPane.WARNING_MESSAGE);
    }

    // ------------------------------------------------------------------ opening

    private void chooseSong()
    {
        File f = choose("Open Song", new String[] { "plan", "bin", "mod", "lvl" }, "Plan, level or mod (.plan, .bin, .mod)", false, null);
        if (f == null) return;
        if (!confirmDiscard()) return;
        String err = openFile(f);
        if (err != null) JOptionPane.showMessageDialog(this, err, TITLE, JOptionPane.WARNING_MESSAGE);
    }

    private boolean confirmDiscard()
    {
        if (this.song == null || !this.song.edited) return true;
        return JOptionPane.showConfirmDialog(this, "Discard the changes to " + this.song.name + "?", TITLE,
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION;
    }

    /** Opens a song file; returns null or the reason it couldn't. */
    public String openFile(File file)
    {
        try
        {
            setSong(SongLoader.load(file, this.library));
            this.lastDir = file.getParentFile();
            return null;
        }
        catch (SongLoader.NoMusicException ex) { setStatus(ex.getMessage()); return ex.getMessage(); }
        catch (Throwable ex)
        {
            String msg = "Couldn't open " + file.getName() + ": " + ex.getMessage();
            setStatus(msg);
            return msg;
        }
    }

    /** Opens a Toolkit entry; returns null or the reason it couldn't. */
    public String openEntry(FileEntry entry, byte[] data)
    {
        try
        {
            setSong(SongLoader.load(entry, data, this.library));
            return null;
        }
        catch (SongLoader.NoMusicException ex) { setStatus(ex.getMessage()); return ex.getMessage(); }
        catch (Throwable ex)
        {
            String msg = "Couldn't open " + entry.getName() + ": " + ex.getMessage();
            setStatus(msg);
            return msg;
        }
    }

    public Song song() { return this.song; }

    public SongEditor editor() { return this.editor; }

    public PianoRoll pianoRoll() { return this.roll; }

    public void setSong(Song song)
    {
        stopPlayback();
        this.song = song;
        this.audio = null;
        this.editor = new SongEditor(song);
        this.editor.addListener(this::onEdited);
        this.roll.setSong(song, this.editor);
        this.loop.setSelected(song.loops());
        this.player.loop = song.loops();
        this.player.seek(0);
        refreshAll();
        if (!song.tracks.isEmpty()) this.tracks.setRowSelectionInterval(0, 0);
        int silent = 0;
        for (Song.Track t : song.tracks) if (t.instrument == null || !t.instrument.playable()) silent++;
        setStatus(String.format(Locale.ROOT, "%s: %d tracks, %d notes, %.0f BPM, %s%s", song.name, song.tracks.size(), song.noteCount(),
            song.bpm(), clock(song.seconds()), silent > 0 ? "  (" + silent + " track(s) without sounds: add an instrument pack)" : ""));
    }

    private void onEdited()
    {
        this.audio = null;
        this.updating = true;
        this.tempo.setValue((double) this.song.bpm());
        this.updating = false;
        this.trackModel.fireTableRowsUpdated(0, Math.max(0, this.trackModel.getRowCount() - 1));
        this.roll.refresh();
        showTrackSettings(selectedTrack());
        updateEnabled();
        updateTime(0);
    }

    private void refreshAll()
    {
        this.updating = true;
        this.tempo.setValue((double) this.song.bpm());
        this.updating = false;
        int sel = this.tracks.getSelectedRow();
        this.trackModel.fireTableDataChanged();
        if (sel >= 0 && sel < this.trackModel.getRowCount()) this.tracks.setRowSelectionInterval(sel, sel);
        this.warnings.setText(String.join("\n", this.song.warnings));
        this.roll.refresh();
        showTrackSettings(selectedTrack());
        updateEnabled();
        updateTime(0);
    }

    public Song.Track selectedTrack()
    {
        int row = this.tracks.getSelectedRow();
        return this.song == null || row < 0 || row >= this.song.tracks.size() ? null : this.song.tracks.get(row);
    }

    public void selectTrack(int index)
    {
        this.tracks.setRowSelectionInterval(index, index);
    }

    private static String fmt(float v) { return String.format(Locale.ROOT, "%.3f", v); }

    private void showTrackSettings(Song.Track t)
    {
        this.synthModel.setRowCount(0);
        this.infoModel.setRowCount(0);
        if (this.song == null) return;
        var seq = this.song.firstSequencer();
        if (t != null)
        {
            RInstrument r = t.instrument == null ? null : t.instrument.rinst;
            for (SynthModel.Param p : SynthModel.PARAMS)
            {
                String a = r == null ? "-" : fmt(r.getParams()[p.index()].x), b = r == null ? "-" : fmt(r.getParams()[p.index()].y);
                this.synthModel.addRow(new Object[] { p.index(), p.name(), a, b, p.applied() ? "yes" : "not yet", p.evidence() });
            }
            LoadedInstrument li = t.instrument;
            info("Instrument", t.instrumentName() + (li != null && li.info.path != null ? "  (" + li.info.path + ")" : ""), "");
            info("Instrument ID", li == null ? "?" : li.info.id, "");
            info("General MIDI program (export)", li == null ? "?" : (li.info.drums ? "drum kit, channel 10" : (li.info.gmProgram + 1) + (li.info.gmBankMsb != 0 ? " bank " + li.info.gmBankMsb : "")), "MIDI");
            if (li != null && li.error != null) info("Problem", li.error, "");
            if (r != null)
            {
                info("Stack (voices)", String.valueOf(r.getNumStack()), "yes");
                info("Arpeggiate", String.valueOf(r.getArpeggiate()), "not yet");
                info("Split notes", java.util.Arrays.toString(r.getSplitNotes()), "yes");
                for (int z = 0; z < li.zones.length; z++)
                {
                    if (li.zonePaths[z] == null && li.zoneErrors[z] == null) continue;
                    var s = r.getSamples()[z];
                    SampleData d = li.zones[z];
                    info("Zone " + z + " sample", (li.zonePaths[z] == null ? "?" : li.zonePaths[z]) + "  base " + s.baseNote + (s.pitched ? "" : " (unpitched)")
                        + (s.fineTune != 0 ? " fine " + s.fineTune : "") + (d == null ? "  MISSING: " + li.zoneErrors[z]
                        : String.format(Locale.ROOT, "  %d Hz %.2fs%s", d.rate, d.seconds(), d.loops() ? " looped" : "")), "yes");
                }
            }
            info("Track level", fmt(t.level()), "yes");
            info("Track pan", fmt(t.pan()), "yes");
            var pi = t.placements.isEmpty() ? null : t.placements.get(0).instrument();
            if (pi != null)
            {
                info("Echo send", fmt(pi.echoSend), "not yet");
                info("Reverb send", fmt(pi.reverbSend), "not yet");
                info("Key / scale", pi.key + " / " + pi.scale, "not applied");
                info("Loops", String.valueOf(pi.loops), "not yet");
            }
            info("Instruments on the board", String.valueOf(t.placements.size()), "");
        }
        if (seq != null)
        {
            info("Song tempo", fmt(seq.tempo) + " BPM", "yes");
            info("Song swing", fmt(seq.swing), "yes (guess)");
            info("Song loop", String.valueOf(seq.loop), "yes");
            info("Echo feedback / time / mix", fmt(seq.echoFeedback) + " / " + fmt(seq.echoTime) + " / " + fmt(seq.echoMix), "not yet");
            info("Reverb setting", String.valueOf(seq.reverbSettings), "not yet");
            info("Channel volumes", java.util.Arrays.toString(seq.getVolume()), "not yet");
        }
    }

    private void info(String k, String v, String used) { this.infoModel.addRow(new Object[] { k, v, used }); }

    // ------------------------------------------------------------------ playback

    /** Renders now (or returns the cached render). */
    public Renderer.Result render()
    {
        if (this.song == null) return null;
        if (this.audio == null) this.audio = Renderer.render(this.song);
        return this.audio;
    }

    private void play()
    {
        if (this.song == null) return;
        if (this.audio == null)
        {
            setStatus("Rendering...");
            this.play.setEnabled(false);
            new SwingWorker<Renderer.Result, Void>()
            {
                @Override protected Renderer.Result doInBackground() { return render(); }

                @Override protected void done()
                {
                    play.setEnabled(true);
                    try { get(); startPlayer(); }
                    catch (Exception ex) { setStatus("Render failed: " + ex.getMessage()); }
                }
            }.execute();
        }
        else startPlayer();
    }

    private void startPlayer()
    {
        Renderer.Result a = this.audio;
        if (a == null) return;
        int frame = (int) ((long) this.position.getValue() * a.frames() / 1000);
        if (frame >= a.frames() - 1) frame = 0;
        this.player.seek(frame);
        this.player.loop = this.loop.isSelected();
        int loopEnd = (int) Math.round(this.song.seconds() * a.rate);
        this.player.play(a, loopEnd, err -> SwingUtilities.invokeLater(() ->
        {
            if (err != null) setStatus(err);
            this.playTimer.stop();
            tick();
        }));
        this.playTimer.start();
        setStatus("Playing" + (a.warnings.isEmpty() ? "" : "  (" + String.join(" ", a.warnings) + ")"));
    }

    private void stopPlayback()
    {
        this.player.stop();
        this.playTimer.stop();
        this.roll.setPlayhead(-1);
    }

    private void tick()
    {
        Renderer.Result a = this.audio;
        if (a == null) return;
        int frame = this.player.position();
        this.updating = true;
        this.position.setValue((int) Math.min(1000, (long) frame * 1000 / Math.max(1, a.frames())));
        this.updating = false;
        double sec = frame / (double) a.rate;
        updateTime(sec);
        this.roll.setPlayhead(this.player.playing() ? sec : -1);
    }

    private void updateTime(double sec)
    {
        double total = this.song == null ? 0 : this.song.seconds();
        this.time.setText(clock(sec) + " / " + clock(total));
    }

    static String clock(double s)
    {
        int m = (int) (s / 60);
        return String.format(Locale.ROOT, "%d:%04.1f", m, s - m * 60);
    }

    // ------------------------------------------------------------------ export / save

    private String base() { return this.song == null || this.song.name.isBlank() ? "sequencer" : this.song.name.replaceAll("[\\\\/:*?\"<>|]+", "_"); }

    private void chooseWav()
    {
        if (this.song == null) return;
        File f = choose("Export WAV", new String[] { "wav" }, "WAV audio (.wav)", true, base() + ".wav");
        if (f == null) return;
        String err = exportWav(f);
        if (err != null) JOptionPane.showMessageDialog(this, err, TITLE, JOptionPane.ERROR_MESSAGE);
    }

    public String exportWav(File f)
    {
        try
        {
            Renderer.Result a = render();
            a.writeWav(f);
            setStatus(String.format(Locale.ROOT, "Saved %s (%s, peak %.2f)%s", f.getName(), clock(a.seconds()), a.peak(),
                a.warnings.isEmpty() ? "" : "  " + String.join(" ", a.warnings)));
            return null;
        }
        catch (Exception ex) { return "WAV export failed: " + ex.getMessage(); }
    }

    private void chooseMidi()
    {
        if (this.song == null) return;
        File f = choose("Export MIDI", new String[] { "mid" }, "MIDI file (.mid)", true, base() + ".mid");
        if (f == null) return;
        String err = exportMidi(f) == null ? "MIDI export failed: " + statusText() : null;
        if (err != null) JOptionPane.showMessageDialog(this, err, TITLE, JOptionPane.ERROR_MESSAGE);
        else JOptionPane.showMessageDialog(this, "Saved " + f.getName() + "\n\n" + MIDI_LOSSES, TITLE, JOptionPane.INFORMATION_MESSAGE);
    }

    /** Exports the (possibly edited) song as MIDI; null on failure (status says why). */
    public MusicSequencerMidiExport.Result exportMidi(File f)
    {
        try
        {
            MusicSequencerMidiExport.Result r = MusicSequencerMidiExport.export(this.song.things, this.song.name, this.library.mergedForExport());
            r.write(f);
            setStatus("Saved " + f.getName() + ": " + r.tracks + " tracks, " + r.notes + " notes.");
            return r;
        }
        catch (Exception ex)
        {
            setStatus(ex.getMessage());
            return null;
        }
    }

    private File originalFile()
    {
        return this.song == null ? null : this.song.file;
    }

    private boolean confirmOverwrite(File f)
    {
        File orig = originalFile();
        boolean same = orig != null && f.getAbsoluteFile().equals(orig.getAbsoluteFile());
        if (!same && !f.exists()) return true;
        String msg = same ? f.getName() + " is the file this song was opened from. Overwrite the original?" : f.getName() + " already exists. Replace it?";
        return JOptionPane.showConfirmDialog(this, msg, TITLE, JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION;
    }

    private void chooseSaveAs()
    {
        if (this.song == null) return;
        String ext = SongSaver.extension(this.song);
        File f = choose("Save As", new String[] { ext }, ext.equals("mod") ? "Mod (.mod)" : "LBP resource (." + ext + ")", true, base() + " (edited)." + ext);
        if (f == null || !confirmOverwrite(f)) return;
        String err = saveAs(f);
        if (err != null) JOptionPane.showMessageDialog(this, err, TITLE, JOptionPane.ERROR_MESSAGE);
    }

    /** Save As (no overwrite check: the UI asks first). */
    public String saveAs(File f)
    {
        try
        {
            SongSaver.saveAs(this.song, f);
            setStatus("Saved " + f.getName() + ".");
            updateEnabled();
            return null;
        }
        catch (Exception ex) { return "Save failed: " + ex.getMessage(); }
    }

    private void chooseExportToGame()
    {
        if (this.song == null) return;
        String title = JOptionPane.showInputDialog(this, "Name for the exported sequencer:", base());
        if (title == null) return;
        File f = choose("Export to Game", new String[] { "mod" }, "Mod (.mod)", true, title.replaceAll("[\\\\/:*?\"<>|]+", "_") + ".mod");
        if (f == null || !confirmOverwrite(f)) return;
        String err = exportToGame(f, title);
        if (err != null) JOptionPane.showMessageDialog(this, err, TITLE, JOptionPane.ERROR_MESSAGE);
    }

    public String exportToGame(File f, String title)
    {
        try
        {
            var guid = SongSaver.exportToGame(this.song, f, title);
            setStatus("Exported " + f.getName() + " (new resource " + guid + ", platform PS4).");
            return null;
        }
        catch (Exception ex) { return "Export failed: " + ex.getMessage(); }
    }

    private void chooseInstrument()
    {
        Song.Track t = selectedTrack();
        if (t == null || this.editor == null) return;
        Map<String, ResourceDescriptor> all = this.library.listInstruments();
        if (all.isEmpty())
        {
            JOptionPane.showMessageDialog(this, "No instruments loaded: add an instrument pack (File > Add Instrument Pack...).", TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String[] names = all.keySet().toArray(String[]::new);
        Object pick = JOptionPane.showInputDialog(this, "Instrument for " + t.name + ":", TITLE, JOptionPane.PLAIN_MESSAGE, null, names,
            t.instrument != null && t.instrument.info.path != null && all.containsKey(t.instrument.info.path) ? t.instrument.info.path : names[0]);
        if (pick == null) return;
        ResourceDescriptor d = all.get(pick.toString());
        String err = this.editor.setInstrument(t, d, this.library.load(d));
        setStatus(err != null ? err : "Changed " + t.name + " to " + t.instrumentName() + ".");
    }

    // ------------------------------------------------------------------ tracks table

    private final class TrackModel extends AbstractTableModel
    {
        private final String[] cols = { "Mute", "Track", "Instrument", "Notes", "Level", "Pan" };

        @Override public int getRowCount() { return song == null ? 0 : song.tracks.size(); }

        @Override public int getColumnCount() { return this.cols.length; }

        @Override public String getColumnName(int c) { return this.cols[c]; }

        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : c == 3 ? Integer.class : c >= 4 ? Float.class : String.class; }

        @Override public boolean isCellEditable(int r, int c) { return c == 0 || c == 4 || c == 5; }

        @Override
        public Object getValueAt(int r, int c)
        {
            Song.Track t = song.tracks.get(r);
            return switch (c)
            {
                case 0 -> t.muted;
                case 1 -> "Row " + t.row;
                case 2 -> t.instrumentName() + (t.instrument == null || t.instrument.playable() ? "" : " (no sound)");
                case 3 -> t.notes().size();
                case 4 -> t.level();
                default -> t.pan();
            };
        }

        @Override
        public void setValueAt(Object v, int r, int c)
        {
            Song.Track t = song.tracks.get(r);
            if (c == 0) { t.muted = Boolean.TRUE.equals(v); audio = null; return; }
            float f = v instanceof Number n ? n.floatValue() : 0;
            if (c == 4 && f != t.level()) editor.setLevel(t, f);
            if (c == 5 && f != t.pan()) editor.setPan(t, f);
        }
    }
}
