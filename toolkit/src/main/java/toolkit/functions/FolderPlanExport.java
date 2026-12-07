package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.singleton.ResourceSystem;
import cwlib.types.data.GUID;
import cwlib.types.data.GatherData;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import cwlib.util.Resources;
import toolkit.utilities.FileChooser;
import toolkit.utilities.ProgressTask;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Right-click a folder in the loaded game data > Export Plans as Mod (Hash)...: every plan under
 * the folder in one mod, each gathered exactly like Export > Mod > Hash does for one plan.
 */
public final class FolderPlanExport
{
    private FolderPlanExport() { }

    public static final int PLAN_WARN_LIMIT = 10;
    static final String TITLE = "Export Plans as Mod (Hash)";

    /** The plans under a folder node; non-plans go in skipped. */
    public static List<FileEntry> plans(FileNode folder, boolean subfolders, List<String> skipped)
    {
        ArrayList<FileEntry> plans = new ArrayList<>();
        for (int i = 0; i < folder.getChildCount(); i++)
        {
            FileNode child = (FileNode) folder.getChildAt(i);
            FileEntry entry = child.getEntry();
            if (entry == null)
            {
                if (subfolders) plans.addAll(plans(child, true, skipped));
                continue;
            }
            if (entry.getPath().toLowerCase(Locale.ROOT).endsWith(".plan") && entry.getKey() instanceof GUID) plans.add(entry);
            else if (skipped != null) skipped.add(entry.getPath());
        }
        return plans;
    }

    public static boolean hasSubfolders(FileNode folder)
    {
        for (int i = 0; i < folder.getChildCount(); i++)
            if (((FileNode) folder.getChildAt(i)).getEntry() == null) return true;
        return false;
    }

    /** One mod with every plan hashinated (the Export > Mod > Hash setting). */
    public static Mod build(List<FileEntry> plans, String title, List<String> log)
    {
        return build(plans, title, log, null);
    }

    public static Mod build(List<FileEntry> plans, String title, List<String> log, ProgressTask.Progress progress)
    {
        Mod mod = new Mod();
        int index = 0;
        for (FileEntry entry : plans)
        {
            if (progress != null && progress.cancelled()) return null;
            index++;
            if (progress != null)
                progress.item(index, plans.size(), "Exporting plan " + index + " of " + plans.size() + ": " + entry.getName());
            byte[] data = ResourceSystem.extract(entry);
            if (data == null)
            {
                log.add("Skipped " + entry.getPath() + ": its data isn't in a loaded archive");
                continue;
            }
            GatherData[] gathered = Resources.hashinate(data, new ResourceDescriptor((GUID) entry.getKey(), ResourceType.PLAN));
            for (GatherData g : gathered)
                if (g.getGUID() != null && mod.get(g.getGUID()) == null) mod.add(g.getPath(), g.getData(), g.getGUID());
            log.add("Added " + entry.getPath() + " (g" + ((GUID) entry.getKey()).getValue() + ")");
        }
        if (progress != null && progress.cancelled()) return null;
        mod.getConfig().title = title;
        return mod;
    }

    public static void exportSelectedFolder()
    {
        FileNode folder = ResourceSystem.getSelected();
        if (folder == null || folder.getEntry() != null) return;
        boolean subfolders = false;
        if (hasSubfolders(folder))
        {
            int answer = JOptionPane.showConfirmDialog(Toolkit.INSTANCE, "Include plans in the subfolders of " +
                folder.getName() + "?", TITLE, JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (answer != JOptionPane.YES_OPTION && answer != JOptionPane.NO_OPTION) return;
            subfolders = answer == JOptionPane.YES_OPTION;
        }
        ArrayList<String> skipped = new ArrayList<>();
        List<FileEntry> plans = plans(folder, subfolders, skipped);
        if (plans.isEmpty())
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "No plans in " + folder.getName() +
                (subfolders ? " or its subfolders." : ".") + (skipped.isEmpty() ? "" : " (" + skipped.size() +
                " other files skipped)"), TITLE, JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (plans.size() > PLAN_WARN_LIMIT && JOptionPane.showConfirmDialog(Toolkit.INSTANCE, folder.getName() + " has " +
            plans.size() + " plans (more than " + PLAN_WARN_LIMIT + "). Export them all into one mod anyway?",
            "More than " + PLAN_WARN_LIMIT + " plans", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
            != JOptionPane.YES_OPTION) return;
        File file = FileChooser.openFile(folder.getName() + ".mod", "mod", true);
        if (file == null) return;
        if (!file.getName().toLowerCase(Locale.ROOT).endsWith(".mod")) file = new File(file.getPath() + ".mod");
        if (file.exists() && !Toolkit.INSTANCE.confirmOverwrite(file)) return;
        final File dest = file;
        ArrayList<String> log = new ArrayList<>();
        Mod[] built = { null };
        ProgressTask.Outcome outcome = ProgressTask.run(Toolkit.INSTANCE, TITLE,
            "Exporting plan 1 of " + plans.size() + "...", true, progress ->
        {
            built[0] = build(plans, folder.getName(), log, progress);
            if (progress.cancelled() || built[0] == null) return;
            progress.indeterminate();
            progress.message("Writing " + dest.getName() + "...");
            if (!built[0].save(dest))
                throw new java.io.IOException("Couldn't write " + dest);
        });
        if (outcome.cancelled)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Cancelled: " + file.getName() + " wasn't saved.",
                TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (outcome.error != null || built[0] == null)
        {
            String err = outcome.error != null ? outcome.error.getMessage() : "Couldn't write " + file;
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, err, TITLE, JOptionPane.ERROR_MESSAGE);
            return;
        }
        Mod mod = built[0];
        StringBuilder message = new StringBuilder("Wrote " + file.getName() + ": " + plans.size() + " plan(s), " +
            mod.getEntryCount() + " rows, referenced by hash.");
        if (!skipped.isEmpty()) message.append("\nSkipped ").append(skipped.size()).append(" non-plan file(s).");
        for (String line : log) if (line.startsWith("Skipped")) message.append("\n").append(line);
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, message.toString(), TITLE, JOptionPane.INFORMATION_MESSAGE);
    }
}
