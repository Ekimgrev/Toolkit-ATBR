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

        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
