package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.resources.RMesh;
import cwlib.singleton.ResourceSystem;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceInfo;
import cwlib.types.databases.FileEntry;
import cwlib.types.swing.FileNode;
import toolkit.molviewer.MolModel;
import toolkit.molviewer.MolViewerFrame;
import toolkit.molviewer.TextureSource;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Right-click a mesh > View Model, and Tools > MOL Viewer...: opens the MOL Viewer (the same
 * window as the standalone {@code executables.MolViewer} program) in this process, with the
 * Toolkit's loaded databases/archives used to find the mesh's materials and textures.
 */
public class ViewModel
{
    /** Every viewer opened from the Toolkit (tests look at these). */
    public static final List<MolViewerFrame> OPEN = new ArrayList<>();

    public static boolean canView(FileEntry entry)
    {
        if (entry == null) return false;
        ResourceInfo info = entry.getInfo();
        if (info != null && info.getType() == ResourceType.MESH) return true;
        return entry.getPath() != null && entry.getPath().toLowerCase().endsWith(".mol");
    }

    public static MolViewerFrame openEmpty()
    {
        MolViewerFrame frame = create();
        frame.setVisible(true);
        return frame;
    }

    private static MolViewerFrame create()
    {
        MolViewerFrame frame = new MolViewerFrame(TextureSource.toolkit(), false);
        if (Toolkit.INSTANCE != null) frame.setLocationRelativeTo(Toolkit.INSTANCE);
        OPEN.add(frame);
        frame.addWindowListener(new java.awt.event.WindowAdapter()
        {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) { OPEN.remove(frame); }
        });
        return frame;
    }

    public static void viewSelected()
    {
        FileNode node = ResourceSystem.getSelected();
        FileEntry entry = node == null ? null : node.getEntry();
        if (!canView(entry)) return;
        MolViewerFrame frame = create();
        frame.setVisible(true);
        frame.showMessage("Loading " + entry.getName() + "...");

        new SwingWorker<MolModel, Void>()
        {
            String error;

            @Override
            protected MolModel doInBackground()
            {
                try
                {
                    ResourceInfo info = entry.getInfo();
                    Object loaded = info == null ? null : info.getResource();
                    if (loaded instanceof RMesh) return new MolModel(entry.getName(), (RMesh) loaded);
                    byte[] data = ResourceSystem.extract(entry);
                    if (data == null)
                    {
                        error = "Couldn't extract " + entry.getName() + " from its database/archive.";
                        return null;
                    }
                    return MolModel.fromBytes(entry.getName(), data);
                }
                catch (MolModel.BadMeshException ex) { error = "Couldn't show " + entry.getName() + ": " + ex.getMessage(); }
                catch (Throwable ex) { error = "Couldn't show " + entry.getName() + ": " + ex; }
                return null;
            }

            @Override
            protected void done()
            {
                MolModel model = null;
                try { model = this.get(); }
                catch (Exception ignored) { }
                if (model == null) { frame.showError(error); return; }
                Object key = entry.getKey();
                frame.showModel(model, entry.getPath(), key instanceof GUID ? (GUID) key : null);
            }
        }.execute();
    }
}
