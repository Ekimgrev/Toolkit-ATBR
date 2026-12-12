package toolkit.molviewer;

import cwlib.types.data.GUID;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The MOL Viewer window. Used by the standalone {@code executables.MolViewer} program and
 * opened in-process by the Toolkit's right-click "View Model".
 */
public class MolViewerFrame extends JFrame
{
    public static final String TITLE = "MOL Viewer";

    private final MolRenderer renderer = new MolRenderer();
    private final ViewPanel view = new ViewPanel();
    private final JEditorPane stats = new JEditorPane("text/html", "");
    private final JLabel status = new JLabel(" ");
    private final JToggleButton solid = new JToggleButton("Solid");
    private final JToggleButton wireframe = new JToggleButton("Wireframe");
    private final JToggleButton textured = new JToggleButton("Textured");
    private final JCheckBox bones = new JCheckBox("Bones");
    private final JCheckBox normals = new JCheckBox("Normals");
    private final JCheckBox showStats = new JCheckBox("Stats", true);
    private final JCheckBox zUp = new JCheckBox("Z up");
    private final JScrollPane statsScroll;

    /** Base lookup (the Toolkit's databases when opened from it), then the user's additions. */
    private final TextureSource baseSource;
    private final TextureSource.Local userSource = new TextureSource.Local();
    private TextureSource.Local fileFolderSource;
    private MaterialTextures materials;
    private List<MaterialTextures.PartInfo> materialInfos = List.of();

    private MolModel model;
    private String modelPath;
    private GUID modelGuid;
    private String message = "Open a .mol with File > Open, or drop one here.";
    private String lastError;
    private volatile boolean loading;
    private final boolean standalone;

