import cwlib.enums.CellGcmEnumForGtf;
import cwlib.io.imports.MeshTexturer;
import cwlib.io.imports.TextureEncoder;
import cwlib.resources.RGfxMaterial;
import cwlib.resources.RMesh;
import cwlib.resources.RTexture;
import cwlib.types.SerializedResource;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;

/**
 * Checks the texture encoder (retail GTF layout) and, given a mod with a PS4 mesh such as the
 * screw decoration, that MeshTexturer copies its material onto a new texture without touching
 * the original rows.
 *
 * Run: java -cp toolkit.jar tests/TextureTest.java [screw.mod meshGuid]
 */
public class TextureTest
{
    private static int failures = 0;

    private static void check(boolean ok, String what)
    {
        if (!ok) failures++;
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
    }

    public static void main(String[] args) throws Exception
    {
        // 96x40 opaque gradient: scaled to 64x32, mips 64x32 .. 1x1 = 7 levels.
        BufferedImage image = new BufferedImage(96, 40, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 40; ++y)
            for (int x = 0; x < 96; ++x)
                image.setRGB(x, y, 0xFF000000 | ((x * 255 / 95) << 16) | ((y * 255 / 39) << 8) | 0x40);
        TextureEncoder.EncodedTexture encoded = TextureEncoder.encode(image, TextureEncoder.FLAG_PS4, 1024);
        SerializedResource resource = new SerializedResource(encoded.data());
        var info = resource.getTextureInfo();
        check(new String(encoded.data(), 0, 4).equals("GTF "), "GTF magic");
        check(info.getFormat() == CellGcmEnumForGtf.DXT1 && info.getWidth() == 64 &&
              info.getHeight() == 32 && info.getMipCount() == 7, "DXT1 64x32, 7 mips: " +
              info.getFormat() + " " + info.getWidth() + "x" + info.getHeight() + " " + info.getMipCount());
        check(info.getFlags() == TextureEncoder.FLAG_PS4, "PS4 flag bit 1");
        int chain = 0;
        for (int w = 64, h = 32; ; w = Math.max(1, w / 2), h = Math.max(1, h / 2))
        {
            chain += Math.max(1, (w + 3) / 4) * Math.max(1, (h + 3) / 4) * 8;
            if (w == 1 && h == 1) break;
        }
        check(resource.getStream().getLength() == ((chain + 127) & ~127),
            "payload is the mip chain padded to 128 bytes (" + resource.getStream().getLength() + ")");
        BufferedImage decoded = new RTexture(encoded.data()).getImage();
        int rgb = decoded.getRGB(63, 0);
        check(((rgb >> 16) & 0xFF) > 230 && ((rgb >> 8) & 0xFF) < 30, "decodes back (top-right is red)");

        BufferedImage alpha = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        alpha.setRGB(0, 0, 0x80FFFFFF);
        check(TextureEncoder.encode(alpha, 0, 1024).format() == CellGcmEnumForGtf.DXT5, "transparency -> DXT5");

        if (args.length >= 2)
        {
            Mod mod = new Mod(new File(args[0]));
            FileDBRow meshRow = mod.get(Long.parseLong(args[1]));
            RMesh mesh = new SerializedResource(mod.extract(meshRow.getSHA1())).loadResource(RMesh.class);
            var oldMaterial = mesh.getPrimitives().get(0).getMaterial();
            FileDBRow oldMaterialRow = oldMaterial.isGUID() ? mod.get(oldMaterial.getGUID()) : mod.get(oldMaterial.getSHA1());
            var oldMaterialSHA1 = oldMaterialRow.getSHA1();
            int rows = mod.getEntryCount();

            MeshTexturer.Result result = MeshTexturer.apply(mod, mesh, image, "test model", 1024);
            check(mod.getEntryCount() == rows + 2, "two rows added");
            check(oldMaterialRow.getSHA1().equals(oldMaterialSHA1), "original material untouched");
            check(result.texture().getPath().startsWith("gamedata_orbis/custom/test_model/") &&
                  result.material().getPath().endsWith("test_model.gmat"), "PS4 paths: " + result.material().getPath());
            check(result.encoded().flags() != 0 && (result.encoded().flags() & 1) == 0, "texture flags follow the original (minus bump bit)");
            SerializedResource copy = new SerializedResource(mod.extract(result.material().getSHA1()));
            RGfxMaterial gmat = copy.loadResource(RGfxMaterial.class);
            int slot = MeshTexturer.findDiffuseSlot(gmat);
            check(result.texture().getSHA1().equals(gmat.textures[slot].getSHA1()), "copy's diffuse slot points at the new texture");
            SerializedResource original = new SerializedResource(mod.extract(oldMaterialSHA1));
            check(Arrays.deepEquals(original.loadResource(RGfxMaterial.class).shaders, gmat.shaders), "copy keeps the original shaders");
            check(mesh.getPrimitives().stream().allMatch(p -> p.getMaterial().equals(result.materialDescriptor())),
                "mesh primitives use the copy");
        }

        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILURE(S)");
        System.exit(failures == 0 ? 0 : 1);
    }
}
