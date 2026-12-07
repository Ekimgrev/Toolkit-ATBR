package toolkit.functions;

import configurations.ReadOnlyFiles;
import cwlib.util.FileProtection;

import cwlib.singleton.ResourceSystem;
import cwlib.types.archives.Fart;
import cwlib.types.swing.FileData;
import toolkit.utilities.FileChooser;
import toolkit.utilities.ProgressTask;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.io.File;

public class FileCallbacks
{
    public static void save()
    {
        FileData database = ResourceSystem.getSelectedDatabase();
        if (database == null && ResourceSystem.getArchives().size() == 0) return;
        boolean db = database != null && database.getHasChanges();
        boolean anyArchive = false;
        for (Fart archive : ResourceSystem.getArchives())
            if (archive.shouldSave()) { anyArchive = true; break; }
        if (!db && !anyArchive)
        {
            System.out.println("Nothing to save.");
            return;
        }
        System.out.println("Saving workspace...");
        ProgressTask.Outcome outcome = ProgressTask.run(Toolkit.INSTANCE, "Saving",
            "Saving...", false, progress ->
        {
            if (db)
            {
                progress.message("Saving " + database.getType() + " at " + database.getFile());
                System.out.println("Saving " + database.getType() + " at " + database.getFile());
                database.save();
            }
            for (Fart archive : ResourceSystem.getArchives())
            {
                if (!archive.shouldSave()) continue;
                progress.message("Saving FileArchive at " + archive.getFile().getAbsolutePath());
                System.out.println("Saving FileArchive at " + archive.getFile().getAbsolutePath());
                archive.save();
            }
        });
        if (outcome.error != null)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, outcome.error.getMessage(),
                "Saving", JOptionPane.ERROR_MESSAGE);
        }
        Toolkit.INSTANCE.updateWorkspace();
    }

    public static void saveAs()
    {
        FileData database = ResourceSystem.getSelectedDatabase();

        File file = FileChooser.openFile(database.getName(), database.getType().getExtension(),
            true);
        if (file == null) return;
        ProgressTask.Outcome outcome = ProgressTask.run(Toolkit.INSTANCE, "Save As",
            "Saving " + file.getName() + "...", false, progress ->
        {
            if (!database.save(file))
                throw new java.io.IOException("Couldn't write " + file);
        });
        if (outcome.error != null)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, outcome.error.getMessage(),
                "Save As", JOptionPane.ERROR_MESSAGE);
        }
    }

    public static void closeTab()
    {
        int index = Toolkit.INSTANCE.fileDataTabs.getSelectedIndex();

        FileData database = ResourceSystem.getSelectedDatabase();
        if (database.getHasChanges())
        {
            int result = JOptionPane.showConfirmDialog(null, String.format("Your %s (%s) " +
                                                                           "has " +
                                                                           "pending " +
                                                                           "changes, do you" +
                                                                           " want to save?"
                    , database.getType(),
                    database.getFile().getAbsolutePath()), "Pending changes",
                JOptionPane.YES_NO_OPTION);
            if (result == JOptionPane.YES_OPTION)
            {
                if (ReadOnlyFiles.isReadOnly(database.getFile()))
                {
                    FileProtection.notify.accept(FileProtection.message(database.getFile()));
                    return;
                }
                ProgressTask.run(Toolkit.INSTANCE, "Saving",
                    "Saving " + database.getFile().getName() + "...", false,
                    progress -> database.save(database.getFile()));
            }
        }

        ExternalEdit.stopFor(database);
        ResourceSystem.getDatabases().remove(index);
        Toolkit.INSTANCE.fileDataTabs.removeTabAt(index);
    }
}
