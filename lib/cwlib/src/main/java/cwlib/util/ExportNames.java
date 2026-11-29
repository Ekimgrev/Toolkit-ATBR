package cwlib.util;

import java.util.Locale;

/**
 * Default filenames for export dialogs. Decompressed exports append {@code .dec}
 * after the original name (for example {@code foo.plan} becomes {@code foo.plan.dec});
 * compressed / raw extracts keep the original name.
 */
public final class ExportNames
{
    private ExportNames() { }

    public static String decompressed(String fileName)
    {
        if (fileName == null || fileName.isBlank()) return "resource.dec";
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".dec")) return fileName;
        return fileName + ".dec";
    }
}
