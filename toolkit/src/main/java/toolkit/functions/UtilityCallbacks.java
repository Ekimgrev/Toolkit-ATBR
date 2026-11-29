package toolkit.functions;

import configurations.ReadOnlyFiles;
import cwlib.types.mods.HashFolderExport;

import cwlib.enums.DatabaseType;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.archives.Fart;
import cwlib.types.archives.Fat;
import cwlib.types.archives.FileArchive;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileData;
import cwlib.util.ExportNames;
import cwlib.util.FileIO;
import toolkit.utilities.FileChooser;
import toolkit.utilities.SlowOp;
import toolkit.windows.Toolkit;
import toolkit.windows.managers.ModManager;
import toolkit.windows.utilities.SlowOpGUI;

import javax.swing.*;
import java.io.File;

public class UtilityCallbacks
{
    public static void newMod()
    {
        File file = FileChooser.openFile("template.mod", "mod", true);
        if (file == null) return;
        if (Toolkit.INSTANCE.confirmOverwrite(file))
        {
            Mod mod = new Mod();
            new ModManager(mod, true).setVisible(true);
            mod.save(file);
            mod = ModCallbacks.loadMod(file);
            if (mod != null)
            {
                Toolkit.INSTANCE.addTab(mod);
                Toolkit.INSTANCE.updateWorkspace();
            }
        }
    }

