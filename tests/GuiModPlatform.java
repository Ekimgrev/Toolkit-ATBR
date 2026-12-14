import configurations.Config;
import cwlib.resources.RGfxMaterial;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.mods.Mod;
import cwlib.types.mods.ModInfo;
import cwlib.types.mods.ModInventory;
import cwlib.types.mods.ModPlatform;
import cwlib.types.mods.ModPlatformDetector;
import cwlib.util.GsonUtils;
import org.joml.Vector4f;
import toolkit.windows.Toolkit;
import toolkit.windows.managers.ModManager;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * The mod platform field (config.json "platform": ps3 / ps4 / vita / unknown): JSON round trip,
 * old-reader compatibility, detection cases, save-time fill-in rules and the Mod Manager UI. Under xvfb:
 *   java -cp toolkit.jar tests/GuiModPlatform.java
 */
public class GuiModPlatform
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    /** config.json of the mod before the platform field existed. */
    static class OriginalModInfo
    {
        public String ID = "sample";
        public String type = "pack";
        public String title = "Untitled Mod";
        public String version = "1.0";
        public String author = "Sackthing";
        public String description = "No description was provided.";
    }

    static byte[] gmat(byte[] shader) throws Exception
    {
        RGfxMaterial m = RGfxMaterial.getDiffuseLayout(new Vector4f(1, 1, 0, 0), new ResourceDescriptor(new GUID(1), cwlib.enums.ResourceType.TEXTURE), false, false);
        Revision r = new Revision(0x19c03f9);
        m.shaders = new byte[m.getBlobOffsetCount(r)][];
        for (int i = 0; i < m.shaders.length; i++) m.shaders[i] = shader;
        return SerializedResource.compress(m.build(r, (byte) 7));
    }

    /** A binary resource header ("PLNb", head, dependency table offset, branch id, branch revision). */
    static byte[] header(int head, int branchID, int branchRevision)
    {
        byte[] d = new byte[64];
        d[0] = 'P'; d[1] = 'L'; d[2] = 'N'; d[3] = 'b';
        d[4] = (byte) (head >>> 24); d[5] = (byte) (head >>> 16); d[6] = (byte) (head >>> 8); d[7] = (byte) head;
        d[12] = (byte) (branchID >>> 8); d[13] = (byte) branchID;
        d[14] = (byte) (branchRevision >>> 8); d[15] = (byte) branchRevision;
        return d;
    }

    static Mod mod(Object... rows)
    {
        Mod mod = new Mod();
        int guid = 1000;
        for (int i = 0; i < rows.length; i += 2)
            mod.add((String) rows[i], (byte[]) rows[i + 1], new GUID(guid++));
        return mod;
    }

    static ModPlatform detect(Mod mod) { return ModPlatformDetector.detect(mod).platform(); }

    static String configOf(File file) throws Exception
    {
        try (ZipFile zip = new ZipFile(file))
        {
            return new String(zip.getInputStream(zip.getEntry("config.json")).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public static void main(String[] args) throws Exception
    {
        Path work = Files.createTempDirectory("modplatform");
        Config.path = work.resolve("config.json");
        Config.initialize();
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        byte[] cg = gmat("CGB-fake-cg-shader".getBytes(StandardCharsets.ISO_8859_1));
        byte[] orbis = gmat("xxxShdrxxx".getBytes(StandardCharsets.ISO_8859_1));

        OUT.println("JSON");
        ModInfo info = new ModInfo();
        check(info.getPlatform() == ModPlatform.UNKNOWN, "a new ModInfo is Unknown");
        for (ModPlatform p : ModPlatform.values())
        {
            ModInfo i = new ModInfo();
            i.platform = p;
            String json = GsonUtils.toJSON(i);
            check(json.contains("\"platform\": \"" + p.name().toLowerCase() + "\""), p + " is written as \"" + p.name().toLowerCase() + "\"");
            check(GsonUtils.fromJSON(json, ModInfo.class).platform == p, p + " reads back");
        }
        String legacy = "{\"ID\":\"a\",\"type\":\"pack\",\"title\":\"T\",\"version\":\"1.0\",\"author\":\"A\",\"description\":\"D\"}";
        check(GsonUtils.fromJSON(legacy, ModInfo.class).getPlatform() == ModPlatform.UNKNOWN, "no platform field reads as Unknown");
        check(GsonUtils.fromJSON(legacy.replace("}", ",\"platform\":\"switch\"}"), ModInfo.class).getPlatform() == ModPlatform.UNKNOWN, "an unrecognized value reads as Unknown");
        check(GsonUtils.fromJSON(legacy.replace("}", ",\"platform\":null}"), ModInfo.class).getPlatform() == ModPlatform.UNKNOWN, "null reads as Unknown");
        check(!GsonUtils.toJSON(new ModInfo()).contains("platformChosen"), "the session-only flag isn't saved");

        OUT.println("Old Toolkit compatibility");
        Mod saved = mod("gamedata_orbis/a.tex", new byte[] { 1, 2, 3 });
        saved.getConfig().title = "Compat";
        File file = work.resolve("compat.mod").toFile();
        check(saved.save(file), "mod saved");
        String json = configOf(file);
        OriginalModInfo old = GsonUtils.fromJSON(json, OriginalModInfo.class);
        check(old.title.equals("Compat") && old.ID.equals("sample") && old.version.equals("1.0"), "a reader without the field (GsonUtils) reads the other fields");
        OriginalModInfo plain = new com.google.gson.Gson().fromJson(json, OriginalModInfo.class);
        check(plain.title.equals("Compat"), "a plain Gson reader without the field reads it too");
        check(new Mod(file).getConfig().getPlatform() == ModPlatform.PS4, "reopened: PS4 stored in config.json (" + json.replaceAll("\\s+", " ").replaceAll(".*(\"platform\": \"\\w+\").*", "$1") + ")");

        OUT.println("Detection");
        byte[] anyData = { 9, 9, 9, 9 };
        check(detect(new Mod()) == ModPlatform.UNKNOWN, "empty mod: Unknown");
        check(detect(mod("gamedata/a.plan", header(0x021803f9, 0x4d5a, 0xc))) == ModPlatform.UNKNOWN, "LBP3 head revision under gamedata/: Unknown (PS3 and PS4 share it)");
        check(detect(mod("gamedata/a.anim", header(0x37b, 0, 0))) == ModPlatform.UNKNOWN, "PS4-style .anim revision 0x37b: Unknown");
        check(detect(mod("gamedata/a.tex", new byte[] { 'G', 'T', 'F', ' ', 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2 })) == ModPlatform.UNKNOWN, "GTF texture with PS4 flag bit: Unknown (not used)");
        check(detect(mod("gamedata_orbis/a.tex", anyData)) == ModPlatform.PS4, "a file under gamedata_orbis/: PS4");
        check(detect(mod("GAMEDATA_ORBIS/a.tex", anyData)) == ModPlatform.PS4, "...case-insensitive");
        check(detect(mod("gamedata/a.gmat", orbis)) == ModPlatform.PS4, "gmat with only ORBIS shaders: PS4");
        check(detect(mod("gamedata/a.gmat", cg)) == ModPlatform.PS3, "gmat with only Cg shaders: PS3");
        check(detect(mod("gamedata/a.gmat", cg, "gamedata/b.gmat", orbis)) == ModPlatform.UNKNOWN, "Cg and ORBIS gmats together: Unknown");
        check(detect(mod("gamedata_orbis/a.tex", anyData, "gamedata/b.gmat", cg)) == ModPlatform.UNKNOWN, "orbis path with a Cg gmat: Unknown");
        check(detect(mod("gamedata/a.plan", header(0x3e2, 0x4431, 0x40))) == ModPlatform.VITA, "resource at the Vita branch (D1, 0x3e2): Vita");
        check(detect(mod("gamedata/a.plan", header(0x3c0, 0x4431, 0x40))) == ModPlatform.UNKNOWN, "D1 branch below the Vita range: Unknown");
        check(detect(mod("gamedata/a.plan", header(0x3e2, 0, 0))) == ModPlatform.UNKNOWN, "head 0x3e2 without the Vita branch: Unknown");
        check(detect(mod("gamedata/a.plan", header(0x3e2, 0x4431, 0x40), "gamedata_orbis/a.tex", anyData)) == ModPlatform.UNKNOWN, "Vita resource plus an orbis path: Unknown");
        Mod inv = mod("gamedata/a.plan", anyData);
        inv.setInventory(new ModInventory());
        inv.getInventory().head = 0x3e2; inv.getInventory().branchID = 0x4431; inv.getInventory().branchRevision = 0x80;
        check(detect(inv) == ModPlatform.VITA, "inventory.json saved at a Vita revision: Vita");
        Mod inv3 = mod("gamedata/a.plan", anyData);
        inv3.setInventory(new ModInventory());
        inv3.getInventory().head = 0x021803f9;
        check(detect(inv3) == ModPlatform.UNKNOWN, "inventory.json at an LBP3 revision: Unknown");
        check(ModPlatformDetector.detect(mod("gamedata/a.gmat", new byte[] { 'G', 'M', 'T', 'b', 1 })).platform() == ModPlatform.UNKNOWN, "an unreadable gmat doesn't throw: Unknown");
        check(detect(mod("gamedata_orbis/a.tex", anyData)) == ModPlatform.PS4 && ModPlatformDetector.detect(mod("gamedata_orbis/a.tex", anyData)).summary().startsWith("Detected PS4"), "summary names the platform and the reason: " + ModPlatformDetector.detect(mod("gamedata_orbis/a.tex", anyData)).summary());

        OUT.println("Save-time fill in");
        Mod m1 = mod("gamedata_orbis/a.tex", anyData);
        m1.save(work.resolve("m1.mod").toFile());
        check(configOf(work.resolve("m1.mod").toFile()).contains("\"ps4\""), "Unknown + clear signal: saved as ps4");
        Mod m2 = mod("gamedata_orbis/a.tex", anyData);
        m2.getConfig().choosePlatform(ModPlatform.PS3);
        m2.save(work.resolve("m2.mod").toFile());
        check(configOf(work.resolve("m2.mod").toFile()).contains("\"ps3\""), "a platform set by hand is never overwritten");
        Mod m3 = mod("gamedata_orbis/a.tex", anyData);
        m3.getConfig().choosePlatform(ModPlatform.UNKNOWN);
        m3.save(work.resolve("m3.mod").toFile());
        check(configOf(work.resolve("m3.mod").toFile()).contains("\"unknown\""), "Unknown chosen by hand stays Unknown for the session");
        Mod m4 = mod("gamedata_orbis/a.tex", anyData);
        m4.getConfig().platform = ModPlatform.VITA;
        m4.save(work.resolve("m4.mod").toFile());
        check(configOf(work.resolve("m4.mod").toFile()).contains("\"vita\""), "a platform already in the config (loaded) is kept");
        Mod m5 = mod("gamedata/a.plan", header(0x021803f9, 0x4d5a, 0xc));
        m5.save(work.resolve("m5.mod").toFile());
        check(configOf(work.resolve("m5.mod").toFile()).contains("\"unknown\""), "no clear signal: stays unknown");
        // Loading never detects: an old mod with orbis files and no field stays Unknown until it is saved.
        File oldMod = work.resolve("old.mod").toFile();
        Mod o = mod("gamedata_orbis/a.tex", anyData);
        o.getConfig().platform = ModPlatform.UNKNOWN;
        o.getConfig().platformChosen = true;
        o.save(oldMod);
        Mod reopened = new Mod(oldMod);
        check(reopened.getConfig().getPlatform() == ModPlatform.UNKNOWN, "loading a mod never detects (still Unknown)");
        reopened.save(oldMod);
        check(new Mod(oldMod).getConfig().getPlatform() == ModPlatform.PS4, "...it is filled in the next time it is saved");

        OUT.println("Mod Manager UI");
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Mod ui = mod("gamedata_orbis/a.tex", anyData);
        ui.getConfig().title = "UI";
        ModManager[] mm = { null };
        EventQueue.invokeAndWait(() -> { tk.addTab(ui); tk.updateWorkspace(); });
        JMenuItem edit = null;
        for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
        {
            JMenu menu = tk.getJMenuBar().getMenu(i);
            if (menu != null && "Mod".equals(menu.getText()))
                for (int j = 0; j < menu.getItemCount(); j++)
                    if (menu.getItem(j) != null && "Edit...".equals(menu.getItem(j).getText())) edit = menu.getItem(j);
        }
        check(edit != null, "Mod > Edit... exists");
        EventQueue.invokeAndWait(() -> mm[0] = new ModManager(ui, false));
        EventQueue.invokeAndWait(() -> mm[0].setVisible(true));
        List<JComponent> all = new ArrayList<>();
        collect(mm[0].getContentPane(), all);
        JComboBox<?> combo = null;
        JButton detectBtn = null, saveBtn = null;
        JLabel label = null;
        JTextArea status = null;
        for (JComponent c : all)
        {
            if (c instanceof JComboBox<?> cb) combo = cb;
            if (c instanceof JButton b && "Detect".equals(b.getText())) detectBtn = b;
            if (c instanceof JButton b && "Save".equals(b.getText())) saveBtn = b;
            if (c instanceof JLabel l && "Platform".equals(l.getText())) label = l;
            if (c instanceof JTextArea t && !t.isEditable()) status = t;
        }
        check(combo != null && combo.getItemCount() == 4, "a Platform drop-down with 4 values");
        check(label != null && label.getToolTipText() != null && !label.getToolTipText().isBlank(), "Platform label has a tooltip");
        check(combo != null && combo.getToolTipText() != null && combo.getToolTipText().contains("never changed"), "Platform drop-down has a tooltip");
        check(detectBtn != null && detectBtn.getToolTipText() != null, "Detect button with a tooltip");
        check(combo != null && combo.getSelectedItem() == ModPlatform.UNKNOWN, "starts at Unknown for a mod without one");
        final JButton d = detectBtn, s = saveBtn;
        final JComboBox<?> c = combo;
        EventQueue.invokeAndWait(() -> d.doClick());
        check(c.getSelectedItem() == ModPlatform.PS4, "Detect picks PS4 from the gamedata_orbis/ file");
        check(status != null && status.getText().startsWith("Detected PS4"), "...and says why: " + (status == null ? null : status.getText()));
        EventQueue.invokeAndWait(() -> c.setSelectedItem(ModPlatform.PS3));
        EventQueue.invokeAndWait(() -> d.doClick());
        EventQueue.invokeAndWait(() -> c.setSelectedItem(ModPlatform.VITA));
        EventQueue.invokeAndWait(() -> s.doClick());
        check(ui.getConfig().getPlatform() == ModPlatform.VITA && ui.getConfig().platformChosen, "Save stores the chosen platform (Vita) as chosen");
        ui.save(work.resolve("ui.mod").toFile());
        check(configOf(work.resolve("ui.mod").toFile()).contains("\"vita\""), "...and it is what ends up in config.json");
        Mod unclear = mod("gamedata/a.plan", header(0x021803f9, 0x4d5a, 0xc));
        EventQueue.invokeAndWait(() -> mm[0] = new ModManager(unclear, false));
        List<JComponent> all2 = new ArrayList<>();
        collect(mm[0].getContentPane(), all2);
        for (JComponent x : all2)
        {
            if (x instanceof JButton b && "Detect".equals(b.getText())) EventQueue.invokeAndWait(b::doClick);
            if (x instanceof JTextArea t && !t.isEditable()) check(t.getText().startsWith("Can't tell"), "Detect on an unclear mod says it can't tell: " + t.getText());
        }

        OUT.println(failures == 0 ? "GUI MOD PLATFORM PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static void collect(Container c, List<JComponent> out)
    {
        for (Component k : c.getComponents())
        {
            if (k instanceof JComponent j) out.add(j);
            if (k instanceof Container cc) collect(cc, out);
        }
    }
}
