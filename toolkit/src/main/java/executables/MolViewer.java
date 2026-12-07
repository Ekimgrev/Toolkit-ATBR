package executables;

import toolkit.molviewer.MolViewerFrame;

import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Standalone MOL Viewer: a pure-Java (no OpenGL) viewer for LBP meshes.
 * <pre>
 *   java -jar mol-viewer-linux-amd64.jar [model.mol] [--textures folder|game.map|data.farc|thing.mod]...
 *   java -cp toolkit-atbr-linux-amd64.jar executables.MolViewer model.mol -t textures/
 * </pre>
 * Textures saved next to the .mol are found automatically. The Toolkit's right-click
 * "View Model" opens the same window.
 */
public class MolViewer
{
    public static void main(String[] args)
    {
        File model = null;
        List<File> textures = new ArrayList<>();
        for (int i = 0; i < args.length; ++i)
        {
            String arg = args[i];
            if (arg.equals("-h") || arg.equals("--help"))
            {
                System.out.println("Usage: MolViewer [model.mol] [--textures <folder|.map|.farc|.mod>]...");
                System.out.println("Opens an LBP mesh (.mol) in a 3D viewer. Textures saved next to the .mol are");
                System.out.println("found automatically; --textures adds more places to look (repeatable).");
                return;
            }
            if (arg.equals("-t") || arg.equals("--textures"))
            {
                if (i + 1 >= args.length)
                {
                    System.err.println(arg + " needs a folder, .map, .farc or .mod");
                    System.exit(2);
                }
                textures.add(new File(args[++i]));
            }
            else if (model == null && arg.toLowerCase().endsWith(".mol")) model = new File(arg);
            else textures.add(new File(arg));
        }
        if (GraphicsEnvironment.isHeadless())
        {
            System.err.println("The MOL Viewer needs a display.");
            System.exit(1);
        }
        // Same look as the Toolkit (shared startup code, not a copy).
        toolkit.Launcher.installLookAndFeel();
        final File open = model;
        EventQueue.invokeLater(() ->
        {
            MolViewerFrame frame = open(open, textures, true);
            frame.setVisible(true);
        });
    }

    /** Builds a viewer window with optional model/texture sources (used by main and tests). */
    public static MolViewerFrame open(File model, List<File> textures, boolean standalone)
    {
        MolViewerFrame frame = new MolViewerFrame(null, standalone);
        for (File texture : textures) frame.addTextureSource(texture);
        if (model != null)
        {
            if (model.isFile()) frame.openFile(model);
            else frame.showError("Couldn't open " + model.getPath() + ": file not found.");
        }
        return frame;
    }
}
