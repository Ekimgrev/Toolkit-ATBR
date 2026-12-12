package toolkit.functions;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cwlib.CwlibConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Looks for a newer Toolkit-ATBR release on GitHub and downloads its jar. No GUI here (see
 * {@link toolkit.windows.UpdateDialog}), so it can be tested offline: point
 * {@code -Dtoolkit.updateUrl=} at any server that returns the same JSON as the GitHub
 * "latest release" API.
 */
public final class UpdateChecker
{
    /**
     * The release this build is. THE one place to change it: set it to the new tag (without
     * the leading v) when cutting a release, eg. "0.3.0" for the tag v0.3.0.
     */
    public static final String CURRENT_VERSION = "0.4.1";

    public static final String LATEST_RELEASE_URL = "https://api.github.com/repos/Ekimgrev/Toolkit-ATBR/releases/latest";
    public static final String URL_PROPERTY = "toolkit.updateUrl";
    public static final String DISABLE_PROPERTY = "toolkit.noUpdateCheck", DISABLE_ENV = "TOOLKIT_ATBR_NO_UPDATE_CHECK";
    static final int TIMEOUT_SECONDS = 8;

    private UpdateChecker() { }

    public record Asset(String name, String url, long size) { }

    public record Release(String tag, String pageUrl, String notes, List<Asset> assets)
    {
        /** The tag without a leading v, eg. "0.3.0". */
        public String version() { return stripV(tag); }
    }

    /** Thrown for any failure to reach or understand the release server; the message is user-friendly. */
    public static final class UpdateException extends IOException
    {
        public UpdateException(String message, Throwable cause) { super(message, cause); }
        public UpdateException(String message) { super(message); }
    }

    // ---------------------------------------------------------------- checking

    /** The URL to ask: -Dtoolkit.updateUrl if set, else the GitHub API. */
    public static String releaseUrl()
    {
        String custom = System.getProperty(URL_PROPERTY);
        return custom == null || custom.isBlank() ? LATEST_RELEASE_URL : custom.trim();
    }

    /** False when update checks are switched off for this run (tests, scripts). */
    public static boolean disabledForThisRun()
    {
        if (System.getProperty(DISABLE_PROPERTY) != null) return true;
        String env = System.getenv(DISABLE_ENV);
        return env != null && !env.isBlank() && !env.equals("0");
    }

    public static Release fetchLatest() throws UpdateException { return fetchLatest(releaseUrl()); }

