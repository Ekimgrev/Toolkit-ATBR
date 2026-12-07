package toolkit.functions;

import configurations.ReadOnlyFiles;
import cwlib.util.ExportNames;

import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.save.BigSave;
import cwlib.util.FileIO;
import toolkit.utilities.FileChooser;
import toolkit.utilities.ProgressTask;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.io.File;

public class ProfileCallbacks
{
    public static void loadProfile()
    {
        File file = FileChooser.openFile("bigfart1", null, false);
        loadProfile(file);
    }

    public static void loadProfile(File file)
    {
        if (file != null)
        {
            BigSave[] profile = { null };
            Exception[] error = { null };
            ProgressTask.run(Toolkit.INSTANCE, "Loading profile",
                "Loading " + file.getName() + "...", false, progress ->
            {
                try { profile[0] = new BigSave(file); }
                catch (Exception ex) { error[0] = ex; }
            });
            if (error[0] != null)
            {
                JOptionPane.showMessageDialog(Toolkit.INSTANCE, error[0].getMessage(), "An error " +
                                                                                 "occurred",
                    JOptionPane.ERROR_MESSAGE);
                return;
            }
            if (profile[0] == null) return;

            Toolkit.INSTANCE.addTab(profile[0]);
            Toolkit.INSTANCE.updateWorkspace();
            ReadOnlyFiles.maybePrompt(file);
        }
    }

    public static void extractProfile()
    {
        File file = FileChooser.openFile(ExportNames.decompressed("profile.bpr"), "bpr,dec", true);
        if (file == null) return;
        BigSave save = ResourceSystem.getSelectedDatabase();
        byte[] entry = save.getArchive().extract(save.getArchive().getKey().getRootHash());
        FileIO.write(new SerializedResource(entry).getStream().getBuffer(),
            file.getAbsolutePath());
    }
}
