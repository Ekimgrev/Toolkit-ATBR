import com.sun.net.httpserver.HttpServer;
import configurations.Config;
import cwlib.singleton.ResourceSystem;
import toolkit.functions.UpdateChecker;
import toolkit.functions.UpdateChecker.Asset;
import toolkit.functions.UpdateChecker.Release;
import toolkit.windows.Toolkit;
import toolkit.windows.UpdateDialog;
import toolkit.windows.managers.SettingsManager;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Offline test of the update checker: version comparison, picking the jar for the system, and, against a
 * local mock of the GitHub "latest release" API under xvfb, the startup check, Help > Check for Updates...,
 * Skip This Version, Download Update (-> Launch New Version / Open Folder / Done) and the Settings toggle.
 *   xvfb-run -a java -cp toolkit.jar tests/GuiUpdateChecker.java [screenshot-dir]
 */
public class GuiUpdateChecker
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out; // the Toolkit window takes over System.out
    static volatile String releaseJson;
    static byte[] jarBytes;

    /** A tiny but real jar (manifest + one entry), so the replace flow's jar check passes. */
    static byte[] realJar(String marker) throws Exception
    {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        java.util.jar.Manifest mf = new java.util.jar.Manifest();
        mf.getMainAttributes().put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
        try (java.util.jar.JarOutputStream jos = new java.util.jar.JarOutputStream(bos, mf))
        {
            jos.putNextEntry(new java.util.zip.ZipEntry("marker.txt"));
            jos.write(marker.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        return bos.toByteArray();
    }

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static boolean newer(String a, String b) { return UpdateChecker.isNewer(a, b); }

    static String releaseJson(int port, String tag)
    {
        String base = "http://127.0.0.1:" + port;
        return "{\"tag_name\":\"" + tag + "\",\"html_url\":\"https://example.invalid/release/" + tag + "\"," +
            "\"body\":\"## What's new\\r\\n- Update checker\\r\\n- Model size fix\\r\\n\",\"assets\":[" +
            asset("toolkit-atbr-windows-amd64.jar", base + "/a/win.jar") + "," +
            asset("toolkit-atbr-linux-amd64.jar", base + "/a/linux.jar") + "," +
            asset("mol-viewer-linux-amd64.jar", base + "/a/mol.jar") + "," +
            asset("mol-viewer-windows-amd64.jar", base + "/a/molw.jar") + "]}";
    }

    static String asset(String name, String url)
    {
        return "{\"name\":\"" + name + "\",\"browser_download_url\":\"" + url + "\",\"size\":" + jarBytes.length + "}";
    }

    public static void main(String[] args) throws Exception
    {
        try { test(args); }
        catch (Throwable t) { t.printStackTrace(OUT); OUT.println("GUI TEST ERROR"); System.exit(2); }
    }

    static void test(String[] args) throws Exception
    {
        File shots = args.length > 0 ? new File(args[0]) : null;
        if (shots != null) shots.mkdirs();

        // ---- versions
        check(UpdateChecker.CURRENT_VERSION.matches("\\d+\\.\\d+\\.\\d+"), "The build's version is one clean number: " + UpdateChecker.CURRENT_VERSION);
        check(newer("v0.2.1", "v0.2.0"), "v0.2.1 is newer than v0.2.0");
        check(UpdateChecker.CURRENT_VERSION.equals("0.4.2"), "This build reports 0.4.2 (release v0.4.2)");
        check(!newer("v0.4.2", UpdateChecker.CURRENT_VERSION) && !newer(UpdateChecker.CURRENT_VERSION, "v0.4.2"), "Release v0.4.2 is not an update for this build (up to date)");
        check(newer(UpdateChecker.CURRENT_VERSION, "v0.4.1"), "0.4.2 is newer than the previous release v0.4.1");
        check(newer(UpdateChecker.CURRENT_VERSION, "0.4.0") && newer("v0.4.3", UpdateChecker.CURRENT_VERSION), "0.4.2 is newer than 0.4.0, and v0.4.3 would be an update");
        check(!newer("v0.2.0", "v0.2.1"), "v0.2.0 is not newer than v0.2.1");
        check(newer("v0.10.0", "v0.2.0"), "v0.10.0 is newer than v0.2.0 (numbers, not text)");
        check(!newer("v0.2.0", "0.2.0") && !newer("0.2.0", "v0.2.0"), "Equal versions, with or without v, are not updates");
        check(newer("v1.0", "0.9.9"), "v1.0 is newer than 0.9.9 (missing parts are 0)");
        check(!newer("v0.3.0-beta.1", "0.3.0") && newer("0.3.0", "v0.3.0-beta.1"), "A pre-release is older than its release");
        check(newer("v0.3.0-beta.2", "v0.3.0-beta.1") && newer("v0.3.0-rc.1", "v0.3.0-beta.9"), "Pre-releases order by their parts");
        check(newer("v0.3.0-beta.1", "v0.2.9"), "A 0.3.0 pre-release is newer than 0.2.9");
        check(!newer("latest", "0.2.0") && !newer("", "0.2.0") && !newer(null, "0.2.0") && !newer("v0.x", "0.2.0") &&
              !newer("nightly-2026", "0.2.0"), "Malformed tags are never an update");
        check(UpdateChecker.compare("v0.2.0", "garbage") == null, "Comparing with garbage gives no answer");

        // ---- assets
        jarBytes = new byte[300_000];
        for (int i = 0; i < jarBytes.length; i++) jarBytes[i] = (byte) (i * 31);
        jarBytes[0] = 'P'; jarBytes[1] = 'K';
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        int[] hits = { 0 };
        server.createContext("/release", ex ->
        {
            hits[0]++;
            check("application/vnd.github+json".equals(ex.getRequestHeaders().getFirst("Accept")) &&
                  "Toolkit-ATBR".equals(ex.getRequestHeaders().getFirst("User-Agent")), "The request sends Accept: application/vnd.github+json and User-Agent: Toolkit-ATBR");
            byte[] b = releaseJson.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.createContext("/a", ex ->
        {
            ex.sendResponseHeaders(200, jarBytes.length);
            ex.getResponseBody().write(jarBytes);
            ex.close();
        });
        server.start();
        releaseJson = releaseJson(port, "v9.9.0");
        String url = "http://127.0.0.1:" + port + "/release";

        Release rel = UpdateChecker.fetchLatest(url);
        check(rel.tag().equals("v9.9.0") && rel.version().equals("9.9.0") && rel.assets().size() == 4 &&
              rel.pageUrl().endsWith("/v9.9.0") && rel.notes().contains("Update checker"), "Parses tag, page, notes and assets from the API JSON");
        Asset win = UpdateChecker.pickAsset(rel, "Windows 11", "amd64");
        Asset lin = UpdateChecker.pickAsset(rel, "Linux", "amd64");
        check(win != null && win.name().equals("toolkit-atbr-windows-amd64.jar"), "Windows gets toolkit-atbr-windows-amd64.jar");
        check(lin != null && lin.name().equals("toolkit-atbr-linux-amd64.jar"), "Linux gets toolkit-atbr-linux-amd64.jar (never the MOL Viewer)");
        check(UpdateChecker.pickAsset(rel, "Mac OS X", "aarch64") == null, "A system with no matching jar gets none (only the release page is offered)");
        Release odd = UpdateChecker.parse("{\"tag_name\":\"v1.0.0\",\"assets\":[{\"name\":\"Toolkit-ATBR.jar\",\"browser_download_url\":\"http://x/y\",\"size\":5}," +
            "{\"name\":\"mol-viewer.jar\",\"browser_download_url\":\"http://x/z\",\"size\":5}]}");
        check(UpdateChecker.pickAsset(odd, "Mac OS X", "aarch64") != null && UpdateChecker.pickAsset(odd, "Windows 10", "amd64").name().equals("Toolkit-ATBR.jar"),
            "A single toolkit jar with no system in its name is used anywhere");
        check(UpdateChecker.versionedName("toolkit-atbr-windows-amd64.jar", "v0.3.0").equals("toolkit-atbr-v0.3.0-windows-amd64.jar"), "Downloads are named toolkit-atbr-v0.3.0-windows-amd64.jar");
        check(!UpdateChecker.versionedName("Toolkit-ATBR.jar", "0.3.0").equals("Toolkit-ATBR.jar"), "Any name is made different from the running jar's");

        // ---- offline / bad answers
        try { UpdateChecker.fetchLatest("http://127.0.0.1:1/none"); check(false, "An unreachable server throws"); }
        catch (UpdateChecker.UpdateException e) { check(e.getMessage().contains("internet"), "An unreachable server gives a friendly message: " + e.getMessage()); }
        try { UpdateChecker.parse("<html>not json"); check(false, "Bad JSON throws"); }
        catch (UpdateChecker.UpdateException e) { check(true, "Bad JSON gives a friendly message: " + e.getMessage()); }

        // ---- GUI
        Path work = Files.createTempDirectory("update-test");
        Config.path = work.resolve("config.json");
        System.setProperty("toolkit.noUpdateCheck", "x"); // nothing may phone GitHub while the window is built
        System.setProperty("toolkit.update.noBrowser", "1");
        System.setProperty("toolkit.update.noExit", "1");
        System.setProperty(UpdateChecker.NO_REPLACE_PROPERTY, "1"); // the replace flow has its own section below
        Config.initialize();
        check(Config.instance.checkForUpdates && "".equals(Config.instance.skippedUpdateVersion), "New config: checkForUpdates on, skippedUpdateVersion empty");
        toolkit.Launcher.installLookAndFeel();
        Config.instance.useLegacyFileDialogue = true;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        System.clearProperty("toolkit.noUpdateCheck");
        System.setProperty(UpdateChecker.URL_PROPERTY, url);

        // Startup check -> dialog.
        EventQueue.invokeLater(() -> UpdateDialog.maybeCheckOnStartup(tk));
        JDialog dialog = waitDialog(d -> "updateDialog".equals(d.getName()));
        check(dialog != null, "Startup check opens Update Available when a newer release exists");
        String heading = textOf(dialog, "updateHeading");
        check(heading.contains("v" + UpdateChecker.CURRENT_VERSION) && heading.contains("v9.9.0"), "It shows current -> latest version");
        JTextArea notes = (JTextArea) named(dialog, "updateNotes");
        check(notes.getText().contains("Update checker") && !notes.getText().contains("\r") && !notes.isEditable(), "Release notes are shown (read-only)");
        check(find(dialog, JScrollPane.class).stream().anyMatch(s -> s.getViewport().getView() == notes), "Release notes are in a scroll area");
        List<String> buttons = find(dialog, JButton.class).stream().filter(Component::isVisible).map(JButton::getText).toList();
        check(buttons.containsAll(List.of("Download Update", "Open Release Page", "Skip This Version", "Later")), "Buttons: " + buttons);
        shot(shots, dialog, "update-available.png");

        EventQueue.invokeLater(() -> button(dialog, "Open Release Page").doClick());
        Thread.sleep(300);
        check("https://example.invalid/release/v9.9.0".equals(UpdateDialog.lastOpenedUrl), "Open Release Page opens the release's html_url");

        onEdt(() -> button(dialog, "Skip This Version").doClick());
        Thread.sleep(300);
        check(!dialog.isShowing(), "Skip This Version closes the dialog");
        check("v9.9.0".equals(Config.instance.skippedUpdateVersion) && Files.readString(Config.path).contains("\"skippedUpdateVersion\": \"v9.9.0\""),
            "It saves skippedUpdateVersion in config.json");

        // Skipped: startup stays silent.
        int before = hits[0];
        EventQueue.invokeLater(() -> UpdateDialog.maybeCheckOnStartup(tk));
        Thread.sleep(2000);
        check(hits[0] > before && findDialog(d -> "updateDialog".equals(d.getName())) == null, "A skipped version is not shown again at startup");

        // Switched off in Settings: no request at all.
        Config.instance.checkForUpdates = false;
        before = hits[0];
        EventQueue.invokeLater(() -> UpdateDialog.maybeCheckOnStartup(tk));
        Thread.sleep(1200);
        check(hits[0] == before, "With checkForUpdates off, startup doesn't contact the server");
        Config.instance.checkForUpdates = true;

        // Newer than the skipped one: shown at startup. Manual check: shown even when skipped.
        releaseJson = releaseJson(port, "v9.9.1");
        EventQueue.invokeLater(() -> UpdateDialog.maybeCheckOnStartup(tk));
        JDialog newer = waitDialog(d -> "updateDialog".equals(d.getName()));
        check(newer != null && textOf(newer, "updateHeading").contains("v9.9.1"), "A release newer than the skipped one is shown");
        onEdt(() -> button(newer, "Later").doClick());
        Thread.sleep(300);
        check(!newer.isShowing() && "v9.9.0".equals(Config.instance.skippedUpdateVersion), "Later closes without skipping");

        releaseJson = releaseJson(port, "v9.9.0");
        JMenuItem[] manual = { null };
        onEdt(() -> manual[0] = menuItem(tk.getJMenuBar(), "Check for Updates..."));
        check(manual[0] != null, "Help > Check for Updates... exists");
        EventQueue.invokeLater(manual[0]::doClick);
        JDialog again = waitDialog(d -> "updateDialog".equals(d.getName()));
        check(again != null, "Help > Check for Updates... shows a skipped version anyway");
        onEdt(() -> button(again, "Later").doClick());
        Thread.sleep(300);

        // Up to date.
        releaseJson = releaseJson(port, "v" + UpdateChecker.CURRENT_VERSION);
        EventQueue.invokeLater(manual[0]::doClick);
        JDialog uptodate = waitDialog(d -> d.isModal() && find(d, JLabel.class).stream().anyMatch(l -> l.getText() != null && l.getText().contains("up to date")));
        check(uptodate != null && find(uptodate, JLabel.class).stream().anyMatch(l -> l.getText().contains("You're up to date (v" + UpdateChecker.CURRENT_VERSION + ")")),
            "Manual check says \"You're up to date (v" + UpdateChecker.CURRENT_VERSION + ")\"");
        if (uptodate != null) onEdt(uptodate::dispose);
        Thread.sleep(300);

        // Offline.
        System.setProperty(UpdateChecker.URL_PROPERTY, "http://127.0.0.1:1/none");
        EventQueue.invokeLater(manual[0]::doClick);
        JDialog offline = waitDialog(d -> d.isModal() && find(d, JLabel.class).stream().anyMatch(l -> l.getText() != null && l.getText().contains("Couldn't check")));
        check(offline != null, "Manual check offline shows a friendly message");
        if (offline != null) onEdt(offline::dispose);
        before = hits[0];
        EventQueue.invokeLater(() -> UpdateDialog.maybeCheckOnStartup(tk));
        Thread.sleep(1500);
        check(findDialog(d -> d.isModal()) == null, "Startup check offline is silent");
        System.setProperty(UpdateChecker.URL_PROPERTY, url);
        releaseJson = releaseJson(port, "v9.9.0");

        // Download Update -> temp dir.
        Path dl = work.resolve("downloads");
        Release r2 = UpdateChecker.fetchLatest(url);
        Asset linux = UpdateChecker.pickAsset(r2, "Linux", "amd64");
        EventQueue.invokeLater(() -> new UpdateDialog(tk, r2, linux, dl).setVisible(true));
        JDialog d3 = waitDialog(d -> "updateDialog".equals(d.getName()));
        check(d3 != null, "Update dialog opens for the download test");
        UpdateDialog ud = (UpdateDialog) d3;
        onEdt(() -> button(d3, "Download Update").doClick());
        JDialog done = waitDialog(d -> "updateDownloaded".equals(d.getName()));
        check(done != null, "After Download Update a confirmation dialog appears");
        Path jar = dl.resolve("toolkit-atbr-v9.9.0-linux-amd64.jar");
        check(Files.exists(jar) && Files.size(jar) == jarBytes.length && java.util.Arrays.equals(Files.readAllBytes(jar), jarBytes),
            "The jar is downloaded intact as " + jar.getFileName());
        try (var s = Files.list(dl)) { check(s.noneMatch(p -> p.toString().endsWith(".part")), "No .part file is left"); }
        check(jar.equals(ud.downloaded), "The dialog remembers where it saved the jar");
        List<String> b2 = done == null ? List.of() : find(done, JButton.class).stream().map(JButton::getText).toList();
        check(b2.containsAll(List.of("Launch New Version", "Open Folder", "Done")), "Confirmation buttons: " + b2);
        check(done != null && textOf(done, "updateDownloadedText").contains(jar.toString()), "It shows where the jar is");
        shot(shots, done, "update-downloaded.png");
        if (done != null) onEdt(() -> button(done, "Done").doClick());
        Thread.sleep(300);
        check(!d3.isShowing(), "Done closes everything");

        // ---- Replace Current Toolkit & Restart (Linux helper script is run for real in tests/UpdaterEndToEnd).
        System.clearProperty(UpdateChecker.NO_REPLACE_PROPERTY);
        System.setProperty(UpdateChecker.NO_HELPER_PROPERTY, "1"); // write the script, don't start it
        Path installDir = Files.createDirectory(work.resolve("install dir"));
        Path running = installDir.resolve("toolkit-atbr-linux-amd64.jar");
        byte[] oldJar = realJar("old");
        Files.write(running, oldJar);
        System.setProperty(UpdateChecker.RUNNING_JAR_PROPERTY, running.toString());
        check(UpdateChecker.runningJar() != null && UpdateChecker.runningJar().equals(running.toAbsolutePath().normalize()),
            "A writable .jar is offered for replacing");
        byte[] newJar = realJar("new");
        byte[] savedBytes = jarBytes;
        jarBytes = newJar;
        releaseJson = releaseJson(port, "v9.9.0");
        Release r3 = UpdateChecker.fetchLatest(url);
        Asset linux3 = UpdateChecker.pickAsset(r3, "Linux", "amd64");

        // Cancel in the choice: nothing downloaded.
        EventQueue.invokeLater(() -> new UpdateDialog(tk, r3, linux3, dl).setVisible(true));
        JDialog d4 = waitDialog(d -> "updateDialog".equals(d.getName()));
        EventQueue.invokeLater(() -> button(d4, "Download Update").doClick());
        JDialog choice = waitDialog(d -> "updateInstallChoice".equals(d.getName()));
        check(choice != null, "Download Update asks how to install when Toolkit runs from a writable jar");
        List<String> cb = choice == null ? List.of() : find(choice, JButton.class).stream().map(JButton::getText).toList();
        check(cb.equals(List.of("Cancel", "Save to a Different File", "Replace Current Toolkit & Restart")), "Choices: " + cb);
        check(choice != null && textOf(choice, "updateInstallChoiceText").contains(running.toString()), "The question names the jar that would be replaced");
        shot(shots, choice, "update-install-choice.png");
        onEdt(() -> button(choice, "Cancel").doClick());
        Thread.sleep(500);
        check(d4.isShowing() && !Files.exists(UpdateChecker.stagingFile(running)), "Cancel downloads nothing and leaves the update dialog open");

        // Save to a Different File: the old behaviour.
        Path dl2 = work.resolve("downloads2");
        onEdt(() -> d4.dispose());
        EventQueue.invokeLater(() -> new UpdateDialog(tk, r3, linux3, dl2).setVisible(true));
        JDialog d5 = waitDialog(d -> "updateDialog".equals(d.getName()));
        EventQueue.invokeLater(() -> button(d5, "Download Update").doClick());
        JDialog choice2 = waitDialog(d -> "updateInstallChoice".equals(d.getName()));
        onEdt(() -> button(choice2, "Save to a Different File").doClick());
        JDialog done2 = waitDialog(d -> "updateDownloaded".equals(d.getName()));
        check(done2 != null && Files.exists(dl2.resolve("toolkit-atbr-v9.9.0-linux-amd64.jar")), "Save to a Different File saves a separate jar");
        check(java.util.Arrays.equals(Files.readAllBytes(running), oldJar), "...and the running jar is untouched");
        if (done2 != null) onEdt(() -> button(done2, "Done").doClick());
        Thread.sleep(300);

        // Replace: stages a valid jar next to the running one and writes the helper script.
        EventQueue.invokeLater(() -> new UpdateDialog(tk, r3, linux3, dl2).setVisible(true));
        JDialog d6 = waitDialog(d -> "updateDialog".equals(d.getName()));
        EventQueue.invokeLater(() -> button(d6, "Download Update").doClick());
        JDialog choice3 = waitDialog(d -> "updateInstallChoice".equals(d.getName()));
        onEdt(() -> button(choice3, "Replace Current Toolkit & Restart").doClick());
        UpdateDialog ud6 = (UpdateDialog) d6;
        for (int i = 0; i < 100 && ud6.updaterScript == null; i++) Thread.sleep(100);
        Path script = ud6.updaterScript;
        check(script != null && Files.isRegularFile(script) && script.getFileName().toString().startsWith("toolkit-atbr-updater-") &&
              script.getFileName().toString().endsWith(".sh"), "Replace writes a toolkit-atbr-updater-*.sh helper in the temp folder: " + script);
        String scriptText = script == null ? "" : Files.readString(script);
        check(scriptText.contains(running.toAbsolutePath().toString()) && scriptText.contains("--cleanup-updater") &&
              scriptText.contains("kill -0") && scriptText.contains("PID=" + ProcessHandle.current().pid()),
            "The script waits for this process, names the jar and passes --cleanup-updater");
        Path staged = UpdateChecker.stagingFile(running);
        check(Files.isRegularFile(staged) && java.util.Arrays.equals(Files.readAllBytes(staged), newJar) && UpdateChecker.isValidJar(staged),
            "The new jar is staged intact next to the running one: " + staged.getFileName());
        check(java.util.Arrays.equals(Files.readAllBytes(running), oldJar), "The running jar isn't touched until Toolkit has exited");
        Thread.sleep(300);
        check(!d6.isShowing(), "The update dialog closes (Toolkit would exit now)");
        if (script != null) Files.deleteIfExists(script);
        Files.deleteIfExists(staged);

        // A download that isn't a jar is refused before anything is replaced.
        jarBytes = savedBytes; // 300 KB of junk starting with PK
        releaseJson = releaseJson(port, "v9.9.0");
        Release r4 = UpdateChecker.fetchLatest(url);
        Asset linux4 = UpdateChecker.pickAsset(r4, "Linux", "amd64");
        EventQueue.invokeLater(() -> new UpdateDialog(tk, r4, linux4, dl2).setVisible(true));
        JDialog d7 = waitDialog(d -> "updateDialog".equals(d.getName()));
        EventQueue.invokeLater(() -> button(d7, "Download Update").doClick());
        JDialog choice4 = waitDialog(d -> "updateInstallChoice".equals(d.getName()));
        onEdt(() -> button(choice4, "Replace Current Toolkit & Restart").doClick());
        JDialog bad = waitDialog(d -> d.isModal() && find(d, JLabel.class).stream().anyMatch(l -> l.getText() != null && l.getText().contains("isn't a valid Toolkit jar")));
        check(bad != null, "A download that isn't a jar shows an error");
        if (bad != null) onEdt(bad::dispose);
        Thread.sleep(300);
        check(java.util.Arrays.equals(Files.readAllBytes(running), oldJar) && !Files.exists(UpdateChecker.stagingFile(running)) && ((UpdateDialog) d7).updaterScript == null,
            "...nothing was replaced and no staged file is left");
        onEdt(d7::dispose);
        System.clearProperty(UpdateChecker.RUNNING_JAR_PROPERTY);
        System.setProperty(UpdateChecker.NO_REPLACE_PROPERTY, "1");
        check(UpdateChecker.runningJar() == null, "Not running from a jar: no replace option");
        System.clearProperty(UpdateChecker.NO_REPLACE_PROPERTY);
        Path ro = Files.createDirectory(work.resolve("ro"));
        Path roJar = Files.write(ro.resolve("t.jar"), oldJar);
        System.setProperty(UpdateChecker.RUNNING_JAR_PROPERTY, roJar.toString());
        boolean roSet = ro.toFile().setWritable(false);
        boolean skipRo = !roSet || Files.isWritable(ro) || "root".equals(System.getProperty("user.name"));
        check(skipRo || UpdateChecker.runningJar() == null, "A read-only folder: no replace option" + (skipRo ? " (skipped: can't make it read-only here)" : ""));
        ro.toFile().setWritable(true);
        System.clearProperty(UpdateChecker.RUNNING_JAR_PROPERTY);
        System.setProperty(UpdateChecker.NO_REPLACE_PROPERTY, "1");
        jarBytes = savedBytes;

        // Settings toggle.
        EventQueue.invokeLater(() -> new SettingsManager(tk).setVisible(true));
        SettingsManager sm = null;
        for (int i = 0; i < 100 && sm == null; i++)
        {
            for (Window w : Window.getWindows()) if (w instanceof SettingsManager s && s.isShowing()) sm = s;
            Thread.sleep(100);
        }
        JCheckBox box = sm == null ? null : (JCheckBox) named(sm, "settingCheckForUpdates");
        check(box != null && box.isSelected() && box.getText().equals("Check for Updates on Startup"), "File > Settings has \"Check for Updates on Startup\", ticked by default");
        SettingsManager fsm = sm;
        shot(shots, fsm, "update-settings.png");
        onEdt(() -> { box.setSelected(false); fsm.dispose(); });
        check(!Config.instance.checkForUpdates && Files.readString(Config.path).contains("\"checkForUpdates\": false"), "Unticking it is saved in config.json");

        server.stop(0);
        OUT.println(failures == 0 ? "GUI UPDATE CHECKER PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static void shot(File dir, Window w, String name) throws Exception
    {
        if (dir == null || w == null) return;
        Thread.sleep(300);
        Rectangle r = onEdtGet(() -> w.getBounds());
        BufferedImage img = new Robot().createScreenCapture(r);
        ImageIO.write(img, "png", new File(dir, name));
    }

    static String textOf(Container root, String name)
    {
        Component c = named(root, name);
        return c instanceof JLabel l ? l.getText() : "";
    }

    static Component named(Container root, String name)
    {
        for (Component c : root.getComponents())
        {
            if (name.equals(c.getName())) return c;
            if (c instanceof Container k)
            {
                Component f = named(k, name);
                if (f != null) return f;
            }
        }
        return null;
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

    static JButton button(Container c, String text)
    {
        return find(c, JButton.class).stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
    }

    static JDialog findDialog(Predicate<JDialog> p)
    {
        for (Window w : Window.getWindows())
            if (w instanceof JDialog d && d.isShowing() && p.test(d)) return d;
        return null;
    }

    static JDialog waitDialog(Predicate<JDialog> p) throws Exception
    {
        for (int i = 0; i < 100; i++)
        {
            JDialog d = findDialog(p);
            if (d != null) return d;
            Thread.sleep(100);
        }
        return null;
    }

    static <T extends Component> List<T> find(Container root, Class<T> type)
    {
        List<T> out = new ArrayList<>();
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c)) out.add(type.cast(c));
            if (c instanceof Container k) out.addAll(find(k, type));
        }
        return out;
    }

    static void onEdt(Runnable r) throws Exception { EventQueue.invokeAndWait(r); }

    static <T> T onEdtGet(java.util.concurrent.Callable<T> c) throws Exception
    {
        Object[] box = { null };
        EventQueue.invokeAndWait(() -> { try { box[0] = c.call(); } catch (Exception e) { throw new RuntimeException(e); } });
        @SuppressWarnings("unchecked") T t = (T) box[0];
        return t;
    }
}
