package toolkit.musicengine;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/**
 * Piano roll of the selected track (other tracks faintly behind it). With editing on: double-click empty space to add
 * a note, drag a note to move it, drag its right edge to resize, Delete or right-click to remove it.
 */
public final class PianoRoll extends JComponent implements Scrollable
{
    public static final int KEY_HEIGHT = 9, KEYBOARD = 42;
    public double pixelsPerStep = 10;

    private Song song;
    private Song.Track track;
    private SongEditor editor;
    private Song.SongNote selected;
    private boolean editing;
    private double playheadSeconds = -1;
    private Consumer status = s -> { };

    public interface Consumer { void accept(String s); }

    // drag state
    private Song.SongNote dragNote;
    private boolean resizing;
    private int pressStep, pressPitch, dragDSteps, dragDPitch, dragLen;

    public PianoRoll()
    {
        setName("pianoRoll");
        setFocusable(true);
        setToolTipText("");
        MouseAdapter mouse = new MouseAdapter()
        {
            @Override public void mousePressed(MouseEvent e) { press(e); }
            @Override public void mouseDragged(MouseEvent e) { drag(e); }
            @Override public void mouseReleased(MouseEvent e) { release(e); }
            @Override public void mouseClicked(MouseEvent e) { click(e); }
            @Override public void mouseMoved(MouseEvent e) { hover(e); }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteNote");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "deleteNote");
        getActionMap().put("deleteNote", new AbstractAction()
        {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { deleteSelected(); }
        });
    }

    public void setStatusSink(Consumer c) { this.status = c; }

    public void setSong(Song song, SongEditor editor)
    {
        this.song = song;
        this.editor = editor;
        this.track = song == null || song.tracks.isEmpty() ? null : song.tracks.get(0);
        this.selected = null;
        revalidate();
        repaint();
    }

    public void setTrack(Song.Track track)
    {
        this.track = track;
        this.selected = null;
        repaint();
    }

    public Song.Track track() { return this.track; }

    public Song.SongNote selected() { return this.selected; }

    public void setEditing(boolean editing)
    {
        this.editing = editing;
        setCursor(Cursor.getPredefinedCursor(editing ? Cursor.CROSSHAIR_CURSOR : Cursor.DEFAULT_CURSOR));
    }

    public boolean editing() { return this.editing; }

    public void setPlayhead(double seconds)
    {
        this.playheadSeconds = seconds;
        repaint();
    }

    /** Re-finds the selected note after an edit (notes are rebuilt). */
    public void refresh()
    {
        if (this.selected != null && this.track != null)
        {
            Song.SongNote old = this.selected;
            this.selected = null;
            for (Song.SongNote n : this.track.notes())
                if (n.placement == old.placement && n.indices.get(0).equals(old.indices.get(0))) { this.selected = n; break; }
        }
        revalidate();
        repaint();
    }

    public void select(Song.SongNote note)
    {
        this.selected = note;
        repaint();
    }

    private long totalSteps()
    {
        long last = this.song == null ? 0 : this.song.lastTick() / Song.TICKS_PER_STEP;
        return Math.max(64, last + 32);
    }

    @Override
    public Dimension getPreferredSize()
    {
        return new Dimension(KEYBOARD + (int) (totalSteps() * this.pixelsPerStep), 128 * KEY_HEIGHT);
    }

    public int xOfTick(double tick) { return KEYBOARD + (int) Math.round(tick / Song.TICKS_PER_STEP * this.pixelsPerStep); }

    public int yOfPitch(int pitch) { return (127 - pitch) * KEY_HEIGHT; }

    public int stepAt(int x) { return (int) Math.floor((x - KEYBOARD) / this.pixelsPerStep); }

    public int pitchAt(int y) { return Math.max(0, Math.min(127, 127 - y / KEY_HEIGHT)); }

    private static boolean black(int pitch)
    {
        int k = pitch % 12;
        return k == 1 || k == 3 || k == 6 || k == 8 || k == 10;
    }

    public static String noteName(int pitch)
    {
        String[] n = { "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B" };
        return n[pitch % 12] + (pitch / 12 - 1);
    }

    @Override
    protected void paintComponent(Graphics g0)
    {
        Graphics2D g = (Graphics2D) g0;
        Rectangle clip = g.getClipBounds();
        Color bg = UIManager.getColor("Panel.background");
        if (bg == null) bg = Color.DARK_GRAY;
        boolean dark = (bg.getRed() + bg.getGreen() + bg.getBlue()) < 384;
        Color lane = dark ? new Color(0x2b2d30) : new Color(0xf4f4f4);
        Color laneBlack = dark ? new Color(0x25272a) : new Color(0xe6e6e6);
        Color beat = dark ? new Color(0x3a3d41) : new Color(0xd0d0d0);
        Color bar = dark ? new Color(0x5a5e63) : new Color(0xa0a0a0);
        for (int p = 0; p < 128; p++)
        {
            int y = yOfPitch(p);
            if (y + KEY_HEIGHT < clip.y || y > clip.y + clip.height) continue;
            g.setColor(black(p) ? laneBlack : lane);
            g.fillRect(KEYBOARD, y, getWidth() - KEYBOARD, KEY_HEIGHT);
        }
        long steps = totalSteps();
        int firstStep = Math.max(0, stepAt(clip.x) - 1), lastStep = (int) Math.min(steps, stepAt(clip.x + clip.width) + 1);
        for (int s = firstStep; s <= lastStep; s++)
        {
            if (s % 4 != 0) continue;
            int x = xOfTick((long) s * Song.TICKS_PER_STEP);
            g.setColor(s % 16 == 0 ? bar : beat);
            g.drawLine(x, clip.y, x, clip.y + clip.height);
        }
        if (this.song != null)
        {
            // Other tracks, faint.
            g.setColor(dark ? new Color(255, 255, 255, 30) : new Color(0, 0, 0, 30));
            for (Song.Track t : this.song.tracks)
            {
                if (t == this.track) continue;
                for (Song.SongNote n : t.notes()) paintNote(g, n, clip, false);
            }
            if (this.track != null)
                for (Song.SongNote n : this.track.notes())
                {
                    boolean sel = n == this.selected;
                    g.setColor(sel ? new Color(0xffb02e) : n.terminated ? new Color(0x3d8bfd) : new Color(0xd9534f));
                    paintNote(g, n, clip, true);
                    if (sel)
                    {
                        g.setColor(dark ? Color.WHITE : Color.BLACK);
                        Rectangle r = noteRect(n);
                        g.drawRect(r.x, r.y, r.width - 1, r.height - 1);
                    }
                }
            // Drag preview.
            if (this.dragNote != null && (this.dragDSteps != 0 || this.dragDPitch != 0 || this.resizing))
            {
                Rectangle r = noteRect(this.dragNote);
                if (this.resizing) r.width = Math.max(3, (int) Math.round(this.dragLen * this.pixelsPerStep) - 1);
                else r.translate((int) Math.round(this.dragDSteps * this.pixelsPerStep), -this.dragDPitch * KEY_HEIGHT);
                g.setColor(new Color(255, 176, 46, 140));
                g.fillRect(r.x, r.y, r.width, r.height);
            }
        }
        // Keyboard.
        for (int p = 0; p < 128; p++)
        {
            int y = yOfPitch(p);
            if (y + KEY_HEIGHT < clip.y || y > clip.y + clip.height) continue;
            g.setColor(black(p) ? new Color(0x222222) : new Color(0xfafafa));
            g.fillRect(0, y, KEYBOARD - 2, KEY_HEIGHT);
            g.setColor(new Color(0x888888));
            g.drawLine(0, y + KEY_HEIGHT - 1, KEYBOARD - 2, y + KEY_HEIGHT - 1);
            if (p % 12 == 0)
            {
                g.setColor(Color.DARK_GRAY);
                g.setFont(getFont().deriveFont(8f));
                g.drawString(noteName(p), 2, y + KEY_HEIGHT - 1);
            }
        }
        if (this.playheadSeconds >= 0 && this.song != null)
        {
            int x = xOfTick(this.playheadSeconds / this.song.secondsPerTick());
            g.setColor(Color.RED);
            g.drawLine(x, clip.y, x, clip.y + clip.height);
        }
    }

    Rectangle noteRect(Song.SongNote n)
    {
        int x0 = xOfTick(n.onTick), x1 = xOfTick(n.offTick);
        return new Rectangle(x0 + 1, yOfPitch(n.pitch) + 1, Math.max(3, x1 - x0 - 1), KEY_HEIGHT - 1);
    }

    private void paintNote(Graphics2D g, Song.SongNote n, Rectangle clip, boolean full)
    {
        Rectangle r = noteRect(n);
        if (!r.intersects(clip)) return;
        g.fillRect(r.x, r.y, r.width, r.height);
        if (full && n.points.size() > 1)
        {
            // Glide: draw the pitch path.
            Color c = g.getColor();
            g.setColor(Color.WHITE);
            for (int i = 1; i < n.points.size(); i++)
            {
                Song.Point a = n.points.get(i - 1), b = n.points.get(i);
                g.drawLine(xOfTick(a.tick()), yOfPitch(a.pitch()) + KEY_HEIGHT / 2, xOfTick(b.tick()), yOfPitch(b.pitch()) + KEY_HEIGHT / 2);
            }
            g.setColor(c);
        }
    }

    public Song.SongNote noteAt(Point p)
    {
        if (this.track == null) return null;
        List<Song.SongNote> notes = this.track.notes();
        for (int i = notes.size() - 1; i >= 0; i--)
            if (noteRect(notes.get(i)).contains(p)) return notes.get(i);
        return null;
    }

    @Override
    public String getToolTipText(MouseEvent e)
    {
        Song.SongNote n = noteAt(e.getPoint());
        if (n == null) return noteName(pitchAt(e.getY())) + "  step " + Math.max(0, stepAt(e.getX()));
        return String.format("%s (%d)  step %d  length %d  volume %d  timbre %d%s", noteName(n.pitch), n.pitch,
            n.startStep(), n.lengthSteps(), n.volume, n.timbre, n.points.size() > 1 ? "  chained: " + n.points.size() + " points" : "");
    }

    private void hover(MouseEvent e)
    {
        if (!this.editing) return;
        Song.SongNote n = noteAt(e.getPoint());
        boolean edge = n != null && e.getX() >= noteRect(n).x + noteRect(n).width - 5;
        setCursor(Cursor.getPredefinedCursor(edge ? Cursor.E_RESIZE_CURSOR : n != null ? Cursor.MOVE_CURSOR : Cursor.CROSSHAIR_CURSOR));
    }

    private void press(MouseEvent e)
    {
        requestFocusInWindow();
        Song.SongNote n = noteAt(e.getPoint());
        this.selected = n;
        repaint();
        if (n == null || !this.editing) return;
        if (SwingUtilities.isRightMouseButton(e))
        {
            deleteSelected();
            return;
        }
        this.dragNote = n;
        Rectangle r = noteRect(n);
        this.resizing = e.getX() >= r.x + r.width - 5;
        this.pressStep = stepAt(e.getX());
        this.pressPitch = pitchAt(e.getY());
        this.dragDSteps = 0;
        this.dragDPitch = 0;
        this.dragLen = n.lengthSteps();
    }

    private void drag(MouseEvent e)
    {
        if (this.dragNote == null) return;
        if (this.resizing) this.dragLen = Math.max(1, stepAt(e.getX()) - this.dragNote.startStep() + 1);
        else
        {
            this.dragDSteps = stepAt(e.getX()) - this.pressStep;
            this.dragDPitch = pitchAt(e.getY()) - this.pressPitch;
        }
        repaint();
    }

    private void release(MouseEvent e)
    {
        Song.SongNote n = this.dragNote;
        this.dragNote = null;
        if (n == null || this.editor == null) return;
        String err = null;
        if (this.resizing) err = this.editor.resizeNote(n, this.dragLen);
        else if (this.dragDSteps != 0 || this.dragDPitch != 0) err = this.editor.moveNote(n, this.dragDSteps, this.dragDPitch);
        if (err != null) this.status.accept(err);
        refresh();
    }

    private void click(MouseEvent e)
    {
        if (!this.editing || this.editor == null || this.track == null || e.getClickCount() != 2) return;
        if (!SwingUtilities.isLeftMouseButton(e) || noteAt(e.getPoint()) != null) return;
        int step = stepAt(e.getX()), pitch = pitchAt(e.getY());
        if (step < 0) return;
        String err = this.editor.addNote(this.track, step, pitch, 1);
        if (err != null) this.status.accept(err);
        else
        {
            for (Song.SongNote n : this.track.notes())
                if (n.startStep() == step && n.pitch == pitch) this.selected = n;
            this.status.accept("Added " + noteName(pitch) + " at step " + step + ".");
        }
        refresh();
    }

    public void deleteSelected()
    {
        if (!this.editing || this.editor == null || this.selected == null) return;
        this.editor.deleteNote(this.selected);
        this.selected = null;
        this.status.accept("Deleted the note.");
        refresh();
    }

    /** Scroll so the selected track's first note is visible. */
    public void scrollToNotes()
    {
        if (this.track == null || this.track.notes().isEmpty()) return;
        Song.SongNote n = this.track.notes().get(0);
        Rectangle r = noteRect(n);
        Rectangle view = getVisibleRect();
        scrollRectToVisible(new Rectangle(Math.max(0, r.x - 40), Math.max(0, r.y - view.height / 2), Math.max(1, view.width - 80), view.height));
    }

    @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(800, 420); }

    @Override public int getScrollableUnitIncrement(Rectangle v, int o, int d) { return o == SwingConstants.VERTICAL ? KEY_HEIGHT * 2 : 20; }

    @Override public int getScrollableBlockIncrement(Rectangle v, int o, int d) { return o == SwingConstants.VERTICAL ? v.height - KEY_HEIGHT : v.width - 40; }

    @Override public boolean getScrollableTracksViewportWidth() { return false; }

    @Override public boolean getScrollableTracksViewportHeight() { return false; }
}
