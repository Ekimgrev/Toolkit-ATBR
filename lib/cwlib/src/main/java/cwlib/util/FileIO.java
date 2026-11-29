package cwlib.util;

import cwlib.singleton.ResourceSystem;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.stream.Collectors;

public class FileIO
{
    public static String getResourceFileAsString(String fileName)
    {
        ResourceSystem.println("FileIO", "Reading " + fileName + " from class path");
        try (InputStream is = FileIO.class.getResourceAsStream(fileName))
        {
            if (is == null) return null;
            try (InputStreamReader isr = new InputStreamReader(is); BufferedReader reader =
                new BufferedReader(isr))
            {
                return reader.lines().collect(Collectors.joining(System.lineSeparator()));
            }
        }
        catch (Exception ex) { return null; }
    }

    public static byte[] getResourceFile(String filename)
    {
        try (InputStream stream = FileIO.class.getResourceAsStream(filename))
        {
            if (stream == null) return null;
            return stream.readAllBytes();
        }
        catch (Exception ex) { return null; }
    }

    /**
     * Writes {@code data} to {@code path} via a temp file in the same directory, then
     * replaces the target. Null data is rejected without creating or truncating the file.
     */
    public static boolean write(byte[] data, String path)
    {
        if (data == null)
        {
            ResourceSystem.println("FileIO", "Refusing to write null data to " + path);
            return false;
        }

        File file = new File(path).getAbsoluteFile();
        if (file.getParentFile() != null)
            file.getParentFile().mkdirs();

        Path target = file.toPath();
        Path parent = target.getParent();
        if (parent == null) parent = Path.of(".").toAbsolutePath();
        Path temp = null;
        try
        {
            ResourceSystem.println("FileIO", "Writing file to " + path);
            temp = Files.createTempFile(parent, file.getName() + ".", ".tmp");
            try (FileOutputStream stream = new FileOutputStream(temp.toFile()))
            {
                stream.write(data);
                stream.flush();
            }
            try
            {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException ex)
            {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            temp = null;
            return true;
        }
        catch (Exception ex)
        {
            ResourceSystem.println("FileIO", "Failed to write file to " + path + ": " + ex);
            return false;
        }
        finally
        {
            if (temp != null)
            {
                try { Files.deleteIfExists(temp); }
                catch (IOException ignored) { }
            }
        }
    }

    private static final DateTimeFormatter BACKUP_STAMP =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    /**
     * Copies {@code target} to a unique {@code name.yyyyMMdd-HHmmss.bak} next to it.
     * Skips missing or 0-byte files, and never overwrites an existing backup with a
     * smaller or empty file. Returns the backup, or null if none was made.
     */
    public static File timestampedBackup(File target)
    {
        if (target == null || !target.isFile() || target.length() == 0)
            return null;

        File dir = target.getAbsoluteFile().getParentFile();
        if (dir == null) dir = new File(".");
        String stamp = LocalDateTime.now().format(BACKUP_STAMP);
        File backup = new File(dir, target.getName() + "." + stamp + ".bak");
        int n = 2;
        // Never replace an existing backup (including a smaller or empty one); pick a
        // unique name instead, e.g. name.yyyyMMdd-HHmmss-2.bak.
        while (backup.exists())
        {
            backup = new File(dir, target.getName() + "." + stamp + "-" + n + ".bak");
            n++;
        }

        try
        {
            Files.copy(target.toPath(), backup.toPath());
            ResourceSystem.println("FileIO", "Backed up " + target + " to " + backup);
            return backup;
        }
        catch (IOException ex)
        {
            throw new IllegalStateException("Couldn't create backup " + backup.getName() +
                ": " + ex.getMessage(), ex);
        }
    }

    public static BufferedImage readBufferedImage(String path)
    {
        BufferedImage image = null;
        File file = new File(path);
        if (!file.exists()) return null;
        try
        {
            image = ImageIO.read(file);
        }
        catch (IOException ex)
        {
            ResourceSystem.println("FileIO", "Failed to read image");
        }
        return image;
    }

    public static String readString(Path path)
    {
        try
        {
            byte[] data = Files.readAllBytes(path);
            return new String(data, StandardCharsets.UTF_8);
        }
        catch (IOException ex)
        {
            ResourceSystem.println("FileIO", "An error occurred reading file.");
            return null;
        }
    }

    public static byte[] read(String path)
    {
        try
        {
            ResourceSystem.println("FileIO", "Reading file at " + path);

            File file = new File(path);

            FileInputStream stream = new FileInputStream(file);

            long size = file.length();
            byte[] buffer = new byte[(int) size];
            stream.read(buffer);

            stream.close();
            return buffer;
        }
        catch (IOException ex)
        {
            ResourceSystem.println("FileIO", "Failed to read file at path (" + path + "), " +
                                             "does it" +
                                             " exist?");
            return null;
        }
    }
}