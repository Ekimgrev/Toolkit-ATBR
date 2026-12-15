package toolkit.functions;

import cwlib.singleton.ResourceSystem;
import cwlib.types.databases.FileEntry;
import cwlib.types.swing.FileNode;
import toolkit.musicengine.MusicEngineFrame;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Tools > Music Engine... and right-click a plan / level > Open in Music Engine: opens the Music Engine (the same
 * window as the standalone {@code executables.MusicEngine} program) in this process, with the Toolkit's loaded
 * databases and archives as an instrument / sample source.
 */
public final class OpenMusicEngine
{
    /** Every Music Engine opened from the Toolkit (tests look at these). */
    public static final List<MusicEngineFrame> OPEN = new ArrayList<>();

    private OpenMusicEngine() { }

    private static MusicEngineFrame create()
    {
        MusicEngineFrame frame = new MusicEngineFrame(false, true);
        if (Toolkit.INSTANCE != null) frame.setLocationRelativeTo(Toolkit.INSTANCE);
        OPEN.add(frame);
        frame.addWindowListener(new java.awt.event.WindowAdapter()
        {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { OPEN.remove(frame); }
        });
        return frame;
    }

    public static MusicEngineFrame openEmpty()
    {
        MusicEngineFrame frame = create();
        frame.setVisible(true);
        return frame;
    }

    /** Right-click > Open in Music Engine. */
    public static MusicEngineFrame openSelected()
    {
        FileNode node = ResourceSystem.getSelected();
        FileEntry entry = node == null ? null : node.getEntry();
        if (entry == null) return null;
        byte[] data = null;
        try { data = ResourceSystem.extract(entry); } catch (Throwable ignored) { }
        if (data == null && entry.getSource() != null)
        {
            try { data = entry.getSource().extract(entry.getSHA1()); } catch (Throwable ignored) { }
        }
        if (data == null)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Couldn't extract " + entry.getName() + ".", MusicEngineFrame.TITLE,
                JOptionPane.WARNING_MESSAGE);
            return null;
        }
        MusicEngineFrame frame = create();
        String err = frame.openEntry(entry, data);
        frame.setVisible(true);
        if (err != null) JOptionPane.showMessageDialog(frame, err, MusicEngineFrame.TITLE, JOptionPane.WARNING_MESSAGE);
        return frame;
    }
}
