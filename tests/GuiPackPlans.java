import configurations.Config;
import cwlib.enums.InventoryObjectType;
import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.io.imports.TextureEncoder;
import cwlib.io.serializer.SerializationData;
import cwlib.resources.RPlan;
import cwlib.resources.RTranslationTable;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PStickers;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.GamePlanPack;
import cwlib.types.mods.Mod;
import cwlib.types.mods.ModPlatform;
import toolkit.functions.ArchiveCallbacks;
import toolkit.functions.DatabaseCallbacks;
import toolkit.windows.PackPlansDialog;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Tools > Pack Game Plans into Mod... under xvfb: the menu item, the dialog's fields, the friendly
 * message when no game data is loaded, then a synthetic game (a real .map and .farc files) loaded into
 * the Toolkit the normal way, and packs run from the dialog: the built-in preset (finds nothing in
 * this game, so it must say so), the name filter, and a custom list. The summary and the details
 * window are driven like a user would. Screenshots of the dialog and the summary are saved.
 *
 *   xvfb-run -a -s "-screen 0 1600x1000x24" java -cp toolkit.jar tests/GuiPackPlans.java [work-dir] [dialog.png]
 */
public class GuiPackPlans
{
    static final java.io.PrintStream OUT = System.out;
    static int failures = 0;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static final Revision REV = new Revision(0x1a003f9);
    static final byte COMPRESSION = 7;

