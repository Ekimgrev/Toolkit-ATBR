package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.io.imports.PartMaterial;
import cwlib.resources.RMesh;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.mesh.Primitive;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Right-click a mesh in a mod &gt; Give Part Its Own Material...: copies a material (eg. the body's)
 * as a new GUID entry, points one part of the mesh at it, and can swap two of that part's UV
 * channels so the copied material lines up (a material's UV channel is compiled into its shader,
 * so the UVs have to move instead). The mesh's new hash is written into the plan like Replace does.
 */
public final class PartMaterialCallbacks
{
    private PartMaterialCallbacks() { }

    public static boolean canUse(FileEntry entry)
    {
        return entry instanceof FileDBRow && entry.getSource() instanceof Mod;
    }

    /** A material the part can copy: its label, and the row holding its data. */
    public record Choice(String label, FileDBRow row)
    {
        @Override
        public String toString() { return this.label; }
    }

    static String name(Mod mod, ResourceDescriptor descriptor)
    {
        FileDBRow row = find(mod, descriptor);
        return row != null ? row.getName() : descriptor == null ? "(none)" : descriptor + " (not in this mod)";
    }

    static FileDBRow find(Mod mod, ResourceDescriptor descriptor)
    {
        if (descriptor == null) return null;
        if (descriptor.isGUID()) return mod.get(descriptor.getGUID());
        if (descriptor.isHash()) return mod.get(descriptor.getSHA1());
        return null;
    }

    /** The mod's materials, the ones this mesh uses first. */
    public static List<Choice> materials(Mod mod, RMesh mesh)
    {
        LinkedHashMap<FileDBRow, String> rows = new LinkedHashMap<>();
        for (int i = 0; i < mesh.getPrimitives().size(); ++i)
        {
            FileDBRow row = find(mod, mesh.getPrimitives().get(i).getMaterial());
            if (row != null) rows.putIfAbsent(row, row.getName() + " (part " + i + ")");
        }
        for (FileDBRow row : mod)
            if (row.getPath() != null && row.getPath().toLowerCase().endsWith(".gmat"))
                rows.putIfAbsent(row, row.getName());
        List<Choice> choices = new ArrayList<>();
        rows.forEach((row, label) -> choices.add(new Choice(label, row)));
        return choices;
    }

    public static String defaultPath(FileDBRow source, FileDBRow mesh, int part)
    {
        String folder = source.getPath().contains("/") ? source.getPath().substring(0, source.getPath().lastIndexOf('/') + 1) : "";
        String meshName = mesh.getName().replaceAll("\\.mol$", "");
        String path = folder + meshName + "_part" + part + ".gmat";
        Mod mod = (Mod) mesh.getSource();
        for (int n = 2; mod.get(path) != null; ++n) path = folder + meshName + "_part" + part + "_" + n + ".gmat";
        return path;
    }

    /** Does the change, as the dialog's OK button does. */
    public static PartMaterial.Result apply(FileDBRow mesh, int part, FileDBRow source, String path, int swapA, int swapB)
    {
        return apply(mesh, part, source, path, swapA, swapB, false);
    }

    /** @param useGUID Refer to the copy by GUID instead of hash (not recommended, see the dialog's warning) */
    public static PartMaterial.Result apply(FileDBRow mesh, int part, FileDBRow source, String path, int swapA, int swapB,
                                            boolean useGUID)
    {
        Mod mod = (Mod) mesh.getSource();
        byte[] material = mod.extract(source.getSHA1());
        if (material == null) throw new IllegalStateException(source.getName() + "'s data isn't in the mod");
        // This does its own reference updates (by hash), so the replace hook's "use GUID?" question isn't asked.
        PartMaterial.Result[] done = { null };
        DependencyContext.quietly(() -> done[0] = PartMaterial.apply(mod, mesh, part, material, path, swapA, swapB, useGUID,
            (row, data) ->
            {
                if (ResourceSystem.getSelectedDatabase() == mod) ResourceSystem.replace(row, data);
                else
                {
                    cwlib.io.imports.ReferenceUpdater.replaceRow(mod, row, data);
                    row.setInfo(null);
                }
            }));
        PartMaterial.Result result = done[0];
        mesh.setInfo(null);
        mod.setHasChanges();
        if (Toolkit.INSTANCE != null)
        {
            ResourceSystem.reloadModel(mod);
            Toolkit.INSTANCE.updateWorkspace();
        }
        ResourceSystem.println("Part Material", "Part " + part + " of " + mesh.getPath() + " now uses " + path +
            " (" + (useGUID ? result.material() : "by hash") + ", copy of " + source.getName() + ")" +
            (result.swappedVertices() > 0 ? ", UV" + swapA + "/UV" + swapB + " swapped on " + result.swappedVertices() + " vertices" : "") +
            (result.updated().isEmpty() ? "" : ", updated " + String.join(", ", result.updated())));
        return result;
    }

    public static void giveOwnMaterial()
    {
        FileNode node = ResourceSystem.getSelected();
        FileEntry entry = node == null ? null : node.getEntry();
        if (!canUse(entry))
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "This only works on a mesh inside a mod.",
                "Give Part Its Own Material", JOptionPane.WARNING_MESSAGE);
            return;
        }
        FileDBRow meshRow = (FileDBRow) entry;
        Mod mod = (Mod) meshRow.getSource();
        RMesh mesh;
        try { mesh = new SerializedResource(mod.extract(meshRow.getSHA1())).loadResource(RMesh.class); }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Couldn't read the mesh: " + ex.getMessage(),
                "Give Part Its Own Material", JOptionPane.ERROR_MESSAGE);
            return;
        }

        String[] parts = new String[mesh.getPrimitives().size()];
        for (int i = 0; i < parts.length; ++i)
        {
            Primitive p = mesh.getPrimitives().get(i);
            parts[i] = "Part " + i + ": " + name(mod, p.getMaterial()) + " (" + (p.getNumIndices() / 3) + " triangles)";
        }
        List<Choice> choices = materials(mod, mesh);
        if (parts.length == 0 || choices.isEmpty())
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "The mesh has no parts, or the mod has no materials to copy.",
                "Give Part Its Own Material", JOptionPane.WARNING_MESSAGE);
            return;
        }

        JComboBox<String> part = new JComboBox<>(parts);
        part.setName("part");
        JComboBox<Choice> source = new JComboBox<>(choices.toArray(new Choice[0]));
        source.setName("source");
        source.setToolTipText("The new material starts as an exact copy of this one; edit or retexture it afterwards");
        JTextField path = new JTextField(36);
        path.setName("path");
        Runnable updatePath = () -> path.setText(defaultPath(((Choice) source.getSelectedItem()).row(), meshRow, part.getSelectedIndex()));
        part.addActionListener(e -> updatePath.run());
        source.addActionListener(e -> updatePath.run());
        updatePath.run();

        int channels = mesh.getAttributeCount();
        JCheckBox swap = new JCheckBox("Swap this part's UV channels");
        swap.setName("swap");
        swap.setToolTipText("<html>A material reads fixed UV channels (compiled into its shader). If the part's own material<br>" +
            "samples a different channel than the copied one (eg. wings on UV1, body material on UV0),<br>" +
            "swap them so the copy lines up. Only this part's vertices change.</html>");
        JSpinner a = new JSpinner(new SpinnerNumberModel(0, 0, Math.max(0, channels - 1), 1));
        JSpinner b = new JSpinner(new SpinnerNumberModel(Math.min(1, Math.max(0, channels - 1)), 0, Math.max(0, channels - 1), 1));
        swap.setEnabled(channels > 1);
        a.setEnabled(false);
        b.setEnabled(false);
        swap.addActionListener(e -> { a.setEnabled(swap.isSelected()); b.setEnabled(swap.isSelected()); });

        JCheckBox byGuid = new JCheckBox("Refer to the copy by GUID instead of hash (not recommended)");
        byGuid.setName("useGuid");
        byGuid.setToolTipText("<html>Retail meshes refer to their materials by hash. A GUID that only exists in this mod<br>" +
            "may not be known to the game, and a part whose material doesn't load isn't drawn.</html>");
        byGuid.addActionListener(e ->
        {
            if (byGuid.isSelected() && JOptionPane.showConfirmDialog(Toolkit.INSTANCE,
                "A GUID that only exists in this mod may not be found by the game, and then the part is not drawn at all.\n" +
                "Use a GUID anyway?", "Refer by GUID", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
                byGuid.setSelected(false);
        });

        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(3, 3, 3, 3);
        c.gridx = 0; c.gridy = 0; panel.add(new JLabel("Part:"), c);
        c.gridx = 1; c.gridwidth = 3; c.fill = GridBagConstraints.HORIZONTAL; panel.add(part, c);
        c.gridx = 0; c.gridy = 1; c.gridwidth = 1; c.fill = GridBagConstraints.NONE; panel.add(new JLabel("Copy material:"), c);
        c.gridx = 1; c.gridwidth = 3; c.fill = GridBagConstraints.HORIZONTAL; panel.add(source, c);
        c.gridx = 0; c.gridy = 2; c.gridwidth = 1; c.fill = GridBagConstraints.NONE; panel.add(new JLabel("New path:"), c);
        c.gridx = 1; c.gridwidth = 3; c.fill = GridBagConstraints.HORIZONTAL; panel.add(path, c);
        c.gridx = 0; c.gridy = 3; c.gridwidth = 1; c.fill = GridBagConstraints.NONE; panel.add(swap, c);
        c.gridx = 1; panel.add(new JLabel("UV"), c);
        c.gridx = 2; panel.add(a, c);
        c.gridx = 3; panel.add(b, c);
        c.gridx = 0; c.gridy = 4; c.gridwidth = 4; panel.add(byGuid, c);
        c.gridx = 0; c.gridy = 5; c.gridwidth = 4;
        panel.add(new JLabel("<html><i>The mesh has " + channels + " UV channel(s). The part points at the copy by hash, and plans<br>" +
            "using this mesh list the copy as a dependency, like the original materials.</i></html>"), c);

        int answer = JOptionPane.showConfirmDialog(Toolkit.INSTANCE, panel, "Give Part Its Own Material",
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) return;
        String newPath = path.getText().trim();
        if (newPath.isEmpty() || mod.get(newPath) != null)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, newPath.isEmpty() ? "Enter a path for the new material." :
                newPath + " already exists in this mod.", "Give Part Its Own Material", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try
        {
            PartMaterial.Result result = apply(meshRow, part.getSelectedIndex(), ((Choice) source.getSelectedItem()).row(), newPath,
                swap.isSelected() ? (Integer) a.getValue() : -1, swap.isSelected() ? (Integer) b.getValue() : -1,
                byGuid.isSelected());
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Part " + part.getSelectedIndex() + " now uses " + newPath +
                (byGuid.isSelected() ? " (" + result.material() + ")." : " (by hash).") + (result.swappedVertices() > 0 ? "\nSwapped UV channels on " +
                result.swappedVertices() + " vertices." : "") + "\nSave the mod to keep it.",
                "Give Part Its Own Material", JOptionPane.INFORMATION_MESSAGE);
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Couldn't change the part: " + ex.getMessage(),
                "Give Part Its Own Material", JOptionPane.ERROR_MESSAGE);
        }
    }
}
