package toolkit.windows.managers;

import configurations.Config;

import javax.swing.*;
import java.awt.*;

/**
 * File > Settings. General options, plus preferences that used to sit in menus
 * (Tools > External Editor... and Tools > Templates > Review Plans Before Saving).
 * Saved to config.json when the dialog closes.
 */
public class SettingsManager extends JDialog
{
    public static final int DEFAULT_WIDTH = 660, DEFAULT_HEIGHT = 480;

    private final JCheckBox isDebugCheckbox = new JCheckBox("Debug Mode");
    private final JCheckBox useLegacyFileDialogueCheckbox = new JCheckBox("Use Legacy File Dialogue");
    private final JCheckBox displayWarningOnDeletingEntryCheckbox = new JCheckBox("Delete Entry Confirmation");
    private final JCheckBox displayWarningOnZeroEntryCheckbox = new JCheckBox("Zero Entry Confirmation");
    private final JCheckBox addToArchiveOnCopyCheckbox = new JCheckBox("Add to Archive on Copy");
    private final JCheckBox showWelcomeCheckbox = new JCheckBox("Show Welcome Popup on Startup");
    private final JCheckBox checkForUpdatesCheckbox = new JCheckBox("Check for Updates on Startup");
    private final JCheckBox reviewPlansCheckbox = new JCheckBox("Review Plans Before Saving");
    private final JCheckBox experimentalCheckbox = new JCheckBox("Enable Experimental Features");
    private final JTextField externalEditorField = new JTextField(32);
    private final JButton browseEditorButton = new JButton("Browse...");
    private static final String[] GUID_MODES = { "Ask each time", "Always use GUID", "Always keep hash" };
    private static final String[] GUID_VALUES = { "ask", "guid", "hash" };
    private final JComboBox<String> guidReferencesCombo = new JComboBox<>(GUID_MODES);

    public SettingsManager(Frame parent)
    {
        super(parent, "Settings", true);
        this.setName("settingsDialog");
        java.net.URL icon = getClass().getResource("/icon.png");
        if (icon != null) this.setIconImage(new ImageIcon(icon).getImage());
        this.setResizable(true);
        this.initComponents();
        this.loadFromConfig();
        // Compact default size that always fits the usable screen (above the taskbar), still resizable.
        Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int w = Math.min(DEFAULT_WIDTH, usable.width - 40), h = Math.min(DEFAULT_HEIGHT, usable.height - 40);
        this.setMinimumSize(new Dimension(Math.min(600, w), Math.min(320, h)));
        this.setSize(w, h);
        this.setLocationRelativeTo(parent);
        clampToScreen(this);
    }

