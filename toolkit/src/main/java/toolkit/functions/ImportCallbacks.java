package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.enums.SkeletonType;
import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshImporter;
import cwlib.resources.RMesh;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceInfo;
import cwlib.types.data.Revision;
import cwlib.types.databases.FileEntry;
import cwlib.types.swing.FileNode;
import toolkit.utilities.FileChooser;
import toolkit.windows.Toolkit;

import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileData;

import javax.swing.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.io.File;

/**
 * Model (OBJ / glTF) import callbacks.
 */
public class ImportCallbacks
{
    private static final String MODEL_EXTENSIONS = "obj,glb,gltf";

    private static void showResult(String title, RMesh mesh, MeshBuilder builder)
    {
        StringBuilder message = new StringBuilder(String.format(
            "Imported %d vertices, %d triangles, %d primitive(s), %d bone(s).",
            mesh.getNumVerts(), mesh.getNumTris(), mesh.getPrimitives().size(),
            mesh.getBones().length));
        if (!builder.warnings.isEmpty())
        {
            message.append("\n\nWarnings:");
            for (String warning : builder.warnings)
                message.append("\n- ").append(warning);
        }
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, message.toString(), title,
            builder.warnings.isEmpty() ? JOptionPane.INFORMATION_MESSAGE :
                JOptionPane.WARNING_MESSAGE);
    }

    /**
     * Asks how the model should be sized. LBP units are big (Sackboy is ~80 units tall),
     * so models made in metres or inches usually need scaling.
     *
     * @return false if cancelled
     */
    private static boolean askSize(MeshBuilder.Options options, RMesh template)
    {
        float templateSize = 0.0f;
        if (template != null && template.getNumVerts() != 0)
        {
            org.joml.Vector3f min = new org.joml.Vector3f(Float.POSITIVE_INFINITY);
            org.joml.Vector3f max = new org.joml.Vector3f(Float.NEGATIVE_INFINITY);
            for (org.joml.Vector3f v : template.getVertices()) { min.min(v); max.max(v); }
            org.joml.Vector3f size = max.sub(min);
            templateSize = Math.max(size.x, Math.max(size.y, size.z));
        }
        String keep = "Keep the file's units", fit = String.format("Fit to the original mesh (%.1f units)", templateSize),
            custom = "Fit to a size (units)...", factor = "Multiply by a factor...";
        Object[] choices = templateSize > 0.0f ? new Object[] { fit, keep, custom, factor } :
            new Object[] { keep, custom, factor };
        Object choice = JOptionPane.showInputDialog(Toolkit.INSTANCE,
            "Model size (LBP units: Sackboy is ~80 tall, a layer ~100 thick)", "Model Importer",
            JOptionPane.QUESTION_MESSAGE, null, choices, choices[0]);
        if (choice == null) return false;
        if (choice == fit) options.fitToTemplate = true;
        else if (choice == custom || choice == factor)
        {
            String input = JOptionPane.showInputDialog(Toolkit.INSTANCE, choice == custom ?
                "Largest dimension in game units" : "Scale factor", choice == custom ? "100" : "1");
            if (input == null) return false;
            try
            {
                float value = Float.parseFloat(input.trim());
                if (!(value > 0.0f)) throw new NumberFormatException();
                if (choice == custom) options.fitSize = value;
                else options.scale = value;
            }
            catch (NumberFormatException ex)
            {
                JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Invalid number!", "Model Importer",
                    JOptionPane.ERROR_MESSAGE);
                return false;
            }
        }
        return true;
    }

    /**
     * Mods usually reference their resources by SHA1 (eg. a plan's decoration points at the
     * mesh's hash), so replacing a mesh's data leaves those references on the old copy, which
     * stays in the archive: the game keeps loading the old mesh. This rewrites every resource
     * in the mod that depends on the old hash, and cascades to resources referencing those.
     *
     * @return Number of resources updated
     */
    public static int updateReferences(FileData database, SHA1 oldSHA1, SHA1 newSHA1, ResourceType type)
    {
        if (!(database instanceof Mod) || oldSHA1 == null || oldSHA1.equals(newSHA1)) return 0;
        FileDB db = (FileDB) database;
        int updated = 0;
        ArrayDeque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[] { oldSHA1, newSHA1, type });
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 256)
        {
            Object[] change = queue.poll();
            ResourceDescriptor oldDescriptor = new ResourceDescriptor((SHA1) change[0], (ResourceType) change[2]);
            ResourceDescriptor newDescriptor = new ResourceDescriptor((SHA1) change[1], (ResourceType) change[2]);
            ArrayList<FileDBRow> rows = new ArrayList<>();
            for (FileDBRow row : db) rows.add(row);
            for (FileDBRow row : rows)
            {
                byte[] data = db.extract(row.getSHA1());
                if (data == null || data.length < 4) continue;
                try
                {
                    SerializedResource resource = new SerializedResource(data);
                    ResourceDescriptor[] dependencies = resource.getDependencies();
                    boolean depends = false;
                    if (dependencies != null)
                        for (ResourceDescriptor dependency : dependencies)
                            if (oldDescriptor.equals(dependency)) depends = true;
                    if (!depends) continue;
                    resource.replaceDependency(oldDescriptor, newDescriptor);
                    byte[] rebuilt = resource.compress();
                    SHA1 before = row.getSHA1();
                    ResourceSystem.replace(row, rebuilt);
                    updated++;
                    ResourceSystem.println("Model Importer", "Updated reference in " + row.getPath());
                    queue.add(new Object[] { before, row.getSHA1(), resource.getResourceType() });
                }
                catch (Exception ex)
                {
                    // Not a resource with a dependency table (eg. raw texture data), skip.
                }
            }
        }
        return updated;
    }

    /**
     * Replaces the selected MESH entry with an OBJ/glTF model, using the
     * current mesh as a template for skeleton, materials and flags.
     */
    public static void replaceModel()
    {
        FileNode node = ResourceSystem.getSelected();
        if (node == null) return;
        FileEntry entry = node.getEntry();
        ResourceInfo info = entry.getInfo();
        if (info == null || info.getType() != ResourceType.MESH) return;

        byte[] original = ResourceSystem.extract(entry);
        if (original == null)
        {
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Couldn't find the original mesh " +
                                                            "data, can't replace.",
                "Model Importer", JOptionPane.ERROR_MESSAGE);
            return;
        }

        String name = node.getName();
        File file = FileChooser.openFile(name.substring(0, Math.max(0,
            name.lastIndexOf('.'))) + ".obj", MODEL_EXTENSIONS, false);
        if (file == null) return;

        byte[] output;
        RMesh mesh;
        MeshBuilder.Options options = new MeshBuilder.Options();
        MeshBuilder builder = new MeshBuilder(options);
        try
        {
            SerializedResource resource = new SerializedResource(original);
            RMesh template = resource.loadResource(RMesh.class);
            if (!askSize(options, template)) return;
            mesh = MeshImporter.importModel(file.toPath(), template, builder);
            output = MeshImporter.toResource(mesh, resource.getRevision(),
                resource.getCompressionFlags());
        }
        catch (Exception ex)
        {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Model failed to import!\n" + ex.getMessage(),
                "Model Importer", JOptionPane.ERROR_MESSAGE);
            return;
        }

        SHA1 oldSHA1 = entry.getSHA1();
        ResourceSystem.replace(entry, output);
        int updated = updateReferences(entry.getSource(), oldSHA1, entry.getSHA1(), ResourceType.MESH);
        if (updated != 0)
            builder.warnings.add("Updated " + updated + " resource(s) that referenced the old mesh by SHA1 " +
                                 "(eg. the decoration's plan), so they use the new one.");
        showResult("Model Importer", mesh, builder);
    }

    /**
     * Creates a new MESH entry from an OBJ/glTF model.
     * If a mesh is currently selected, it can be used as the template.
     */
    public static void newModel()
    {
        File file = FileChooser.openFile("model.obj", MODEL_EXTENSIONS, false);
        if (file == null) return;

        RMesh template = null;
        Revision revision = null;
        byte compressionFlags = 0;

        FileNode selected = ResourceSystem.getSelected();
        if (selected != null && selected.getEntry() != null && selected.getEntry().getInfo() != null
            && selected.getEntry().getInfo().getType() == ResourceType.MESH)
        {
            int option = JOptionPane.showConfirmDialog(Toolkit.INSTANCE,
                "Use the selected mesh (" + selected.getName() + ") as the template for " +
                "skeleton, materials and costume flags?", "Model Importer",
                JOptionPane.YES_NO_CANCEL_OPTION);
            if (option == JOptionPane.CANCEL_OPTION || option == JOptionPane.CLOSED_OPTION)
                return;
            if (option == JOptionPane.YES_OPTION)
            {
                byte[] data = ResourceSystem.extract(selected.getEntry());
                if (data != null)
                {
                    SerializedResource resource = new SerializedResource(data);
                    template = resource.loadResource(RMesh.class);
                    revision = resource.getRevision();
                    compressionFlags = resource.getCompressionFlags();
                }
            }
        }

        MeshBuilder.Options options = new MeshBuilder.Options();
        if (template == null)
        {
            String input = (String) JOptionPane.showInputDialog(Toolkit.INSTANCE,
                "Resource revision (hex), eg 0x272 (LBP1), 0x3f8 (LBP2), 0x21803f9 (LBP3)",
                "Model Importer", JOptionPane.QUESTION_MESSAGE, null, null, "0x272");
            if (input == null) return;
            try
            {
                revision = new Revision(Integer.decode(input.trim()));
            }
            catch (Exception ex)
            {
                JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Invalid revision!",
                    "Model Importer", JOptionPane.ERROR_MESSAGE);
                return;
            }
            compressionFlags = MeshImporter.getCompressionFlags(revision);

            Object[] skeletons = new Object[] { "None (static / file skeleton)", "SACKBOY",
                "GIANT", "DWARF", "BIRD", "QUAD" };
            Object choice = JOptionPane.showInputDialog(Toolkit.INSTANCE,
                "Skeleton (use SACKBOY for costumes)", "Model Importer",
                JOptionPane.QUESTION_MESSAGE, null, skeletons, skeletons[0]);
            if (choice == null) return;
            if (choice != skeletons[0])
                options.skeleton = SkeletonType.valueOf((String) choice);
        }

        if (!askSize(options, template)) return;

        byte[] output;
        RMesh mesh;
        MeshBuilder builder = new MeshBuilder(options);
        try
        {
            mesh = MeshImporter.importModel(file.toPath(), template, builder);
            output = MeshImporter.toResource(mesh, revision, compressionFlags);
        }
        catch (Exception ex)
        {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, "Model failed to import!\n" + ex.getMessage(),
                "Model Importer", JOptionPane.ERROR_MESSAGE);
            return;
        }

        DatabaseCallbacks.newEntry(output);
        showResult("Model Importer", mesh, builder);
    }
}
