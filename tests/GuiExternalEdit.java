import configurations.Config;
import configurations.ReadOnlyFiles;
import cwlib.enums.CellGcmEnumForGtf;
import cwlib.io.imports.TextureEncoder;
import cwlib.resources.RTexture;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import cwlib.util.FileProtection;
import cwlib.util.Images;
import gr.zdimensions.jsquish.Squish.CompressionType;
import toolkit.functions.ExternalEdit;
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
 * GUI test of right-click a texture > Edit in External Editor, under xvfb, with synthetic textures (no game
 * files): a PS4 GTF (DXT5, flags 0x3) and a .tex (DXT1 with mips) in a mod.
 *   java -cp toolkit.jar tests/GuiExternalEdit.java [screenshot-dir]
 */
public class GuiExternalEdit
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static BufferedImage solid(int w, int h, int argb)
    {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) image.setRGB(x, y, argb);
        return image;
    }

    static int centre(byte[] texture)
    {
        BufferedImage image = new RTexture(texture).getImage();
        return image.getRGB(image.getWidth() / 2, image.getHeight() / 2);
    }

    static boolean near(int argb, int r, int g, int b)
    {
        return Math.abs(((argb >> 16) & 0xFF) - r) < 24 && Math.abs(((argb >> 8) & 0xFF) - g) < 24 && Math.abs((argb & 0xFF) - b) < 24;
    }

    public static void main(String[] args) throws Exception
    {
        File shots = args.length > 0 ? new File(args[0]) : null;
        if (shots != null) shots.mkdirs();
        Path work = Files.createTempDirectory("external-edit");

        // Two mods: one to edit in, one to close.
        BufferedImage red = solid(64, 64, 0xFFFF0000);
        BufferedImage translucent = solid(64, 64, 0x80FF0000);
        Mod mod = new Mod();
        mod.add("gamedata/test/sticker.tex", TextureEncoder.encode(translucent, 0x3, 1024).data(), new GUID(990001));
        mod.add("gamedata/test/plain.tex", Images.toTEX(red, CompressionType.DXT1, false, true), new GUID(990002));
        mod.add("gamedata/test/notes.bin", "not a texture".getBytes(), new GUID(990003));
        File modFile = work.resolve("edit.mod").toFile();
        mod.save(modFile);
        Mod mod2 = new Mod();
        mod2.add("gamedata/test/other.tex", Images.toTEX(red, CompressionType.DXT1, false, true), new GUID(990004));
        File modFile2 = work.resolve("close.mod").toFile();
        mod2.save(modFile2);

        Config.path = work.resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        ExternalEdit.directory = work.resolve("external-edit").toFile();
        ExternalEdit.pollMs = 50;
        ExternalEdit.debounceMs = 300;
        List<String> status = Collections.synchronizedList(new ArrayList<>());
        ExternalEdit.listeners.add(status::add);
        List<File> opened = Collections.synchronizedList(new ArrayList<>());
        ExternalEdit.opener = opened::add;
        FileProtection.notify = m -> status.add("BLOCKED: " + m);

        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Mod[] db = { null };
        onEdt(() ->
        {
            db[0] = new Mod(modFile);
            tk.addTab(db[0]);
            tk.updateWorkspace();
        });

        // The menu item shows for textures only.
        JPopupMenu first = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/sticker.tex"));
        JMenuItem item = menuItem(first, "Edit in External Editor");
        check(item != null, "A texture's right-click menu has Edit in External Editor: " + names(first));
        check(item != null && item.getToolTipText() != null && item.getToolTipText().contains("re-imports"),
            "...with a tooltip: " + (item == null ? null : item.getToolTipText()));
        if (item != null)
        {
            List<String> order = names(first);
            check(order.indexOf("Edit in External Editor") > order.indexOf("Export...") &&
                  order.indexOf("Edit in External Editor") < order.indexOf("Replace..."),
                "...between Export... and Replace...");
        }
        if (shots != null) shot(tk, new File(shots, "external-edit-menu.png"));
        onEdt(() -> first.setVisible(false));
        JPopupMenu other = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/notes.bin"));
        check(menuItem(other, "Edit in External Editor") == null, "Not on a non-texture (notes.bin)");
        onEdt(() -> other.setVisible(false));

        // Start editing the GTF sticker.
        FileEntry sticker = node(db[0], "gamedata/test/sticker.tex").getEntry();
        var oldSha = sticker.getSHA1();
        JPopupMenu menu = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/sticker.tex"));
        click(menu, "Edit in External Editor");
        waitFor(() -> opened.size() == 1, "the editor to be opened");
        File png = opened.get(0);
        check(png.getName().equals("sticker.png") && png.getParentFile().equals(ExternalEdit.directory()), "Exported to " + png);
        BufferedImage exported = ImageIO.read(png);
        check(exported != null && exported.getWidth() == 64 && exported.getHeight() == 64, "...as a 64x64 PNG");
        check(ExternalEdit.sessions().size() == 1, "Watching one file");
        Thread.sleep(1000);
        check(sticker.getSHA1().equals(oldSha) && ExternalEdit.sessions().get(0).imports() == 0,
            "Nothing re-imported until the file is saved");

        // Editor save #1: write a temp file and rename it over the PNG (how many editors save).
        Path tmp = png.toPath().resolveSibling("sticker.png.tmp");
        ImageIO.write(solid(64, 64, 0xFF0000FF), "png", tmp.toFile());
        Files.move(tmp, png.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        waitFor(() -> ExternalEdit.sessions().get(0).imports() == 1, "the temp+rename save to re-import");
        byte[] now = ResourceSystem.extract(sticker);
        SerializedResource res = new SerializedResource(now);
        var info = res.getTextureInfo();
        check(!sticker.getSHA1().equals(oldSha), "Temp+rename save: the entry's data changed");
        check(near(centre(now), 0, 0, 255), "...and it's blue now: " + Integer.toHexString(centre(now)));
        check(info != null && info.getFormat() == CellGcmEnumForGtf.DXT5 && info.getFlags() == 0x3,
            "...still a GTF DXT5 with flags 0x3 (format/flags kept): " + (info == null ? null : info.getFormat() + " flags " + info.getFlags()));
        check(db[0].getHasChanges(), "...and the mod is marked as changed");
        check(status.stream().anyMatch(s -> s.startsWith("Re-imported sticker.tex")), "...with a status line: " + status);

        // Editor save #2: overwrite in place.
        ImageIO.write(solid(64, 64, 0xFF00FF00), "png", png);
        waitFor(() -> ExternalEdit.sessions().get(0).imports() == 2, "the in-place save to re-import");
        check(near(centre(ResourceSystem.extract(sticker)), 0, 255, 0), "In-place save: green");

        // Touching the file without changing it is ignored.
        Files.setLastModifiedTime(png.toPath(), java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        Thread.sleep(1500);
        check(ExternalEdit.sessions().get(0).imports() == 2, "Same pixels saved again: not re-imported");

        // A save that isn't an image doesn't import or break the watch.
        Files.write(png.toPath(), "garbage".getBytes());
        Thread.sleep(1500);
        check(ExternalEdit.sessions().get(0).imports() == 2 && status.stream().anyMatch(s -> s.contains("can't read")),
            "A non-image save is reported and skipped");
        ImageIO.write(solid(64, 64, 0xFFFFFF00), "png", png);
        waitFor(() -> ExternalEdit.sessions().get(0).imports() == 3, "a good save after a bad one");
        check(true, "...and the next good save still imports");

        // The .tex (DDS) path keeps DXT1 + mips.
        FileEntry plain = node(db[0], "gamedata/test/plain.tex").getEntry();
        ExternalEdit.Session plainSession = ExternalEdit.start(plain);
        ImageIO.write(solid(64, 64, 0xFF00FF00), "png", plainSession.file());
        waitFor(() -> plainSession.imports() == 1, "the .tex to re-import");
        RTexture plainTexture = new RTexture(ResourceSystem.extract(plain));
        byte[] dds = plainTexture.getData();
        check(near(plainTexture.getImage().getRGB(32, 32), 0, 255, 0), ".tex edit applied");
        check(dds[84] == 'D' && dds[85] == 'X' && dds[86] == 'T' && dds[87] == '1' && (dds[28] & 0xFF) > 1,
            ".tex keeps DXT1 with mipmaps (mips " + (dds[28] & 0xFF) + ")");

        // Read-only mod: the edit lands in memory, the save to disk is blocked, and the status says so.
        ReadOnlyFiles.setReadOnly(modFile, true);
        FileProtection.notify = m -> status.add("BLOCKED: " + m); // setReadOnly reinstalls the dialog version
        status.clear();
        long before = modFile.length();
        byte[] beforeBytes = Files.readAllBytes(modFile.toPath());
        ImageIO.write(solid(64, 64, 0xFFFF00FF), "png", plainSession.file());
        waitFor(() -> plainSession.imports() == 2, "the read-only edit to import");
        check(status.stream().anyMatch(s -> s.contains("read-only")), "Read-only file: status mentions it: " + status);
        db[0].save(modFile);
        check(Arrays.equals(beforeBytes, Files.readAllBytes(modFile.toPath())) && status.stream().anyMatch(s -> s.startsWith("BLOCKED")),
            "...and Save to the read-only file is still blocked (file untouched)");
        ReadOnlyFiles.setReadOnly(modFile, false);

        // Tools > Stop External Edits.
        JMenuItem stop = toolsItem(tk, "Stop External Edits");
        check(stop != null && stop.getToolTipText() != null, "Tools > Stop External Edits exists with a tooltip");
        onEdt(stop::doClick);
        check(ExternalEdit.sessions().isEmpty() && !png.exists(), "Stopping ends the watch and removes the temp PNG");
        int imports = 3;
        status.clear();
        Thread.sleep(300);
        ImageIO.write(solid(64, 64, 0xFFFFFFFF), "png", png);
        Thread.sleep(1500);
        check(!near(centre(ResourceSystem.extract(sticker)), 255, 255, 255) && imports == 3, "A save after stopping isn't imported");
        check(toolsItem(tk, "External Editor...") == null, "Tools > External Editor... moved to File > Settings (see GuiSettings)");

        // Closing a database's tab stops its edits.
        Mod[] closing = { null };
        onEdt(() ->
        {
            closing[0] = new Mod(modFile2);
            tk.addTab(closing[0]);
            tk.updateWorkspace();
        });
        menu = rightClick(tk, closing[0].getTree(), node(closing[0], "gamedata/test/other.tex"));
        opened.clear();
        click(menu, "Edit in External Editor");
        waitFor(() -> opened.size() == 1, "second editor open");
        check(ExternalEdit.sessions().size() == 1, "Second mod: watching");
        onEdt(toolkit.functions.FileCallbacks::closeTab);
        check(ExternalEdit.sessions().isEmpty(), "Closing the mod's tab stops its external edit");

        OUT.println(failures == 0 ? "GUI EXTERNAL EDIT PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static JMenuItem toolsItem(Toolkit tk, String text)
    {
        for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
        {
            JMenu m = tk.getJMenuBar().getMenu(i);
            if (m != null && "Tools".equals(m.getText()))
                for (Component c : m.getMenuComponents()) if (c instanceof JMenuItem mi && text.equals(mi.getText())) return mi;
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
        Thread.sleep(500);
        Rectangle[] r = { null };
        onEdt(() -> r[0] = window.getBounds());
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
