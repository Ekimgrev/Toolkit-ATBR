import cwlib.enums.BoxType;
import cwlib.enums.BrdfPort;
import cwlib.enums.CompressionFlags;
import cwlib.enums.ResourceType;
import cwlib.resources.RGfxMaterial;
import cwlib.structs.gmat.MaterialBox;
import cwlib.structs.gmat.MaterialWire;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.data.GUID;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import toolkit.windows.Toolkit;
import cwlib.singleton.ResourceSystem;
import cwlib.util.Images;
import gr.zdimensions.jsquish.Squish.CompressionType;
import org.joml.Vector4f;
import toolkit.molviewer.MaterialTextures;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Synthetic check (no game files) of which texture a layered material shows: like the Knights of
 * Old dragon, a near-white "dirt" sample is fanned out into several MULTIPLYs with a green diffuse
 * and a BLEND whose mask is a third texture. The green diffuse must win, not the first sample.
 *   java -cp toolkit.jar tests/MolMaterialPick.java
 */
public class MolMaterialPick
{
    static final java.io.PrintStream OUT = System.out;
    static int failures = 0;

    static void check(boolean ok, String what) { OUT.println((ok ? "PASS " : "FAIL ") + what); if (!ok) failures++; }

    /** dirt (port 0) * diffuse (port 1), twice, blended with a mask: the dragon body's layout. */
    static RGfxMaterial layered(byte[] dirt, byte[] diffuse, byte[] mask, Revision revision)
    {
        RGfxMaterial gmat = new RGfxMaterial();
        gmat.textures[0] = new ResourceDescriptor(SHA1.fromBuffer(dirt), ResourceType.TEXTURE);
        gmat.textures[1] = new ResourceDescriptor(SHA1.fromBuffer(diffuse), ResourceType.TEXTURE);
        gmat.textures[2] = new ResourceDescriptor(SHA1.fromBuffer(mask), ResourceType.TEXTURE);
        Vector4f id = new Vector4f(1, 1, 0, 0);
        gmat.boxes.add(new MaterialBox());
        gmat.boxes.add(new MaterialBox(id, 0, 0));
        gmat.boxes.add(new MaterialBox(id, 0, 1));
        MaterialBox mul = new MaterialBox(); mul.type = BoxType.MULTIPLY;
        gmat.boxes.add(mul);
        MaterialBox mul2 = new MaterialBox(); mul2.type = BoxType.MULTIPLY;
        gmat.boxes.add(mul2);
        gmat.boxes.add(new MaterialBox(id, 0, 2));
        MaterialBox blend = new MaterialBox(); blend.type = BoxType.BLEND;
        gmat.boxes.add(blend);
        gmat.wires.add(new MaterialWire(1, 3, 0, 0));
        gmat.wires.add(new MaterialWire(2, 3, 0, 1));
        gmat.wires.add(new MaterialWire(1, 4, 0, 0));
        gmat.wires.add(new MaterialWire(2, 4, 0, 1));
        gmat.wires.add(new MaterialWire(3, 6, 0, 0));
        gmat.wires.add(new MaterialWire(4, 6, 0, 1));
        gmat.wires.add(new MaterialWire(5, 6, 0, 2));
        gmat.wires.add(new MaterialWire(6, 0, 0, BrdfPort.DIFFUSE));
        gmat.shaders = new byte[16][];
        for (int i = 0; i < gmat.shaders.length; ++i) gmat.shaders[i] = new byte[0];
        return gmat;
    }

