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
    public static final String CURRENT_VERSION = "0.4.0";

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
        Path part = null;
        try
        {
            Files.createDirectories(dir);
            Path target = dir.resolve(versionedName(asset.name(), version));
            part = dir.resolve(target.getFileName() + ".part");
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
}
