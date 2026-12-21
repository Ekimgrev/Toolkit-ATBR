import configurations.Config;
import cwlib.enums.CompressionFlags;
import cwlib.enums.ResourceType;
import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.MeshGeometry;
import cwlib.resources.RGfxMaterial;
import cwlib.resources.RMesh;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.mesh.Bone;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import cwlib.util.Images;
import gr.zdimensions.jsquish.Squish.CompressionType;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import toolkit.functions.ViewModel;
import toolkit.molviewer.MolRenderer;
import toolkit.molviewer.MolViewerFrame;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/**
 * GUI test of the MOL Viewer, under xvfb, with a synthetic mesh (no game files): a UV sphere in
 * two primitives (one with a red/white checker texture, one whose material is missing), a
 * 3-bone skeleton, plus broken meshes.
 *   java -cp toolkit.jar tests/GuiModelViewer.java [screenshot-dir]
 * Covers: the standalone program (file argument, as a separate process too), texture lookup next
 * to the .mol, render modes/toggles, friendly errors, the Toolkit's right-click View Model
 * (only on meshes) and Tools > MOL Viewer....
 */
public class GuiModelViewer
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;
    static final long GMAT_GUID = 990100, MESH_GUID = 990101, TEX_GUID = 990102;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static RMesh sphere()
    {
        MeshGeometry geometry = new MeshGeometry();
        geometry.uvChannels = 1;
        int rings = 24, segments = 32;
        for (String material : new String[] { "top", "bottom" })
        {
            MeshGeometry.Group group = geometry.getGroup(material);
            boolean top = material.equals("top");
            int r0 = top ? 0 : rings / 2, r1 = top ? rings / 2 : rings;
            int base = group.vertices.size();
            for (int r = r0; r <= r1; ++r)
                for (int s = 0; s <= segments; ++s)
                {
                    double theta = Math.PI * r / rings, phi = 2 * Math.PI * s / segments;
                    MeshGeometry.Vertex v = new MeshGeometry.Vertex();
                    v.normal = new Vector3f((float) (Math.sin(theta) * Math.cos(phi)), (float) Math.cos(theta),
                        (float) (Math.sin(theta) * Math.sin(phi)));
                    v.position = new Vector3f(v.normal).mul(50.0f);
                    v.uvs[0] = new Vector2f(s / (float) segments * 4, r / (float) rings * 4);
                    group.vertices.add(v);
                }
            for (int r = 0; r < r1 - r0; ++r)
                for (int s = 0; s < segments; ++s)
                {
                    int a = base + r * (segments + 1) + s, b = a + segments + 1;
                    group.triangles.add(new int[] { a, b, a + 1 });
                    group.triangles.add(new int[] { a + 1, b, b + 1 });
                }
        }
        MeshBuilder.Options options = new MeshBuilder.Options();
        options.materialOverrides.put("top", new ResourceDescriptor(GMAT_GUID, ResourceType.GFX_MATERIAL));
        options.materialOverrides.put("bottom", new ResourceDescriptor(990199, ResourceType.GFX_MATERIAL));
        Bone root = new Bone("root"), spine = new Bone("spine"), head = new Bone("head");
        spine.parent = 0;
        head.parent = 1;
        spine.skinPoseMatrix.identity().translate(0, 30, 0);
        head.skinPoseMatrix.identity().translate(0, 70, 0);
        return new MeshBuilder(options).build(geometry, null, new Bone[] { root, spine, head });
    }

    static BufferedImage checker()
    {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++)
            for (int x = 0; x < 64; x++)
                image.setRGB(x, y, ((x / 8 + y / 8) & 1) == 0 ? 0xFFFF0000 : 0xFFFFFFFF);
        return image;
    }

    static int count(BufferedImage image, java.util.function.IntPredicate test)
    {
        int n = 0;
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++)
                if (test.test(image.getRGB(x, y) & 0xFFFFFF)) n++;
        return n;
    }

    static boolean red(int rgb) { return ((rgb >> 16) & 255) > 140 && ((rgb >> 8) & 255) < 70 && (rgb & 255) < 70; }

    static boolean orange(int rgb) { return ((rgb >> 16) & 255) > 220 && ((rgb >> 8) & 255) > 150 && ((rgb >> 8) & 255) < 235 && (rgb & 255) < 160; }

    static boolean blue(int rgb) { return rgb == 0x5ad2ff; }

    static int differing(BufferedImage a, BufferedImage b)
    {
        int n = 0;
        for (int y = 0; y < a.getHeight(); y++)
            for (int x = 0; x < a.getWidth(); x++)
                if (a.getRGB(x, y) != b.getRGB(x, y)) n++;
        return n;
    }

    public static void main(String[] args)
    {
        try { run(args); }
        catch (Throwable ex)
        {
            ex.printStackTrace(OUT);
            OUT.println("FAIL (exception)");
            System.exit(1);
        }
    }

    static void run(String[] args) throws Exception
    {
        File shots = args.length > 0 ? new File(args[0]) : null;
        if (shots != null) shots.mkdirs();
        Path work = Files.createTempDirectory("mol-viewer");
        Revision revision = new Revision(Revision.LBP1_FINAL_REVISION);

        RMesh mesh = sphere();
        byte[] mol = SerializedResource.compress(mesh.build(revision, CompressionFlags.USE_NO_COMPRESSION));
        byte[] tex = Images.toTEX(checker(), CompressionType.DXT1, false, true);
        RGfxMaterial gmat = RGfxMaterial.getDiffuseLayout(new Vector4f(1, 1, 0, 0),
            new ResourceDescriptor(SHA1.fromBuffer(tex), ResourceType.TEXTURE), false, false);
        gmat.shaders = new byte[16][];
        for (int i = 0; i < gmat.shaders.length; ++i) gmat.shaders[i] = new byte[0];
        byte[] gmatData = SerializedResource.compress(gmat, revision, CompressionFlags.USE_NO_COMPRESSION);

        // Standalone layout: the .mol with its material (named by GUID) and texture (found by hash) beside it.
        Path loose = Files.createDirectories(work.resolve("loose"));
        File molFile = loose.resolve("ball.mol").toFile();
        Files.write(molFile.toPath(), mol);
        Files.write(loose.resolve("g" + GMAT_GUID + ".gmat"), gmatData);
        Files.write(loose.resolve("checker.tex"), tex);
        // Same mesh alone, for --textures
        Path bare = Files.createDirectories(work.resolve("bare"));
        File bareMol = bare.resolve("ball.mol").toFile();
        Files.write(bareMol.toPath(), mol);
        File garbage = work.resolve("garbage.mol").toFile();
        Files.write(garbage.toPath(), "this is not a mesh at all".getBytes());
        File notMesh = work.resolve("texture.mol").toFile();
        Files.write(notMesh.toPath(), tex);
        File empty = work.resolve("empty.mol").toFile();
        Files.write(empty.toPath(), new byte[0]);

        Config.path = work.resolve("config.json");
        toolkit.Launcher.installLookAndFeel();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;

        // ------------------------------------------------ standalone, in-process
        MolViewerFrame[] f = { null };
        onEdt(() -> { f[0] = executables.MolViewer.open(molFile, List.of(), false); f[0].setSize(1000, 700); f[0].setVisible(true); });
        MolViewerFrame viewer = f[0];
        waitFor(() -> !viewer.isLoading() && viewer.getModel() != null, "the standalone viewer to load ball.mol");
        check(viewer.getModel().triangleCount == 1536 && viewer.getModel().parts.size() == 2,
            "Standalone viewer opened ball.mol: " + viewer.getModel().triangleCount + " tris, " +
            viewer.getModel().parts.size() + " primitives");
        check(viewer.getModel().getBoneCount() == 3, "...3 bones");
        check(viewer.getTitle().contains("ball.mol") && viewer.getTitle().contains("MOL Viewer") &&
              viewer.getTitle().contains(toolkit.Launcher.APP_TITLE), "Title: " + viewer.getTitle());
        check(viewer.getTexturesFound() == 1, "Texture found next to the .mol for 1 of 2 primitives (" + viewer.getTexturesFound() + ")");
        check(viewer.getRenderer().mode == MolRenderer.Mode.TEXTURED, "Switched to Textured when a texture was found");
        String stats = viewer.getStatsText();
        check(stats.contains("Vertices") && stats.contains("1,536") && stats.contains("Bones") && stats.contains("Materials"),
            "Side panel shows stats");
        check(UIManager.getLookAndFeel().getClass().getName().contains("darklaf"), "Same look and feel as the Toolkit: " +
              UIManager.getLookAndFeel().getName());

        BufferedImage[] img = new BufferedImage[6];
        onEdt(() ->
        {
            img[0] = viewer.renderImage(500, 400);
            viewer.setMode(MolRenderer.Mode.SOLID);
            img[1] = viewer.renderImage(500, 400);
            viewer.setMode(MolRenderer.Mode.WIREFRAME);
            img[2] = viewer.renderImage(500, 400);
            viewer.setMode(MolRenderer.Mode.SOLID);
            viewer.setShowBones(true);
            img[3] = viewer.renderImage(500, 400);
            viewer.setShowBones(false);
            viewer.setShowNormals(true);
            img[4] = viewer.renderImage(500, 400);
            viewer.setShowNormals(false);
        });
        int bg = img[1].getRGB(2, 2) & 0xFFFFFF;
        int covered = count(img[1], c -> Math.abs(((c >> 16) & 255) - ((bg >> 16) & 255)) > 30 || Math.abs((c & 255) - (bg & 255)) > 30);
        check(covered > 500 * 400 / 10, "Solid render isn't blank (" + covered + " model pixels)");
        check(count(img[0], GuiModelViewer::red) > 2000, "Textured render shows the red checker (" + count(img[0], GuiModelViewer::red) + ")");
        check(count(img[1], GuiModelViewer::red) < 50, "Solid render doesn't (" + count(img[1], GuiModelViewer::red) + ")");
        check(differing(img[1], img[2]) > 10000, "Wireframe differs from Solid");
        check(count(img[3], GuiModelViewer::orange) > count(img[1], GuiModelViewer::orange) + 20, "Bones draw joints/lines");
        check(count(img[4], GuiModelViewer::blue) > 200, "Normals draw (" + count(img[4], GuiModelViewer::blue) + ")");

        // Camera controls
        onEdt(() ->
        {
            float yaw = viewer.getRenderer().yaw, dist = viewer.getRenderer().distance;
            viewer.getRenderer().orbit(80, 0);
            viewer.getRenderer().zoom(3);
            check(viewer.getRenderer().yaw != yaw && viewer.getRenderer().distance > dist, "Orbit and zoom move the camera");
            viewer.resetView();
            check(Math.abs(viewer.getRenderer().yaw - yaw) < 1e-4 && Math.abs(viewer.getRenderer().distance - dist) < 1e-3,
                "Reset view frames the model again");
        });

        // Tooltips on every control
        List<AbstractButton> buttons = new ArrayList<>();
        onEdt(() -> buttons.addAll(find(viewer.getContentPane(), AbstractButton.class)));
        List<String> missing = new ArrayList<>();
        for (AbstractButton b : buttons) if (b.getText() != null && !b.getText().isEmpty() && (b.getToolTipText() == null || b.getToolTipText().isBlank())) missing.add(b.getText());
        check(buttons.size() >= 7 && missing.isEmpty(), buttons.size() + " toolbar controls, all with tooltips " + missing);

        if (shots != null)
        {
            onEdt(() -> viewer.setMode(MolRenderer.Mode.TEXTURED));
            shot(viewer, new File(shots, "model-viewer-synthetic.png"));
        }

        // Friendly errors
        for (File bad : new File[] { garbage, notMesh, empty, work.resolve("missing.mol").toFile() })
        {
            MolViewerFrame[] b = { null };
            onEdt(() -> { b[0] = executables.MolViewer.open(bad, List.of(), false); b[0].setVisible(true); });
            waitFor(() -> !b[0].isLoading() && b[0].getLastError() != null, "an error for " + bad.getName());
            String error = b[0].getLastError();
            check(b[0].getModel() == null && error.startsWith("Couldn't open") && !error.contains("at cwlib."),
                bad.getName() + ": " + error);
            onEdt(() -> b[0].renderImage(200, 150));
            onEdt(() -> b[0].dispose());
        }
        // Adding a bogus texture source is an error, not a crash
        onEdt(() -> check(!viewer.addTextureSource(garbage), "A .mol as texture source is refused: " + viewer.getLastError()));

        // --textures on a bare .mol: a .mod holding the material and texture
        Mod texMod = new Mod();
        texMod.add("gamedata/test/ball.gmat", gmatData, new GUID(GMAT_GUID));
        texMod.add("gamedata/test/checker.tex", tex, new GUID(TEX_GUID));
        File texModFile = work.resolve("textures.mod").toFile();
        texMod.save(texModFile);
        onEdt(() -> { f[0] = executables.MolViewer.open(bareMol, List.of(texModFile), false); f[0].setVisible(true); });
        MolViewerFrame second = f[0];
        waitFor(() -> !second.isLoading() && second.getModel() != null, "the bare .mol to load");
        check(second.getTexturesFound() == 1, "--textures <mod> resolves the texture (" + second.getTexturesFound() + ")");
        onEdt(second::dispose);

        // Drag-and-drop path (same handler the TransferHandler calls)
        onEdt(() -> { f[0] = new MolViewerFrame(null, false); f[0].setVisible(true); });
        MolViewerFrame dropped = f[0];
        onEdt(() -> check(dropped.handleFiles(List.of(loose.toFile(), molFile)), "Dropping a folder + .mol is accepted"));
        waitFor(() -> !dropped.isLoading() && dropped.getModel() != null, "the dropped .mol to load");
        check(dropped.getTexturesFound() == 1, "...and shows it textured");
        onEdt(dropped::dispose);

        // ------------------------------------------------ standalone, separate process with a file argument
        String javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(javaBin, "-cp", System.getProperty("java.class.path"),
            "executables.MolViewer", molFile.getAbsolutePath()).redirectErrorStream(true)
            .redirectOutput(work.resolve("standalone.log").toFile()).start();
        boolean exited = process.waitFor(6, java.util.concurrent.TimeUnit.SECONDS);
        String log = Files.readString(work.resolve("standalone.log"));
        check(!exited && !log.contains("Exception"), "java executables.MolViewer ball.mol starts and keeps running" +
              (exited ? " (exited " + process.exitValue() + ")" : "") + (log.contains("Exception") ? "\n" + log : ""));
        process.destroy();
        process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
        Process help = new ProcessBuilder(javaBin, "-cp", System.getProperty("java.class.path"), "executables.MolViewer", "--help")
            .redirectErrorStream(true).start();
        String usage = new String(help.getInputStream().readAllBytes());
        help.waitFor();
        check(usage.contains("Usage: MolViewer"), "--help prints usage");

        // ------------------------------------------------ inside the Toolkit
        Mod mod = new Mod();
        mod.add("gamedata/test/ball.mol", mol, new GUID(MESH_GUID));
        mod.add("gamedata/test/ball.gmat", gmatData, new GUID(GMAT_GUID));
        mod.add("gamedata/test/checker.tex", tex, new GUID(TEX_GUID));
        mod.add("gamedata/test/broken.mol", "nope nope nope".getBytes(), new GUID(990103));
        File modFile = work.resolve("viewer.mod").toFile();
        mod.save(modFile);

        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Mod[] db = { null };
        onEdt(() ->
        {
            db[0] = new Mod(modFile);
            tk.addTab(db[0]);
            tk.updateWorkspace();
        });

        JPopupMenu first = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/ball.mol"));
        JMenuItem item = menuItem(first, "View Model");
        check(item != null, "A mesh's right-click menu has View Model: " + names(first));
        check(item != null && item.getToolTipText() != null && item.getToolTipText().contains("MOL Viewer"),
            "...with a tooltip");
        if (shots != null) shot(tk, new File(shots, "view-model-menu.png"));
        onEdt(() -> first.setVisible(false));
        JPopupMenu texMenu = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/checker.tex"));
        check(menuItem(texMenu, "View Model") == null, "Not on a texture");
        onEdt(() -> texMenu.setVisible(false));

        int before = ViewModel.OPEN.size();
        JPopupMenu menu = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/ball.mol"));
        click(menu, "View Model");
        waitFor(() -> ViewModel.OPEN.size() == before + 1, "View Model to open a viewer");
        MolViewerFrame fromToolkit = ViewModel.OPEN.get(ViewModel.OPEN.size() - 1);
        waitFor(() -> fromToolkit.getModel() != null, "the viewer to show the mesh");
        check(fromToolkit.getTitle().contains("ball.mol") && fromToolkit.getTitle().contains("990101"),
            "Viewer from the Toolkit shows path and GUID: " + fromToolkit.getTitle());
        check(fromToolkit.getTexturesFound() == 1, "...textured from the loaded mod");
        BufferedImage[] tkImg = { null };
        onEdt(() -> tkImg[0] = fromToolkit.renderImage(400, 300));
        check(count(tkImg[0], GuiModelViewer::red) > 1000, "...and renders the checker");
        check(fromToolkit.getDefaultCloseOperation() == WindowConstants.DISPOSE_ON_CLOSE, "Closing it doesn't close the Toolkit");
        onEdt(fromToolkit::dispose);

        menu = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/broken.mol"));
        check(menuItem(menu, "View Model") != null, "A mesh Toolkit couldn't parse still offers View Model");
        click(menu, "View Model");
        waitFor(() -> ViewModel.OPEN.size() == before + 1, "View Model on broken.mol");
        MolViewerFrame broken = ViewModel.OPEN.get(ViewModel.OPEN.size() - 1);
        waitFor(() -> broken.getLastError() != null && !broken.getLastError().startsWith("Loading"), "an error for broken.mol");
        check(broken.getModel() == null && broken.getLastError().startsWith("Couldn't show broken.mol"),
            "...which explains the problem: " + broken.getLastError());
        onEdt(broken::dispose);

        JMenuItem[] tools = { null };
        onEdt(() -> tools[0] = findMenuItem(tk.getJMenuBar(), "MOL Viewer..."));
        check(tools[0] != null && tools[0].getToolTipText() != null, "Tools > MOL Viewer... exists, with a tooltip");
        int beforeTools = ViewModel.OPEN.size();
        if (tools[0] != null) onEdt(tools[0]::doClick);
        waitFor(() -> ViewModel.OPEN.size() == beforeTools + 1, "Tools > MOL Viewer... to open a window");
        MolViewerFrame emptyViewer = ViewModel.OPEN.get(ViewModel.OPEN.size() - 1);
        check(emptyViewer.isShowing() && emptyViewer.getModel() == null, "...an empty viewer");
        onEdt(emptyViewer::dispose);

        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static JMenuItem findMenuItem(MenuElement root, String text)
    {
        for (MenuElement element : root.getSubElements())
        {
            if (element instanceof JMenuItem m && text.equals(m.getText())) return m;
            JMenuItem found = findMenuItem(element, text);
            if (found != null) return found;
        }
        return null;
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
                        for (JPopupMenu p : find(r.getRootPane().getLayeredPane(), JPopupMenu.class)) if (p.isShowing()) menu[0] = p;
            if (menu[0] == null)
                for (Window w : Window.getWindows())
                    if (w.isShowing() && w instanceof RootPaneContainer r && w != tk)
                        for (JPopupMenu p : find(r.getRootPane(), JPopupMenu.class)) if (p.isShowing()) menu[0] = p;
        });
        if (menu[0] == null) throw new IllegalStateException("No popup menu showed");
        return menu[0];
    }

    static void click(JPopupMenu menu, String text) throws Exception
    {
        JMenuItem[] item = { null };
        onEdt(() -> item[0] = menuItem(menu, text));
        onEdt(() -> menu.setVisible(false));
        EventQueue.invokeLater(item[0]::doClick);
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(700);
        Rectangle[] r = { null };
        onEdt(() -> { window.toFront(); r[0] = window.getBounds(); });
        Thread.sleep(300);
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", file);
        OUT.println("  screenshot " + file);
    }

    static void waitFor(java.util.function.BooleanSupplier condition, String what) throws Exception
    {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end)
        {
            if (condition.getAsBoolean()) return;
            Thread.sleep(100);
        }
        throw new IllegalStateException("Timed out waiting for " + what);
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
