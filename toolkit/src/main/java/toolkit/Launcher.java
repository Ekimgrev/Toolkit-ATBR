// This file launches the program; this is the main entry point, and the entire thing is pure Java + some OpenGL shenanigans; if you run this file you can debug the whole thing.
// That said! I am running VS Code, notably with the Java and Maven extensions. So, if you want a way to debug this thing, that's your ticket...? 
package toolkit;

import com.github.weisj.darklaf.LafManager;
import com.github.weisj.darklaf.theme.DarculaTheme;
import configurations.Config;
import cwlib.singleton.ResourceSystem;
import toolkit.windows.Toolkit;
import java.awt.*;


public class Launcher
{
    public static final String APP_TITLE = "Toolkit: Alternate Branch";

    private static boolean lookInstalled;

    /**
     * The Toolkit's startup look: config (so settings match) and the Darcula darklaf theme.
     * Shared with the standalone tools (eg. the MOL Viewer) so they look the same.
     */
    public static synchronized void installLookAndFeel()
    {
        if (lookInstalled) return;
        lookInstalled = true;
        Config.initialize();
        LafManager.install(new DarculaTheme());
    }

    /** The Toolkit's window icon, or null if it can't be loaded. */
    public static Image getAppIcon()
    {
        java.net.URL url = Launcher.class.getResource("/icon.png");
        return url == null ? null : new javax.swing.ImageIcon(url).getImage();
    }

    public static void main(String[] originalArgs)
    {
        // A fresh Toolkit started by the in-place updater deletes the helper script it was started from.
        String[] args = toolkit.functions.UpdateChecker.handleCleanupArgs(originalArgs);
        installLookAndFeel();
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeLater(() ->
        {
            Toolkit window = new Toolkit().run(args); // Tookit() is pulling from toolkit.windows.Toolkit.
            window.setVisible(true);
            toolkit.windows.WelcomeDialog.maybeShowOnStartup(window);
            toolkit.windows.UpdateDialog.maybeCheckOnStartup(window);
            // Upon shallow inspection, you CAN copy this twice and there will be scarce problems.
            // Keyword: Scarce. 30 seconds of testing and apparently they... share a console?
            // Also note that the this seems to be designed to never open two Toolkit()s at once, so I think the program is only built like this so that they can do stuff like: The reboot function.

        });
    }
}

