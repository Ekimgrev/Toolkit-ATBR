package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.resources.RTexture;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.databases.FileEntry;
import toolkit.windows.Toolkit;
import toolkit.windows.utilities.SdfPreviewer;

import javax.swing.*;
import java.awt.image.BufferedImage;

/** Right-click a texture &gt; Preview as SDF..., the texture preview's right-click, and Tools &gt; SDF Texture Previewer... */
public final class SdfPreviewCallbacks
{
    private SdfPreviewCallbacks() { }

    /** Whether the selected entry is a texture that can be previewed. */
    public static boolean selectedIsTexture()
    {
        var node = ResourceSystem.getSelected();
        if (node == null || node.getEntry() == null) return false;
        FileEntry entry = node.getEntry();
        if (entry.getInfo() == null) return false;
        ResourceType type = entry.getInfo().getType();
        return type == ResourceType.TEXTURE || type == ResourceType.GTF_TEXTURE;
    }

    /** Right-click a texture &gt; Preview as SDF... */
    public static void previewSelected()
    {
        var node = ResourceSystem.getSelected();
        if (node == null || node.getEntry() == null) return;
        FileEntry entry = node.getEntry();
        try
        {
            BufferedImage image = null;
            if (entry.getInfo() != null && entry.getInfo().getResource() instanceof RTexture texture)
                image = texture.getImage();
            if (image == null)
                image = new RTexture(new SerializedResource(ResourceSystem.extract(entry))).getImage();
            if (image == null) throw new IllegalArgumentException("the texture couldn't be decoded");
            String title = entry.getName();
            if (entry.getKey() != null) title += " (" + entry.getKey() + ")";
            SdfPreviewer.open(Toolkit.INSTANCE, title, image);
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Couldn't preview " + entry.getName() + " as an SDF: " +
                ex.getMessage(), SdfPreviewer.TITLE, JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Tools &gt; SDF Texture Previewer...: an empty previewer with Load Image... */
    public static void openViewer()
    {
        SdfPreviewer.open(Toolkit.INSTANCE, null, null);
    }
}
