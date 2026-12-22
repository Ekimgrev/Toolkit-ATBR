package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.singleton.ResourceSystem;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileData;
import cwlib.types.swing.FileNode;
import toolkit.utilities.FileChooser;
import toolkit.windows.Toolkit;
import toolkit.windows.utilities.DlcCheckerDialog;

import javax.swing.*;
import java.io.File;

/** Mod &gt; Check DLC Dependencies..., Tools &gt; Database &amp; Dependencies &gt; Check DLC Dependencies..., and right-click a plan &gt; Copy / Info &gt; Check DLC Dependencies... */
public final class DlcCheckerCallbacks
{
    private DlcCheckerCallbacks() { }

    /** The open mod: the selected database if it's a mod, otherwise the only open mod, if there is one. */
    public static Mod currentMod()
    {
        FileData selected = null;
        try { selected = ResourceSystem.getSelectedDatabase(); } catch (Throwable ignored) { }
        if (selected instanceof Mod mod) return mod;
        Mod only = null;
        for (FileData db : ResourceSystem.getDatabases())
        {
            if (db instanceof Mod mod)
            {
                if (only != null) return null;
                only = mod;
            }
        }
        return only;
    }

    static FileEntry selectedEntry()
    {
        FileNode node = ResourceSystem.getSelected();
        return node == null ? null : node.getEntry();
    }

    static boolean isPlan(FileEntry entry)
    {
        if (entry == null) return false;
        if (entry.getInfo() != null && entry.getInfo().getType() == ResourceType.PLAN) return true;
        return entry.getPath() != null && entry.getPath().toLowerCase().endsWith(".plan");
    }

    /** Right-click a plan &gt; Check DLC Dependencies... */
    public static void checkSelectedPlan()
    {
        FileEntry entry = selectedEntry();
        if (!isPlan(entry))
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Select a .plan first.", "Check DLC Dependencies", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        DlcCheckerDialog.show(DlcCheckerDialog.Target.plan(entry));
    }

    /** Mod &gt; Check DLC Dependencies...: the open mod, or pick one from disk. */
    public static void checkCurrentMod()
    {
        Mod mod = currentMod();
        if (mod != null)
        {
            DlcCheckerDialog.show(DlcCheckerDialog.Target.mod(mod));
            return;
        }
        int choice = JOptionPane.showConfirmDialog(Toolkit.INSTANCE,
            "No mod is open (or more than one is, and none is selected).\nPick a .mod from disk to check?",
            "Check DLC Dependencies", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) return;
        File file = FileChooser.openFile(null, "mod", false);
        if (file != null) DlcCheckerDialog.show(DlcCheckerDialog.Target.file(file));
    }

    /** Tools &gt; Check DLC Dependencies...: the selected plan, else the open mod, else pick a file. */
    public static void checkFromTools()
    {
        FileEntry entry = selectedEntry();
        if (isPlan(entry))
        {
            DlcCheckerDialog.show(DlcCheckerDialog.Target.plan(entry));
            return;
        }
        Mod mod = currentMod();
        if (mod != null)
        {
            DlcCheckerDialog.show(DlcCheckerDialog.Target.mod(mod));
            return;
        }
        File[] files = FileChooser.openFileLegacy(null, new String[] { "plan", "mod" }, false, false);
        if (files != null && files.length > 0) DlcCheckerDialog.show(DlcCheckerDialog.Target.file(files[0]));
        else if (DlcCheckerDialog.OPEN == null)
            DlcCheckerDialog.show(null);
    }
}
