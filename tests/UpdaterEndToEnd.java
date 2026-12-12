import toolkit.functions.UpdateChecker;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;

/**
 * End to end test of the in-place updater helper (no GUI):
 *   java -cp toolkit.jar tests/UpdaterEndToEnd.java
 * Linux/macOS: really runs the generated .sh against a dummy jar in a folder with spaces and an
 * apostrophe, with a fake "java" that records its arguments, and checks the swap, the kept permissions,
 * the relaunch arguments and --cleanup-updater. Windows: checks the generated .cmd text. Also the jar check
 * and that --cleanup-updater refuses to delete anything that isn't one of our helper scripts.
 */
public class UpdaterEndToEnd
{
    static int failures = 0;

    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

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

    public static void main(String[] args) throws Exception
    {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path work = Files.createTempDirectory("updater-e2e");

        // ---- jar check
        Path empty = Files.write(work.resolve("empty.jar"), new byte[0]);
        Path junk = Files.write(work.resolve("junk.jar"), "PK not really a jar".getBytes());
        Path good = Files.write(work.resolve("good.jar"), realJar("x"));
        Path nomanifest;
        try (var zos = new java.util.zip.ZipOutputStream(Files.newOutputStream(work.resolve("nomf.jar"))))
        {
            zos.putNextEntry(new java.util.zip.ZipEntry("a.txt")); zos.write(1); zos.closeEntry();
        }
        nomanifest = work.resolve("nomf.jar");
        check(!UpdateChecker.isValidJar(empty) && !UpdateChecker.isValidJar(junk) && !UpdateChecker.isValidJar(nomanifest) &&
              !UpdateChecker.isValidJar(work.resolve("missing.jar")) && UpdateChecker.isValidJar(good),
            "isValidJar: empty, junk, no manifest and missing files are refused; a real jar is accepted");

        // ---- Windows script text (always checked, runs anywhere)
        Path wTarget = Path.of("C:\\Program Files\\Toolkit ATBR\\toolkit-atbr-windows-amd64.jar");
        Path wStaged = Path.of("C:\\Program Files\\Toolkit ATBR\\toolkit-atbr-windows-amd64.jar.new");
        Path wJava = Path.of("C:\\Program Files\\Java\\jdk-17\\bin\\javaw.exe");
        Path wScript = Path.of("C:\\Users\\Mike 100%\\AppData\\Local\\Temp\\toolkit-atbr-updater-abc123.cmd");
        String cmd = UpdateChecker.windowsScript(4242, wStaged, wTarget, wJava, wScript);
        check(cmd.contains("set \"PID=4242\"") && cmd.contains("tasklist /FI \"PID eq %PID%\""), "cmd: waits for the old PID with tasklist");
        check(cmd.contains("set \"TARGET=" + wTarget + "\"") && cmd.contains("set \"STAGED=" + wStaged + "\"") &&
              cmd.contains("set \"JAVA=" + wJava + "\""), "cmd: paths with spaces are set in quotes");
        check(cmd.contains("set \"SELF=C:\\Users\\Mike 100%%\\AppData\\Local\\Temp\\toolkit-atbr-updater-abc123.cmd\""), "cmd: a % in a path is doubled");
        check(cmd.contains("move /y \"%TARGET%\" \"%BACKUP%\"") && cmd.contains("move /y \"%STAGED%\" \"%TARGET%\"") &&
              cmd.contains("move /y \"%BACKUP%\" \"%TARGET%\"") && cmd.contains(".bak"), "cmd: keeps a .bak during the swap and restores it on failure");
        check(cmd.contains("start \"\" \"%JAVA%\" -jar \"%TARGET%\" --cleanup-updater \"%SELF%\""), "cmd: relaunches with start \"\" and --cleanup-updater");
        check(cmd.contains("\r\n") && !cmd.replace("\r\n", "").contains("\n"), "cmd: CRLF line endings");
        Path fakeHome = Files.createDirectories(work.resolve("jdk").resolve("bin"));
        String oldHome = System.getProperty("java.home");
        System.setProperty("java.home", work.resolve("jdk").toString());
        check(UpdateChecker.javaForRestart(true).getFileName().toString().equals("java.exe"), "javaw.exe missing: falls back to java.exe");
        Files.write(fakeHome.resolve("javaw.exe"), new byte[1]);
        check(UpdateChecker.javaForRestart(true).getFileName().toString().equals("javaw.exe"), "javaw.exe next to java.exe is preferred on Windows");
        System.setProperty("java.home", oldHome);

        // ---- the real thing on Linux/macOS
        if (!windows)
        {
            Path dir = Files.createDirectories(work.resolve("Mike's Toolkit folder"));
            Path target = dir.resolve("toolkit-atbr-linux-amd64.jar");
            Path staged = UpdateChecker.stagingFile(target);
            Files.write(target, realJar("OLD"));
            Files.write(staged, realJar("NEW"));
            Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rwxr-x---"));
            Path log = work.resolve("java-args.txt");
            Path fakeJava = work.resolve("fake java");
            Files.writeString(fakeJava, "#!/bin/sh\nfor a in \"$@\"; do echo \"$a\" >> '" + log + "'; done\n");
            fakeJava.toFile().setExecutable(true);
            Process old = new ProcessBuilder("sleep", "2").start(); // stands in for the running Toolkit
            Path script = UpdateChecker.writeUpdaterScript(Path.of(System.getProperty("java.io.tmpdir")), old.pid(), staged, target, fakeJava, false);
            check(script.getFileName().toString().matches("toolkit-atbr-updater-[a-z0-9]+\\.sh") && Files.isExecutable(script), "sh: helper written as an executable toolkit-atbr-updater-*.sh");
            String text = Files.readString(script);
            check(text.contains("kill -0") && text.contains("--cleanup-updater") && text.contains("'\\''"), "sh: waits with kill -0, quotes the apostrophe, passes --cleanup-updater");
            UpdateChecker.startUpdaterScript(script, false);
            Thread.sleep(800);
            check(Files.exists(staged) && new String(Files.readAllBytes(target)).length() > 0 && marker(target).equals("OLD"), "sh: waits while the old process is still running (jar not swapped yet)");
            long end = System.currentTimeMillis() + 15000;
            while (System.currentTimeMillis() < end && !Files.exists(log)) Thread.sleep(200);
            check(marker(target).equals("NEW") && !Files.exists(staged), "sh: the new jar replaced the old one and the staged file is gone");
            check(PosixFilePermissions.toString(Files.getPosixFilePermissions(target)).equals("rwxr-x---"), "sh: the jar keeps its permissions (rwxr-x---)");
            List<String> got = Files.exists(log) ? Files.readAllLines(log) : List.of();
            check(got.equals(List.of("-jar", target.toString(), "--cleanup-updater", script.toString())), "sh: relaunches the target with --cleanup-updater <script>: " + got);

            // the relaunched Toolkit would now do this:
            check(Files.exists(script) && UpdateChecker.isUpdaterScript(script), "cleanup: the helper script is recognised as ours");
            String[] rest = UpdateChecker.handleCleanupArgs(new String[] { "a.farc", "--cleanup-updater", script.toString(), "b.map" });
            check(Arrays.equals(rest, new String[] { "a.farc", "b.map" }), "cleanup: --cleanup-updater <path> is removed from the other arguments: " + Arrays.toString(rest));
            for (int i = 0; i < 30 && Files.exists(script); i++) Thread.sleep(100);
            check(!Files.exists(script), "cleanup: the helper script is deleted at startup");
        }

        // ---- --cleanup-updater only deletes our own scripts
        Path tmp = Path.of(System.getProperty("java.io.tmpdir"));
        Path victim1 = Files.write(tmp.resolve("not-an-updater-" + System.nanoTime() + ".sh"), "x".getBytes());
        Path victim2 = Files.write(tmp.resolve("toolkit-atbr-updater-" + System.nanoTime() + ".txt"), "x".getBytes());
        Path sub = Files.createDirectories(work.resolve("sub"));
        Path victim3 = Files.write(sub.resolve("toolkit-atbr-updater-zzz.sh"), "x".getBytes());
        Path victim4 = Files.write(work.resolve("victim4.txt"), "x".getBytes());
        Path link = tmp.resolve("toolkit-atbr-updater-link" + System.nanoTime() + ".sh");
        boolean linked = false;
        try { Files.createSymbolicLink(link, victim4); linked = true; } catch (Exception ignored) { }
        Path dirNamed = Files.createDirectories(tmp.resolve("toolkit-atbr-updater-dir" + System.nanoTime() + ".sh"));
        for (Path v : List.of(victim1, victim2, victim3, dirNamed))
            check(!UpdateChecker.cleanupUpdater(v.toString()) && Files.exists(v), "cleanup refuses: " + (v.getParent().equals(tmp) ? "" : "(other folder) ") + v.getFileName());
        if (linked) check(!UpdateChecker.cleanupUpdater(link.toString()) && Files.exists(victim4), "cleanup refuses a symlink named like a helper");
        check(!UpdateChecker.cleanupUpdater(null) && !UpdateChecker.cleanupUpdater("") && !UpdateChecker.cleanupUpdater("../../etc/passwd") &&
              !UpdateChecker.cleanupUpdater(tmp.resolve("toolkit-atbr-updater-missing.sh").toString()), "cleanup refuses empty, relative and missing paths");
        Path mine = Files.write(tmp.resolve("toolkit-atbr-updater-test" + System.nanoTime() + ".cmd"), "@echo off".getBytes());
        check(UpdateChecker.cleanupUpdater(mine.toString()), "cleanup accepts a toolkit-atbr-updater-*.cmd in the temp folder");
        for (int i = 0; i < 30 && Files.exists(mine); i++) Thread.sleep(100);
        check(!Files.exists(mine), "...and deletes it");
        Files.deleteIfExists(victim1); Files.deleteIfExists(victim2); Files.deleteIfExists(link); Files.deleteIfExists(dirNamed);

        System.out.println(failures == 0 ? "UPDATER E2E PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static String marker(Path jar) throws Exception
    {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar.toFile()))
        {
            return new String(z.getInputStream(z.getEntry("marker.txt")).readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
