package toolkit.functions;

import cwlib.enums.CompressionFlags;
import cwlib.enums.ResourceType;
import cwlib.io.imports.anim.AnimationRetargeter;
import cwlib.io.imports.anim.TargetSkeleton;
import cwlib.resources.RAnimation;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.Revision;
import cwlib.types.databases.FileEntry;
import cwlib.util.UserGameFiles;
import toolkit.utilities.FileChooser;
import toolkit.windows.AnimationImportDialog;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.io.File;
import java.nio.file.Files;

/** Replace > Animation (.fbx / .glb), New > Animation and Tools > Import Animation to .anim File. */
public final class AnimationImportCallbacks
{
    /** Revision for a new .anim when the target skeleton isn't a packed-format .anim: r891 (0x37b), like LBP3 PS4 tweaker animations. */
    public static final Revision DEFAULT_REVISION = AnimationRetargeter.PS4_ANIM_REVISION;

    private AnimationImportCallbacks() { }

    private static FileEntry selectedAnimation()
    {
        var node = ResourceSystem.getSelected();
        if (node == null || node.getEntry() == null) return null;
        FileEntry e = node.getEntry();
        return e.getInfo() != null && e.getInfo().getType() == ResourceType.ANIMATION ? e : null;
    }

    /** Right-click an .anim > Replace > Animation (.fbx / .glb)... */
    public static void replaceSelected()
    {
        FileEntry entry = selectedAnimation();
        if (entry == null) return;
        try
        {
            byte[] original = ResourceSystem.extract(entry);
            SerializedResource res = new SerializedResource(original);
            RAnimation current = res.loadResource(RAnimation.class);
            AnimationImportDialog d = new AnimationImportDialog(Toolkit.INSTANCE, "Replace",
                TargetSkeleton.fromAnimation(current, entry.getName()), res.getRevision());
            d.setVisible(true);
            AnimationRetargeter.Result r = d.getResult();
            if (r == null) return;
            ResourceSystem.replace(entry, build(r.animation, res.getRevision(), res.getCompressionFlags()));
            report(r, "Replaced " + entry.getName());
        }
        catch (Exception ex) { fail(ex); }
    }

    /** New > Animation: adds the retargeted animation as a new entry. */
    public static void newEntry()
    {
        AnimationImportDialog d = dialog("Add");
        d.setVisible(true);
        AnimationRetargeter.Result r = d.getResult();
        if (r == null) return;
        try
        {
            Revision rev = AnimationRetargeter.animRevision(d.getTargetRevision());
            DatabaseCallbacks.newEntry(build(r.animation, rev, AnimationRetargeter.PS4_ANIM_COMPRESSION));
            report(r, "Added the animation");
        }
        catch (Exception ex) { fail(ex); }
    }

    /** Tools > Import Animation to .anim File...: no archive needed. */
    public static void toFile()
    {
        AnimationImportDialog d = dialog("Save .anim...");
        d.setVisible(true);
        AnimationRetargeter.Result r = d.getResult();
        if (r == null) return;
        File out = FileChooser.openFile("animation.anim", "anim", true);
        if (out == null) return;
        try
        {
            Revision rev = AnimationRetargeter.animRevision(d.getTargetRevision());
            Files.write(out.toPath(), build(r.animation, rev, AnimationRetargeter.PS4_ANIM_COMPRESSION));
            report(r, "Saved " + out.getName());
        }
        catch (Exception ex) { fail(ex); }
    }

    private static AnimationImportDialog dialog(String ok)
    {
        TargetSkeleton target = null;
        Revision rev = null;
        File template = new File(UserGameFiles.folder(), "template.anim");
        if (template.isFile())
        {
            try
            {
                SerializedResource res = new SerializedResource(template.getAbsolutePath());
                target = TargetSkeleton.fromAnimation(res.loadResource(RAnimation.class), "template.anim (your game files)");
                rev = res.getRevision();
            }
            catch (Exception ignored) { }
        }
        return new AnimationImportDialog(Toolkit.INSTANCE, ok, target, rev);
    }

    public static byte[] build(RAnimation animation, Revision revision, byte flags)
    {
        return SerializedResource.compress(animation.build(revision, flags));
    }

    private static void report(AnimationRetargeter.Result r, String what)
    {
        StringBuilder sb = new StringBuilder(what + ": " + r.summary() + ".");
        for (String w : r.warnings) sb.append("\n").append(w);
        if (!r.mixamo) sb.append("\n\n").append(AnimationImportDialog.WARNING_TEXT);
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, sb.toString(), AnimationImportDialog.TITLE,
            r.mixamo ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
    }

    private static void fail(Exception ex)
    {
        ex.printStackTrace();
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Animation import failed: " + ex.getMessage(),
            AnimationImportDialog.TITLE, JOptionPane.ERROR_MESSAGE);
    }
}
