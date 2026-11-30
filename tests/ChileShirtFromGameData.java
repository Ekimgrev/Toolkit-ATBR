import cwlib.enums.InventoryObjectType;
import cwlib.enums.ResourceType;
import cwlib.resources.RPlan;
import cwlib.resources.RTexture;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import executables.BuildTemplateBases;
import toolkit.templates.ChileShirt;
import toolkit.templates.ModTemplates;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/**
 * Custom Shirt (LBP Loves Chile) template against stand-in game data (see MakeChileShirtFixture):
 * <pre>
 * TOOLKIT_ATBR_CHILE_FIXTURES=/workspace/template-fixtures/chile java -cp toolkit.jar tests/ChileShirtFromGameData.java
 * </pre>
 * The folder holds blurayguids.map + data.farc. Without it, prints SKIP.
 */
public class ChileShirtFromGameData
{
    static int failures = 0;

    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static BufferedImage image(int w, int h, Color fill, boolean alpha)
    {
        BufferedImage image = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(fill);
        if (alpha) g.fillOval(w / 8, h / 8, w * 3 / 4, h * 3 / 4);
        else g.fillRect(0, 0, w, h);
        g.dispose();
        return image;
    }

    public static void main(String[] args) throws Exception
    {
        String fixtures = args.length > 0 ? args[0] : System.getenv("TOOLKIT_ATBR_CHILE_FIXTURES");
        File map = fixtures == null ? null : new File(fixtures, "blurayguids.map"), farc = map == null ? null : new File(fixtures, "data.farc");
        if (map == null || !map.isFile() || !farc.isFile())
        {
            System.out.println("SKIP: set TOOLKIT_ATBR_CHILE_FIXTURES to a folder with blurayguids.map + data.farc " +
                               "(tests/MakeChileShirtFixture.java)");
            return;
        }
        Path work = Files.createTempDirectory("chile-shirt");

        // Without game data: a clear error, nothing built.
        try { ChileShirt.scan(null); check(false, "no game data: refused"); }
        catch (ChileShirt.ShirtException ex)
        {
            check(ex.getMessage().contains("Load your LBP3 PS4 game data") && ex.getMessage().contains("doesn't ship"),
                "no game data: clear error (" + ex.getMessage() + ")");
        }

        BuildTemplateBases.loadGameData(List.of(map), List.of(farc));
        HashSet<GUID> retail = new HashSet<>();
        HashSet<SHA1> retailSHA1s = new HashSet<>();
        for (FileDBRow row : new FileDB(map)) { retail.add(row.getGUID()); retailSHA1s.add(row.getSHA1()); }

        ChileShirt.Scan scan = ChileShirt.scan(null);
        for (String line : scan.log()) System.out.println("  " + line);
        check(scan.plans().size() == 5, "found the 5 shirts (one per character), not the decoy costume: " + scan.plans().size());
        check(scan.shared().size() == 4, "4 textures shared by every shirt's materials: " + scan.shared().size());
        check(scan.base() != null && scan.base().width() == 1024, "base guess is the 1024 shirt diffuse: " + scan.base());
        check(scan.logo() != null && scan.logo().width() <= 256 && !scan.logo().guid().equals(scan.base().guid()),
            "logo guess is the small print: " + scan.logo());
        if (scan.plans().stream().anyMatch(p -> p instanceof FileDBRow r && r.getGUID().getValue() == 953327))
            check(scan.base().guid().getValue() == ChileShirt.KNOWN_BASE && scan.logo().guid().getValue() == ChileShirt.KNOWN_LOGO
                  && scan.base().gtf() && scan.base().flags() == 0x6 && scan.logo().width() == 128,
                "real shirts: base g990628 (GTF 1024, flags 0x6), logo g990629 (128)");

        // Bad requests.
        ChileShirt.Request same = new ChileShirt.Request();
        same.base = image(300, 200, Color.BLUE, false);
        same.logo = image(100, 100, Color.RED, true);
        same.baseTexture = same.logoTexture = scan.base().guid().getValue();
        try { ChileShirt.build(same, scan); check(false, "base == logo refused"); }
        catch (IllegalArgumentException ex) { check(true, "base == logo refused: " + ex.getMessage()); }
        try { ChileShirt.scan(new long[] { 123456789 }); check(false, "unknown --plan refused"); }
        catch (ChileShirt.ShirtException ex) { check(ex.getMessage().contains("g123456789"), "unknown --plan refused: " + ex.getMessage()); }

        // The real build.
        ChileShirt.Request request = new ChileShirt.Request();
        request.base = image(600, 400, new Color(20, 90, 200), false);
        request.logo = image(300, 300, new Color(255, 40, 40), true);
        request.details = new ModTemplates.Details("ATBR Shirt", "One size fits all", "grevlar");
        ModTemplates.Output out = ChileShirt.build(request, scan);
        for (String line : out.log()) System.out.println("  " + line);
        Mod mod = out.mod();
        File file = work.resolve("shirt.mod").toFile();
        int rows = ModTemplates.saveAndCheck(mod, file);
        mod = new Mod(file);
        check(rows == mod.getEntryCount() && rows > 10, "saved and reopened: " + rows + " rows");
        check("ATBR Shirt".equals(mod.getConfig().title) && "grevlar".equals(mod.getConfig().author), "mod title/author");

        boolean noRetailGUIDs = true, noRetailBytes = true, customPaths = true, refsOk = true;
        int plans = 0;
        for (FileDBRow row : mod)
        {
            noRetailGUIDs &= !retail.contains(row.getGUID());
            customPaths &= row.getPath().startsWith("gamedata/custom/shirts/atbr_shirt/") ||
                           row.getPath().startsWith("gamedata_orbis/custom/shirts/");
            byte[] data = mod.extract(row.getSHA1());
            if (row.getPath().endsWith(".tex")) noRetailBytes &= !scanTexture(scan, row.getSHA1());
            if (data.length > 4 && data[3] == 'b')
            {
                ResourceDescriptor[] deps = new SerializedResource(data).getDependencies();
                if (deps != null) for (ResourceDescriptor dep : deps)
                {
                    if (dep == null) continue;
                    if (dep.isGUID() && retail.contains(dep.getGUID())) { refsOk = false; System.out.println("  GUID ref to a shirt row: " + row.getPath() + " -> " + dep); }
                    if (dep.isHash() && mod.get(dep.getSHA1()) == null && retailSHA1s.contains(dep.getSHA1())) { refsOk = false; System.out.println("  dangling " + row.getPath() + " -> " + dep); }
                }
            }
            if (row.getPath().endsWith(".plan"))
            {
                plans++;
                RPlan plan = new SerializedResource(data).loadResource(RPlan.class);
                var details = plan.inventoryData;
                check("ATBR Shirt".equals(details.userCreatedDetails.name) && "One size fits all".equals(details.userCreatedDetails.description)
                      && details.titleKey == 0 && details.type.contains(InventoryObjectType.COSTUME)
                      && "grevlar".equals(String.valueOf(details.creator)) && details.icon != null && details.icon.isHash()
                      && mod.get(details.icon.getSHA1()) != null, row.getPath() + ": details, creator, own icon");
            }
        }
        check(plans == 5, "5 shirt plans in the mod");
        check(noRetailGUIDs, "every row has a new GUID (the game's shirts aren't overridden)");
        check(customPaths, "every row under custom/shirts");
        check(refsOk, "every reference inside the mod is by hash and resolves");
        check(noRetailBytes, "the base and logo textures were replaced (old ones gone)");

        // New textures: same size as the originals, PS4 GTF.
        for (ChileShirt.Texture original : List.of(scan.base(), scan.logo()))
        {
            FileDBRow row = null;
            for (FileDBRow r : mod) if (r.getPath().endsWith(original == scan.base() ? "_base.tex" : "_logo.tex")) row = r;
            byte[] data = row == null ? null : mod.extract(row.getSHA1());
            boolean ok = data != null && new String(data, 0, 4).equals("GTF ");
            if (ok)
            {
                BufferedImage image = new RTexture(data).getImage();
                ok = image.getWidth() == original.width() && image.getHeight() == original.height();
            }
            check(ok, (original == scan.base() ? "base" : "logo") + " texture: GTF, " + original.width() + "x" + original.height());
        }

        // --no-logo keeps the print.
        ChileShirt.Request noLogo = new ChileShirt.Request();
        noLogo.base = request.base;
        noLogo.logoTexture = -1;
        ModTemplates.Output kept = ChileShirt.build(noLogo, scan);
        boolean hasLogo = false;
        for (FileDBRow r : kept.mod()) hasLogo |= r.getPath().endsWith("_logo.tex");
        check(!hasLogo && kept.mod().getEntryCount() > 10, "no logo: only the base replaced");

        System.out.println(failures == 0 ? "ALL PASS" : failures + " FAILURE(S)");
        System.exit(failures == 0 ? 0 : 1);
    }

    static boolean scanTexture(ChileShirt.Scan scan, SHA1 sha1)
    {
        for (GUID guid : List.of(scan.base().guid(), scan.logo().guid()))
            if (ResourceSystem.get(guid) instanceof FileDBRow row && row.getSHA1().equals(sha1)) return true;
        return false;
    }
}
