package toolkit.functions;

import configurations.Config;
import configurations.ReadOnlyFiles;
import cwlib.enums.ResourceType;
import cwlib.io.imports.TextureEncoder;
import cwlib.resources.RTexture;
import cwlib.singleton.ResourceSystem;
import cwlib.enums.CellGcmEnumForGtf;
import cwlib.structs.texture.CellGcmTexture;
import cwlib.types.SerializedResource;
import cwlib.types.databases.FileEntry;
import cwlib.types.swing.FileData;
import cwlib.util.Images;
import gr.zdimensions.jsquish.Squish.CompressionType;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Right-click a texture > Edit in External Editor: exports it to a PNG in
 * ~/.toolkit-atbr/external-edit/, opens that in your image editor, and re-imports the texture
 * every time you save the file (same format and flags as the original), as if you'd used
 * Replace > Texture/Image.
 *
 * The file is polled (size + modified time + content hash) rather than watched, so editors that
 * save by writing a temp file and renaming it over the PNG are handled too. A change only counts
 * once it has been still for {@link #debounceMs}.
 */
public final class ExternalEdit
{
    private ExternalEdit() { }

    /** How often the files are checked. */
    public static volatile long pollMs = 200;
    /** How long a file has to stay unchanged after a save before it's imported. */
    public static volatile long debounceMs = 500;
    /** Where the PNGs go; null = ~/.toolkit-atbr/external-edit. */
    public static volatile File directory = null;
    /** Opens the exported file; replaceable (tests). */
    public static volatile Opener opener = ExternalEdit::openInEditor;
    /** Gets every status line (besides the toast / log); tests listen here. */
    public static final List<Consumer<String>> listeners = new CopyOnWriteArrayList<>();

    public interface Opener { void open(File file) throws Exception; }

    /** One texture being edited. */
    public static final class Session
    {
        final FileEntry entry;
        final FileData source;
        final File file;
        final boolean gtf;
        final CellGcmEnumForGtf gtfFormat;
        final int gtfFlags;
        final boolean ddsDxt1, ddsDxt3, mips, noSRGB;
        final int maxSize;
        volatile boolean stopped;
        volatile int imports;
        long seenModified, seenSize, changedAt;
        byte[] importedHash;
        byte[] failedHash;
        Session(FileEntry entry, FileData source, File file, boolean gtf, CellGcmEnumForGtf gtfFormat, int gtfFlags,
                boolean ddsDxt1, boolean ddsDxt3, boolean mips, boolean noSRGB, int maxSize)
        {
            this.entry = entry; this.source = source; this.file = file; this.gtf = gtf; this.gtfFormat = gtfFormat;
            this.gtfFlags = gtfFlags; this.ddsDxt1 = ddsDxt1; this.ddsDxt3 = ddsDxt3; this.mips = mips;
            this.noSRGB = noSRGB; this.maxSize = maxSize;
        }
        public FileEntry entry() { return entry; }
        public File file() { return file; }
        /** How many times the file has been re-imported so far. */
        public int imports() { return imports; }
    }

    private static final List<Session> sessions = new CopyOnWriteArrayList<>();
    private static Thread poller;
    private static boolean hookInstalled;

    public static File directory()
    {
        File dir = directory;
        return dir != null ? dir : new File(new File(System.getProperty("user.home"), ".toolkit-atbr"), "external-edit");
    }

    public static List<Session> sessions() { return new ArrayList<>(sessions); }

    /** True for entries whose resource is a texture (.tex, PS4 GTF). */
    public static boolean canEdit(FileEntry entry)
    {
        if (entry == null || entry.getInfo() == null) return false;
        ResourceType type = entry.getInfo().getType();
        return type == ResourceType.TEXTURE || type == ResourceType.GTF_TEXTURE;
    }

    // ---- menu actions ----

    /** The context-menu action: edits the selected texture. */
    public static void editSelected()
    {
        FileEntry entry = ResourceSystem.getSelected() == null ? null : ResourceSystem.getSelected().getEntry();
        if (!canEdit(entry)) return;
        try
        {
            Session session = start(entry);
            opener.open(session.file);
            say("Editing " + entry.getName() + " in your image editor; every save of " + session.file.getName() +
                " re-imports it." + readOnlyNote(session));
        }
        catch (Exception ex)
        {
            say("Couldn't open an editor: " + ex.getMessage() + " (set one in Tools > External Editor...). " +
                "The PNG is in " + directory());
        }
    }

    /** Tools > External Editor...: choose the program (blank = system default). */
    public static void chooseEditor()
    {
        JTextField field = new JTextField(Config.instance == null ? "" : Config.instance.externalEditorPath, 32);
        JButton browse = new JButton("Browse...");
        browse.addActionListener(e ->
        {
            JFileChooser chooser = new JFileChooser();
            if (chooser.showOpenDialog(Toolkit.INSTANCE) == JFileChooser.APPROVE_OPTION)
                field.setText(chooser.getSelectedFile().getAbsolutePath());
        });
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.add(new JLabel("<html>Program to open textures in (Photoshop, GIMP, Paint.NET...).<br>" +
            "Leave blank to use the system's default image editor.</html>"), BorderLayout.NORTH);
        panel.add(field, BorderLayout.CENTER);
        panel.add(browse, BorderLayout.EAST);
        if (JOptionPane.showConfirmDialog(Toolkit.INSTANCE, panel, "External Editor", JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION || Config.instance == null)
            return;
        Config.instance.externalEditorPath = field.getText().trim();
        Config.save();
    }

    /** Tools > Stop External Edits. */
    public static void stopAllAction()
    {
        int n = sessions.size();
        stopAll();
        say(n == 0 ? "No external edits are running." : "Stopped " + n + " external edit(s).");
    }

    // ---- sessions ----

    /** Exports the texture to a PNG and starts watching it (doesn't open the editor). */
    public static synchronized Session start(FileEntry entry) throws Exception
    {
        for (Session s : sessions)
            if (s.entry == entry) return s;

        byte[] data = ResourceSystem.extract(entry);
        if (data == null) throw new IOException("couldn't read the texture's data");
        SerializedResource resource = new SerializedResource(data);
        ResourceType type = resource.getResourceType();
        if (type != ResourceType.TEXTURE && type != ResourceType.GTF_TEXTURE)
            throw new IOException("not a texture");
        RTexture texture = new RTexture(resource);
        BufferedImage image = texture.getImage();
        if (image == null) throw new IOException("the texture couldn't be decoded");

        boolean gtf = type == ResourceType.GTF_TEXTURE;
        CellGcmTexture info = texture.getInfo();
        CellGcmEnumForGtf format = null;
        int flags = 0, maxSize = TextureEncoder.DEFAULT_MAX_SIZE;
        boolean dxt1 = false, dxt3 = false, mips = true;
        if (gtf)
        {
            if (info == null) throw new IOException("the texture has no GTF header");
            if (resource.getSerializationType() == cwlib.enums.SerializationType.GXT_SWIZZLED)
                throw new IOException("Vita (GXT) textures can't be re-imported yet");
            format = info.getFormat();
            flags = info.getFlags();
            maxSize = Math.max(maxSize, Math.max(info.getWidth(), info.getHeight()));
        }
        else
        {
            byte[] dds = texture.getData();
            if (dds != null && dds.length > 128)
            {
                int fourCC = ((dds[84] & 0xFF) << 24) | ((dds[85] & 0xFF) << 16) | ((dds[86] & 0xFF) << 8) | (dds[87] & 0xFF);
                dxt1 = fourCC == 0x44585431;
                dxt3 = fourCC == 0x44585433;
                int mipCount = (dds[28] & 0xFF) | ((dds[29] & 0xFF) << 8);
                mips = mipCount > 1;
            }
        }

        FileData source = entry.getSource();
        File dir = directory();
        Files.createDirectories(dir.toPath());
        String base = entry.getName().replaceAll("\\.[^.]*$", "").replaceAll("[^A-Za-z0-9._-]", "_");
        File file = new File(dir, base + ".png");
        for (int n = 2; inUse(file); ++n)
            file = new File(dir, base + "-" + n + ".png");
        ImageIO.write(image, "png", file);

        Session session = new Session(entry, source, file, gtf, format, flags, dxt1, dxt3, mips, texture.noSRGB, maxSize);
        session.seenModified = file.lastModified();
        session.seenSize = file.length();
        session.importedHash = hash(Files.readAllBytes(file.toPath()));
        sessions.add(session);
        ensurePoller();
        return session;
    }

    private static boolean inUse(File file)
    {
        for (Session s : sessions)
            if (s.file.equals(file)) return true;
        return false;
    }

    public static void stop(Session session)
    {
        if (session == null || !sessions.remove(session)) return;
        session.stopped = true;
        session.file.delete();
    }

    public static void stopAll()
    {
        for (Session s : sessions) stop(s);
    }

    /** Stops every edit of a texture that lives in this database (it's being closed). */
    public static void stopFor(FileData database)
    {
        for (Session s : sessions)
            if (s.source == database) stop(s);
    }

    private static synchronized void ensurePoller()
    {
        if (!hookInstalled)
        {
            hookInstalled = true;
            Runtime.getRuntime().addShutdownHook(new Thread(ExternalEdit::stopAll));
        }
        if (poller != null && poller.isAlive()) return;
        poller = new Thread(ExternalEdit::pollLoop, "external-edit-watcher");
        poller.setDaemon(true);
        poller.start();
    }

    private static void pollLoop()
    {
        while (true)
        {
            try { Thread.sleep(Math.max(20, pollMs)); }
            catch (InterruptedException ex) { return; }
            for (Session s : sessions)
            {
                try { poll(s); }
                catch (Throwable t) { say("External edit of " + s.entry.getName() + " failed: " + t); }
            }
        }
    }

    private static void poll(Session s) throws Exception
    {
        if (s.stopped) return;
        File f = s.file;
        long now = System.currentTimeMillis();
        long modified = f.lastModified(), size = f.length();
        if (!f.exists()) return; // mid-rename; the new file shows up on a later poll
        if (modified != s.seenModified || size != s.seenSize)
        {
            s.seenModified = modified;
            s.seenSize = size;
            s.changedAt = now;
            return;
        }
        if (s.changedAt == 0 || now - s.changedAt < debounceMs) return;
        s.changedAt = 0;

        byte[] bytes;
        try { bytes = Files.readAllBytes(f.toPath()); }
        catch (NoSuchFileException ex) { return; }
        byte[] digest = hash(bytes);
        if (Arrays.equals(digest, s.importedHash) || Arrays.equals(digest, s.failedHash)) return;

        BufferedImage image;
        try { image = ImageIO.read(new java.io.ByteArrayInputStream(bytes)); }
        catch (IOException ex) { image = null; }
        if (image == null)
        {
            s.failedHash = digest;
            say(f.getName() + " was saved in a format Toolkit can't read; save it as PNG.");
            return;
        }

        byte[] texture = encode(s, image);
        if (texture == null)
        {
            s.failedHash = digest;
            say("Couldn't convert " + f.getName() + " back to a texture.");
            return;
        }
        int imageW = image.getWidth(), imageH = image.getHeight();
        Runnable apply = () ->
        {
            if (s.stopped || !sessions.contains(s)) return;
            if (!ResourceSystem.getDatabases().contains(s.source))
            {
                stop(s);
                say("Stopped editing " + s.entry.getName() + ": its file was closed.");
                return;
            }
            if (ResourceSystem.replace(s.entry, texture))
            {
                s.importedHash = digest;
                s.imports++;
                say("Re-imported " + s.entry.getName() + " from " + f.getName() + " (" + imageW + "x" +
                    imageH + ")." + readOnlyNote(s));
            }
            else
            {
                s.failedHash = digest;
                say("Couldn't replace " + s.entry.getName() + " (no archive or database to store it in).");
            }
        };
        if (SwingUtilities.isEventDispatchThread()) apply.run();
        else SwingUtilities.invokeAndWait(apply);
    }

    /** The edited image as a texture of the original's format and flags (null if it couldn't be built). */
    static byte[] encode(Session s, BufferedImage image)
    {
        if (s.gtf)
        {
            // Flags carry the PS4 bit and the normal-map bit; DXT1 stays DXT1 unless the image now has alpha.
            boolean forceDXT5 = s.gtfFormat != CellGcmEnumForGtf.DXT1;
            return TextureEncoder.encode(image, s.gtfFlags, s.maxSize, forceDXT5).data();
        }
        CompressionType type = s.ddsDxt1 ? CompressionType.DXT1 : s.ddsDxt3 ? CompressionType.DXT3 : CompressionType.DXT5;
        return Images.toTEX(image, type, s.noSRGB, s.mips);
    }

    private static String readOnlyNote(Session s)
    {
        File file = s.source == null ? null : s.source.getFile();
        if (file != null && ReadOnlyFiles.isReadOnly(file))
            return " (" + file.getName() + " is read-only: the change stays in memory until you Save As.)";
        return "";
    }

    private static byte[] hash(byte[] bytes)
    {
        try { return MessageDigest.getInstance("SHA-1").digest(bytes); }
        catch (Exception ex) { return bytes; }
    }

    // ---- opening, status ----

    static void openInEditor(File file) throws Exception
    {
        String custom = Config.instance == null ? "" : Config.instance.externalEditorPath;
        if (custom != null && !custom.isBlank())
        {
            new ProcessBuilder(custom.trim(), file.getAbsolutePath()).start();
            return;
        }
        if (Desktop.isDesktopSupported())
        {
            Desktop desktop = Desktop.getDesktop();
            if (desktop.isSupported(Desktop.Action.EDIT))
            {
                try { desktop.edit(file); return; }
                catch (IOException ex) { /* no editor registered for PNG; fall through to open */ }
            }
            if (desktop.isSupported(Desktop.Action.OPEN)) { desktop.open(file); return; }
        }
        try { new ProcessBuilder("xdg-open", file.getAbsolutePath()).start(); }
        catch (IOException ex) { throw new IOException("no default image editor found"); }
    }

    static void say(String message)
    {
        ResourceSystem.println("External Edit", message);
        for (Consumer<String> l : listeners) l.accept(message);
        if (!ResourceSystem.GUI_MODE || GraphicsEnvironment.isHeadless() || Toolkit.INSTANCE == null) return;
        SwingUtilities.invokeLater(() -> toast(message));
    }

    private static JWindow toast;
    private static Timer toastTimer;

    /** A small non-blocking message in the corner of the main window that fades after a few seconds. */
    private static void toast(String message)
    {
        try
        {
            Toolkit tk = Toolkit.INSTANCE;
            if (!tk.isShowing()) return;
            if (toast == null)
            {
                toast = new JWindow(tk);
                toast.setFocusableWindowState(false);
                toast.setAlwaysOnTop(false);
                toastTimer = new Timer(5000, e -> toast.setVisible(false));
                toastTimer.setRepeats(false);
            }
            JLabel label = new JLabel("<html><body style='width:320px'>" + message.replace("&", "&amp;").replace("<", "&lt;") +
                "</body></html>");
            label.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
            label.setOpaque(true);
            label.setBackground(new Color(0x2b2b2b));
            label.setForeground(Color.WHITE);
            toast.setContentPane(label);
            toast.pack();
            Point p = tk.getLocationOnScreen();
            toast.setLocation(p.x + tk.getWidth() - toast.getWidth() - 20, p.y + tk.getHeight() - toast.getHeight() - 50);
            toast.setVisible(true);
            toastTimer.restart();
        }
        catch (Exception ex) { /* the log line already has it */ }
    }
}
