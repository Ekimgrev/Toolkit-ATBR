package executables;

import toolkit.musicengine.InstrumentLibrary;
import toolkit.musicengine.MusicEngineFrame;
import toolkit.musicengine.Renderer;
import toolkit.musicengine.Song;
import toolkit.musicengine.SongLoader;

import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Standalone LBP Music Engine: plays LittleBigPlanet music sequencers with the game's own instrument samples,
 * exports WAV and MIDI, and edits notes.
 * <pre>
 *   java -jar music-engine-windows-amd64.jar [song.plan|level.bin|song.mod] [--instruments pack.mod]...
 *   java -cp toolkit-atbr-windows-amd64.jar executables.MusicEngine song.mod -i LBP3-Instruments-all.mod
 *   java -cp toolkit-atbr-windows-amd64.jar executables.MusicEngine song.mod -i pack.mod --wav out.wav   (no window)
 * </pre>
 * The Toolkit's Tools > Music Engine... opens the same window, with the Toolkit's loaded game data as an extra
 * instrument source.
 */
public class MusicEngine
{
    public static void main(String[] args) throws Exception
    {
        File song = null, wav = null, midi = null;
        List<File> packs = new ArrayList<>();
        for (int i = 0; i < args.length; ++i)
        {
            String arg = args[i];
            switch (arg)
            {
                case "-h", "--help" ->
                {
                    System.out.println("Usage: MusicEngine [song.plan|.bin|.mod] [--instruments <pack.mod|.map>]... [--wav out.wav] [--midi out.mid]");
                    System.out.println("Opens an LBP Music Sequencer in the Music Engine. --instruments adds an instrument pack");
                    System.out.println("(repeatable). With --wav and/or --midi it renders without opening a window.");
                    return;
                }
                case "-i", "--instruments" -> packs.add(new File(need(args, ++i, arg)));
                case "--wav" -> wav = new File(need(args, ++i, arg));
                case "--midi" -> midi = new File(need(args, ++i, arg));
                default ->
                {
                    if (song == null) song = new File(arg);
                    else packs.add(new File(arg));
                }
            }
        }
        if (wav != null || midi != null)
        {
            if (song == null) { System.err.println("--wav / --midi need a song file."); System.exit(2); }
            InstrumentLibrary library = new InstrumentLibrary();
            for (File p : packs) library.addFile(p);
            Song s = SongLoader.load(song, library);
            for (String w : s.warnings) System.out.println("warning: " + w);
            if (wav != null)
            {
                Renderer.Result r = Renderer.render(s);
                r.writeWav(wav);
                System.out.printf("Rendered %s: %d tracks, %d notes, %.1f s (song %.1f s), peak %.2f%n", wav.getName(), s.tracks.size(),
                    r.notes, r.seconds(), r.songSeconds, r.peak());
            }
            if (midi != null)
            {
                var m = toolkit.utilities.music.MusicSequencerMidiExport.export(s.things, s.name, library.mergedForExport());
                m.write(midi);
                System.out.println("Exported " + midi.getName() + ": " + m.tracks + " tracks, " + m.notes + " notes");
            }
            return;
        }
        if (GraphicsEnvironment.isHeadless())
        {
            System.err.println("The Music Engine needs a display (or use --wav / --midi).");
            System.exit(1);
        }
        toolkit.Launcher.installLookAndFeel();
        final File open = song;
        EventQueue.invokeLater(() ->
        {
            MusicEngineFrame frame = open(open, packs, true);
            frame.setVisible(true);
        });
    }

    private static String need(String[] args, int i, String arg)
    {
        if (i >= args.length)
        {
            System.err.println(arg + " needs a file");
            System.exit(2);
        }
        return args[i];
    }

    /** Builds a Music Engine window with optional song / instrument packs (used by main and tests). */
    public static MusicEngineFrame open(File song, List<File> packs, boolean standalone)
    {
        MusicEngineFrame frame = new MusicEngineFrame(standalone, false);
        if (standalone) frame.loadRememberedPacks();
        for (File p : packs)
        {
            String err = frame.addInstrumentPack(p);
            if (err != null) System.err.println(err);
        }
        if (song != null)
        {
            if (song.isFile()) frame.openFile(song);
            else frame.setStatus("Couldn't open " + song.getPath() + ": file not found.");
        }
        return frame;
    }
}