    public MolViewerFrame(TextureSource baseSource, boolean standalone)
    {
        super(TITLE + " - " + toolkit.Launcher.APP_TITLE);
        this.baseSource = baseSource;
        Image icon = toolkit.Launcher.getAppIcon();
        if (icon != null) this.setIconImage(icon);
        this.renderer.setBackground(UIManager.getColor("Panel.background"), UIManager.getColor("Tree.background"));
        this.standalone = standalone;
        this.setName("molViewer");
        this.setDefaultCloseOperation(standalone ? JFrame.EXIT_ON_CLOSE : JFrame.DISPOSE_ON_CLOSE);
        this.setJMenuBar(this.createMenus());

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        ButtonGroup modes = new ButtonGroup();
        this.setupMode(this.solid, MolRenderer.Mode.SOLID, "Shaded surfaces with a flat colour per primitive", modes, toolbar);
        this.setupMode(this.wireframe, MolRenderer.Mode.WIREFRAME, "Every triangle edge, see-through", modes, toolbar);
        this.setupMode(this.textured, MolRenderer.Mode.TEXTURED,
            "Each primitive's diffuse texture from its material (needs the textures: the Toolkit's loaded data, " +
            "or File > Add Textures...). Primitives whose texture isn't found keep their flat colour", modes, toolbar);
        this.solid.setSelected(true);
        toolbar.addSeparator();
        this.bones.setName("showBones");
        this.bones.setToolTipText("Draw the skeleton: joints (root in red) and lines to each parent, in bind pose");
        this.bones.addActionListener(e -> { this.renderer.showBones = this.bones.isSelected(); this.view.repaint(); });
        toolbar.add(this.bones);
        this.normals.setName("showNormals");
        this.normals.setToolTipText("Draw a short blue line along each vertex normal");
        this.normals.addActionListener(e -> { this.renderer.showNormals = this.normals.isSelected(); this.view.repaint(); });
        toolbar.add(this.normals);
        this.zUp.setName("zUp");
        this.zUp.setToolTipText("Treat Z as up (costumes and characters are authored Z-up; it's picked " +
                                "automatically for meshes with a full skeleton)");
        this.zUp.addActionListener(e -> { this.renderer.setZUp(this.zUp.isSelected()); this.view.repaint(); });
        toolbar.add(this.zUp);
        this.showStats.setName("showStats");
        this.showStats.setToolTipText("Show or hide the model details panel");
        toolbar.add(this.showStats);
        toolbar.addSeparator();
        JButton reset = new JButton("Reset view");
        reset.setName("resetView");
        reset.setToolTipText("Frame the whole model again (or double-click the view)");
        reset.addActionListener(e -> this.resetView());
        toolbar.add(reset);
        toolbar.add(Box.createHorizontalStrut(12));
        JLabel help = new JLabel("Left-drag: orbit   Right/middle-drag: pan   Wheel: zoom");
        help.setForeground(Color.GRAY);
        toolbar.add(help);

        this.stats.setEditable(false);
        this.stats.setName("modelStats");
        this.stats.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        this.statsScroll = new JScrollPane(this.stats);
        this.statsScroll.setPreferredSize(new Dimension(280, 400));
        this.showStats.addActionListener(e ->
        {
            this.statsScroll.setVisible(this.showStats.isSelected());
            this.getContentPane().revalidate();
        });

        this.view.setName("modelView");
        this.view.setToolTipText(null);
        this.status.setName("viewerStatus");
        this.status.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));

        JPanel content = new JPanel(new BorderLayout());
        JLabel experimental = new JLabel("\u26A0 Note: In-game shaders aren't included in this preview, so lighting and materials may look different in LBP.");
        experimental.setName("experimentalWarning");
        experimental.setOpaque(true);
        experimental.setBackground(new Color(255, 236, 179));
        experimental.setForeground(new Color(102, 60, 0));
        experimental.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        experimental.setToolTipText("The viewer approximates LBP materials (one texture per part, no in-game shaders or tints). Always check on PS4.");
        JPanel top = new JPanel(new BorderLayout());
        top.add(toolbar, BorderLayout.NORTH);
        top.add(experimental, BorderLayout.SOUTH);
        content.add(top, BorderLayout.NORTH);
        content.add(this.view, BorderLayout.CENTER);
        content.add(this.statsScroll, BorderLayout.EAST);
        content.add(this.status, BorderLayout.SOUTH);
        this.setContentPane(content);
        this.installDropTarget(content);
        this.installDropTarget(this.view);
        this.installDropTarget(this.stats);
        this.refreshMaterials();
        this.updateStats();
        this.setSize(1100, 720);
        this.setLocationByPlatform(true);
    }

    private void setupMode(JToggleButton button, MolRenderer.Mode mode, String tooltip, ButtonGroup group, JToolBar bar)
    {
        button.setName("mode" + mode.name().charAt(0) + mode.name().substring(1).toLowerCase(Locale.ROOT));
        button.setToolTipText(tooltip);
        button.addActionListener(e -> this.setMode(mode));
        group.add(button);
        bar.add(button);
    }

    private JMenuBar createMenus()
    {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("File");
        JMenuItem open = new JMenuItem("Open...");
        open.setName("openMol");
        open.setToolTipText("Open a mesh (.mol) from disk");
        open.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));
        open.addActionListener(e -> this.chooseModel());
        file.add(open);
        JMenuItem folder = new JMenuItem("Add Textures Folder...");
        folder.setToolTipText("Look for materials/textures in a folder (and its subfolders): files named by " +
                              "SHA1 or g<GUID>, or any .tex/.gmat, matched by hash");
        folder.addActionListener(e -> this.chooseTextures(true));
        file.add(folder);
        JMenuItem database = new JMenuItem("Add Textures Database...");
        database.setToolTipText("Look for materials/textures in a FileDB (.map), archive (.farc) or mod (.mod)");
        database.addActionListener(e -> this.chooseTextures(false));
        file.add(database);
        file.addSeparator();
        JMenuItem close = new JMenuItem(this.standalone ? "Exit" : "Close");
        close.addActionListener(e -> this.dispatchEvent(new WindowEvent(this, WindowEvent.WINDOW_CLOSING)));
        file.add(close);
        bar.add(file);

        JMenu viewMenu = new JMenu("View");
        JMenuItem reset = new JMenuItem("Reset View");
        reset.setToolTipText("Frame the whole model again");
        reset.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_R, 0));
        reset.addActionListener(e -> this.resetView());
        viewMenu.add(reset);
        bar.add(viewMenu);
        return bar;
    }

    // ---------------------------------------------------------------- loading

    private void chooseModel()
    {
        JFileChooser chooser = new JFileChooser(this.modelPath == null ? null : new File(this.modelPath).getParentFile());
        chooser.setFileFilter(new FileNameExtensionFilter("LBP meshes (*.mol)", "mol"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
            this.openFile(chooser.getSelectedFile());
    }

    private void chooseTextures(boolean folder)
    {
        JFileChooser chooser = new JFileChooser();
        if (folder) chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        else chooser.setFileFilter(new FileNameExtensionFilter("FileDB, FARC or mod (*.map, *.farc, *.mod, *.bin)", "map", "farc", "mod", "bin"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
            this.addTextureSource(chooser.getSelectedFile());
    }

    /** Adds a folder/.map/.farc/.mod to look textures up in, and re-resolves the open model. */
    public boolean addTextureSource(File file)
    {
        try
        {
            this.userSource.add(file);
        }
        catch (IllegalArgumentException ex)
        {
            this.showError(ex.getMessage());
            return false;
        }
        this.refreshMaterials();
        this.applyTextures();
        this.setStatus("Looking for textures in " + file.getName() + " too.");
        if (this.model != null && this.materials.found > 0 && this.renderer.mode == MolRenderer.Mode.SOLID)
            this.setMode(MolRenderer.Mode.TEXTURED);
        return true;
    }

    private void refreshMaterials()
    {
        this.materials = new MaterialTextures(TextureSource.chain(this.baseSource, this.userSource, this.fileFolderSource));
    }

    /** Opens a .mol from disk on a background thread. */
    public void openFile(File file)
    {
        if (file == null) return;
        this.loading = true;
        this.message = "Loading " + file.getName() + "...";
        this.view.repaint();
        new SwingWorker<MolModel, Void>()
        {
            String error;
            TextureSource.Local folder;
            MaterialTextures.Texture[] textures;
            List<MaterialTextures.PartInfo> workerInfos = List.of();

            @Override
            protected MolModel doInBackground()
            {
                try
                {
                    byte[] data = Files.readAllBytes(file.toPath());
                    MolModel model = MolModel.fromBytes(file.getName(), data);
                    // Textures saved next to the .mol (eg. an extracted folder) are found automatically.
                    folder = new TextureSource.Local();
                    try { if (file.getAbsoluteFile().getParentFile() != null) folder.add(file.getAbsoluteFile().getParentFile(), false); }
                    catch (Exception ignored) { folder = null; }
                    MaterialTextures resolver = new MaterialTextures(TextureSource.chain(baseSource, userSource, folder));
                    textures = resolver.resolve(model);
                    workerInfos = List.copyOf(resolver.getPartInfos());
                    return model;
                }
                catch (MolModel.BadMeshException ex) { error = "Couldn't open " + file.getName() + ": " + ex.getMessage(); }
                catch (OutOfMemoryError ex) { error = "Couldn't open " + file.getName() + ": not enough memory."; }
                catch (Exception ex) { error = "Couldn't open " + file.getName() + ": " + MolModel.describe(ex); }
                return null;
            }

            @Override
            protected void done()
            {
                loading = false;
                MolModel model = null;
                try { model = this.get(); }
                catch (Exception ignored) { }
                if (model == null) { showError(error); return; }
                fileFolderSource = folder;
                refreshMaterials();
                materialInfos = this.workerInfos;
                show(model, file.getAbsolutePath(), null, textures);
            }
        }.execute();
    }

    public boolean isLoading() { return this.loading; }

    /** Shows an already-parsed model (from the Toolkit). Call on the EDT. */
    public void showModel(MolModel model, String path, GUID guid)
    {
        MaterialTextures.Texture[] textures = this.materials.resolve(model);
        this.materialInfos = List.copyOf(this.materials.getPartInfos());
        this.show(model, path, guid, textures);
    }

    private void show(MolModel model, String path, GUID guid, MaterialTextures.Texture[] textures)
    {
        this.loading = false;
        this.model = model;
        this.modelPath = path;
        this.modelGuid = guid;
        this.lastError = null;
        this.message = null;
        this.renderer.zUp = MolRenderer.guessZUp(model);
        this.zUp.setSelected(this.renderer.zUp);
        this.renderer.setModel(model, textures);
        int found = 0;
        for (MaterialTextures.Texture t : textures) if (t != null) found++;
        this.materials.found = found;
        this.materials.notFound = textures.length - found;
        if (found > 0 && this.renderer.mode == MolRenderer.Mode.SOLID) this.setMode(MolRenderer.Mode.TEXTURED);
        else if (found == 0 && this.renderer.mode == MolRenderer.Mode.TEXTURED) this.setMode(MolRenderer.Mode.SOLID);
        String name = path == null ? model.name : new File(path.replace('\\', '/')).getName();
        this.setTitle(TITLE + " - " + name + (guid != null ? " [" + guid + "]" : "") + " - " + toolkit.Launcher.APP_TITLE);
        this.setStatus(String.format("%,d vertices, %,d triangles, %d primitive(s)%s", model.vertexCount,
            model.triangleCount, model.parts.size(), model.warnings.isEmpty() ? "" : "  (" + model.warnings.get(0) + ")"));
        this.updateStats();
        this.view.repaint();
    }

    private void applyTextures()
    {
        if (this.model == null) return;
        MaterialTextures.Texture[] textures = this.materials.resolve(this.model);
        this.materialInfos = List.copyOf(this.materials.getPartInfos());
        this.renderer.setModelKeepingView(this.model, textures);
        this.updateStats();
        this.view.repaint();
    }

    /** Shows a note in the empty view (eg. "Loading..."), not an error. */
    public void showMessage(String text)
    {
        this.message = text;
        this.loading = this.model == null;
        this.setStatus(text);
        this.view.repaint();
    }

    public void showError(String error)
    {
        this.loading = false;
        this.lastError = error;
        if (this.model == null) this.message = error;
        this.setStatus(error);
        this.view.repaint();
        Toolkit.getDefaultToolkit().beep();
    }

    private void setStatus(String text)
    {
        this.status.setText(text == null || text.isEmpty() ? " " : text);
        this.status.setToolTipText(text);
    }

    // ---------------------------------------------------------------- view state

    public void setMode(MolRenderer.Mode mode)
    {
        this.renderer.mode = mode;
        (mode == MolRenderer.Mode.WIREFRAME ? this.wireframe : mode == MolRenderer.Mode.TEXTURED ? this.textured : this.solid).setSelected(true);
        if (mode == MolRenderer.Mode.TEXTURED && this.model != null && this.materials.found == 0)
            this.setStatus("No textures found for this model; showing flat colours. Add a textures folder or " +
                           "database from the File menu.");
        this.view.repaint();
    }

    public void setShowBones(boolean show) { this.bones.setSelected(show); this.renderer.showBones = show; this.view.repaint(); }

    public void setShowNormals(boolean show) { this.normals.setSelected(show); this.renderer.showNormals = show; this.view.repaint(); }

    public void resetView()
    {
        this.renderer.resetView();
        this.view.repaint();
    }

    public MolRenderer getRenderer() { return this.renderer; }

    public MolModel getModel() { return this.model; }

    public String getLastError() { return this.lastError; }

    public String getStatsText() { return this.stats.getText(); }

    public int getTexturesFound() { return this.materials.found; }

    /** Renders the current view off-screen (used by tests/screenshots). */
    public BufferedImage renderImage(int width, int height)
    {
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        synchronized (this.renderer)
        {
            BufferedImage frame = this.renderer.render(width, height);
            Graphics2D g = copy.createGraphics();
            g.drawImage(frame, 0, 0, null);
            g.dispose();
        }
        return copy;
    }

    private void updateStats()
    {
        StringBuilder html = new StringBuilder("<html><body style='font-family:sans-serif;font-size:10px'>");
        if (this.model == null)
        {
            html.append("<b>No model open</b><br><br>File &gt; Open..., drop a .mol on this window, or pass a path ")
                .append("on the command line.<br><br>Drop a folder, .map, .farc or .mod to look up textures.");
        }
        else
        {
            MolModel m = this.model;
            html.append("<b>").append(esc(this.modelPath == null ? m.name : this.modelPath)).append("</b><br>");
            if (this.modelGuid != null) html.append("GUID: ").append(this.modelGuid).append("<br>");
            html.append("<br><table cellspacing=0 cellpadding=1>");
            row(html, "Vertices", String.format("%,d", m.vertexCount));
            row(html, "Triangles", String.format("%,d", m.triangleCount));
            row(html, "Primitives", String.valueOf(m.parts.size()));
            row(html, "Materials", String.valueOf(m.getMaterialCount()));
            row(html, "Bones", String.valueOf(m.getBoneCount()));
            row(html, "UV channels", String.valueOf(m.uvs.length));
            row(html, "Morphs", String.valueOf(Math.max(0, m.mesh.getMorphCount())));
            row(html, "Textured", this.materials.found + " of " + m.parts.size() + " primitive(s)");
            html.append("</table><br><b>Primitives</b><br>");
            int limit = Math.min(m.parts.size(), 64);
            for (int i = 0; i < limit; ++i)
            {
                MolModel.Part part = m.parts.get(i);
                html.append(String.format("<font color='#%06x'>&#9632;</font> %d: %,d tris, %s%s<br>",
                    this.renderer.getPartColor(i), part.index, part.triangles.length / 3,
                    part.material == null ? "no material" : esc(part.material.toString()),
                    this.renderer.hasTexture(i) ? " (textured)" : ""));
            }
            if (m.parts.size() > limit) html.append("... ").append(m.parts.size() - limit).append(" more<br>");
            List<MaterialTextures.PartInfo> infos = this.materialInfos;
            java.util.LinkedHashSet<String> unresolved = new java.util.LinkedHashSet<>();
            for (MaterialTextures.PartInfo info : infos)
            {
                if (info == null) continue;
                switch (info.status)
                {
                    case NO_MATERIAL: unresolved.add("a primitive has no material"); break;
                    case MATERIAL_MISSING: unresolved.add("material " + info.material + " not found in any source"); break;
                    case NO_TEXTURE_IN_MATERIAL: unresolved.add("material " + info.material + " has no texture"); break;
                    case TEXTURE_MISSING: unresolved.add("material " + info.material + ": its texture(s) not found in any source"); break;
                    default: break;
                }
            }
            if (!unresolved.isEmpty())
            {
                html.append("<br><b>Unresolved</b><br>");
                for (String u : unresolved) html.append(esc(u)).append("<br>");
                html.append("Add the folder, .map, .farc or .mod that holds them.<br>");
            }
            if (!m.warnings.isEmpty())
            {
                html.append("<br><b>Notes</b><br>");
                for (String warning : m.warnings) html.append(esc(warning)).append("<br>");
            }
        }
        html.append("<br><b>Texture lookup</b><br>")
            .append(esc(TextureSource.chain(this.baseSource, this.userSource, this.fileFolderSource).describe()));
        html.append("</body></html>");
        this.stats.setText(html.toString());
        this.stats.setCaretPosition(0);
    }

    private static void row(StringBuilder html, String key, String value)
    {
        html.append("<tr><td>").append(key).append(":&nbsp;</td><td>").append(value).append("</td></tr>");
    }

    private static String esc(String text)
    {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ---------------------------------------------------------------- drag and drop

    private void installDropTarget(JComponent component)
    {
        component.setTransferHandler(new TransferHandler()
        {
            @Override
            public boolean canImport(TransferSupport support)
            {
                return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override
            @SuppressWarnings("unchecked")
            public boolean importData(TransferSupport support)
            {
                if (!this.canImport(support)) return false;
                try
                {
                    List<File> files = (List<File>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    return handleFiles(files);
                }
                catch (Exception ex) { return false; }
            }
        });
    }

    /** Drop handling: texture sources first, then the (last) .mol. */
    public boolean handleFiles(List<File> files)
    {
        File mol = null;
        boolean any = false;
        List<File> others = new ArrayList<>();
        for (File file : files)
        {
            if (file.getName().toLowerCase(Locale.ROOT).endsWith(".mol")) mol = file;
            else others.add(file);
        }
        for (File file : others) any |= this.addTextureSource(file);
        if (mol != null) { this.openFile(mol); any = true; }
        return any;
    }

    // ---------------------------------------------------------------- view

    private class ViewPanel extends JComponent
    {
        private Point last;
        private int button;

        ViewPanel()
        {
            this.setPreferredSize(new Dimension(800, 600));
            this.setFocusable(true);
            MouseAdapter mouse = new MouseAdapter()
            {
                @Override
                public void mousePressed(MouseEvent e)
                {
                    last = e.getPoint();
                    button = SwingUtilities.isLeftMouseButton(e) && !e.isShiftDown() ? 1 : 2;
                    requestFocusInWindow();
                }

                @Override
                public void mouseDragged(MouseEvent e)
                {
                    if (last == null) return;
                    int dx = e.getX() - last.x, dy = e.getY() - last.y;
                    last = e.getPoint();
                    if (button == 1) renderer.orbit(dx, dy);
                    else renderer.pan(dx, dy, getHeight());
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) { last = null; }

                @Override
                public void mouseClicked(MouseEvent e)
                {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) resetView();
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e)
                {
                    renderer.zoom(e.getPreciseWheelRotation());
                    repaint();
                }
            };
            this.addMouseListener(mouse);
            this.addMouseMotionListener(mouse);
            this.addMouseWheelListener(mouse);
        }

        @Override
        protected void paintComponent(Graphics graphics)
        {
            synchronized (renderer)
            {
                BufferedImage frame = renderer.render(this.getWidth(), this.getHeight());
                graphics.drawImage(frame, 0, 0, null);
            }
            String text = loading ? message : (model == null ? message : null);
            if (text != null)
            {
                Graphics2D g = (Graphics2D) graphics;
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(this.getFont() == null ? new Font(Font.SANS_SERIF, Font.PLAIN, 14) : this.getFont().deriveFont(14f));
                g.setColor(lastError != null && model == null ? new Color(0xff8a80) : new Color(0xd0d0d0));
                drawWrapped(g, text, 24, this.getHeight() / 2 - 20, this.getWidth() - 48);
            }
        }

        private void drawWrapped(Graphics2D g, String text, int x, int y, int width)
        {
            FontMetrics metrics = g.getFontMetrics();
            StringBuilder line = new StringBuilder();
            for (String word : text.split(" "))
            {
                if (line.length() > 0 && metrics.stringWidth(line + " " + word) > width)
                {
                    g.drawString(line.toString(), x, y);
                    y += metrics.getHeight();
                    line.setLength(0);
                }
                if (line.length() > 0) line.append(' ');
                line.append(word);
            }
            g.drawString(line.toString(), x, y);
        }
    }
}
