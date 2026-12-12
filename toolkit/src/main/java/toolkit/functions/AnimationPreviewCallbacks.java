package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.resources.RAnimation;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.databases.FileEntry;
import toolkit.windows.AnimationPreviewDialog;
import toolkit.windows.Toolkit;

import javax.swing.*;

/** Right-click an .anim &gt; Preview Animation... and Tools &gt; Animation Viewer... */
public final class AnimationPreviewCallbacks
{
    private AnimationPreviewCallbacks() { }

    /** Right-click an .anim &gt; Preview Animation...: plays the selected animation as a 3D skeleton. */
    public static void previewSelected()
    {
        var node = ResourceSystem.getSelected();
        if (node == null || node.getEntry() == null) return;
        FileEntry entry = node.getEntry();
        if (entry.getInfo() == null || entry.getInfo().getType() != ResourceType.ANIMATION) return;
        try
        {
            RAnimation anim = new SerializedResource(ResourceSystem.extract(entry)).loadResource(RAnimation.class);
            String title = entry.getName();
            if (entry.getKey() != null) title += " (" + entry.getKey() + ")";
            AnimationPreviewDialog.open(Toolkit.INSTANCE, title, anim);
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Couldn't preview " + entry.getName() + ": " + ex.getMessage(),
                AnimationPreviewDialog.TITLE, JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Tools &gt; Animation Viewer...: an empty viewer with Open .anim... */
    public static void openViewer()
    {
        AnimationPreviewDialog.open(Toolkit.INSTANCE, null, null);
    }
}
