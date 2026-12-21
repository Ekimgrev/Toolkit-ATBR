import configurations.Config;
import cwlib.enums.CompressionFlags;
import cwlib.enums.ResourceType;
import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshGeometry;
import cwlib.io.imports.PartMaterial;
import cwlib.resources.RGfxMaterial;
import cwlib.resources.RMesh;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.mesh.Bone;
import cwlib.structs.mesh.Primitive;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import toolkit.functions.PartMaterialCallbacks;
import toolkit.windows.Toolkit;

import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/**
 * Give Part Its Own Material (synthetic, no game files): a mesh with a "body" part (UV0 layout)
 * and a "wings" part whose material used UV1, like the Knights of Old dragon. The wings get a copy
 * of the body material by GUID and their UV0/UV1 swapped; the body's UVs stay as they were.
 *   xvfb-run java -cp toolkit.jar tests/GuiPartMaterial.java [dialog-screenshot.png]
 */
public class GuiPartMaterial
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;
    static final long BODY_GUID = 990300, WINGS_GUID = 990301, MESH_GUID = 990302;

    static void check(boolean ok, String what) { OUT.println((ok ? "PASS " : "FAIL ") + what); if (!ok) failures++; }

    static RMesh mesh()
    {
        MeshGeometry geometry = new MeshGeometry();
        geometry.uvChannels = 2;
        for (String material : new String[] { "body", "wings" })
        {
            MeshGeometry.Group group = geometry.getGroup(material);
            float x0 = material.equals("body") ? 0 : 10;
            for (int i = 0; i < 4; ++i)
            {
                MeshGeometry.Vertex v = new MeshGeometry.Vertex();
                v.position = new Vector3f(x0 + (i & 1), (i >> 1), 0);
                v.normal = new Vector3f(0, 0, 1);
                // UV0 and UV1 differ so a swap is visible: UV0 in [0, 0.5], UV1 in [0.5, 1]
                v.uvs[0] = new Vector2f((i & 1) * 0.5f, (i >> 1) * 0.5f);
                v.uvs[1] = new Vector2f(0.5f + (i & 1) * 0.5f, 0.5f + (i >> 1) * 0.5f);
                group.vertices.add(v);
            }
            group.triangles.add(new int[] { 0, 1, 2 });
            group.triangles.add(new int[] { 1, 3, 2 });
        }
        MeshBuilder.Options options = new MeshBuilder.Options();
        options.materialOverrides.put("body", new ResourceDescriptor(BODY_GUID, ResourceType.GFX_MATERIAL));
        options.materialOverrides.put("wings", new ResourceDescriptor(WINGS_GUID, ResourceType.GFX_MATERIAL));
        return new MeshBuilder(options).build(geometry, null, new Bone[] { new Bone("root") });
    }

    static byte[] gmat(float r, Revision revision)
    {
        RGfxMaterial gmat = new RGfxMaterial();
        gmat.boxes.add(new cwlib.structs.gmat.MaterialBox());
        gmat.boxes.add(new cwlib.structs.gmat.MaterialBox(new Vector4f(r, 0, 0, 1)));
        gmat.boxes.get(1).type = cwlib.enums.BoxType.COLOR;
        gmat.wires.add(new cwlib.structs.gmat.MaterialWire(1, 0, 0, 0));
        gmat.shaders = new byte[16][];
        for (int i = 0; i < gmat.shaders.length; ++i) gmat.shaders[i] = new byte[0];
        return SerializedResource.compress(gmat, revision, CompressionFlags.USE_NO_COMPRESSION);
    }

    static Vector2f uv(RMesh mesh, int vertex, int channel) { return mesh.getUVs(vertex, 1, channel)[0]; }

    static RMesh load(Mod mod, FileDBRow row) { return new SerializedResource(mod.extract(row.getSHA1())).loadResource(RMesh.class); }

    public static void main(String[] args) throws Exception
    {
        try { run(args); }
        catch (Throwable t) { t.printStackTrace(OUT); OUT.println("FAILED with exception"); System.exit(1); }
    }

    static void run(String[] args) throws Exception
    {
        Path work = Files.createTempDirectory("part-material");
        Revision revision = new Revision(Revision.LBP1_FINAL_REVISION);
        RMesh original = mesh();
        byte[] mol = SerializedResource.compress(original.build(revision, CompressionFlags.USE_NO_COMPRESSION));
        byte[] body = gmat(0.2f, revision), wings = gmat(1.0f, revision);

        // ------------------------------------------------ core, no GUI
        Mod mod = new Mod();
        FileDBRow meshRow = mod.add("gamedata/test/dragon.mol", mol, new GUID(MESH_GUID));
        FileDBRow bodyRow = mod.add("gamedata/test/body.gmat", body, new GUID(BODY_GUID));
        mod.add("gamedata/test/wings.gmat", wings, new GUID(WINGS_GUID));
        RMesh before = load(mod, meshRow);
        int wingsPart = -1;
        for (int i = 0; i < before.getPrimitives().size(); ++i)
            if (new ResourceDescriptor(WINGS_GUID, ResourceType.GFX_MATERIAL).equals(before.getPrimitives().get(i).getMaterial())) wingsPart = i;
        int bodyPart = 1 - wingsPart;
        check(wingsPart >= 0 && before.getAttributeCount() == 2, "Synthetic mesh has a wings part and 2 UV channels");
        Set<Integer> wingVerts = PartMaterial.vertices(before, wingsPart), bodyVerts = PartMaterial.vertices(before, bodyPart);
        check(PartMaterial.sharedVertices(before, wingsPart) == 0, "Wings share no vertices");

        SHA1 oldMesh = meshRow.getSHA1();
        PartMaterial.Result result = PartMaterial.apply(mod, meshRow, wingsPart, body, "gamedata/test/wings_body.gmat", 0, 1);
        RMesh after = load(mod, meshRow);
        FileDBRow copy = mod.get("gamedata/test/wings_body.gmat");
        check(copy != null && copy.getKey() instanceof GUID && copy.getKey().equals(result.material()), "The copy is a new entry in the mod: " + result.material());
        check(copy != null && Arrays.equals(mod.extract(copy.getSHA1()), body), "...holding the body material's data");
        ResourceDescriptor byHash = new ResourceDescriptor(copy.getSHA1(), ResourceType.GFX_MATERIAL);
        check(byHash.equals(after.getPrimitives().get(wingsPart).getMaterial()) && after.getPrimitives().get(wingsPart).getMaterial().isHash(),
            "The wings part points at the copy by hash (not GUID), like retail meshes");
        check(byHash.equals(result.reference()), "...and the result says so");
        check(new ResourceDescriptor(BODY_GUID, ResourceType.GFX_MATERIAL).equals(after.getPrimitives().get(bodyPart).getMaterial()),
            "The body part keeps its material");
        boolean swapped = true, kept = true;
        for (int v : wingVerts) swapped &= uv(after, v, 0).equals(uv(before, v, 1)) && uv(after, v, 1).equals(uv(before, v, 0));
        for (int v : bodyVerts) kept &= uv(after, v, 0).equals(uv(before, v, 0)) && uv(after, v, 1).equals(uv(before, v, 1));
        check(swapped && result.swappedVertices() == wingVerts.size(), "The wings' UV0/UV1 are swapped (" + result.swappedVertices() + " vertices)");
        check(kept, "The body's UVs are untouched");
        check(!oldMesh.equals(meshRow.getSHA1()) && result.newMesh().equals(meshRow.getSHA1()), "The mesh row has the new data");
        boolean depends = false;
        for (ResourceDescriptor d : new SerializedResource(mod.extract(meshRow.getSHA1())).getDependencies())
            if (d.isHash() && d.getSHA1().equals(copy.getSHA1())) depends = true;
        check(depends, "The mesh lists the copy as a dependency (by hash)");
        File saved = work.resolve("saved.mod").toFile();
        mod.save(saved);
        Mod reloaded = new Mod(saved);
        check(reloaded.get(result.material()) != null && load(reloaded, reloaded.get(new GUID(MESH_GUID))).getPrimitives().get(wingsPart)
            .getMaterial().getSHA1().equals(copy.getSHA1()), "Survives saving and reloading the mod");

        // Opt-in: refer by GUID
        Mod guidMod = new Mod();
        FileDBRow guidMesh = guidMod.add("gamedata/test/dragon.mol", mol, new GUID(MESH_GUID));
        guidMod.add("gamedata/test/body.gmat", body, new GUID(BODY_GUID));
        PartMaterial.Result byGuid = PartMaterial.apply(guidMod, guidMesh, wingsPart, body, "gamedata/test/g.gmat", -1, -1, true,
            (row, data) -> cwlib.io.imports.ReferenceUpdater.replaceRow(guidMod, row, data));
        check(load(guidMod, guidMesh).getPrimitives().get(wingsPart).getMaterial().isGUID() &&
            load(guidMod, guidMesh).getPrimitives().get(wingsPart).getMaterial().getGUID().equals(byGuid.material()), "Opt-in: the part can refer to the copy by GUID");

        // Parts sharing vertices (eg. a decal drawn over the same vertices) can't have their UVs swapped alone.
        RMesh shared = mesh();
        Primitive w = shared.getPrimitives().get(wingsPart);
        shared.getPrimitives().add(new Primitive(new ResourceDescriptor(BODY_GUID, ResourceType.GFX_MATERIAL), w.getMinVert(), w.getMaxVert(), w.getFirstIndex(), w.getNumIndices()));
        Mod sharedMod = new Mod();
        FileDBRow sharedRow = sharedMod.add("gamedata/test/shared.mol", SerializedResource.compress(shared.build(revision, CompressionFlags.USE_NO_COMPRESSION)), new GUID(MESH_GUID));
        sharedMod.add("gamedata/test/body.gmat", body, new GUID(BODY_GUID));
        SHA1 sharedBefore = sharedRow.getSHA1();
        String error = null;
        try { PartMaterial.apply(sharedMod, sharedRow, wingsPart, body, "gamedata/test/x.gmat", 0, 1); }
        catch (IllegalStateException ex) { error = ex.getMessage(); }
        check(error != null && error.contains("shared") && sharedRow.getSHA1().equals(sharedBefore) && sharedMod.get("gamedata/test/x.gmat") == null,
            "Refuses to swap UVs of vertices shared with another part, and changes nothing: " + error);
        PartMaterial.Result noSwap = PartMaterial.apply(sharedMod, sharedRow, wingsPart, body, "gamedata/test/y.gmat", -1, -1);
        check(noSwap.swappedVertices() == 0 && sharedMod.get("gamedata/test/y.gmat") != null, "...but can still give the part its own material without a swap");

        // ------------------------------------------------ in the Toolkit
        Mod guiMod = new Mod();
        guiMod.add("gamedata/test/dragon.mol", mol, new GUID(MESH_GUID));
        guiMod.add("gamedata/test/body.gmat", body, new GUID(BODY_GUID));
        guiMod.add("gamedata/test/wings.gmat", wings, new GUID(WINGS_GUID));
        File modFile = work.resolve("gui.mod").toFile();
        guiMod.save(modFile);

        Config.path = work.resolve("config.json");
        toolkit.Launcher.installLookAndFeel();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Mod[] db = { null };
        onEdt(() -> { db[0] = new Mod(modFile); tk.addTab(db[0]); tk.updateWorkspace(); });

        JPopupMenu menu = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/dragon.mol"));
        JMenuItem item = menuItem(menu, "Give Part Its Own Material...");
        check(item != null && item.getToolTipText() != null, "A mesh in a mod has Give Part Its Own Material..., with a tooltip");
        onEdt(() -> menu.setVisible(false));
        if (item != null) EventQueue.invokeLater(item::doClick);
        JDialog[] dialog = { null };
        long end = System.currentTimeMillis() + 15000;
        while (dialog[0] == null && System.currentTimeMillis() < end)
        {
            Thread.sleep(200);
            onEdt(() -> { for (Window win : Window.getWindows()) if (win instanceof JDialog d && d.isShowing() && "Give Part Its Own Material".equals(d.getTitle())) dialog[0] = d; });
        }
        check(dialog[0] != null, "...which opens its dialog");
        if (dialog[0] != null)
        {
            List<JComboBox> combos = find(dialog[0].getContentPane(), JComboBox.class);
            List<JTextField> fields = find(dialog[0].getContentPane(), JTextField.class);
            String[] text = { null };
            onEdt(() -> { for (JTextField f : fields) if ("path".equals(f.getName())) text[0] = f.getText(); });
            check(combos.size() >= 2 && text[0] != null && text[0].endsWith(".gmat"), "...with part, material and a default path: " + text[0]);
            if (args.length > 0) { Thread.sleep(500); javax.imageio.ImageIO.write(new Robot().createScreenCapture(dialog[0].getBounds()), "png", new File(args[0])); }
            onEdt(dialog[0]::dispose);
        }
        JPopupMenu gmatMenu = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/body.gmat"));
        check(menuItem(gmatMenu, "Give Part Its Own Material...") == null, "Not on a material");
        onEdt(() -> gmatMenu.setVisible(false));

        FileDBRow guiMesh = db[0].get(new GUID(MESH_GUID));
        List<PartMaterialCallbacks.Choice> choices = PartMaterialCallbacks.materials(db[0], load(db[0], guiMesh));
        check(choices.size() == 2 && choices.get(0).label().contains("(part "), "The dialog offers the mesh's materials first: " + choices);
        FileDBRow guiBody = db[0].get(new GUID(BODY_GUID));
        String path = PartMaterialCallbacks.defaultPath(guiBody, guiMesh, wingsPart);
        check(path.equals("gamedata/test/dragon_part" + wingsPart + ".gmat"), "Default path is beside the copied material: " + path);
        final int part = wingsPart;
        PartMaterial.Result[] guiResult = { null };
        onEdt(() -> guiResult[0] = PartMaterialCallbacks.apply(guiMesh, part, guiBody, path, 0, 1));
        check(db[0].get(path) != null && db[0].get(path).getNode() != null, "The copy shows up in the mod's tree");
        check(db[0].getHasChanges(), "The mod is marked as changed");
        check(load(db[0], guiMesh).getPrimitives().get(wingsPart).getMaterial().getSHA1().equals(db[0].get(path).getSHA1()),
            "The wings part uses the copy (by hash)");

        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static FileNode node(cwlib.types.databases.FileDB db, String path)
    {
        FileNode node = (FileNode) db.getTree().getModel().getRoot();
        for (String name : path.split("/"))
        {
            FileNode next = null;
            for (int i = 0; i < node.getChildCount(); i++)
                if (((FileNode) node.getChildAt(i)).getName().equals(name)) next = (FileNode) node.getChildAt(i);
            if (next == null) throw new IllegalStateException("No " + name + " in " + path);
            node = next;
        }
        return node;
    }

    static JMenuItem menuItem(JPopupMenu menu, String text)
    {
        return findItem(menu.getComponents(), text);
    }

    static JPopupMenu rightClick(Toolkit tk, JTree tree, FileNode node) throws Exception
    {
        Rectangle[] bounds = { null };
        onEdt(() ->
        {
            TreePath path = new TreePath(node.getPath());
            tree.expandPath(path.getParentPath());
            tree.scrollPathToVisible(path);
            tree.setSelectionPath(path);
            bounds[0] = tree.getPathBounds(path);
        });
        Thread.sleep(300);
        onEdt(() ->
        {
            MouseEvent e = new MouseEvent(tree, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), MouseEvent.BUTTON3_DOWN_MASK,
                bounds[0].x + 10, bounds[0].y + bounds[0].height / 2, 1, true, MouseEvent.BUTTON3);
            for (var l : tree.getMouseListeners()) l.mousePressed(e);
        });
        Thread.sleep(500);
        JPopupMenu[] menu = { null };
        onEdt(() ->
        {
            for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
                if (element instanceof JPopupMenu p) menu[0] = p;
            if (menu[0] == null)
                for (Window w : Window.getWindows())
                    if (w.isShowing() && w instanceof RootPaneContainer r)
                        for (JPopupMenu p : find(r.getRootPane(), JPopupMenu.class)) if (p.isShowing()) menu[0] = p;
        });
        if (menu[0] == null) throw new IllegalStateException("No popup menu showed");
        return menu[0];
    }

    interface Action { void run() throws Exception; }

    static void onEdt(Action action) throws Exception
    {
        Exception[] error = { null };
        EventQueue.invokeAndWait(() -> { try { action.run(); } catch (Exception ex) { error[0] = ex; } });
        if (error[0] != null) throw error[0];
    }

    static <T extends Component> List<T> find(Container root, Class<T> type)
    {
        ArrayList<T> found = new ArrayList<>();
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c)) found.add(type.cast(c));
            if (c instanceof Container container) found.addAll(find(container, type));
        }
        return found;
    }

    static void collectNames(Component[] cs, List<String> items)
    {
        for (Component c : cs)
            if (c instanceof JMenuItem m) { items.add(m.getText()); if (m instanceof JMenu sub) collectNames(sub.getMenuComponents(), items); }
    }

    static JMenuItem findItem(Component[] cs, String text)
    {
        for (Component c : cs)
            if (c instanceof JMenuItem m)
            {
                if (text.equals(m.getText())) return m;
                if (m instanceof JMenu sub) { JMenuItem f = findItem(sub.getMenuComponents(), text); if (f != null) return f; }
            }
        return null;
    }
}