    private void initComponents()
    {
        // Tabs, each scrolling on its own, so the dialog stays small on any screen.
        JTabbedPane tabs = new JTabbedPane();
        tabs.setName("settingsTabs");
        this.tabs = tabs;

        // ---- General: what happens at startup, how files open, language.
        JPanel general = new TabPage();
        GridBagConstraints c = pageConstraints();
        general.add(section("Startup"), c);
        c.gridy++;
        this.addOption(general, c, this.showWelcomeCheckbox,
            "Show the Welcome / Quickstart popup when Toolkit starts. Its \"Don't show this again\" box changes the " +
            "same setting.");
        this.addOption(general, c, this.checkForUpdatesCheckbox,
            "When Toolkit starts, look on GitHub for a newer release and offer to download it. Nothing is sent " +
            "besides the request itself. You can also use Help > Check for Updates...");
        general.add(section("Files and Troubleshooting"), c);
        c.gridy++;
        this.addOption(general, c, this.useLegacyFileDialogueCheckbox,
            "A fallback dialogue will be used when opening files; this should be used on macOS, as the native " +
            "dialogue has issues.");
        this.addOption(general, c, this.isDebugCheckbox, "Toolkit will launch in debug mode; this generally has no " +
                                                         "impact on user experience.");
        general.add(section("Experimental"), c);
        c.gridy++;
        this.addOption(general, c, this.experimentalCheckbox,
            "Show unfinished or experimental tools (such as Music Sequencer MIDI export and the SDF Texture Previewer). They may change or not " +
            "work fully yet. Takes effect as soon as this dialog closes; no restart needed.");
        this.addTab(tabs, "General", general);

        // ---- Editing: confirmations and replacing resources.
        JPanel editing = new TabPage();
        c = pageConstraints();
        editing.add(section("Confirmations"), c);
        c.gridy++;
        this.addOption(editing, c, this.displayWarningOnDeletingEntryCheckbox,
            "A confirmation prompt will appear when deleting entries.");
        this.addOption(editing, c, this.displayWarningOnZeroEntryCheckbox,
            "A confirmation prompt will appear when zeroing entries.");
        this.addOption(editing, c, this.addToArchiveOnCopyCheckbox,
            "When copying entries between databases, a prompt will appear asking if you want to copy data to a new " +
            "archive.");
        this.addGuidSection(editing, c);
        this.addTab(tabs, "Editing", editing);

        // ---- Tools & Language: external editor, templates, default language.
        JPanel tools = new TabPage();
        c = pageConstraints();
        this.addExternalEditorSection(tools, c);
        tools.add(section("Templates"), c);
        c.gridy++;
        this.addOption(tools, c, this.reviewPlansCheckbox,
            "After a template builds a mod, list its plans so you can edit their details before it's saved.");
        this.addLanguageSection(tools, c);
        this.addTab(tabs, "Tools & Language", tools);

        this.isDebugCheckbox.setName("settingDebug");
        this.useLegacyFileDialogueCheckbox.setName("settingLegacyFileDialogue");
        this.displayWarningOnDeletingEntryCheckbox.setName("settingDeleteWarning");
        this.displayWarningOnZeroEntryCheckbox.setName("settingZeroWarning");
        this.addToArchiveOnCopyCheckbox.setName("settingAddToArchiveOnCopy");
        this.showWelcomeCheckbox.setName("settingShowWelcome");
        this.checkForUpdatesCheckbox.setName("settingCheckForUpdates");
        this.reviewPlansCheckbox.setName("settingReviewPlans");
        this.experimentalCheckbox.setName("settingExperimentalFeatures");
        this.experimentalCheckbox.setToolTipText("Show unfinished or experimental tools (such as Music Sequencer MIDI export and the SDF Texture Previewer)");
        this.showWelcomeCheckbox.setToolTipText("Show the Welcome / Quickstart popup when Toolkit starts");
        this.reviewPlansCheckbox.setToolTipText("After a template builds a mod, list its plans so you can edit their " +
                                                "details before it's saved");

        // Applied and saved when the dialog closes (OK or window close).
        JButton ok = new JButton("OK");
        ok.setName("settingsOk");
        ok.addActionListener(e -> this.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(ok);

        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
        content.add(tabs, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        this.setContentPane(content);
        this.getRootPane().setDefaultButton(ok);
    }

    private JTabbedPane tabs;

    /** The tab pane (tests read the tab titles and scroll panes from it). */
    public JTabbedPane getTabs() { return this.tabs; }

    /** Wraps a tab's page in a borderless vertical scroll pane (wheel scrolls in steps of 16). */
    private void addTab(JTabbedPane tabs, String title, JPanel page)
    {
        // Pushes the rows to the top when the page is shorter than the window.
        GridBagConstraints filler = pageConstraints();
        filler.gridy = 1000;
        filler.weighty = 1.0;
        filler.fill = GridBagConstraints.BOTH;
        page.add(Box.createGlue(), filler);

        JScrollPane scroll = new JScrollPane(page, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setName("settingsScroll-" + title);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setViewportBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getVerticalScrollBar().setBlockIncrement(96);
        tabs.addTab(title, scroll);
    }

    private static GridBagConstraints pageConstraints()
    {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1.0;
        c.insets = new Insets(0, 0, 2, 0);
        return c;
    }

    /** A tab's content: follows the width of the scroll pane's viewport, so it never scrolls sideways. */
    private static final class TabPage extends JPanel implements Scrollable
    {
        TabPage()
        {
            super(new GridBagLayout());
            this.setBorder(BorderFactory.createEmptyBorder(4, 12, 8, 12));
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return this.getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return Math.max(16, visible.height - 32); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private void addGuidSection(JPanel page, GridBagConstraints c)
    {
        page.add(section("Replacing Resources"), c);
        c.gridy++;
        JPanel guidRow = new JPanel(new BorderLayout(6, 0));
        JLabel guidLabel = new JLabel("References to a replaced resource:");
        guidLabel.setLabelFor(this.guidReferencesCombo);
        guidRow.add(guidLabel, BorderLayout.WEST);
        guidRow.add(this.guidReferencesCombo, BorderLayout.CENTER);
        c.insets = new Insets(2, 0, 0, 0);
        page.add(guidRow, c);
        c.gridy++;
        page.add(description("When replacing a resource in a mod changes its hash and other resources in the mod " +
                             "reference it by hash: ask whether to change those references to a GUID (so future " +
                             "replaces don't need to update them), or always do, or always rewrite the hash."), c);
        c.gridy++;
        String guidTip = "What to do with references by hash to a resource you replace in a mod: ask, change them to a " +
                         "GUID, or rewrite the hash";
        this.guidReferencesCombo.setToolTipText(guidTip);
        guidLabel.setToolTipText(guidTip);
        this.guidReferencesCombo.setName("settingGuidReferences");
    }

    private void addExternalEditorSection(JPanel page, GridBagConstraints c)
    {
        page.add(section("External Editing"), c);
        c.gridy++;
        JPanel editorRow = new JPanel(new BorderLayout(6, 0));
        JLabel editorLabel = new JLabel("External Editor:");
        editorLabel.setLabelFor(this.externalEditorField);
        editorRow.add(editorLabel, BorderLayout.WEST);
        editorRow.add(this.externalEditorField, BorderLayout.CENTER);
        editorRow.add(this.browseEditorButton, BorderLayout.EAST);
        c.insets = new Insets(2, 0, 0, 0);
        page.add(editorRow, c);
        c.gridy++;
        page.add(description("Program that Edit in External Editor opens textures with (Photoshop, GIMP, " +
                             "Paint.NET...). Leave it blank to use your system's default image editor."), c);
        c.gridy++;
        this.externalEditorField.setName("settingExternalEditor");
        this.browseEditorButton.setName("settingExternalEditorBrowse");
        String editorTip = "Program that Edit in External Editor opens textures with; blank = your system's default image editor";
        this.externalEditorField.setToolTipText(editorTip);
        editorLabel.setToolTipText(editorTip);
        this.browseEditorButton.setToolTipText("Pick the external editor program");
        this.browseEditorButton.addActionListener(e ->
        {
            JFileChooser chooser = new JFileChooser();
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
                this.externalEditorField.setText(chooser.getSelectedFile().getAbsolutePath());
        });
    }

    private void addLanguageSection(JPanel page, GridBagConstraints c)
    {
        page.add(section("Language"), c);
        c.gridy++;
        JPanel languageRow = new JPanel(new BorderLayout(6, 0));
        JLabel languageLabel = new JLabel(toolkit.functions.LanguageDefaults.describeDefault());
        languageLabel.setName("settingDefaultLanguage");
        JButton chooseLanguage = new JButton("Choose File...");
        chooseLanguage.setName("settingDefaultLanguageChoose");
        JButton clearLanguage = new JButton("Clear");
        clearLanguage.setName("settingDefaultLanguageClear");
        JPanel languageButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        languageButtons.add(chooseLanguage);
        languageButtons.add(clearLanguage);
        languageRow.add(languageLabel, BorderLayout.CENTER);
        languageRow.add(languageButtons, BorderLayout.EAST);
        c.insets = new Insets(2, 0, 0, 0);
        page.add(languageRow, c);
        c.gridy++;
        page.add(description("The language table loaded automatically with the current profile. To use one that's " +
                             "inside a mod or FileDB, right-click it and pick Set as Default Language for This Profile/Archive."), c);
        c.gridy++;
        chooseLanguage.setToolTipText("Pick a .trans or .json language file on disk");
        clearLanguage.setToolTipText("Stop loading a language automatically for this profile and the selected FileDB/mod");
        chooseLanguage.addActionListener(e ->
        {
            toolkit.functions.LanguageDefaults.chooseDefaultFile();
            languageLabel.setText(toolkit.functions.LanguageDefaults.describeDefault());
        });
        clearLanguage.addActionListener(e ->
        {
            toolkit.functions.LanguageDefaults.clearDefault();
            languageLabel.setText(toolkit.functions.LanguageDefaults.describeDefault());
        });
    }

    /** Keeps a window fully inside the usable screen area (not under the taskbar or off the bottom). */
    public static void clampToScreen(Window window)
    {
        Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int w = Math.min(window.getWidth(), usable.width), h = Math.min(window.getHeight(), usable.height);
        if (w != window.getWidth() || h != window.getHeight()) window.setSize(w, h);
        int x = Math.max(usable.x, Math.min(window.getX(), usable.x + usable.width - w));
        int y = Math.max(usable.y, Math.min(window.getY(), usable.y + usable.height - h));
        window.setLocation(x, y);
    }

    private static JComponent section(String title)
    {
        JPanel panel = new JPanel(new BorderLayout(8, 0));
        JLabel label = new JLabel(title);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        panel.add(label, BorderLayout.WEST);
        panel.add(new JSeparator(), BorderLayout.CENTER);
        panel.setBorder(BorderFactory.createEmptyBorder(8, 0, 4, 0));
        return panel;
    }

    /** Grey help text under an option. Wrapped at a fixed width (kept at its own size, so it never runs under the edge). */
    private static JComponent description(String text)
    {
        JLabel label = new JLabel("<html><table width='520' cellpadding='0' cellspacing='0'><tr><td>" + text + "</td></tr></table></html>");
        label.setForeground(Color.GRAY);
        label.setBorder(BorderFactory.createEmptyBorder(0, 21, 2, 0));
        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.add(label, BorderLayout.WEST);
        return holder;
    }

    private void addOption(JPanel content, GridBagConstraints c, JCheckBox box, String text)
    {
        c.insets = new Insets(2, 0, 0, 0);
        content.add(box, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 2, 0);
        content.add(description(text), c);
        c.gridy++;
        box.setToolTipText(text);
    }

    private void loadFromConfig()
    {
        Config config = Config.instance;
        if (config == null) return;
        this.isDebugCheckbox.setSelected(config.isDebug);
        this.useLegacyFileDialogueCheckbox.setSelected(config.useLegacyFileDialogue);
        this.displayWarningOnDeletingEntryCheckbox.setSelected(config.displayWarningOnDeletingEntry);
        this.displayWarningOnZeroEntryCheckbox.setSelected(config.displayWarningOnZeroEntry);
        this.addToArchiveOnCopyCheckbox.setSelected(config.addToArchiveOnCopy);
        this.showWelcomeCheckbox.setSelected(config.showWelcome);
        this.checkForUpdatesCheckbox.setSelected(config.checkForUpdates);
        this.reviewPlansCheckbox.setSelected(config.reviewTemplatePlans);
        this.experimentalCheckbox.setSelected(config.enableExperimentalFeatures);
        this.externalEditorField.setText(config.externalEditorPath == null ? "" : config.externalEditorPath);
        this.guidReferencesCombo.setSelectedIndex(Math.max(0, java.util.Arrays.asList(GUID_VALUES).indexOf(config.guidReferences)));
    }

    /** Copies the controls into the config and saves it. */
    public void applyToConfig()
    {
        Config config = Config.instance;
        if (config == null) return;
        config.isDebug = this.isDebugCheckbox.isSelected();
        config.useLegacyFileDialogue = this.useLegacyFileDialogueCheckbox.isSelected();
        config.displayWarningOnDeletingEntry = this.displayWarningOnDeletingEntryCheckbox.isSelected();
        config.displayWarningOnZeroEntry = this.displayWarningOnZeroEntryCheckbox.isSelected();
        config.addToArchiveOnCopy = this.addToArchiveOnCopyCheckbox.isSelected();
        config.showWelcome = this.showWelcomeCheckbox.isSelected();
        config.checkForUpdates = this.checkForUpdatesCheckbox.isSelected();
        config.reviewTemplatePlans = this.reviewPlansCheckbox.isSelected();
        config.enableExperimentalFeatures = this.experimentalCheckbox.isSelected();
        config.externalEditorPath = this.externalEditorField.getText().trim();
        config.guidReferences = GUID_VALUES[Math.max(0, this.guidReferencesCombo.getSelectedIndex())];
        Config.save();
        if (toolkit.windows.Toolkit.INSTANCE != null)
            toolkit.windows.Toolkit.INSTANCE.updateExperimentalVisibility();
    }

    @Override
    public void dispose()
    {
        this.applyToConfig();
        super.dispose();
    }
}