    static byte[] texture(int shade) throws Exception
    {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; ++y)
            for (int x = 0; x < 16; ++x)
                image.setRGB(x, y, 0xFF000000 | (shade * 40 + x * 3) << 16 | (y * 9) << 8 | shade);
        return TextureEncoder.encode(image, TextureEncoder.FLAG_PS4, 16, true).data();
    }

    static byte[] plan(String tag, ResourceDescriptor texture, ResourceDescriptor... extra)
    {
        Thing thing = new Thing(1);
        thing.setPart(Part.STICKERS, new PStickers(texture));
        InventoryItemDetails details = new InventoryItemDetails();
        details.type = EnumSet.of(InventoryObjectType.STICKER);
        details.icon = texture;
        details.titleKey = RTranslationTable.makeLamsKeyID(tag + "_NAME");
        RPlan plan = new RPlan(REV, COMPRESSION, thing, details);
        byte[] data = SerializedResource.compress(plan.build());
        if (extra.length == 0) return data;
        List<ResourceDescriptor> deps = new ArrayList<>(Arrays.asList(new SerializedResource(data).getDependencies()));
        deps.addAll(Arrays.asList(extra));
        return SerializedResource.compress(new SerializationData(plan.build(REV, COMPRESSION).getBuffer(), REV,
            COMPRESSION, ResourceType.PLAN, SerializationType.BINARY, deps.toArray(ResourceDescriptor[]::new)));
    }

    static void writeFarc(File file, List<byte[]> blobs) throws Exception
    {
        ByteArrayOutputStream body = new ByteArrayOutputStream(), fat = new ByteArrayOutputStream();
        DataOutputStream fatOut = new DataOutputStream(fat);
        for (byte[] blob : blobs)
        {
            String hex = SHA1.fromBuffer(blob).toString();
            for (int i = 0; i < 40; i += 2) fatOut.write(Integer.parseInt(hex.substring(i, i + 2), 16));
            fatOut.writeInt(body.size());
            fatOut.writeInt(blob.length);
            body.write(blob);
        }
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file.toPath())))
        {
            out.write(body.toByteArray());
            out.write(fat.toByteArray());
            out.writeInt(blobs.size());
            out.write(new byte[] { 0x46, 0x41, 0x52, 0x43 });
        }
    }

    static void row(FileDB db, List<byte[]> farc, String path, long guid, byte[] data)
    {
        FileDBRow r = db.newFileDBRow(path, new GUID(guid));
        r.setSHA1(SHA1.fromBuffer(data));
        r.setSize(data.length);
        if (farc != null) farc.add(data);
    }

    static PackPlansDialog findDialog()
    {
        for (Window w : Window.getWindows())
            if (w instanceof PackPlansDialog d && d.isShowing()) return d;
        return null;
    }

    static <T extends Component> T named(Container root, String name, Class<T> type)
    {
        for (Component c : root.getComponents())
        {
            if (name.equals(c.getName()) && type.isInstance(c)) return type.cast(c);
            if (c instanceof Container k)
            {
                T found = named(k, name, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    static JButton button(Container root, String text)
    {
        for (Component c : root.getComponents())
        {
            if (c instanceof JButton b && text.equals(b.getText())) return b;
            if (c instanceof Container k)
            {
                JButton found = button(k, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    static void shot(Window window, File file) throws Exception
    {
        Rectangle r = window.getBounds();
        file.getParentFile().mkdirs();
        ImageIO.write(new Robot().createScreenCapture(r), "png", file);
        OUT.println("  screenshot " + file);
    }

    /** A helper that waits for a visible dialog showing a button and records/clicks things like a user. */
    static Thread watcher(AtomicReference<String> summary, AtomicReference<String> details, File summaryShot)
    {
        Thread t = new Thread(() ->
        {
            try
            {
                long end = System.currentTimeMillis() + 120_000;
                boolean detailsOpened = false;
                while (System.currentTimeMillis() < end)
                {
                    Thread.sleep(150);
                    for (Window w : Window.getWindows())
                    {
                        if (!(w instanceof JDialog d) || !d.isShowing() || d instanceof PackPlansDialog) continue;
                        JTextArea area = named(d, "packPlansDetailsText", JTextArea.class);
                        if (area != null)
                        {
                            details.set(area.getText());
                            EventQueue.invokeAndWait(d::dispose);
                            return;
                        }
                        JButton show = button(d, "Show details...");
                        if (show != null && !detailsOpened)
                        {
                            JLabel label = null;
                            for (Component c : allComponents(d)) if (c instanceof JLabel l && l.getText() != null && l.getText().startsWith("Packed")) label = l;
                            Thread.sleep(300);
                            if (label == null) for (Component c : allComponents(d)) if (c instanceof JTextArea || c instanceof JLabel) { }
                            summary.set(textOf(d));
                            if (summaryShot != null) shot(d, summaryShot);
                            detailsOpened = true;
                            EventQueue.invokeAndWait(show::doClick);
                        }
                    }
                }
            }
            catch (Exception ex) { ex.printStackTrace(); }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    static List<Component> allComponents(Container c)
    {
        List<Component> all = new ArrayList<>();
        for (Component k : c.getComponents())
        {
            all.add(k);
            if (k instanceof Container kk) all.addAll(allComponents(kk));
        }
        return all;
    }

    static String textOf(Container c)
    {
        StringBuilder b = new StringBuilder();
        for (Component k : allComponents(c))
            if (k instanceof JLabel l && l.getText() != null) b.append(l.getText()).append('\n');
        return b.toString();
    }

    public static void main(String[] args) throws Exception
    {
        File work = args.length > 0 ? new File(args[0]).getAbsoluteFile() : Files.createTempDirectory("gui-pack-plans").toFile();
        File dialogShot = new File(args.length > 1 ? args[1] : new File(work, "pack-plans-dialog.png").getPath());
        File configDir = new File(work, "gui-config");
        configDir.mkdirs();
        Config.path = new File(configDir, "config.json").toPath();
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        // ---- the menu item
        JMenuItem[] item = new JMenuItem[1];
        List<String> tools = new ArrayList<>();
        EventQueue.invokeAndWait(() ->
        {
            JMenuBar bar = tk.getJMenuBar();
            for (int i = 0; i < bar.getMenuCount(); i++)
                if (bar.getMenu(i) != null && "Tools".equals(bar.getMenu(i).getText()))
                    for (Component c : bar.getMenu(i).getMenuComponents())
                        if (c instanceof JMenuItem m)
                        {
                            tools.add(m.getText());
                            if ("Pack Game Plans into Mod...".equals(m.getText())) item[0] = m;
                        }
        });
        check(item[0] != null, "Tools > Pack Game Plans into Mod... exists (" + tools + ")");
        check(item[0] != null && item[0].getToolTipText() != null && !item[0].getToolTipText().isBlank(), "the menu item has a tooltip");
        check(tools.indexOf("Pack Game Plans into Mod...") == tools.indexOf("Quick Hash Folder...") + 1, "it sits right after Quick Hash Folder...");

        // ---- nothing loaded: a friendly message, no dialog
        check(ResourceSystem.getDatabases().isEmpty(), "no game data is loaded to start with");
        AtomicReference<String> message = new AtomicReference<>();
        Thread catcher = new Thread(() ->
        {
            try
            {
                long end = System.currentTimeMillis() + 20_000;
                while (System.currentTimeMillis() < end && message.get() == null)
                {
                    Thread.sleep(100);
                    for (Window w : Window.getWindows())
                        if (w instanceof JDialog d && d.isShowing() && "Pack Game Plans".equals(d.getTitle()))
                        {
                            message.set(textOf(d));
                            EventQueue.invokeAndWait(d::dispose);
                        }
                }
            }
            catch (Exception ex) { ex.printStackTrace(); }
        });
        catcher.start();
        EventQueue.invokeAndWait(() -> item[0].doClick());
        catcher.join(25_000);
        check(message.get() != null && message.get().contains("Load your game data in Toolkit first"),
            "with nothing loaded the menu item says to load the game data first");
        check(findDialog() == null, "and no dialog opens");

        PackPlansDialog quietEmpty = new PackPlansDialog(tk);
        quietEmpty.quiet = true;
        check(quietEmpty.packNow() == null && quietEmpty.lastMessage.contains("Load your game data in Toolkit first"),
            "packing with nothing loaded gives the same message instead of an error trace");
        quietEmpty.dispose();

        // Loading files named like game data asks "Mark as read-only?": answer No like a user would.
        Thread readOnly = new Thread(() ->
        {
            try
            {
                while (true)
                {
                    Thread.sleep(100);
                    for (Window win : Window.getWindows())
                        if (win instanceof JDialog dlg && dlg.isShowing() && "Mark as read-only?".equals(dlg.getTitle()))
                        {
                            JButton no = button(dlg, "No");
                            if (no != null) EventQueue.invokeAndWait(no::doClick);
                        }
                }
            }
            catch (Exception ex) { /* test is ending */ }
        });
        readOnly.setDaemon(true);
        readOnly.start();

        // ---- a synthetic game, loaded the way a user loads one
        byte[] t1 = texture(1), t2 = texture(2), t3 = texture(3), t4 = texture(4);
        ResourceDescriptor d1 = new ResourceDescriptor(new GUID(1001), ResourceType.TEXTURE);
        ResourceDescriptor d2 = new ResourceDescriptor(new GUID(1002), ResourceType.TEXTURE);
        ResourceDescriptor dHash = new ResourceDescriptor(SHA1.fromBuffer(t3), ResourceType.TEXTURE);
        ResourceDescriptor dNoData = new ResourceDescriptor(new GUID(1004), ResourceType.TEXTURE);
        ResourceDescriptor dGone = new ResourceDescriptor(new GUID(9999), ResourceType.TEXTURE);
        byte[] one = plan("INSTR_ONE", d1, dHash);
        byte[] two = plan("INSTR_TWO", d1, d2, new ResourceDescriptor(new GUID(2001), ResourceType.PLAN), dNoData, dGone);
        byte[] three = plan("GAD_THREE", d2);
        byte[] other = plan("OTHER", d2);
        RTranslationTable lams = new RTranslationTable();
        lams.add("INSTR_ONE_NAME", "Instrument One");
        lams.add("INSTR_TWO_NAME", "Instrument Two");
        lams.add("GAD_THREE_NAME", "Synth Three");
        lams.add("OTHER_NAME", "Not an instrument");
        List<byte[]> farcA = new ArrayList<>(), farcB = new ArrayList<>();
        FileDB db = new FileDB(0x01480100);
        row(db, farcA, "gamedata/tex/a.tex", 1001, t1);
        row(db, farcA, "gamedata/tex/b.tex", 1002, t2);
        row(db, null, "gamedata/tex/d.tex", 1004, t4);
        row(db, farcB, "gamedata/lbp2/palettes/instr_instrument_one.plan", 2001, one);
        row(db, farcB, "gamedata/lbp3/palettes/instr_instrument_two.plan", 2002, two);
        row(db, farcB, "gamedata/lbp3/palettes/gad_instrument_three.plan", 2003, three);
        row(db, farcB, "gamedata/lbp3/palettes/other.plan", 2004, other);
        row(db, farcA, "gamedata/lbp3/translations/translations_en-us.trans", 3000, lams.build());
        farcA.add(t3);
        File game = new File(work, "game");
        game.mkdirs();
        File map = new File(game, "blurayguids.map");
        check(db.save(map), "synthetic map written");
        writeFarc(new File(game, "data_a.farc"), farcA);
        writeFarc(new File(game, "data_b.farc"), farcB);
        DatabaseCallbacks.loadFileDB(map);
        for (int i = 0; i < 100 && ResourceSystem.getDatabases().isEmpty(); ++i) Thread.sleep(100);
        ArchiveCallbacks.loadFileArchive(new File(game, "data_a.farc"));
        ArchiveCallbacks.loadFileArchive(new File(game, "data_b.farc"));
        check(ResourceSystem.getDatabases().size() == 1 && ResourceSystem.getArchives().size() == 2,
            "game data loaded in Toolkit: 1 database, 2 archives");

        // ---- open the dialog from the menu
        EventQueue.invokeLater(() -> item[0].doClick());
        PackPlansDialog dialog = null;
        for (int i = 0; i < 100 && (dialog = findDialog()) == null; ++i) Thread.sleep(100);
        check(dialog != null, "the menu item opens the dialog now that game data is loaded");
        final PackPlansDialog d = dialog;
        Thread.sleep(400);
        check(d.gameInfo.getText().contains("8 files") && d.gameInfo.getText().contains("2 archives"),
            "the dialog shows what is loaded: " + d.gameInfo.getText());
        check(named(d, "packPlansGameFolder", JButton.class) == null && named(d, "packPlansGame", JTextField.class) == null,
            "there is no folder picker, the loaded data is used");
        check(d.preset.getItemCount() == 3 && d.preset.getItemAt(0).startsWith("All instruments (86)") &&
              d.preset.getItemAt(1).equals("Instruments by name filter") && d.preset.getItemAt(2).equals("Custom list file..."),
            "presets: All instruments (86), Instruments by name filter, Custom list file...");
        check(d.platform.getSelectedItem() == ModPlatform.PS4, "platform defaults to PS4");
        check(d.titleField.getText().equals("LBP3 Instruments (all)"), "title defaults to LBP3 Instruments (all)");
        check(!d.listField.isEnabled() && !d.listBrowse.isEnabled(), "the list file field is off until Custom list is chosen");
        check(d.outputField.getText().endsWith("LBP3-Instruments-all.mod"), "the save picker starts with a sensible file name");
        check(d.packButton.getToolTipText() != null && d.preset.getToolTipText() != null && d.platform.getToolTipText() != null
              && d.titleField.getToolTipText() != null && d.outputField.getToolTipText() != null, "the fields have tooltips");

        File out = new File(work, "out/instruments.mod");
        EventQueue.invokeAndWait(() ->
        {
            d.outputField.setText(out.getAbsolutePath());
            d.authorField.setText("Mike");
        });
        shot(d, dialogShot);

        // ---- built-in list: this synthetic game has none of the 86, so a clear message
        d.quiet = true;
        check(d.packNow() == null && d.lastMessage.startsWith("None of the 86 plans could be packed"),
            "the built-in preset on a game without them says so: " + d.lastMessage.split("\n")[0]);
        check(!out.exists(), "and writes nothing");

        // ---- bad output
        File asFolder = new File(work, "a-folder.mod");
        asFolder.mkdirs();
        EventQueue.invokeAndWait(() -> d.outputField.setText(asFolder.getAbsolutePath()));
        check(d.packNow() == null && d.lastMessage.contains("is a folder"), "a folder as the save location gets a friendly message");
        EventQueue.invokeAndWait(() -> { d.outputField.setText(out.getAbsolutePath()); d.preset.setSelectedIndex(2); });
        check(d.listField.isEnabled(), "Custom list file... enables the list field");
        check(d.packNow() == null && d.lastMessage.contains("Choose the list file"), "Custom list with no file chosen: friendly message");
        EventQueue.invokeAndWait(() -> d.listField.setText(new File(work, "nope.txt").getPath()));
        check(d.packNow() == null && d.lastMessage.contains("Can't find the list file"), "a list file that doesn't exist: friendly message");

        // ---- name filter
        EventQueue.invokeAndWait(() -> d.preset.setSelectedIndex(1));
        check(d.titleField.getText().equals("LBP3 Instruments (by name)"), "the title follows the preset while unedited");
        GamePlanPack.Outcome filtered = d.packNow();
        check(filtered != null && filtered.result.planCount == 3 && out.isFile(), "name filter: 3 instruments packed, mod written");
        check(filtered != null && filtered.checkPassed(), "name filter: the written mod passed its check");
        check(d.lastSummary.contains("Packed 3 of 3") && d.lastSummary.contains("Check: passed"), "summary text: " + d.lastSummary.replace('\n', '|'));

        // ---- custom list, with the real summary and details dialogs
        File list = new File(work, "list.txt");
        Files.writeString(list.toPath(), "# my list\n" + "gamedata/lbp2/palettes/instr_instrument_one.plan\n" +
            "gamedata/lbp3/palettes/instr_instrument_two.plan\ngamedata/lbp3/palettes/gad_instrument_three.plan\n" +
            "gamedata/lbp3/palettes/does_not_exist.plan\n");
        File out2 = new File(work, "out/custom.mod");
        EventQueue.invokeAndWait(() ->
        {
            d.preset.setSelectedIndex(2);
            d.listField.setText(list.getAbsolutePath());
            d.titleField.setText("My Instruments");
            d.platform.setSelectedItem(ModPlatform.PS3);
            d.outputField.setText(out2.getAbsolutePath());
        });
        d.quiet = false;
        AtomicReference<String> summary = new AtomicReference<>(), details = new AtomicReference<>();
        Thread w = watcher(summary, details, new File(work, "pack-plans-summary.png"));
        AtomicReference<GamePlanPack.Outcome> custom = new AtomicReference<>();
        Thread runner = new Thread(() -> custom.set(d.packNow()));
        runner.start();
        runner.join(150_000);
        w.join(10_000);
        GamePlanPack.Outcome o = custom.get();
        check(o != null && o.result.planCount == 3 && o.result.plans.size() == 4, "custom list: 3 of 4 packed");
        check(summary.get() != null && summary.get().contains("Packed 3 of 4") && summary.get().contains("Check: passed"),
            "the summary dialog shows packed/missing counts and the check result");
        check(summary.get() != null && summary.get().contains("couldn't be found"), "the summary mentions what couldn't be found");
        check(details.get() != null && details.get().contains("does_not_exist.plan - not in the file map") &&
              details.get().contains("g9999") && details.get().contains("g1004"),
            "Show details... lists the missing plan and the skipped files");
        check(details.get() != null && details.get().contains("Check of the written mod") && details.get().contains("unresolved references 0"),
            "the details include the check of the written mod");

        // ---- reopen what the dialog wrote
        Mod reopened = new Mod(out2);
        check(reopened.getConfig().title.equals("My Instruments") && reopened.getConfig().author.equals("Mike") &&
              reopened.getConfig().getPlatform() == ModPlatform.PS3, "title, author and platform from the dialog are in the mod");
        GamePlanPack.Verification v = GamePlanPack.verify(out2, o.result.skippedRefs);
        check(v.ok() && v.plans == 3 && v.inventoryEntries == 3, "reopened: SHA1s match, 0 unresolved, 3 plans, 3 inventory items");
        Set<String> titles = new TreeSet<>();
        reopened.getInventory().entries.forEach(e -> titles.add(e.title));
        check(titles.equals(new TreeSet<>(List.of("Instrument One", "Instrument Two", "Synth Three"))), "items are named from the loaded language table: " + titles);

        // ---- the dialog stays usable; closing
        EventQueue.invokeAndWait(d::dispose);
        check(findDialog() == null, "the dialog closes");
        // a second open gets a fresh dialog
        EventQueue.invokeLater(() -> item[0].doClick());
        PackPlansDialog again = null;
        for (int i = 0; i < 50 && (again = findDialog()) == null; ++i) Thread.sleep(100);
        check(again != null && again != d, "the dialog can be opened again");
        final PackPlansDialog last = again;
        EventQueue.invokeAndWait(last::dispose);

        OUT.println();
        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
