package toolkit.windows;

import configurations.Config;

import javax.swing.*;
import java.awt.*;
import java.net.URI;

/**
 * First-run welcome popup (also Help > Welcome / Quickstart). Shown on launch from the
 * Launcher only, never from the CLI or tests that build a Toolkit directly, and skipped when
 * headless, with -Dtoolkit.noWelcome or $TOOLKIT_ATBR_NO_WELCOME, or after "Don't show this again".
 */
public final class WelcomeDialog extends JDialog
{
    public static final String QUICKSTART_URL = "https://github.com/Ekimgrev/Toolkit-ATBR/blob/main/QUICKSTART.md";
    public static final String PROPERTY = "toolkit.noWelcome", ENV = "TOOLKIT_ATBR_NO_WELCOME";

    static final String[] STEPS = {
        "Back up your saves and game files first.",
        "Load your own LBP3 PS4 game data: File > Load > Gamedata > FileDB (.MAP) (blurayguids.map), " +
            "then File Archive (.FARC) (data.farc).",
        "Build the template bases: Tools > Templates > Build Template Bases from My Game Files...",
        "Make your first mod: File > New > From Template > Sticker... (or Model..., Magic Mouth...).",
        "Install it with Tools > Install Mod(s), or edit Popit colours with File > Open Little Profile...",
    };

    final JCheckBox dontShow = new JCheckBox("Don't show this again");
    final JButton openQuickstart = new JButton("Open Quickstart"), close = new JButton("Close");

    /** Called by the Launcher after the main window is shown. */
    public static void maybeShowOnStartup(Frame owner)
    {
        if (!shouldShowOnStartup()) return;
        SwingUtilities.invokeLater(() -> new WelcomeDialog(owner).setVisible(true));
    }

    public static boolean shouldShowOnStartup()
    {
        if (GraphicsEnvironment.isHeadless()) return false;
        if (System.getProperty(PROPERTY) != null) return false;
        String env = System.getenv(ENV);
        if (env != null && !env.isBlank() && !env.equals("0")) return false;
        return Config.instance == null || Config.instance.showWelcome;
    }

    public WelcomeDialog(Frame owner)
    {
        super(owner, "Welcome to Toolkit: Alternate Branch", true);
        setName("welcome");
        StringBuilder html = new StringBuilder("<html><body style='width: 470px'>" +
            "<h2>Welcome to Toolkit-ATBR</h2>" +
            "<p>A modding toolkit for LittleBigPlanet 3 on PS4. It ships no game files: it works on " +
            "the files from your own copy of the game.</p><p><b>First steps</b></p><ol>");
        for (String step : STEPS) html.append("<li>").append(step.replace("&", "&amp;").replace("<", "&lt;")).append("</li>");
        html.append("</ol><p>The Quickstart guide walks through each step. Reopen this any time from " +
                    "Help > Welcome / Quickstart.</p></body></html>");
        JLabel text = new JLabel(html.toString());
        text.setName("welcomeText");
        text.setBorder(BorderFactory.createEmptyBorder(12, 16, 8, 16));

        dontShow.setSelected(Config.instance != null && !Config.instance.showWelcome);
        openQuickstart.addActionListener(e -> openQuickstart(this));
        close.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(openQuickstart);
        buttons.add(close);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(0, 12, 8, 8));
        bottom.add(dontShow, BorderLayout.WEST);
        bottom.add(buttons, BorderLayout.EAST);

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(text, BorderLayout.CENTER);
        getContentPane().add(bottom, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(close);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();
        setLocationRelativeTo(owner);
    }

    @Override
    public void dispose()
    {
        savePreference(!dontShow.isSelected());
        super.dispose();
    }

    static void savePreference(boolean show)
    {
        if (Config.instance == null || Config.instance.showWelcome == show) return;
        Config.instance.showWelcome = show;
        Config.save();
    }

    /** Opens the Quickstart in the browser, or shows where it is if there's no browser. */
    static void openQuickstart(Component parent)
    {
        try
        {
            if (System.getProperty("toolkit.welcome.noBrowser") == null && Desktop.isDesktopSupported()
                && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
            {
                Desktop.getDesktop().browse(new URI(QUICKSTART_URL));
                return;
            }
        }
        catch (Exception ignored) { }
        JTextArea area = new JTextArea(fallbackText(), 14, 60);
        area.setName("quickstartFallback");
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        JOptionPane.showMessageDialog(parent, new JScrollPane(area), "Quickstart", JOptionPane.INFORMATION_MESSAGE);
    }

    static String fallbackText()
    {
        StringBuilder text = new StringBuilder("Couldn't open a browser. The Quickstart guide is at:\n" +
                                               QUICKSTART_URL + "\n(also QUICKSTART.md in the repository)\n\nFirst steps:\n");
        for (int i = 0; i < STEPS.length; i++) text.append(i + 1).append(". ").append(STEPS[i]).append('\n');
        return text.toString();
    }
}
