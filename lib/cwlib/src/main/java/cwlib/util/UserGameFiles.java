package cwlib.util;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

/**
 * Files derived from the retail games (Sony / Media Molecule) that Toolkit-ATBR doesn't ship,
 * eg. the Sackboy skeleton (characters.boneset) and animation template (template.anim) the
 * costume/animation importers use. They're looked up, in order, in:
 * <ol>
 *   <li>the folder named by the {@code toolkit.gamefiles} system property or the
 *       {@code TOOLKIT_ATBR_GAME_FILES} environment variable;</li>
 *   <li>{@code ~/.toolkit-atbr/game-files/};</li>
 *   <li>the classpath ({@code /binary/<name>}), for private builds that add them back.</li>
 * </ol>
 */
public final class UserGameFiles
{
    private UserGameFiles() { }

    public static File folder()
    {
        String path = System.getProperty("toolkit.gamefiles");
        if (path == null || path.isBlank()) path = System.getenv("TOOLKIT_ATBR_GAME_FILES");
        if (path != null && !path.isBlank()) return new File(path);
        return new File(new File(System.getProperty("user.home"), ".toolkit-atbr"), "game-files");
    }

    /** The file's bytes; throws with instructions if it isn't anywhere. */
    public static byte[] read(String name, String purpose)
    {
        return read(name, purpose, null);
    }

    /** As {@link #read(String, String)}, with another way to get the same result added to the message. */
    public static byte[] read(String name, String purpose, String alternative)
    {
        File file = new File(folder(), name);
        try
        {
            if (file.isFile()) return Files.readAllBytes(file.toPath());
            try (InputStream stream = UserGameFiles.class.getResourceAsStream("/binary/" + name))
            {
                if (stream != null) return stream.readAllBytes();
            }
        }
        catch (IOException ex)
        {
            throw new IllegalStateException("Couldn't read " + file + ": " + ex.getMessage(), ex);
        }
        throw new IllegalStateException(name + " (" + purpose + ") is derived from the retail game, so it isn't " +
                                        "shipped with Toolkit-ATBR. Put your own copy in " + folder() + " (or point " +
                                        "TOOLKIT_ATBR_GAME_FILES at a folder that has it)." +
                                        (alternative == null ? "" : " " + alternative));
    }
}
