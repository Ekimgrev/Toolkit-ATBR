import configurations.Config;
import cwlib.singleton.ResourceSystem;
import toolkit.windows.Toolkit;
import toolkit.windows.managers.SettingsManager;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/**
 * GUI test of File > Settings, under xvfb: the "Enable 3D" option is gone, old configs that still
 * have "enable3D" load, preferences that used to be menu items (Review Plans Before Saving,
 * External Editor) are in Settings and are saved, and the menu items that perform actions stay.
 *   java -cp toolkit.jar tests/GuiSettings.java [screenshot-dir]
 */
public class GuiSettings
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static List<String> menuTexts(MenuElement root)
    {
        List<String> out = new ArrayList<>();
        for (MenuElement e : root.getSubElements())
        {
            if (e.getComponent() instanceof JMenuItem m && m.getText() != null) out.add(m.getText());
            out.addAll(menuTexts(e));
        }
        return out;
    }

    static JMenuItem menuItem(MenuElement root, String text)
    {
        for (MenuElement e : root.getSubElements())
        {
            if (e.getComponent() instanceof JMenuItem m && text.equals(m.getText())) return m;
            JMenuItem found = menuItem(e, text);
            if (found != null) return found;
        }
        return null;
    }

    static <T extends Component> T named(Container root, Class<T> type, String name)
    {
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c) && name.equals(c.getName())) return type.cast(c);
            if (c instanceof Container container)
            {
                T found = named(container, type, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    static <T extends Component> List<T> find(Container root, Class<T> type)
    {
        List<T> found = new ArrayList<>();
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c)) found.add(type.cast(c));
            if (c instanceof Container container) found.addAll(find(container, type));
        }
        return found;
    }

    static SettingsManager openSettings(Toolkit tk) throws Exception
    {
        EventQueue.invokeLater(() -> new SettingsManager(tk).setVisible(true));
        long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end)
        {
            for (Window w : Window.getWindows())
                if (w instanceof SettingsManager d && d.isShowing()) return d;
            Thread.sleep(100);
        }
        throw new IllegalStateException("Settings didn't open");
    }

    public static void main(String[] args) throws Exception
    {
        File shots = args.length > 0 ? new File(args[0]) : null;
        if (shots != null) shots.mkdirs();
        Path work = Files.createTempDirectory("gui-settings");
        // An old config written by a version that had the experimental 3D setting.
        Config.path = work.resolve("config.json");
        Files.writeString(Config.path, "{\n  \"profiles\": [ { \"name\": \"Default\" } ],\n  \"currentProfile\": 0,\n" +
            "  \"enable3D\": true,\n  \"isDebug\": true,\n  \"showWelcome\": false,\n" +
            "  \"reviewTemplatePlans\": true,\n  \"externalEditorPath\": \"/usr/bin/gimp\"\n}");
        Config.initialize();
        check(Config.instance != null && Config.instance.isDebug && !Config.instance.showWelcome &&
              "/usr/bin/gimp".equals(Config.instance.externalEditorPath),
            "An old config with \"enable3D\": true loads, and keeps its other values");
        Config.save();
        check(!Files.readString(Config.path).contains("enable3D"), "Saving no longer writes enable3D");

        toolkit.Launcher.installLookAndFeel();
        Config.instance.useLegacyFileDialogue = true;
        ResourceSystem.GUI_MODE = true;

        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        List<String> menus = new ArrayList<>();
        onEdt(() -> menus.addAll(menuTexts(tk.getJMenuBar())));
        check(!menus.contains("External Editor..."), "Tools > External Editor... is gone from the menus");
        check(!menus.contains("Review Plans Before Saving"), "Tools > Templates > Review Plans Before Saving is gone from the menus");
        check(menus.contains("Stop External Edits") && menus.contains("MOL Viewer...") &&
              menus.contains("Build Template Bases from My Game Files...") && menus.contains("Quick Hash Folder..."),
            "Action items stay in the menus (Stop External Edits, MOL Viewer..., Build Template Bases..., Quick Hash Folder...)");
        for (String t : menus) if (t.contains("3D")) check(false, "Menu mentions 3D: " + t);

        JMenuItem[] settingsItem = { null };
        onEdt(() -> settingsItem[0] = menuItem(tk.getJMenuBar(), "Settings..."));
        check(settingsItem[0] != null, "File > Settings exists");

        SettingsManager dlg = openSettings(tk);

        // ---- tabs, scroll panes, compact size inside the usable screen
        JTabbedPane tabs = dlg.getTabs();
        List<String> titles = new ArrayList<>();
        onEdt(() -> { for (int i = 0; i < tabs.getTabCount(); i++) titles.add(tabs.getTitleAt(i)); });
        check(titles.equals(List.of("General", "Editing", "Tools & Language")), "Settings has the tabs " + titles);
        check(tabs.getParent() != null && "settingsTabs".equals(tabs.getName()), "The tabs are the main content of the dialog");
        for (int i = 0; i < tabs.getTabCount(); i++)
        {
            Component page = tabs.getComponentAt(i);
            boolean ok = page instanceof JScrollPane sp &&
                sp.getVerticalScrollBarPolicy() == ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED &&
                sp.getHorizontalScrollBarPolicy() == ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER &&
                sp.getVerticalScrollBar().getUnitIncrement() == 16 &&
                (sp.getBorder() == null || sp.getBorder().getBorderInsets(sp).top == 0);
            check(ok, "The " + titles.get(i) + " tab is a borderless scroll pane (vertical as needed, no sideways scroll, step 16)");
        }
        Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        Rectangle b0 = onEdtGet(() -> dlg.getBounds());
        check(dlg.isResizable(), "The Settings dialog is resizable");
        check(b0.width == Math.min(SettingsManager.DEFAULT_WIDTH, usable.width - 40) && b0.height == Math.min(SettingsManager.DEFAULT_HEIGHT, usable.height - 40),
            "Compact default size " + b0.width + "x" + b0.height);
        check(usable.contains(b0), "It opens fully inside the usable screen " + usable + ": " + b0);
        // Pushed off the bottom: clamped back inside.
        onEdt(() -> { dlg.setSize(3000, 3000); dlg.setLocation(usable.x + usable.width - 50, usable.y + usable.height - 20); SettingsManager.clampToScreen(dlg); });
        Rectangle b1 = onEdtGet(() -> dlg.getBounds());
        check(usable.contains(b1), "clampToScreen pulls an oversized, off-screen dialog back inside: " + b1);
        onEdt(() -> { dlg.setSize(SettingsManager.DEFAULT_WIDTH, SettingsManager.DEFAULT_HEIGHT); SettingsManager.clampToScreen(dlg); });
        // Every tab fits (or scrolls) and nothing is wider than the viewport.
        for (int i = 0; i < tabs.getTabCount(); i++)
        {
            int idx = i;
            boolean[] fits = { false };
            onEdt(() ->
            {
                tabs.setSelectedIndex(idx);
                JScrollPane sp = (JScrollPane) tabs.getComponentAt(idx);
                sp.validate();
                fits[0] = sp.getViewport().getView().getPreferredSize().width <= sp.getViewport().getWidth() + 1;
            });
            check(fits[0], "Nothing in the " + titles.get(i) + " tab is wider than the dialog");
        }
        onEdt(() -> tabs.setSelectedIndex(0));
        JCheckBox[] experimental = { null };
        onEdt(() -> experimental[0] = named(dlg.getContentPane(), JCheckBox.class, "settingExperimentalFeatures"));
        check(experimental[0] != null && "Enable Experimental Features".equals(experimental[0].getText()) && !experimental[0].isSelected(),
            "Enable Experimental Features is in Settings, off by default");
        boolean[] experimentalTab = { false };
        onEdt(() -> experimentalTab[0] = SwingUtilities.isDescendingFrom(experimental[0], tabs.getComponentAt(0)));
        check(experimentalTab[0], "...on the General tab");
        JCheckBox[] review = { null };
        JCheckBox[] welcome = { null };
        JCheckBox[] debug = { null };
        JTextField[] editor = { null };
        List<String> texts = new ArrayList<>();
        onEdt(() ->
        {
            review[0] = named(dlg.getContentPane(), JCheckBox.class, "settingReviewPlans");
            welcome[0] = named(dlg.getContentPane(), JCheckBox.class, "settingShowWelcome");
            debug[0] = named(dlg.getContentPane(), JCheckBox.class, "settingDebug");
            editor[0] = named(dlg.getContentPane(), JTextField.class, "settingExternalEditor");
            for (JCheckBox b : find(dlg.getContentPane(), JCheckBox.class)) texts.add(b.getText());
            for (JLabel l : find(dlg.getContentPane(), JLabel.class)) texts.add(l.getText());
        });
        check(texts.stream().noneMatch(t -> t != null && t.contains("3D")), "Settings has no Enable 3D option: " +
            texts.stream().filter(t -> t != null && !t.startsWith("<html>")).toList());
        check(review[0] != null && review[0].isSelected(), "Settings has Review Plans Before Saving (from the config)");
        check(welcome[0] != null && !welcome[0].isSelected(), "Settings has Show Welcome Popup on Startup (off, from the config)");
        check(debug[0] != null && debug[0].isSelected(), "Settings keeps Debug Mode (on, from the config)");
        check(editor[0] != null && "/usr/bin/gimp".equals(editor[0].getText()), "Settings has the External Editor path (from the config)");
        check(named(dlg.getContentPane(), JButton.class, "settingExternalEditorBrowse") != null, "...with a Browse... button");
        List<String> noTip = new ArrayList<>();
        onEdt(() ->
        {
            for (AbstractButton b : find(dlg.getContentPane(), AbstractButton.class))
                if (!"OK".equals(b.getText()) && b.getText() != null && !b.getText().isEmpty() && (b.getToolTipText() == null || b.getToolTipText().isBlank()))
                    noTip.add(b.getText());
        });
        check(noTip.isEmpty(), "Every Settings control has a tooltip " + noTip);

        if (shots != null)
        {
            String[] names = { "settings-general.png", "settings-editing.png", "settings-tools-language.png" };
            for (int i = 0; i < names.length; i++)
            {
                int idx = i;
                onEdt(() -> tabs.setSelectedIndex(idx));
                Thread.sleep(600);
                Rectangle[] r = { null };
                onEdt(() -> r[0] = dlg.getBounds());
                ImageIO.write(new Robot().createScreenCapture(r[0]), "png", new File(shots, names[i]));
                OUT.println("  screenshot " + new File(shots, names[i]));
            }
            onEdt(() -> tabs.setSelectedIndex(0));
        }

        // Change things and close: saved to config.json.
        onEdt(() ->
        {
            review[0].setSelected(false);
            welcome[0].setSelected(true);
            editor[0].setText("  /usr/bin/krita ");
            experimental[0].setSelected(true);
            dlg.dispose();
        });
        String saved = Files.readString(Config.path);
        check(!Config.instance.reviewTemplatePlans && saved.contains("\"reviewTemplatePlans\": false"), "Review Plans off is saved");
        check(Config.instance.showWelcome && saved.contains("\"showWelcome\": true"), "Welcome popup on is saved");
        check("/usr/bin/krita".equals(Config.instance.externalEditorPath) && saved.contains("\"/usr/bin/krita\""),
            "External Editor path is saved (trimmed): " + Config.instance.externalEditorPath);

        check(Config.instance.enableExperimentalFeatures && saved.contains("\"enableExperimentalFeatures\": true"), "Enable Experimental Features is saved from its tab");

        // Reopening shows the saved values.
        SettingsManager again = openSettings(tk);
        String[] shown = { null };
        boolean[] ticked = { true };
        onEdt(() ->
        {
            shown[0] = named(again.getContentPane(), JTextField.class, "settingExternalEditor").getText();
            ticked[0] = named(again.getContentPane(), JCheckBox.class, "settingReviewPlans").isSelected();
            again.dispose();
        });
        check("/usr/bin/krita".equals(shown[0]) && !ticked[0], "Reopening Settings shows the saved values");

        OUT.println(failures == 0 ? "GUI SETTINGS PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    interface Action { void run() throws Exception; }

    static <T> T onEdtGet(java.util.concurrent.Callable<T> c) throws Exception
    {
        Object[] out = { null };
        EventQueue.invokeAndWait(() -> { try { out[0] = c.call(); } catch (Exception e) { throw new RuntimeException(e); } });
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    static void onEdt(Action action) throws Exception
    {
        Exception[] error = { null };
        EventQueue.invokeAndWait(() -> { try { action.run(); } catch (Exception ex) { error[0] = ex; } });
        if (error[0] != null) throw error[0];
    }
}
