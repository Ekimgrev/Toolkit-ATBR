package toolkit.windows;

import configurations.Config;
import toolkit.functions.UpdateChecker;
import toolkit.functions.UpdateChecker.Asset;
import toolkit.functions.UpdateChecker.Release;
import toolkit.functions.UpdateChecker.UpdateException;

import javax.swing.*;
import java.awt.*;
import java.net.URI;
import java.nio.file.Path;

/**
 * "Update Available": current -> latest version, the release notes, and one-click
 * Download Update (then Launch New Version / Open Folder / Done), Open Release Page,
 * Skip This Version and Later. Opened by {@link #checkInBackground} on startup (silently
 * unless there's an update) and by Help > Check for Updates...
 */
public final class UpdateDialog extends JDialog
{
    private final Release release;
    private final Asset asset;
    private final Path downloadDir;
    private final JButton download = new JButton("Download Update"), openPage = new JButton("Open Release Page"),
        skip = new JButton("Skip This Version"), later = new JButton("Later"), cancel = new JButton("Cancel");
    private final JProgressBar bar = new JProgressBar(0, 100);
    private final JLabel status = new JLabel(" ");
    private volatile boolean cancelled;
    private boolean downloading;

    /** Where a finished download is; set once it completes (also read by tests). */
    public volatile Path downloaded;

    public UpdateDialog(Frame owner, Release release)
    {
        this(owner, release, UpdateChecker.pickAsset(release), UpdateChecker.downloadDirectory());
    }