    static byte[] tex(int argb) throws Exception
    {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) image.setRGB(x, y, argb);
        return Images.toTEX(image, CompressionType.DXT1, false, true);
    }

    public static void main(String[] args) throws Exception
    {
        Revision revision = new Revision(Revision.LBP1_FINAL_REVISION);
        Path dir = Files.createTempDirectory("mol-pick");
        byte[] dirt = tex(0xFFEEEEEE), green = tex(0xFF30C040), mask = tex(0xFF808080);
        RGfxMaterial gmat = new RGfxMaterial();
        gmat.textures[0] = new ResourceDescriptor(SHA1.fromBuffer(dirt), ResourceType.TEXTURE);
        gmat.textures[1] = new ResourceDescriptor(SHA1.fromBuffer(green), ResourceType.TEXTURE);
        gmat.textures[2] = new ResourceDescriptor(SHA1.fromBuffer(mask), ResourceType.TEXTURE);
        Vector4f id = new Vector4f(1, 1, 0, 0);
        gmat.boxes.add(new MaterialBox());               // 0 output
        gmat.boxes.add(new MaterialBox(id, 0, 0));       // 1 dirt (first sample, fans out)
        gmat.boxes.add(new MaterialBox(id, 0, 1));       // 2 green diffuse
        MaterialBox mul = new MaterialBox(); mul.type = BoxType.MULTIPLY;
        gmat.boxes.add(mul);                             // 3 dirt * diffuse
        MaterialBox mul2 = new MaterialBox(); mul2.type = BoxType.MULTIPLY;
        gmat.boxes.add(mul2);                            // 4 dirt * diffuse again
        gmat.boxes.add(new MaterialBox(id, 0, 2));       // 5 blend mask
        MaterialBox blend = new MaterialBox(); blend.type = BoxType.BLEND;
        gmat.boxes.add(blend);                           // 6 blend(3, 4, mask)
        gmat.wires.add(new MaterialWire(1, 3, 0, 0));
        gmat.wires.add(new MaterialWire(2, 3, 0, 1));
        gmat.wires.add(new MaterialWire(1, 4, 0, 0));
        gmat.wires.add(new MaterialWire(2, 4, 0, 1));
        gmat.wires.add(new MaterialWire(3, 6, 0, 0));
        gmat.wires.add(new MaterialWire(4, 6, 0, 1));
        gmat.wires.add(new MaterialWire(5, 6, 0, 2));
        gmat.wires.add(new MaterialWire(6, 0, 0, BrdfPort.DIFFUSE));
        gmat.shaders = new byte[16][];
        for (int i = 0; i < gmat.shaders.length; ++i) gmat.shaders[i] = new byte[0];
        Files.write(dir.resolve("layered.gmat"), SerializedResource.compress(gmat, revision, CompressionFlags.USE_NO_COMPRESSION));
        Files.write(dir.resolve("dirt.tex"), dirt);
        Files.write(dir.resolve("green.tex"), green);
        Files.write(dir.resolve("mask.tex"), mask);
        ResourceDescriptor material = new ResourceDescriptor(SHA1.fromBuffer(Files.readAllBytes(dir.resolve("layered.gmat"))), ResourceType.GFX_MATERIAL);

        toolkit.molviewer.TextureSource.Local source = new toolkit.molviewer.TextureSource.Local();
        source.add(dir.toFile());
        MaterialTextures textures = new MaterialTextures(source);
        MaterialTextures.Texture t = textures.get(material);
        check(t != null, "A layered material resolves to a texture");
        int green0 = t == null ? 0 : t.pixels[0] & 0xFFFFFF;
        int g = (green0 >> 8) & 255, r = (green0 >> 16) & 255;
        check(t != null && g > r + 40, "...the coloured diffuse, not the near-white dirt sample or the grey mask (0x" + Integer.toHexString(green0) + ")");

        // A material whose textures are missing is reported, not silently ignored
        toolkit.molviewer.TextureSource.Local only = new toolkit.molviewer.TextureSource.Local();
        Path lone = Files.createDirectories(dir.resolve("lone"));
        Files.copy(dir.resolve("layered.gmat"), lone.resolve("layered.gmat"));
        only.add(lone.toFile());
        MaterialTextures missing = new MaterialTextures(only);
        check(missing.get(material) == null, "With the textures absent nothing is returned");
        MaterialTextures none = new MaterialTextures(new toolkit.molviewer.TextureSource.Local());
        check(none.get(material) == null, "With the material absent nothing is returned");

        // A mod saved as .bin is accepted as a texture source (recognised by its contents)
        cwlib.types.mods.Mod mod = new cwlib.types.mods.Mod();
        mod.add("gamedata/test/layered.gmat", Files.readAllBytes(dir.resolve("layered.gmat")), null);
        mod.add("gamedata/test/dirt.tex", dirt, null);
        mod.add("gamedata/test/green.tex", green, null);
        mod.add("gamedata/test/mask.tex", mask, null);
        File bin = dir.resolve("model.bin").toFile();
        mod.save(bin);
        toolkit.molviewer.TextureSource.Local binSource = new toolkit.molviewer.TextureSource.Local();
        boolean accepted = true;
        try { binSource.add(bin); } catch (IllegalArgumentException ex) { accepted = false; OUT.println("  " + ex.getMessage()); }
        MaterialTextures fromBin = new MaterialTextures(binSource);
        check(accepted && fromBin.get(material) != null, "A Toolkit mod named model.bin is accepted as a texture source and resolves the texture");

        // The diffuse slot holds a LIGHT GREY texture (a user's replacement): structure, not colour, decides.
        byte[] grey = tex(0xFFD0D0CC);
        RGfxMaterial greyMat = layered(dirt, grey, mask, revision);
        Path gdir = Files.createDirectories(dir.resolve("grey"));
        Files.write(gdir.resolve("layered.gmat"), SerializedResource.compress(greyMat, revision, CompressionFlags.USE_NO_COMPRESSION));
        Files.write(gdir.resolve("dirt.tex"), dirt);
        Files.write(gdir.resolve("grey.tex"), grey);
        Files.write(gdir.resolve("mask.tex"), mask);
        ResourceDescriptor greyMaterial = new ResourceDescriptor(SHA1.fromBuffer(Files.readAllBytes(gdir.resolve("layered.gmat"))), ResourceType.GFX_MATERIAL);
        toolkit.molviewer.TextureSource.Local gsource = new toolkit.molviewer.TextureSource.Local();
        gsource.add(gdir.toFile());
        MaterialTextures.Texture gt = new MaterialTextures(gsource).get(greyMaterial);
        int gp = gt == null ? 0 : gt.pixels[0] & 0xFFFFFF;
        int gr = (gp >> 16) & 255;
        check(gt != null && gr > 170 && gr < 235, "A light-grey diffuse in the diffuse slot is shown, not the whiter dirt overlay (0x" + Integer.toHexString(gp) + ")");

        // Replacing a texture in a mod through ResourceSystem.replace (Replace..., External Edit)
        // re-points the materials that referenced its old SHA1.
        Mod rmod = new Mod(); // r
        byte[] layeredData = Files.readAllBytes(dir.resolve("layered.gmat"));
        rmod.add("gamedata/test/layered.gmat", layeredData, new GUID(991001));
        rmod.add("gamedata/test/dirt.tex", dirt, new GUID(991002));
        FileEntry greenEntry = rmod.add("gamedata/test/green.tex", green, new GUID(991003));
        rmod.add("gamedata/test/mask.tex", mask, new GUID(991004));
        File modFile = dir.resolve("replace.mod").toFile();
        rmod.save(modFile);
        toolkit.windows.Toolkit[] tk = { null };
        configurations.Config.path = dir.resolve("config.json");
        configurations.Config.initialize();
        configurations.Config.instance.showWelcome = false;
        configurations.Config.instance.guidReferences = "hash"; // this test is about hash references
        ResourceSystem.GUI_MODE = true;
        java.awt.EventQueue.invokeAndWait(() -> tk[0] = new Toolkit().run(new String[0]));
        Mod[] loaded = { null };
        java.awt.EventQueue.invokeAndWait(() -> { loaded[0] = new Mod(modFile); tk[0].addTab(loaded[0]); tk[0].updateWorkspace(); });
        FileEntry diffuseEntry = null;
        for (FileEntry e : loaded[0]) if (e.getPath().endsWith("green.tex")) diffuseEntry = e;
        SHA1 oldHash = diffuseEntry.getSHA1();
        byte[] blue = tex(0xFF2040E0);
        final FileEntry target = diffuseEntry;
        java.awt.EventQueue.invokeAndWait(() -> ResourceSystem.replace(target, blue));
        boolean gmatUpdated = false;
        for (FileEntry e : loaded[0])
        {
            if (!e.getPath().endsWith(".gmat")) continue;
            for (ResourceDescriptor d : new SerializedResource(loaded[0].extract(e.getSHA1())).getDependencies())
                if (d.getSHA1() != null && d.getSHA1().equals(SHA1.fromBuffer(blue))) gmatUpdated = true;
        }
        check(!target.getSHA1().equals(oldHash) && gmatUpdated,
            "Replacing a texture in a mod (asset browser) updates the material's reference to the new hash");
        toolkit.molviewer.TextureSource.Local msource = new toolkit.molviewer.TextureSource.Local();
        File saved = dir.resolve("replace-saved.mod").toFile();
        loaded[0].save(saved);
        msource.add(saved);
        ResourceDescriptor currentMaterial = material;
        for (FileEntry e : loaded[0])
            if (e.getPath().endsWith(".gmat")) currentMaterial = new ResourceDescriptor(e.getSHA1(), ResourceType.GFX_MATERIAL);
        MaterialTextures.Texture rt = new MaterialTextures(msource).get(currentMaterial);
        int rp = rt == null ? 0 : rt.pixels[0] & 0xFFFFFF;
        check(rt != null && (rp & 255) > ((rp >> 16) & 255) + 40, "...and the viewer shows the replacement (blue) (0x" + Integer.toHexString(rp) + ")");

        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