    public static void decompressResource()
    {
        File file = FileChooser.openFile("data.bin", null, false);
        if (file == null) return;

        byte[] data = FileIO.read(file.getAbsolutePath());
        if (data == null)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Failed to read file, is it " +
                                                            "protected?", "Decompressor",
                JOptionPane.ERROR_MESSAGE);
            return;
        }

        SerializedResource resource = null;
        try { resource = new SerializedResource(data); }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Failed to deserialize resource!",
                "Decompressor", JOptionPane.ERROR_MESSAGE);
            return;
        }

        File out = FileChooser.openFile(ExportNames.decompressed(file.getName()), null, true);
        if (out != null)
            FileIO.write(resource.getStream().getBuffer(), out.getAbsolutePath());
    }

    public static void mergeFileArchives()
    {
        File file = FileChooser.openFile("base.farc", "farc", false);
        if (file == null) return;

        Fart cache;
        int index = Toolkit.INSTANCE.isArchiveLoaded(file);
        if (index != -1) cache = ResourceSystem.getArchives().get(index);
        else cache = new FileArchive(file);

        file = FileChooser.openFile("patch.farc", "farc", false);
        if (file == null) return;

        FileArchive patch = new FileArchive(file);

        // Flush archives at 256MBs, maybe make this configurable, or auto-calculate some
        // appropriate value based on lower end systems.
        final int CACHE_SIZE = 268_435_456;

        SlowOpGUI.performSlowOperation(Toolkit.INSTANCE, "Archive Merger", "Merging Archives",
            patch.getEntryCount(), new SlowOp()
            {
                @Override
                public int run(SlowOpGUI state)
                {
                    int current = 0;
                    for (Fat fat : patch)
                    {
                        if (state.wantQuit()) return -1;

                        // Save if we have too much stored in memory currently.
                        if (cache.getQueueSize() >= CACHE_SIZE)
                            cache.save();

                        SHA1 sha1 = fat.getSHA1();
                        if (!cache.exists(sha1))
                            cache.add(patch.extract(sha1));

                        state.setProgress(current++);
                    }

                    cache.save();

                    return 0;
                }
            });
    }

    public static void generateFileDBDiff()
    {
        File baseFile = FileChooser.openFile("blurayguids.map", "map", false);
        if (baseFile == null) return;

        FileDB base = null;
        try { base = new FileDB(baseFile); }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(
                Toolkit.INSTANCE,
                String.format("Failed to load base database (%s). Are you sure it's " +
                              "valid?",
                    baseFile.getName()),
                "An error occurred",
                JOptionPane.ERROR_MESSAGE
            );
            return;
        }

        File updateFile = FileChooser.openFile("blurayguids.map", "map", false);
        if (updateFile == null) return;

        FileDB update = null;
        try { update = new FileDB(updateFile); }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(
                Toolkit.INSTANCE,
                String.format("Failed to load patch database (%s). Are you sure it's " +
                              "valid?",
                    updateFile.getName()),
                "An error occurred",
                JOptionPane.ERROR_MESSAGE
            );
            return;
        }

        StringBuilder builder = new StringBuilder(update.getEntryCount() * 255);
        for (FileDBRow row : update)
        {
            FileDBRow existing = base.get(row.getGUID());
            if (existing == null)
                builder.append(String.format("[+] path=%s size=%s sha1=%s guid=%s\n",
                    row.getPath(), row.getSize(), row.getSHA1(), row.getGUID()));
            else
            {

                if (row.getPath().equals(existing.getPath()))
                {
                    if (row.getSHA1().equals(existing.getSHA1())) continue;
                }


                builder.append(String.format(
                    "[~] path=%s->%s size=%s->%s sha1=%s->%s guid=%s->%s\n",
                    existing.getPath(), row.getPath(),
                    existing.getSize(), row.getSize(),
                    existing.getSHA1(), row.getSHA1(),
                    existing.getGUID(), row.getGUID()
                ));
            }
        }


        File destination = FileChooser.openFile("diff.txt", "txt", true);
        if (destination == null) return;

        FileIO.write(builder.toString().getBytes(), destination.getAbsolutePath());
    }

    public static void installMod()
    {
        File[] files = FileChooser.openFiles("mod");
        if (files == null || files.length == 0) return;

        FileData database = ResourceSystem.getSelectedDatabase();
        if (database != null && ReadOnlyFiles.isReadOnly(database.getFile()))
        {
            cwlib.util.FileProtection.notify.accept(
                cwlib.util.FileProtection.message(database.getFile()));
            return;
        }
        Fart[] archives = null;
        if (database.getType().equals(DatabaseType.FILE_DATABASE))
        {
            archives = Toolkit.INSTANCE.getSelectedArchives();
            if (archives == null) return;
            for (Fart archive : archives)
            {
                if (ReadOnlyFiles.isReadOnly(archive.getFile()))
                {
                    cwlib.util.FileProtection.notify.accept(
                        cwlib.util.FileProtection.message(archive.getFile()));
                    return;
                }
            }
        }

        for (int i = 0; i < files.length; ++i)
        {
            Mod mod = ModCallbacks.loadMod(files[i]);
            if (mod == null) continue;

            if (database instanceof cwlib.types.save.BigSave bigSave)
            {
                // Restores items/slots with their profile metadata when the mod carries an
                // inventory.json; otherwise behaves as before.
                cwlib.types.mods.ModInstaller.install(bigSave, mod);
                continue;
            }

            if (database.getType().containsData())
            {
                for (FileDBRow row : mod)
                {
                    byte[] data = mod.extract(row.getSHA1());
                    if (data != null) database.add(data);
                }
                continue;
            }

            FileDB gameDB = (FileDB) database;
            for (FileDBRow row : mod)
            {
                if (gameDB.exists(row.getGUID()))
                    gameDB.get(row.getGUID()).setDetails(row);
                else
                    gameDB.newFileDBRow(row);

                byte[] data = mod.extract(row.getSHA1());
                if (data == null) continue;

                ResourceSystem.add(data, archives);
            }
        }

        database.setHasChanges();
        ResourceSystem.reloadModel(database);
    }

    public static void quickHashFolder()
    {
        String directory = FileChooser.openDirectory();
        if (directory == null || directory.isEmpty()) return;
        File folder = new File(directory);
        if (!folder.isDirectory())
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "That isn't a folder.",
                "Quick Hash Folder", JOptionPane.ERROR_MESSAGE);
            return;
        }

        HashFolderExport.Result preview = HashFolderExport.build(folder,
            new HashFolderExport.Options());
        if (preview.plans.isEmpty())
        {
            String extra = preview.skipped.isEmpty() ? "" :
                "\nSkipped: " + String.join(", ", preview.skipped);
            JOptionPane.showMessageDialog(Toolkit.INSTANCE,
                "No plan files in this folder (plans are detected by their PLN header, not " +
                "the file extension)." + extra,
                "Quick Hash Folder", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (preview.plans.size() > HashFolderExport.PLAN_WARN_LIMIT)
        {
            int result = JOptionPane.showConfirmDialog(Toolkit.INSTANCE,
                "This folder has " + preview.plans.size() + " plans (more than " +
                    HashFolderExport.PLAN_WARN_LIMIT + "). Pack them all into one mod anyway?",
                "More than " + HashFolderExport.PLAN_WARN_LIMIT + " plans",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);
            if (result != JOptionPane.YES_OPTION) return;
        }

        File output = FileChooser.openFile(folder.getName() + ".mod", "mod", true);
        if (output == null) return;
        if (!Toolkit.INSTANCE.confirmOverwrite(output)) return;

        HashFolderExport.Options options = new HashFolderExport.Options();
        options.title = folder.getName();
        HashFolderExport.Result result = HashFolderExport.build(folder, options);
        if (result.mod == null || !result.mod.save(output))
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Failed to write " +
                output.getAbsolutePath(), "Quick Hash Folder", JOptionPane.ERROR_MESSAGE);
            return;
        }

        StringBuilder message = new StringBuilder();
        message.append("Wrote ").append(result.plans.size()).append(" plan(s) to ")
            .append(output.getName()).append(" (").append(result.rows).append(" files).");
        if (!result.skipped.isEmpty())
        {
            message.append("\n\nSkipped ").append(result.skipped.size())
                .append(" non-plan file(s):\n");
            for (int i = 0; i < result.skipped.size() && i < 20; ++i)
                message.append("  ").append(result.skipped.get(i)).append("\n");
            if (result.skipped.size() > 20)
                message.append("  …and ").append(result.skipped.size() - 20).append(" more");
        }
        if (!result.missing.isEmpty())
        {
            message.append("\n\n").append(result.missing.size())
                .append(" hash reference(s) weren't in the folder or any loaded database.");
        }
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, message.toString(),
            "Quick Hash Folder", JOptionPane.INFORMATION_MESSAGE);
    }
}