    public UpdateDialog(Frame owner, Release release, Asset asset, Path downloadDir)
    {
        super(owner, "Update Available", true);
        this.release = release;
        this.asset = asset;
        this.downloadDir = downloadDir;
        setName("updateDialog");

        JLabel heading = new JLabel("<html><body style='width: 440px'><h2>A new version of Toolkit-ATBR is available</h2>" +
            "<p>You have <b>v" + esc(UpdateChecker.CURRENT_VERSION) + "</b>; the latest is <b>" + esc(release.tag()) +
            "</b>.</p></body></html>");
        heading.setName("updateHeading");
        heading.setBorder(BorderFactory.createEmptyBorder(8, 12, 4, 12));

        JTextArea notes = new JTextArea(release.notes().isBlank() ? "(No release notes.)" : release.notes().replace("\r\n", "\n"));
        notes.setName("updateNotes");
        notes.setEditable(false);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);
        notes.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(notes);
        scroll.setName("updateNotesScroll");
        scroll.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createEmptyBorder(0, 12, 0, 12), BorderFactory.createTitledBorder("What's new")));
        scroll.setPreferredSize(new Dimension(520, 240));

        bar.setName("updateProgress");
        bar.setStringPainted(true);
        status.setName("updateStatus");
        JPanel progress = new JPanel(new BorderLayout(6, 4));
        progress.setBorder(BorderFactory.createEmptyBorder(6, 12, 0, 12));
        progress.add(status, BorderLayout.NORTH);
        progress.add(bar, BorderLayout.CENTER);
        progress.add(cancel, BorderLayout.EAST);
        progress.setVisible(false);
        cancel.setName("updateCancel");

        download.setName("updateDownload");
        openPage.setName("updateOpenPage");
        skip.setName("updateSkip");
        later.setName("updateLater");
        download.setToolTipText(asset == null ? "No download for this system in the release" :
            "Downloads " + asset.name() + " next to the running Toolkit");
        openPage.setToolTipText("Open the release page in your browser");
        skip.setToolTipText("Don't tell me about " + release.tag() + " again (a newer one will still be shown)");
        later.setToolTipText("Ask again next time");
        download.setVisible(asset != null);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(skip);
        buttons.add(openPage);
        buttons.add(later);
        buttons.add(download);

        JPanel south = new JPanel(new BorderLayout());
        south.add(progress, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.CENTER);

        setLayout(new BorderLayout());
        add(heading, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter()
        {
            public void windowClosing(java.awt.event.WindowEvent e) { closeOrCancel(); }
        });
        if (asset != null) getRootPane().setDefaultButton(download);

        later.addActionListener(e -> closeOrCancel());
        skip.addActionListener(e ->
        {
            if (Config.instance != null)
            {
                Config.instance.skippedUpdateVersion = release.tag();
                Config.save();
            }
            dispose();
        });
        openPage.addActionListener(e -> openUrl(release.pageUrl()));
        cancel.addActionListener(e -> cancelled = true);
        download.addActionListener(e -> chooseInstall(progress));

        pack();
        setLocationRelativeTo(owner);
    }

    private void closeOrCancel()
    {
        if (downloading) { cancelled = true; return; }
        dispose();
    }

    /** Where the helper script was written by the last Replace Current Toolkit & Restart (read by tests). */
    public volatile Path updaterScript;

    /**
     * Download Update: when Toolkit runs from a writable .jar, asks whether to replace the running Toolkit
     * (download, close, swap the jar, start the new one) or save the new jar to a different file (the old
     * behaviour). Otherwise it goes straight to the save.
     */
    private void chooseInstall(JPanel progress)
    {
        Path running = UpdateChecker.runningJar();
        if (running == null) { startDownload(progress, null); return; }

        JDialog ask = new JDialog(this, "Install update", true);
        ask.setName("updateInstallChoice");
        JButton replace = new JButton("Replace Current Toolkit & Restart"), saveAs = new JButton("Save to a Different File"),
            cancelChoice = new JButton("Cancel");
        replace.setName("updateReplace");
        saveAs.setName("updateSaveSeparate");
        cancelChoice.setName("updateChoiceCancel");
        replace.setToolTipText("Download " + release.tag() + ", close Toolkit, install it over " + running.getFileName() +
            " and start the new version automatically");
        saveAs.setToolTipText("Keep the current Toolkit as it is and save " + release.tag() + " as a separate jar");
        cancelChoice.setToolTipText("Don't download anything");
        JLabel text = new JLabel("<html><body style='width: 440px'><h3>How do you want to install " + esc(release.tag()) + "?</h3>" +
            "<p><b>Replace Current Toolkit &amp; Restart</b> downloads the update, then closes Toolkit, installs it over<br>" +
            "<b>" + esc(running.toString()) + "</b><br>and starts the new version for you. Your settings carry over. " +
            "Save your work first.</p>" +
            "<p><b>Save to a Different File</b> keeps this Toolkit as it is and saves the new version next to it " +
            "as a separate jar that you can launch yourself.</p></body></html>");
        text.setName("updateInstallChoiceText");
        text.setBorder(BorderFactory.createEmptyBorder(8, 12, 4, 12));
        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        row.add(cancelChoice);
        row.add(saveAs);
        row.add(replace);
        ask.add(text, BorderLayout.CENTER);
        ask.add(row, BorderLayout.SOUTH);
        ask.getRootPane().setDefaultButton(replace);
        int[] picked = { 0 }; // 0 = cancel, 1 = replace, 2 = save separately
        replace.addActionListener(e -> { picked[0] = 1; ask.dispose(); });
        saveAs.addActionListener(e -> { picked[0] = 2; ask.dispose(); });
        cancelChoice.addActionListener(e -> ask.dispose());
        ask.pack();
        ask.setLocationRelativeTo(this);
        ask.setVisible(true);
        if (picked[0] == 1) startDownload(progress, running);
        else if (picked[0] == 2) startDownload(progress, null);
    }

    /** replaceTarget = the running jar to replace once downloaded, or null to just save the download. */
    private void startDownload(JPanel progress, Path replaceTarget)
    {
        downloading = true;
        cancelled = false;
        download.setEnabled(false);
        skip.setEnabled(false);
        later.setEnabled(false);
        openPage.setEnabled(false);
        progress.setVisible(true);
        status.setText("Downloading " + asset.name() + (replaceTarget != null ? " (Toolkit will restart when it's done)..." : "..."));
        bar.setIndeterminate(true);
        pack();

        Thread worker = new Thread(() ->
        {
            Path result = null;
            String error = null;
            try
            {
                UpdateChecker.Progress shown = (done, total) ->
                    SwingUtilities.invokeLater(() ->
                    {
                        if (total > 0)
                        {
                            bar.setIndeterminate(false);
                            bar.setValue((int) (done * 100 / total));
                            bar.setString(mb(done) + " / " + mb(total));
                        }
                        else bar.setString(mb(done));
                    });
                result = replaceTarget != null ? UpdateChecker.stage(asset, replaceTarget, shown, () -> cancelled)
                    : UpdateChecker.download(asset, release.version(), downloadDir, shown, () -> cancelled);
            }
            catch (UpdateException e) { error = e.getMessage(); }
            Path finalResult = result;
            String finalError = error;
            SwingUtilities.invokeLater(() -> finished(progress, finalResult, finalError, replaceTarget));
        }, "Toolkit update download");
        worker.setDaemon(true);
        worker.start();
    }

    private void finished(JPanel progress, Path result, String error, Path replaceTarget)
    {
        downloading = false;
        if (error != null)
        {
            progress.setVisible(false);
            download.setEnabled(true);
            skip.setEnabled(true);
            later.setEnabled(true);
            openPage.setEnabled(true);
            pack();
            JOptionPane.showMessageDialog(this, error + "\n\nYou can also use Open Release Page to download it yourself.",
                "Update", JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (result == null) // cancelled
        {
            progress.setVisible(false);
            download.setEnabled(true);
            skip.setEnabled(true);
            later.setEnabled(true);
            openPage.setEnabled(true);
            pack();
            return;
        }
        downloaded = result;
        if (replaceTarget != null)
        {
            replaceAndRestart(progress, result, replaceTarget);
            return;
        }
        showDownloaded(result);
        dispose();
    }

    /** The staged jar is a valid jar: start the helper that swaps it in once this process has exited, then exit. */
    private void replaceAndRestart(JPanel progress, Path staged, Path target)
    {
        try
        {
            updaterScript = UpdateChecker.prepareReplace(staged, target);
        }
        catch (Exception ex)
        {
            try { java.nio.file.Files.deleteIfExists(staged); } catch (java.io.IOException ignored) { }
            progress.setVisible(false);
            download.setEnabled(true);
            skip.setEnabled(true);
            later.setEnabled(true);
            openPage.setEnabled(true);
            pack();
            JOptionPane.showMessageDialog(this, "Couldn't start the updater: " + ex.getMessage() +
                "\n\nNothing was replaced. You can use Save to a Different File instead.", "Update", JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (Config.instance != null) Config.save();
        if (System.getProperty("toolkit.update.noExit") == null) System.exit(0);
        dispose();
    }

    private void showDownloaded(Path jar)
    {
        JButton launch = new JButton("Launch New Version"), folder = new JButton("Open Folder"), done = new JButton("Done");
        launch.setName("updateLaunch");
        folder.setName("updateOpenFolder");
        done.setName("updateDone");
        JDialog confirm = new JDialog(this, "Update downloaded", true);
        confirm.setName("updateDownloaded");
        JLabel text = new JLabel("<html><body style='width: 420px'><h3>Update downloaded</h3><p>Saved as:<br><b>" +
            esc(jar.toString()) + "</b></p><p>Launch New Version closes this Toolkit and starts the new one " +
            "(save your work first). Your settings carry over.</p></body></html>");
        text.setName("updateDownloadedText");
        text.setBorder(BorderFactory.createEmptyBorder(8, 12, 4, 12));
        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        row.add(done);
        row.add(folder);
        row.add(launch);
        confirm.add(text, BorderLayout.CENTER);
        confirm.add(row, BorderLayout.SOUTH);
        confirm.getRootPane().setDefaultButton(launch);
        done.addActionListener(e -> confirm.dispose());
        folder.addActionListener(e ->
        {
            try { Desktop.getDesktop().open(jar.getParent().toFile()); }
            catch (Exception ex) { JOptionPane.showMessageDialog(confirm, "The new version is in:\n" + jar.getParent(), "Update", JOptionPane.INFORMATION_MESSAGE); }
        });
        launch.addActionListener(e ->
        {
            try
            {
                UpdateChecker.launch(jar);
                if (Config.instance != null) Config.save();
                if (System.getProperty("toolkit.update.noExit") == null) System.exit(0);
                confirm.dispose();
            }
            catch (Exception ex)
            {
                JOptionPane.showMessageDialog(confirm, "Couldn't start it: " + ex.getMessage() + "\nOpen it from:\n" + jar,
                    "Update", JOptionPane.ERROR_MESSAGE);
            }
        });
        confirm.pack();
        confirm.setLocationRelativeTo(this);
        confirm.setVisible(true);
    }

    private static String mb(long bytes) { return String.format("%.1f MB", bytes / 1048576.0); }

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    private static void openUrl(String url)
    {
        try
        {
            if (url == null || url.isBlank()) return;
            if (System.getProperty("toolkit.update.noBrowser") != null) { lastOpenedUrl = url; return; }
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
                Desktop.getDesktop().browse(URI.create(url));
            else JOptionPane.showInputDialog(null, "Open this page in your browser:", "Release page", JOptionPane.INFORMATION_MESSAGE, null, null, url);
        }
        catch (Exception e)
        {
            JOptionPane.showInputDialog(null, "Open this page in your browser:", "Release page", JOptionPane.INFORMATION_MESSAGE, null, null, url);
        }
    }

    /** The last page Open Release Page was asked to open while -Dtoolkit.update.noBrowser is set (tests). */
    public static volatile String lastOpenedUrl;

    // ------------------------------------------------------------------ checks

    /** Startup: silent unless there's a newer, not-skipped release. Does nothing when disabled or headless. */
    public static void maybeCheckOnStartup(Frame owner)
    {
        if (GraphicsEnvironment.isHeadless() || UpdateChecker.disabledForThisRun()) return;
        if (Config.instance != null && !Config.instance.checkForUpdates) return;
        checkInBackground(owner, false);
    }

    /** Checks on a daemon thread. manual = always say what was found (Help > Check for Updates...). */
    public static void checkInBackground(Frame owner, boolean manual)
    {
        Thread t = new Thread(() ->
        {
            Release latest;
            try { latest = UpdateChecker.fetchLatest(); }
            catch (UpdateException e)
            {
                if (manual) SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(owner,
                    "Couldn't check for updates.\n" + e.getMessage(), "Check for Updates", JOptionPane.WARNING_MESSAGE));
                return;
            }
            boolean newer = UpdateChecker.isNewer(latest.tag(), UpdateChecker.CURRENT_VERSION);
            String skipped = Config.instance == null ? "" : Config.instance.skippedUpdateVersion;
            if (!newer)
            {
                if (manual) SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(owner,
                    "You're up to date (v" + UpdateChecker.CURRENT_VERSION + ").", "Check for Updates", JOptionPane.INFORMATION_MESSAGE));
                return;
            }
            if (!manual && skipped != null && skipped.equals(latest.tag())) return;
            SwingUtilities.invokeLater(() -> new UpdateDialog(owner, latest).setVisible(true));
        }, "Toolkit update check");
        t.setDaemon(true);
        t.start();
    }
}
