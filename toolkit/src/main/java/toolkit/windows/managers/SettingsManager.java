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
        this.setResizable(false);
        this.initComponents();
        this.loadFromConfig();
        this.pack();
        this.setLocationRelativeTo(parent);
    }

    private void initComponents()
    {
        JPanel content = new JPanel(new GridBagLayout());
        content.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1.0;
        c.insets = new Insets(0, 0, 2, 0);

        content.add(section("General"), c);
        c.gridy++;
        this.addOption(content, c, this.isDebugCheckbox, "Toolkit will launch in debug mode; this generally has no " +
                                                        "impact on user experience.");
        this.addOption(content, c, this.useLegacyFileDialogueCheckbox,
            "A fallback dialogue will be used when opening files; this should be used on macOS, as the native " +
            "dialogue has issues.");
        this.addOption(content, c, this.displayWarningOnDeletingEntryCheckbox,
            "A confirmation prompt will appear when deleting entries.");
        this.addOption(content, c, this.displayWarningOnZeroEntryCheckbox,
            "A confirmation prompt will appear when zeroing entries.");
        this.addOption(content, c, this.addToArchiveOnCopyCheckbox,
            "When copying entries between databases, a prompt will appear asking if you want to copy data to a new " +
            "archive.");
        this.addOption(content, c, this.showWelcomeCheckbox,
            "Show the Welcome / Quickstart popup when Toolkit starts. Its \"Don't show this again\" box changes the " +
            "same setting.");
        this.addOption(content, c, this.checkForUpdatesCheckbox,
            "When Toolkit starts, look on GitHub for a newer release and offer to download it. Nothing is sent " +
            "besides the request itself. You can also use Help > Check for Updates...");

        content.add(section("Templates"), c);
        c.gridy++;
        this.addOption(content, c, this.reviewPlansCheckbox,
            "After a template builds a mod, list its plans so you can edit their details before it's saved.");

        content.add(section("Experimental"), c);
        c.gridy++;
        this.addOption(content, c, this.experimentalCheckbox,
            "Show unfinished or experimental tools (such as Music Sequencer MIDI export). They may change or not " +
            "work fully yet. Takes effect as soon as this dialog closes; no restart needed.");

        content.add(section("Replacing Resources"), c);
        c.gridy++;
        JPanel guidRow = new JPanel(new BorderLayout(6, 0));
        JLabel guidLabel = new JLabel("References to a replaced resource:");
        guidLabel.setLabelFor(this.guidReferencesCombo);
        guidRow.add(guidLabel, BorderLayout.WEST);
        guidRow.add(this.guidReferencesCombo, BorderLayout.CENTER);
        c.insets = new Insets(2, 0, 0, 0);
        content.add(guidRow, c);
        c.gridy++;
        content.add(description("When replacing a resource in a mod changes its hash and other resources in the mod " +
                                "reference it by hash: ask whether to change those references to a GUID (so future " +
                                "replaces don't need to update them), or always do, or always rewrite the hash."), c);
        c.gridy++;
        String guidTip = "What to do with references by hash to a resource you replace in a mod: ask, change them to a " +
                         "GUID, or rewrite the hash";
        this.guidReferencesCombo.setToolTipText(guidTip);
        guidLabel.setToolTipText(guidTip);
        this.guidReferencesCombo.setName("settingGuidReferences");

        content.add(section("External Editing"), c);
        c.gridy++;
        JPanel editorRow = new JPanel(new BorderLayout(6, 0));
        JLabel editorLabel = new JLabel("External Editor:");
        editorLabel.setLabelFor(this.externalEditorField);
        editorRow.add(editorLabel, BorderLayout.WEST);
        editorRow.add(this.externalEditorField, BorderLayout.CENTER);
        editorRow.add(this.browseEditorButton, BorderLayout.EAST);
        content.add(editorRow, c);
        c.gridy++;
        content.add(description("Program that Edit in External Editor opens textures with (Photoshop, GIMP, " +
                                "Paint.NET...). Leave it blank to use your system's default image editor."), c);
        c.gridy++;

        content.add(section("Language"), c);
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
        content.add(languageRow, c);
        c.gridy++;
        content.add(description("The language table loaded automatically with the current profile. To use one that's " +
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

        this.isDebugCheckbox.setName("settingDebug");
        this.useLegacyFileDialogueCheckbox.setName("settingLegacyFileDialogue");
        this.displayWarningOnDeletingEntryCheckbox.setName("settingDeleteWarning");
        this.displayWarningOnZeroEntryCheckbox.setName("settingZeroWarning");
        this.addToArchiveOnCopyCheckbox.setName("settingAddToArchiveOnCopy");
        this.showWelcomeCheckbox.setName("settingShowWelcome");
        this.checkForUpdatesCheckbox.setName("settingCheckForUpdates");
        this.reviewPlansCheckbox.setName("settingReviewPlans");
        this.experimentalCheckbox.setName("settingExperimentalFeatures");
        this.experimentalCheckbox.setToolTipText("Show unfinished or experimental tools (such as Music Sequencer MIDI export)");
        this.externalEditorField.setName("settingExternalEditor");
        this.browseEditorButton.setName("settingExternalEditorBrowse");
        String editorTip = "Program that Edit in External Editor opens textures with; blank = your system's default image editor";
        this.externalEditorField.setToolTipText(editorTip);
        editorLabel.setToolTipText(editorTip);
        this.browseEditorButton.setToolTipText("Pick the external editor program");
        this.showWelcomeCheckbox.setToolTipText("Show the Welcome / Quickstart popup when Toolkit starts");
        this.reviewPlansCheckbox.setToolTipText("After a template builds a mod, list its plans so you can edit their " +
                                                "details before it's saved");

        this.browseEditorButton.addActionListener(e ->
        {
            JFileChooser chooser = new JFileChooser();
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
                this.externalEditorField.setText(chooser.getSelectedFile().getAbsolutePath());
        });

        // Applied and saved when the dialog closes (OK or window close).
        JButton ok = new JButton("OK");
        ok.setName("settingsOk");
        ok.addActionListener(e -> this.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(ok);
        c.insets = new Insets(6, 0, 0, 0);
        content.add(buttons, c);

        this.setContentPane(content);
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

    private static JLabel description(String text)
    {
        JLabel label = new JLabel("<html><body style='width:520px'>" + text + "</body></html>");
        label.setForeground(Color.GRAY);
        label.setBorder(BorderFactory.createEmptyBorder(0, 21, 2, 0));
        return label;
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
