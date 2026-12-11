package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.enums.SkeletonType;
import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshImporter;
import cwlib.io.imports.MeshTexturer;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.io.imports.TextureEncoder;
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

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.image.BufferedImage;
import java.util.List;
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
        return askSize(options, template, null);
    }

    /**
     * @param file the model being imported; a glTF/GLB (eg. a piece modelled around an exported costume
     *             in Blender) is normally already in the template's units, so "Keep the file's units"
     *             is preselected for it instead of "Fit to the original mesh"
     */
    private static boolean askSize(MeshBuilder.Options options, RMesh template, File file)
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
        String lower = file == null ? "" : file.getName().toLowerCase(java.util.Locale.ROOT);
        boolean gltf = lower.endsWith(".glb") || lower.endsWith(".gltf");
        Object initial = gltf ? keep : choices[0];
        Object choice = JOptionPane.showInputDialog(Toolkit.INSTANCE,
            "Model size (LBP units: Sackboy is ~80 tall, a layer ~100 thick)" + (gltf ?
                "\nglTF/GLB: keep the file's units if it was made around an exported mesh/skeleton." : ""),
            "Model Importer", JOptionPane.QUESTION_MESSAGE, null, choices, initial);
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
     * Shows why an import failed: the file, the error and its causes, and where in the
     * importer it happened, so a bad token or line can be found without a console.
     */
    private static void showImportError(File file, Exception ex)
    {
        StringBuilder message = new StringBuilder("Model failed to import!\n\nFile: ")
            .append(file.getAbsolutePath()).append("\n");
        Throwable cause = ex;
        for (int depth = 0; cause != null && depth < 4; ++depth, cause = cause.getCause())
        {
            message.append(depth == 0 ? "Error: " : "Caused by: ")
                .append(cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName())
                .append("\n");
            if (cause.getCause() == null)
            {
                for (StackTraceElement element : cause.getStackTrace())
                {
                    if (element.getClassName().startsWith("cwlib.io.imports"))
                    {
                        message.append("At: ").append(element.getClassName()
                            .substring(element.getClassName().lastIndexOf('.') + 1))
                            .append('.').append(element.getMethodName())
                            .append(" line ").append(element.getLineNumber()).append("\n");
                        break;
                    }
                }
            }
        }
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, message.toString(), "Model Importer",
            JOptionPane.ERROR_MESSAGE);
    }

    /**
     * Points every resource in the mod that referenced the old mesh by SHA1 (eg. the
     * decoration's plan) at the new one.
     *
     * @return Number of resources updated
     */
    public static int updateReferences(FileData database, SHA1 oldSHA1, SHA1 newSHA1, ResourceType type)
    {
        if (!(database instanceof Mod)) return 0;
        List<String> updated = ReferenceUpdater.update((FileDB) database, oldSHA1, newSHA1, type,
            ResourceSystem::replace);
        for (String path : updated)
            ResourceSystem.println("Model Importer", "Updated reference in " + path);
        return updated.size();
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
        File textureFile = null, failing = file;
        MeshTexturer.Result textured = null;
        MeshBuilder.Options options = new MeshBuilder.Options();
        MeshBuilder builder = new MeshBuilder(options);
        try
        {
            SerializedResource resource = new SerializedResource(original);
            RMesh template = resource.loadResource(RMesh.class);
            if (!askSize(options, template, file)) return;
            textureFile = askTexture(entry.getSource());
            mesh = MeshImporter.importModel(file.toPath(), template, builder);
            if (textureFile != null)
            {
                failing = textureFile;
                BufferedImage image = ImageIO.read(textureFile);
                if (image == null)
                    throw new IllegalArgumentException("Couldn't read the texture image " + textureFile.getName());
                String base = file.getName().replaceFirst("\\.[^.]*$", "");
                textured = MeshTexturer.apply((FileDB) entry.getSource(), mesh, image, base,
                    TextureEncoder.DEFAULT_MAX_SIZE);
                builder.warnings.addAll(textured.log());
                builder.warnings.add("Added " + textured.texture().getPath() + " and " +
                                     textured.material().getPath() + "; the model uses the new material.");
                failing = file;
            }
            output = MeshImporter.toResource(mesh, resource.getRevision(),
                resource.getCompressionFlags());
        }
        catch (Exception ex)
        {
            ex.printStackTrace();
            showImportError(failing, ex);
            return;
        }

        SHA1 oldSHA1 = entry.getSHA1();
        ResourceSystem.replace(entry, output);
        int updated = updateReferences(entry.getSource(), oldSHA1, entry.getSHA1(), ResourceType.MESH);
        if (updated != 0)
            builder.warnings.add("Updated " + updated + " resource(s) that referenced the old mesh by SHA1 " +
                                 "(eg. the decoration's plan), so they use the new one.");
        if (textured != null)
        {
            entry.getSource().setHasChanges();
            ResourceSystem.reloadModel(entry.getSource());
        }
        showResult("Model Importer", mesh, builder);
    }

    /**
     * Asks whether to give the model its own texture. Only offered in a mod, where the copied
     * material and the texture can be added as rows.
     *
     * @return The image to use, or null for none
     */
    private static File askTexture(FileData database)
    {
        if (!(database instanceof Mod)) return null;
        int choice = JOptionPane.showConfirmDialog(Toolkit.INSTANCE,
            "Give the model its own texture from an image (PNG/JPG)?\n\n" +
            "The mesh's current material is copied (keeping its PS4/PS3 shaders), the copy's\n" +
            "diffuse texture is replaced with the image, and both are added to the mod.\n" +
            "Choose No to keep the current material.",
            "Model Importer", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (choice != JOptionPane.YES_OPTION) return null;
        return FileChooser.openFile("texture.png", "png,jpg,jpeg", false);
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

        if (!askSize(options, template, file)) return;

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
            showImportError(file, ex);
            return;
        }

        DatabaseCallbacks.newEntry(output);
        showResult("Model Importer", mesh, builder);
    }
}
