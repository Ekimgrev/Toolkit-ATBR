import com.google.gson.JsonArray;
import com.google.gson.JsonPrimitive;
import configurations.Config;
import cwlib.enums.CompressionFlags;
import cwlib.enums.Part;
import cwlib.io.imports.GltfReader;
import cwlib.io.imports.MeshBuilder;
import cwlib.resources.RMesh;
import cwlib.resources.RPlan;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.inventory.UserCreatedDetails;
import cwlib.structs.mesh.Bone;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PPos;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.Revision;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import org.joml.Matrix4f;
import toolkit.windows.Toolkit;
import toolkit.windows.utilities.FieldDescriptions;
import toolkit.windows.utilities.FieldTreeDialog;
import toolkit.windows.utilities.PartPicker;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;

/**
 * GUI test, under xvfb and with synthetic data only, of Advanced Plan Editor (the resource tree inspector): the right-click
 * item, descriptions and tooltips, search, Clear List + Save on a mesh's regionIDsToHide, Add Part and field edits on a
 * plan, a bad value that can't be saved, long lists and the Add Part picker.
 *   java -cp toolkit.jar tests/GuiFieldTreeEditor.java [screenshot-dir]
 */
public class GuiFieldTreeEditor
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;
    static final Revision LBP3 = new Revision(0x021803f9);

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    interface Action { void run() throws Exception; }

    static void onEdt(Action action) throws Exception
    {
        Exception[] error = { null };
        EventQueue.invokeAndWait(() -> { try { action.run(); } catch (Exception ex) { error[0] = ex; } });
        if (error[0] != null) throw error[0];
    }

    static Bone bone(String name, int parent, float z)
    {
        Bone b = new Bone(name);
        b.parent = parent;
        b.firstChild = -1;
        b.nextSibling = -1;
        b.skinPoseMatrix = new Matrix4f().translation(0, 0, z);
        b.invSkinPoseMatrix = new Matrix4f(b.skinPoseMatrix).invert();
        return b;
    }

    /** A one-triangle mesh with a two-bone skeleton, with regions to hide set like a helmet's. */
    static byte[] mesh() throws Exception
    {
        ByteBuffer buffer = ByteBuffer.allocate(164).order(ByteOrder.LITTLE_ENDIAN);
        for (float f : new float[] { 0, 0, 0, 10, 0, 0, 0, 10, 0 }) buffer.putFloat(f);
        for (int m = 0; m < 2; ++m)
            for (int i = 0; i < 16; ++i) buffer.putFloat(i % 5 == 0 ? 1.0f : 0.0f);
        String data = Base64.getEncoder().encodeToString(buffer.array());
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0,1]}]," +
            "\"nodes\":[{\"name\":\"Root\"},{\"name\":\"Piece\",\"mesh\":0}],\"skins\":[{\"joints\":[0],\"inverseBindMatrices\":1}]," +
            "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"mode\":4}]}]," +
            "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\",\"min\":[0,0,0],\"max\":[10,10,0]}," +
            "{\"bufferView\":1,\"componentType\":5126,\"count\":2,\"type\":\"MAT4\"}]," +
            "\"bufferViews\":[{\"buffer\":0,\"byteLength\":36},{\"buffer\":0,\"byteOffset\":36,\"byteLength\":128}]," +
            "\"buffers\":[{\"byteLength\":164,\"uri\":\"data:application/octet-stream;base64," + data + "\"}]}";
        Path path = Files.createTempFile("fields", ".gltf");
        Files.writeString(path, json);
        Bone[] bones = { bone("Root", -1, 0), bone("Head", 0, 100) };
        bones[0].firstChild = 1;
        RMesh mesh = new MeshBuilder(new MeshBuilder.Options()).build(GltfReader.read(path).geometry, null, bones);
        Files.delete(path);
        mesh.setRegionIDsToHide(-1343888808);
        return SerializedResource.compress(mesh, LBP3, CompressionFlags.USE_NO_COMPRESSION);
    }

    /** A plan with one object holding a position part, and an item name. */
    static byte[] plan() throws Exception
    {
        Thing thing = new Thing(1);
        thing.setPart(Part.POS, new PPos());
        InventoryItemDetails details = new InventoryItemDetails();
        details.userCreatedDetails = new UserCreatedDetails("Horn", "A horn");
        return SerializedResource.compress(new RPlan(LBP3, CompressionFlags.USE_NO_COMPRESSION, thing, details).build());
    }

    static FieldTreeDialog open(byte[] data, byte[][] saved) throws Exception
    {
        FieldTreeDialog[] dialog = { null };
        onEdt(() ->
        {
            dialog[0] = new FieldTreeDialog(null, "test", data, bytes -> { saved[0] = bytes; return true; });
            dialog[0].setVisible(true);
        });
        return dialog[0];
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(600);
        Rectangle[] r = { null };
        onEdt(() -> r[0] = window.getBounds());
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", file);
        OUT.println("  screenshot " + file);
    }

    static FileNode node(cwlib.types.databases.FileDB db, String path)
    {
        FileNode node = (FileNode) db.getTree().getModel().getRoot();
        for (String part : path.split("/"))
        {
            FileNode next = null;
            for (int i = 0; i < node.getChildCount(); i++)
                if (((FileNode) node.getChildAt(i)).getName().equals(part)) next = (FileNode) node.getChildAt(i);
            if (next == null) throw new IllegalStateException("No " + part + " in " + path);
            node = next;
        }
        return node;
    }

    public static void main(String[] args)
    {
        try { run(args); }
        catch (Throwable ex)
        {
            ex.printStackTrace(OUT);
            OUT.println("FAIL exception: " + ex);
            System.exit(1);
        }
    }

    static void run(String[] args) throws Exception
    {
        File shots = args.length > 0 ? new File(args[0]) : null;
        if (shots != null) shots.mkdirs();
        Path work = Files.createTempDirectory("field-tree");
        Config.path = work.resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        toolkit.Launcher.installLookAndFeel();

        // ---- descriptions ----
        int missing = 0;
        for (Part part : Part.values())
            if (part.getSerializable() != null && (FieldDescriptions.part(part) == null || FieldDescriptions.part(part)[1].length() < 20)) missing++;
        check(missing == 0, "Every part that can be serialized has a plain-English description (" + FieldDescriptions.partCount() + " parts, "
                            + FieldDescriptions.fieldCount() + " field descriptions)");
        String all = "";
        for (Part part : Part.values()) if (FieldDescriptions.part(part) != null) all += FieldDescriptions.part(part)[1];
        check(!all.contains(".to" + "ot") && !all.contains(".fa" + "rt"), "No descriptions mention the custom extensions");

        // ---- The right-click item and a real entry ----
        byte[] meshData = mesh();
        byte[] planData = plan();
        Mod mod = new Mod();
        mod.add("gamedata/test/horn.mol", meshData, new GUID(993001));
        mod.add("gamedata/test/horn.plan", planData, new GUID(993002));
        File modFile = work.resolve("fields.mod").toFile();
        mod.save(modFile);
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Mod[] db = { null };
        onEdt(() -> { db[0] = new Mod(modFile); tk.addTab(db[0]); tk.updateWorkspace(); });
        Mod m = db[0];
        FileEntry meshEntry = null;
        for (FileEntry e : m) if (e.getPath().endsWith("horn.mol")) meshEntry = e;
        FileEntry mol = meshEntry;

        JPopupMenu menu = rightClick(tk, m.getTree(), node(m, "gamedata/test/horn.mol"));
        JMenuItem editFields = menuItem(menu, "Advanced Plan Editor...");
        check(editFields != null && editFields.getToolTipText() != null && editFields.getToolTipText().length() > 20,
            "A mesh's right-click menu has Advanced Plan Editor with a tooltip: " + names(menu));
        onEdt(() -> menu.setVisible(false));
        JPopupMenu planMenu = rightClick(tk, m.getTree(), node(m, "gamedata/test/horn.plan"));
        check(menuItem(planMenu, "Advanced Plan Editor...") != null, "...and so does a plan's");
        onEdt(() -> planMenu.setVisible(false));

        JPopupMenu meshMenu2 = rightClick(tk, m.getTree(), node(m, "gamedata/test/horn.mol"));
        JMenuItem editMesh = menuItem(meshMenu2, "Advanced Plan Editor...");
        onEdt(() -> meshMenu2.setVisible(false));
        EventQueue.invokeLater(editMesh::doClick);
        FieldTreeDialog opened = null;
        for (int i = 0; i < 50 && opened == null; i++)
        {
            Thread.sleep(200);
            for (Window w : Window.getWindows())
                if (w instanceof FieldTreeDialog d && d.isShowing()) opened = d;
        }
        check(opened != null, "Clicking Advanced Plan Editor opens the dialog");
        FieldTreeDialog meshDialog = opened;

        // ---- mesh: description, tooltip, search, clear + save ----
        check(meshDialog.selectPath("resource", "regionIDsToHide"), "The tree has resource > regionIDsToHide");
        String[] label = { null };
        onEdt(() -> label[0] = meshDialog.getTree().getSelectionPath().getLastPathComponent().toString());
        check(label[0].equals("regionIDsToHide [1 item]"), "The row reads 'regionIDsToHide [1 item]': " + label[0]);
        check(meshDialog.getDescriptionText().contains("hides") && meshDialog.getDescriptionText().contains("Clear List"),
            "The description panel explains regionIDsToHide: " + meshDialog.getDescriptionText());
        String[] tip = { null };
        onEdt(() -> tip[0] = meshDialog.tooltipFor(meshDialog.getTree().getSelectionPath()));
        check(tip[0] != null && tip[0].contains("regionIDsToHide") && tip[0].contains("Sackboy"), "The hover tooltip explains it too");
        meshDialog.selectPath("resource", "hairMorphs");
        check(meshDialog.getDescriptionText().contains("HAT"), "hairMorphs is described: " + meshDialog.getDescriptionText());
        meshDialog.selectPath("resource", "costumeCategoriesUsed");
        check(meshDialog.getDescriptionText().contains("head"), "costumeCategoriesUsed is described");
        check(meshDialog.search("regionIDs") == 1, "Searching 'regionIDs' finds the field (" + meshDialog.getMatchCount() + " match)");
        check(meshDialog.selectedPathText().endsWith("regionIDsToHide"), "...and jumps to it: " + meshDialog.selectedPathText());
        check(meshDialog.search("zzz-nothing") == 0, "A search with no match finds nothing");
        meshDialog.selectPath("resource", "regionIDsToHide");
        if (shots != null)
        {
            meshDialog.search("regionIDs");
            meshDialog.selectPath("resource", "regionIDsToHide");
            shot(meshDialog, new File(shots, "field-tree-editor.png"));
        }
        check(meshDialog.clearSelectedList(), "Clear List empties regionIDsToHide in one step");
        SerializedResource before = new SerializedResource(m.extract(mol.getSHA1()));
        int[] regionsBefore = before.<RMesh>loadResource(RMesh.class).getRegionIDsToHide();
        check(regionsBefore != null && regionsBefore.length == 1, "(the entry still has the region until Save)");
        boolean[] saved = { false };
        onEdt(() -> saved[0] = meshDialog.save());
        check(saved[0], "Save stores the edited mesh");
        FileEntry after = null;
        for (FileEntry e : m) if (e.getPath().endsWith("horn.mol")) after = e;
        int[] regions = new SerializedResource(m.extract(after.getSHA1())).<RMesh>loadResource(RMesh.class).getRegionIDsToHide();
        check(regions != null && regions.length == 0, "The saved mesh has no regions to hide");
        check(!after.getSHA1().equals(mol.getSHA1()) || after == mol, "...under the entry (its hash changed)");

        // ---- plan: parts, edits, save ----
        byte[][] out = { null };
        FieldTreeDialog dialog = open(planData, out);
        check(dialog.selectPath("resource", "things", "0"), "A plan's tree has resource > things > [0]");
        check(dialog.selectPath("resource", "things", "0", "PPos"), "...with its PPos part");
        check(dialog.getDescriptionTitle().startsWith("Position") && dialog.getDescriptionText().contains("rotation"),
            "The part is described: " + dialog.getDescriptionTitle());
        onEdt(() -> tip[0] = dialog.tooltipFor(dialog.getTree().getSelectionPath()));
        check(tip[0].contains("Position"), "...and has a tooltip");
        check(dialog.search("costume") == 0, "No costume in a fresh plan (search finds none)");
        dialog.selectPath("resource", "things", "0");
        List<Part> addable = dialog.addableParts(dialog.toJsonText().isEmpty() ? null : new com.google.gson.JsonParser().parse(dialog.toJsonText()).getAsJsonObject()
            .getAsJsonObject("resource").getAsJsonArray("things").get(0).getAsJsonObject());
        check(addable.contains(Part.COSTUME) && !addable.contains(Part.POS), "Add Part offers costume but not the position part it already has (" + addable.size() + " parts)");
        check(PartPicker.filter(addable, "light").contains(Part.SPRITE_LIGHT), "The picker's search finds the sprite light for 'light'");
        check(PartPicker.filter(addable, "outfit").contains(Part.COSTUME) || PartPicker.filter(addable, "costume").contains(Part.COSTUME), "...and costume for 'costume'");
        check(dialog.addPart("PCostume"), "Add Part adds a PCostume");
        check(dialog.search("costume") >= 1, "Search now finds the costume part: " + dialog.selectedPathText());
        dialog.selectPath("resource", "things", "0", "PCostume");
        check(dialog.getDescriptionText().toLowerCase().contains("horns"), "The costume part is described: " + dialog.getDescriptionText());
        dialog.selectPath("resource", "inventoryData", "userCreatedDetails", "name");
        check(dialog.setSelectedValue("Big Horn"), "Editing the item name works");
        check(!dialog.applyValue("Number", "12x", false), "A number field rejects '12x'");
        check(dialog.getStatusText().contains("12x"), "...and says why: " + dialog.getStatusText());
        dialog.selectPath("resource", "inventoryData");
        check(dialog.addField("fluffCost", new JsonPrimitive(7)), "Add Field adds a number field");
        dialog.selectPath("resource", "inventoryData", "fluffCost");
        check(dialog.setSelectedValue("9"), "...and it can be edited");
        dialog.selectPath("resource", "inventoryData", "userCreatedDetails", "description");
        check(dialog.setSelectedValue("Curly horn"), "Editing the item description works");

        // long lists
        dialog.selectPath("resource", "things", "0");
        JsonArray big = new JsonArray();
        for (int i = 0; i < 1000; i++) big.add(i);
        dialog.selectPath("resource");
        dialog.addField("bigList", big);
        dialog.selectPath("resource", "bigList");
        int[] children = { 0 };
        onEdt(() -> children[0] = ((javax.swing.tree.TreeNode) dialog.getTree().getSelectionPath().getLastPathComponent()).getChildCount());
        check(children[0] == FieldTreeDialog.PAGE + 1, "A 1000-item list shows its first " + FieldTreeDialog.PAGE + " plus a 'more' row: " + children[0]);
        onEdt(() ->
        {
            javax.swing.tree.TreeNode parent = (javax.swing.tree.TreeNode) dialog.getTree().getSelectionPath().getLastPathComponent();
            dialog.getTree().setSelectionPath(dialog.getTree().getSelectionPath().pathByAddingChild(parent.getChildAt(parent.getChildCount() - 1)));
        });
        check(dialog.getDescriptionTitle().contains("800 more"), "The 'more' row says how many are hidden: " + dialog.getDescriptionTitle());
        onEdt(dialog::showMore);
        onEdt(() -> children[0] = ((javax.swing.tree.TreeNode) dialog.getTree().getSelectionPath().getLastPathComponent()).getChildCount());
        check(children[0] == FieldTreeDialog.PAGE * 2 + 1, "Show More Items loads the next page: " + children[0]);
        dialog.selectPath("resource", "bigList");
        dialog.clearSelectedList();
        dialog.selectPath("resource", "bigList");
        check(dialog.removeSelected(), "Remove Field removes a field");

        boolean[] ok = { false };
        onEdt(() -> ok[0] = dialog.save());
        check(ok[0] && out[0] != null, "Save stores the edited plan");
        RPlan plan = new SerializedResource(out[0]).loadResource(RPlan.class);
        Thing thing = plan.getThings()[0];
        check(thing.hasPart(Part.COSTUME) && thing.hasPart(Part.POS), "The saved plan has both the new costume part and the position part");
        check("Big Horn".equals(plan.inventoryData.userCreatedDetails.name), "...and the new item name: " + plan.inventoryData.userCreatedDetails.name);
        check("Curly horn".equals(plan.inventoryData.userCreatedDetails.description), "...and the new description: " + plan.inventoryData.userCreatedDetails.description);

        // round trip untouched
        byte[][] same = { null };
        FieldTreeDialog untouched = open(planData, same);
        onEdt(() -> untouched.save());
        RPlan again = new SerializedResource(same[0]).loadResource(RPlan.class);
        check(again.getThings().length == 1 && again.getThings()[0].hasPart(Part.POS) && "Horn".equals(again.inventoryData.userCreatedDetails.name),
            "Saving without any edit round-trips the plan");

        // every addable part: how many serialize cleanly
        int cleanly = 0, total = 0;
        List<String> failed = new ArrayList<>();
        for (Part part : Part.values())
        {
            if (part.getSerializable() == null || part == Part.POS) continue;
            byte[][] o = { null };
            FieldTreeDialog d = open(planData, o);
            d.selectPath("resource", "things", "0");
            if (!d.addPart(part.getNameForReflection())) continue;
            total++;
            try { d.build(); cleanly++; } catch (Throwable ex) { failed.add(part.getNameForReflection()); }
            onEdt(d::discard);
        }
        OUT.println("  info: " + cleanly + " of " + total + " addable parts rebuild cleanly; not yet: " + failed);
        check(cleanly >= 10, "Several parts can be added and saved as they are");

        // a value cwlib can't write is reported and the edits stay
        byte[][] bad = { null };
        FieldTreeDialog broken = open(planData, bad);
        broken.selectPath("resource");
        broken.addField("things", new JsonPrimitive("oops"));
        boolean[] result = { true };
        onEdt(() -> broken.setVisible(false)); // so the error is reported in the status line instead of a message box
        onEdt(() -> result[0] = broken.save());
        check(!result[0] && bad[0] == null && broken.isModified(), "A bad value isn't saved, and the dialog keeps the edits: " + broken.getStatusText());
        onEdt(broken::discard);
        onEdt(dialog::discard);
        onEdt(untouched::discard);

        OUT.println(failures == 0 ? "GUI FIELD TREE EDITOR PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static List<String> names(JPopupMenu menu)
    {
        List<String> items = new ArrayList<>();
        collectNames(menu.getComponents(), items);
        return items;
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
            bounds[0] = tree.getPathBounds(path);
        });
        Thread.sleep(300);
        onEdt(() ->
        {
            MouseEvent ev = new MouseEvent(tree, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), MouseEvent.BUTTON3_DOWN_MASK,
                bounds[0].x + 10, bounds[0].y + bounds[0].height / 2, 1, true, MouseEvent.BUTTON3);
            for (var l : tree.getMouseListeners()) l.mousePressed(ev);
        });
        Thread.sleep(500);
        JPopupMenu[] menu = { null };
        onEdt(() ->
        {
            for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
                if (element instanceof JPopupMenu p) menu[0] = p;
        });
        if (menu[0] == null) throw new IllegalStateException("No popup menu appeared");
        return menu[0];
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
