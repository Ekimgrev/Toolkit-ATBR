package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.singleton.ResourceSystem;
import cwlib.types.databases.FileEntry;
import cwlib.types.swing.FileNode;
import toolkit.utilities.FileChooser;
import toolkit.utilities.music.MusicSequencerMidiExport;
import toolkit.windows.Toolkit;

import javax.swing.JOptionPane;
import java.io.File;

/** Export > Music Sequencer to MIDI (.mid)... and Tools > Export Music Sequencer to MIDI... */
public final class MusicSequencerCallbacks
{
    public static final String TITLE = "Music Sequencer to MIDI";

    private MusicSequencerCallbacks() { }

    /** Right-click a plan / level > Export > Music Sequencer to MIDI (.mid)... */
    public static void exportSelected()
    {
        FileNode node = ResourceSystem.getSelected();
        if (node == null || node.getEntry() == null) return;
        FileEntry entry = node.getEntry();
        MusicSequencerMidiExport.Result result;
        try
        {
            byte[] data = ResourceSystem.extract(entry);
            if (data == null) throw new MusicSequencerMidiExport.NoMusicException("Couldn't extract " + entry.getName() + ".");
            result = MusicSequencerMidiExport.exportEntry(entry, data);
        }
        catch (Exception ex) { fail(ex); return; }
        save(result, MusicSequencerMidiExport.baseName(entry.getName()));
    }

    /** Tools > Export Music Sequencer to MIDI...: pick a .plan, .bin or .mod from disk. */
    public static void exportFromFile()
    {
        File in = FileChooser.openFile("sequencer.plan", "plan,bin,mod,lvl", false);
        if (in == null) return;
        MusicSequencerMidiExport.Result result;
        try { result = MusicSequencerMidiExport.exportFile(in); }
        catch (Exception ex) { fail(ex); return; }
        save(result, MusicSequencerMidiExport.baseName(in.getName()));
    }

    private static void save(MusicSequencerMidiExport.Result result, String base)
    {
        File out = FileChooser.openFile((base.isEmpty() ? "sequencer" : base) + ".mid", "mid", true);
        if (out == null) return;
        try
        {
            result.write(out);
            StringBuilder sb = new StringBuilder("Saved " + out.getName() + "\n\n" + result.summary());
            for (String w : result.warnings) sb.append("\n").append(w);
            ResourceSystem.println(TITLE, "Exported " + result.tracks + " track(s), " + result.notes + " note(s) to " + out);
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, scrollable(sb.toString()), TITLE, JOptionPane.INFORMATION_MESSAGE);
        }
        catch (Exception ex) { fail(ex); }
    }

    /** Summary text in a scrollable box (up to about 600x360), so long summaries never overflow the screen. */
    static javax.swing.JComponent scrollable(String text)
    {
        javax.swing.JTextArea area = new javax.swing.JTextArea(text);
        area.setEditable(false);
        area.setFont(new javax.swing.JLabel().getFont());
        area.setOpaque(false);
        area.setCaretPosition(0);
        int lines = text.split("\n", -1).length;
        javax.swing.JScrollPane pane = new javax.swing.JScrollPane(area,
            javax.swing.ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        pane.setBorder(null);
        java.awt.Dimension screen = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
        int w = Math.min(600, Math.max(360, screen.width - 120));
        int h = Math.min(360, Math.max(120, screen.height - 200));
        if (lines <= 14) h = Math.min(h, Math.max(80, lines * 20 + 16));
        pane.setPreferredSize(new java.awt.Dimension(w, h));
        return pane;
    }

    private static void fail(Exception ex)
    {
        boolean expected = ex instanceof MusicSequencerMidiExport.NoMusicException;
        if (!expected) ex.printStackTrace();
        JOptionPane.showMessageDialog(Toolkit.INSTANCE,
            expected ? ex.getMessage() : "MIDI export failed: " + ex.getMessage(), TITLE,
            expected ? JOptionPane.WARNING_MESSAGE : JOptionPane.ERROR_MESSAGE);
    }
}