    public static Release fetchLatest(String url) throws UpdateException
    {
        try
        {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Toolkit-ATBR")
                .GET().build();
            HttpResponse<String> response = client().send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 403 || status == 429)
                throw new UpdateException("GitHub is limiting requests from this connection right now. Try again in a while.");
            if (status == 404)
                throw new UpdateException("No release has been published yet.");
            if (status < 200 || status >= 300)
                throw new UpdateException("GitHub answered with an error (HTTP " + status + ").");
            return parse(response.body());
        }
        catch (UpdateException e) { throw e; }
        catch (java.net.http.HttpTimeoutException e) { throw new UpdateException("GitHub didn't answer in time.", e); }
        catch (IOException e) { throw new UpdateException("Couldn't reach GitHub. Check your internet connection.", e); }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new UpdateException("The check was interrupted.", e);
        }
        catch (RuntimeException e) { throw new UpdateException("Couldn't understand the update information.", e); }
    }

    private static HttpClient client()
    {
        return HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(TIMEOUT_SECONDS))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    /** Reads the JSON of a GitHub release (tag_name, html_url, body, assets). */
    public static Release parse(String json) throws UpdateException
    {
        try
        {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            String tag = str(o, "tag_name");
            if (tag.isBlank()) throw new UpdateException("The release has no version.");
            List<Asset> assets = new ArrayList<>();
            if (o.has("assets") && o.get("assets").isJsonArray())
            {
                JsonArray array = o.getAsJsonArray("assets");
                for (JsonElement e : array)
                {
                    JsonObject a = e.getAsJsonObject();
                    String name = str(a, "name"), url = str(a, "browser_download_url");
                    long size = a.has("size") && !a.get("size").isJsonNull() ? a.get("size").getAsLong() : -1;
                    if (!name.isBlank() && !url.isBlank()) assets.add(new Asset(name, url, size));
                }
            }
            return new Release(tag, str(o, "html_url"), str(o, "body"), assets);
        }
        catch (UpdateException e) { throw e; }
        catch (RuntimeException e) { throw new UpdateException("Couldn't understand the update information.", e); }
    }

    private static String str(JsonObject o, String key)
    {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }

    // ---------------------------------------------------------------- versions

    private static final Pattern VERSION = Pattern.compile(
        "^[vV]?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:\\.(\\d+))?(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$");

    static String stripV(String tag)
    {
        String t = tag == null ? "" : tag.trim();
        return t.startsWith("v") || t.startsWith("V") ? t.substring(1) : t;
    }

    /**
     * Compares two version tags (a leading v is ignored, missing parts count as 0, a pre-release
     * such as -beta.1 is older than the same release). Returns null if either isn't a version.
     */
    public static Integer compare(String a, String b)
    {
        Matcher ma = VERSION.matcher(a == null ? "" : a.trim()), mb = VERSION.matcher(b == null ? "" : b.trim());
        if (!ma.matches() || !mb.matches()) return null;
        for (int i = 1; i <= 4; i++)
        {
            long x = ma.group(i) == null ? 0 : Long.parseLong(ma.group(i));
            long y = mb.group(i) == null ? 0 : Long.parseLong(mb.group(i));
            if (x != y) return x < y ? -1 : 1;
        }
        String pa = ma.group(5), pb = mb.group(5);
        if (pa == null && pb == null) return 0;
        if (pa == null) return 1;
        if (pb == null) return -1;
        String[] xa = pa.split("\\."), xb = pb.split("\\.");
        for (int i = 0; i < Math.max(xa.length, xb.length); i++)
        {
            if (i >= xa.length) return -1;
            if (i >= xb.length) return 1;
            boolean na = xa[i].matches("\\d+"), nb = xb[i].matches("\\d+");
            int c;
            if (na && nb) c = Long.compare(Long.parseLong(xa[i]), Long.parseLong(xb[i]));
            else if (na) c = -1;
            else if (nb) c = 1;
            else c = xa[i].compareTo(xb[i]);
            if (c != 0) return c < 0 ? -1 : 1;
        }
        return 0;
    }

    /** True if "latest" is a real version and newer than "current". Anything unreadable is not an update. */
    public static boolean isNewer(String latest, String current)
    {
        Integer c = compare(latest, current);
        return c != null && c > 0;
    }

    // ------------------------------------------------------------------ assets

    /**
     * The release's Toolkit jar for this computer: eg. toolkit-atbr-windows-amd64.jar on Windows.
     * Never the standalone MOL Viewer. Falls back to a lone Toolkit jar with no system in its name.
     * Null if there isn't one (then only the release page is offered).
     */
    public static Asset pickAsset(Release release, String osName, String arch)
    {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        String want = os.contains("win") ? "windows" : os.contains("mac") || os.contains("darwin") ? "mac" : "linux";
        String a = arch == null ? "" : arch.toLowerCase(Locale.ROOT);
        String wantArch = a.contains("aarch64") || a.contains("arm64") ? "aarch64" : "amd64";

        Asset best = null, neutral = null;
        int bestScore = -1;
        for (Asset asset : release.assets())
        {
            String n = asset.name().toLowerCase(Locale.ROOT);
            if (!n.endsWith(".jar") || !n.contains("toolkit") || n.contains("mol-viewer") || n.contains("molviewer")) continue;
            boolean osMatch = n.contains(want) || (want.equals("mac") && (n.contains("macos") || n.contains("osx")));
            boolean otherOs = !osMatch && (n.contains("windows") || n.contains("linux") || n.contains("mac") || n.contains("osx"));
            if (otherOs) continue;
            if (!osMatch) { if (neutral == null) neutral = asset; continue; }
            int score = 1;
            if (n.contains(wantArch) || (wantArch.equals("amd64") && (n.contains("x64") || n.contains("x86_64")))) score += 2;
            if (n.contains("toolkit-atbr")) score += 1;
            if (score > bestScore) { best = asset; bestScore = score; }
        }
        return best != null ? best : neutral;
    }

    public static Asset pickAsset(Release release)
    {
        return pickAsset(release, System.getProperty("os.name"), System.getProperty("os.arch"));
    }

    // ---------------------------------------------------------------- download

    /** Where the update goes: next to the running jar, or ~/Downloads when that folder can't be written. */
    public static Path downloadDirectory()
    {
        Path home = Path.of(System.getProperty("user.home", "."));
        File dir = CwlibConfiguration.JAR_DIRECTORY;
        try
        {
            if (dir != null && dir.isDirectory() && Files.isWritable(dir.toPath())) return dir.getAbsoluteFile().toPath().normalize();
        }
        catch (RuntimeException ignored) { }
        return home.resolve("Downloads");
    }

    /** eg. toolkit-atbr-windows-amd64.jar + 0.3.0 -> toolkit-atbr-v0.3.0-windows-amd64.jar (never the running jar's name). */
    public static String versionedName(String assetName, String version)
    {
        String v = "v" + stripV(version);
        String n = assetName.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (n.contains(v)) return n;
        String lower = n.toLowerCase(Locale.ROOT);
        int i = lower.indexOf("toolkit-atbr");
        if (i >= 0)
        {
            int end = i + "toolkit-atbr".length();
            return n.substring(0, end) + "-" + v + n.substring(end);
        }
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) + "-" + v + n.substring(dot) : n + "-" + v;
    }

    public interface Progress { void update(long done, long total); }

    /**
     * Downloads the asset to dir under a versioned name, through a .part file that is renamed when it's
     * complete. Returns the jar, or null if cancelled (nothing is left behind).
     */
    public static Path download(Asset asset, String version, Path dir, Progress progress, BooleanSupplier cancelled)
        throws UpdateException
    {
        Path target = dir.resolve(versionedName(asset.name(), version));
        return download(asset, dir, target.resolveSibling(target.getFileName() + ".part"), progress, cancelled, target);
    }

    /** Downloads into the given .part file (renamed to nothing: the caller moves it). Returns the part, or null if cancelled. */
    static Path download(Asset asset, Path dir, Path part, Progress progress, BooleanSupplier cancelled) throws UpdateException
    {
        return download(asset, dir, part, progress, cancelled, null);
    }

    private static Path download(Asset asset, Path dir, Path part, Progress progress, BooleanSupplier cancelled, Path target)
        throws UpdateException
    {
        try
        {
            Files.createDirectories(dir);
            HttpRequest request = HttpRequest.newBuilder(URI.create(asset.url()))
                .timeout(Duration.ofMinutes(10))
                .header("User-Agent", "Toolkit-ATBR")
                .header("Accept", "application/octet-stream")
                .GET().build();
            HttpResponse<InputStream> response = client().send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new UpdateException("The download failed (HTTP " + response.statusCode() + ").");
            long total = response.headers().firstValueAsLong("Content-Length").orElse(asset.size());
            long done = 0;
            try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(part))
            {
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) >= 0)
                {
                    if (cancelled != null && cancelled.getAsBoolean())
                    {
                        out.close();
                        Files.deleteIfExists(part);
                        return null;
                    }
                    out.write(buffer, 0, n);
                    done += n;
                    if (progress != null) progress.update(done, total);
                }
            }
            if (done == 0 || (asset.size() > 0 && done != asset.size()))
                throw new UpdateException("The download was incomplete. Try again.");
            if (target == null) return part;
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            return target;
        }
        catch (UpdateException e) { cleanup(part); throw e; }
        catch (IOException e)
        {
            cleanup(part);
            throw new UpdateException("The download failed: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
        }
        catch (InterruptedException e)
        {
            cleanup(part);
            Thread.currentThread().interrupt();
            throw new UpdateException("The download was interrupted.", e);
        }
        catch (RuntimeException e) { cleanup(part); throw new UpdateException("The download failed.", e); }
    }

    private static void cleanup(Path part)
    {
        try { if (part != null) Files.deleteIfExists(part); } catch (IOException ignored) { }
    }

    /** Starts the downloaded jar with the same Java as the running Toolkit. */
    public static void launch(Path jar) throws IOException
    {
        String java = Path.of(System.getProperty("java.home"), "bin",
            CwlibConfiguration.IS_WINDOWS ? "java.exe" : "java").toString();
        new ProcessBuilder(java, "-jar", jar.toString())
            .directory(jar.getParent() == null ? null : jar.getParent().toFile())
            .inheritIO().start();
    }

    // ------------------------------------------------------------ in-place update

    /** Prefix and extensions of the helper script, so a later --cleanup-updater only ever deletes our own. */
    public static final String UPDATER_PREFIX = "toolkit-atbr-updater-";
    public static final String CLEANUP_ARG = "--cleanup-updater";
    /** Test hook: pretend this jar is the running Toolkit (it has to be a writable file in a writable folder). */
    public static final String RUNNING_JAR_PROPERTY = "toolkit.update.runningJar";
    /** Test hook: write the helper script but don't start it. */
    public static final String NO_HELPER_PROPERTY = "toolkit.update.noHelperStart";
    /** Test hook: turns the Replace Current Toolkit option off (always Save to a Different File). */
    public static final String NO_REPLACE_PROPERTY = "toolkit.update.noReplace";

    /**
     * The jar this Toolkit is running from, if Replace Current Toolkit & Restart can work: a real .jar
     * file that exists, with the file and its folder writable. Null when running from classes or a
     * read-only place (then only Save to a Different File is offered).
     */
    public static Path runningJar()
    {
        if (System.getProperty(NO_REPLACE_PROPERTY) != null) return null;
        try
        {
            String override = System.getProperty(RUNNING_JAR_PROPERTY);
            Path jar = override != null ? Path.of(override)
                : Path.of(UpdateChecker.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            jar = jar.toAbsolutePath().normalize();
            if (!jar.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) return null;
            if (!Files.isRegularFile(jar) || !Files.isWritable(jar)) return null;
            Path dir = jar.getParent();
            return dir != null && Files.isDirectory(dir) && Files.isWritable(dir) ? jar : null;
        }
        catch (Exception e) { return null; }
    }

    /** The staging file for a replace: next to the target jar (same drive, so the swap is a rename). */
    public static Path stagingFile(Path targetJar)
    {
        return targetJar.resolveSibling(targetJar.getFileName() + ".new");
    }

    /** True if the file is a readable, non-empty jar/zip with a manifest. */
    public static boolean isValidJar(Path file)
    {
        try
        {
            if (!Files.isRegularFile(file) || Files.size(file) <= 0) return false;
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file.toFile()))
            {
                return zip.getEntry("META-INF/MANIFEST.MF") != null && zip.size() > 0;
            }
        }
        catch (IOException | RuntimeException e) { return false; }
    }

    /**
     * Downloads the asset to the staging file next to targetJar and checks it's a real jar before
     * anything is replaced. Returns the staged file, or null if cancelled. Nothing is left behind on failure.
     */
    public static Path stage(Asset asset, Path targetJar, Progress progress, BooleanSupplier cancelled) throws UpdateException
    {
        Path staged = stagingFile(targetJar);
        try
        {
            Path dir = staged.getParent();
            Path part = dir.resolve(staged.getFileName() + ".part");
            Path got = download(asset, dir, part, progress, cancelled);
            if (got == null) return null;
            Files.move(part, staged, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (IOException e)
        {
            cleanup(staged);
            throw new UpdateException("Couldn't save the update next to Toolkit: " + e.getMessage(), e);
        }
        if (!isValidJar(staged))
        {
            cleanup(staged);
            throw new UpdateException("The downloaded file isn't a valid Toolkit jar, so nothing was replaced. Try again.", null);
        }
        return staged;
    }

    /** The helper script's text for Windows (a .cmd). Paths are quoted; % is doubled. */
    public static String windowsScript(long pid, Path staged, Path target, Path javaExe, Path script)
    {
        String nl = "\r\n";
        StringBuilder sb = new StringBuilder();
        sb.append("@echo off").append(nl);
        sb.append("setlocal").append(nl);
        sb.append("set \"PID=").append(pid).append("\"").append(nl);
        sb.append("set \"TARGET=").append(cmdEsc(target)).append("\"").append(nl);
        sb.append("set \"STAGED=").append(cmdEsc(staged)).append("\"").append(nl);
        sb.append("set \"BACKUP=").append(cmdEsc(target)).append(".bak\"").append(nl);
        sb.append("set \"JAVA=").append(cmdEsc(javaExe)).append("\"").append(nl);
        sb.append("set \"SELF=").append(cmdEsc(script)).append("\"").append(nl);
        sb.append("set /a TRIES=0").append(nl);
        sb.append(":waitpid").append(nl);
        sb.append("tasklist /FI \"PID eq %PID%\" /NH 2>nul | findstr /C:\" %PID% \" >nul").append(nl);
        sb.append("if errorlevel 1 goto swap").append(nl);
        sb.append("set /a TRIES+=1").append(nl);
        sb.append("if %TRIES% GEQ 120 goto swap").append(nl);
        sb.append("ping -n 2 127.0.0.1 >nul").append(nl);
        sb.append("goto waitpid").append(nl);
        sb.append(":swap").append(nl);
        sb.append("set /a MOVES=0").append(nl);
        sb.append(":trymove").append(nl);
        sb.append("if exist \"%BACKUP%\" del /f /q \"%BACKUP%\" >nul 2>&1").append(nl);
        sb.append("move /y \"%TARGET%\" \"%BACKUP%\" >nul 2>&1").append(nl);
        sb.append("if not errorlevel 1 goto moved").append(nl);
        sb.append("set /a MOVES+=1").append(nl);
        sb.append("if %MOVES% GEQ 30 goto fail").append(nl);
        sb.append("ping -n 2 127.0.0.1 >nul").append(nl);
        sb.append("goto trymove").append(nl);
        sb.append(":moved").append(nl);
        sb.append("move /y \"%STAGED%\" \"%TARGET%\" >nul 2>&1").append(nl);
        sb.append("if errorlevel 1 goto restore").append(nl);
        sb.append("del /f /q \"%BACKUP%\" >nul 2>&1").append(nl);
        sb.append("goto launch").append(nl);
        sb.append(":restore").append(nl);
        sb.append("move /y \"%BACKUP%\" \"%TARGET%\" >nul 2>&1").append(nl);
        sb.append(":fail").append(nl);
        sb.append("del /f /q \"%STAGED%\" >nul 2>&1").append(nl);
        sb.append(":launch").append(nl);
        sb.append("start \"\" \"%JAVA%\" -jar \"%TARGET%\" ").append(CLEANUP_ARG).append(" \"%SELF%\"").append(nl);
        sb.append("exit /b 0").append(nl);
        return sb.toString();
    }

    private static String cmdEsc(Path p) { return p.toString().replace("%", "%%"); }

    /** The helper script's text for Linux and macOS (a .sh). */
    public static String unixScript(long pid, Path staged, Path target, Path javaBin, Path script)
    {
        StringBuilder sb = new StringBuilder();
        sb.append("#!/bin/sh").append('\n');
        sb.append("PID=").append(pid).append('\n');
        sb.append("TARGET=").append(shQuote(target)).append('\n');
        sb.append("STAGED=").append(shQuote(staged)).append('\n');
        sb.append("JAVA=").append(shQuote(javaBin)).append('\n');
        sb.append("SELF=").append(shQuote(script)).append('\n');
        sb.append("i=0").append('\n');
        sb.append("while kill -0 \"$PID\" 2>/dev/null && [ \"$i\" -lt 120 ]; do sleep 1; i=$((i+1)); done").append('\n');
        sb.append("sleep 1").append('\n');
        sb.append("MODE=$(stat -c %a \"$TARGET\" 2>/dev/null || stat -f %Lp \"$TARGET\" 2>/dev/null)").append('\n');
        sb.append("[ -n \"$MODE\" ] && chmod \"$MODE\" \"$STAGED\" 2>/dev/null").append('\n');
        sb.append("mv -f \"$STAGED\" \"$TARGET\" || rm -f \"$STAGED\"").append('\n');
        sb.append("cd \"$(dirname \"$TARGET\")\" 2>/dev/null").append('\n');
        sb.append("\"$JAVA\" -jar \"$TARGET\" ").append(CLEANUP_ARG).append(" \"$SELF\" >/dev/null 2>&1 &").append('\n');
        sb.append("exit 0").append('\n');
        return sb.toString();
    }

    private static String shQuote(Path p) { return "'" + p.toString().replace("'", "'\\''") + "'"; }

    /** java next to the running one; javaw.exe on Windows when it's there, so no console window stays open. */
    public static Path javaForRestart(boolean windows)
    {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        if (windows)
        {
            Path w = bin.resolve("javaw.exe");
            return Files.isRegularFile(w) ? w : bin.resolve("java.exe");
        }
        return bin.resolve("java");
    }

    /**
     * Writes the helper script (toolkit-atbr-updater-&lt;id&gt;.cmd / .sh) into dir and returns it.
     * It waits for process pid to exit, swaps staged over target (keeping a .bak on Windows and
     * restoring on failure), and starts target with --cleanup-updater &lt;script&gt;.
     */
    public static Path writeUpdaterScript(Path dir, long pid, Path staged, Path target, Path javaBin, boolean windows) throws IOException
    {
        String id = Long.toString(System.currentTimeMillis(), 36) + Integer.toString(new java.util.Random().nextInt(36 * 36 * 36), 36);
        Path script = dir.resolve(UPDATER_PREFIX + id + (windows ? ".cmd" : ".sh")).toAbsolutePath();
        String text = windows ? windowsScript(pid, staged.toAbsolutePath(), target.toAbsolutePath(), javaBin, script)
            : unixScript(pid, staged.toAbsolutePath(), target.toAbsolutePath(), javaBin, script);
        Files.write(script, text.getBytes(windows ? windowsCharset() : java.nio.charset.StandardCharsets.UTF_8));
        if (!windows) script.toFile().setExecutable(true, true);
        return script;
    }

    private static java.nio.charset.Charset windowsCharset()
    {
        try { return java.nio.charset.Charset.forName(System.getProperty("native.encoding", java.nio.charset.Charset.defaultCharset().name())); }
        catch (RuntimeException e) { return java.nio.charset.Charset.defaultCharset(); }
    }

    /** Starts the helper script detached from this process. */
    public static void startUpdaterScript(Path script, boolean windows) throws IOException
    {
        ProcessBuilder pb = windows
            ? new ProcessBuilder("cmd.exe", "/c", "start", "", "/min", script.toString())
            : new ProcessBuilder("/bin/sh", script.toString());
        pb.directory(script.getParent().toFile());
        pb.redirectInput(ProcessBuilder.Redirect.from(new File(windows ? "NUL" : "/dev/null")));
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.start();
    }

    /** Everything up to the exit: writes the helper into the temp folder and starts it. Returns the script. */
    public static Path prepareReplace(Path staged, Path targetJar) throws IOException
    {
        boolean windows = CwlibConfiguration.IS_WINDOWS;
        Path script = writeUpdaterScript(Path.of(System.getProperty("java.io.tmpdir")), ProcessHandle.current().pid(),
            staged, targetJar, javaForRestart(windows), windows);
        if (System.getProperty(NO_HELPER_PROPERTY) == null) startUpdaterScript(script, windows);
        return script;
    }

    /** True if path is one of our helper scripts: a regular file (not a link) directly in the temp folder, named toolkit-atbr-updater-*.cmd/.sh. */
    public static boolean isUpdaterScript(Path path)
    {
        try
        {
            if (path == null || path.getFileName() == null) return false;
            String name = path.getFileName().toString();
            if (!name.matches("toolkit-atbr-updater-[A-Za-z0-9_-]+\\.(cmd|sh)")) return false;
            if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return false;
            Path parent = path.toAbsolutePath().getParent();
            Path tmp = Path.of(System.getProperty("java.io.tmpdir"));
            return parent != null && Files.isSameFile(parent, tmp);
        }
        catch (IOException | RuntimeException e) { return false; }
    }

    /**
     * Startup: deletes the helper script named by --cleanup-updater, but only if it's really one of ours.
     * Retries for a few seconds on a background thread (Windows may still have the script open).
     * Returns true if the path was accepted for deletion.
     */
    public static boolean cleanupUpdater(String path)
    {
        if (path == null) return false;
        final Path script;
        try { script = Path.of(path); }
        catch (RuntimeException e) { return false; }
        if (!isUpdaterScript(script)) return false;
        Thread t = new Thread(() ->
        {
            for (int i = 0; i < 20; i++)
            {
                try { Files.deleteIfExists(script); return; }
                catch (IOException e)
                {
                    try { Thread.sleep(500); } catch (InterruptedException ie) { return; }
                }
            }
        }, "Toolkit updater cleanup");
        t.setDaemon(true);
        t.start();
        return true;
    }

    /** Removes --cleanup-updater <path> from the command line (and handles it). The rest is returned untouched. */
    public static String[] handleCleanupArgs(String[] args)
    {
        List<String> rest = new ArrayList<>();
        for (int i = 0; i < args.length; i++)
        {
            if (CLEANUP_ARG.equals(args[i]))
            {
                if (i + 1 < args.length) cleanupUpdater(args[++i]);
                continue;
            }
            rest.add(args[i]);
        }
        return rest.toArray(new String[0]);
    }
}
