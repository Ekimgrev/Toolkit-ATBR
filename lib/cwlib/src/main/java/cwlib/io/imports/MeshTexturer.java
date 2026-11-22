package cwlib.io.imports;

import cwlib.enums.ResourceType;
import cwlib.resources.RGfxMaterial;
import cwlib.resources.RMesh;
import cwlib.structs.gmat.MaterialBox;
import cwlib.structs.gmat.MaterialWire;
import cwlib.structs.mesh.Primitive;
import cwlib.structs.texture.CellGcmTexture;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Gives an imported mesh its own texture without touching any shared game asset: the
 * material the mesh already uses (eg. the screw's PS4 screw.gmat) is copied, the copy's
 * diffuse texture is pointed at a texture made from an image, and the mesh's primitives are
 * pointed at the copy. The copy keeps the original's compiled shaders, so a PS4 material stays
 * a PS4 material. The new texture and material are added to the database as rows of their own
 * (with fresh GUIDs and paths next to the original's), since installing a mod only copies rows.
 */
public final class MeshTexturer
{
    private MeshTexturer() { }

    /** What was added. */
    public record Result(FileDBRow texture, FileDBRow material, ResourceDescriptor materialDescriptor,
                         TextureEncoder.EncodedTexture encoded, ResourceDescriptor replacedTexture,
                         List<String> log) { }

    /**
     * @param database  Mod (or other FileDB) holding the mesh's current material
     * @param mesh      Mesh whose primitives get the new material
     * @param image     Texture image, its UV origin top-left like the game's
     * @param name      Base name for the new rows (eg. the model's file name)
     * @param maxSize   Largest texture side
     */
    public static Result apply(FileDB database, RMesh mesh, BufferedImage image, String name, int maxSize)
    {
        ArrayList<String> log = new ArrayList<>();
        if (mesh.getPrimitives().isEmpty())
            throw new IllegalArgumentException("The mesh has no primitives to texture.");

        ResourceDescriptor baseMaterial = mesh.getPrimitives().get(0).getMaterial();
        FileDBRow baseRow = find(database, baseMaterial);
        byte[] baseData = baseRow != null ? database.extract(baseRow.getSHA1()) : null;
        if (baseData == null)
            throw new IllegalArgumentException("The mesh's material " + baseMaterial + " isn't in " +
                                               "this mod, so it can't be copied. Use a template " +
                                               "whose mod includes its material (eg. the screw).");

        SerializedResource material = new SerializedResource(baseData);
        RGfxMaterial gmat = material.loadResource(RGfxMaterial.class);
        int slot = findDiffuseSlot(gmat);
        ResourceDescriptor oldTexture = gmat.textures[slot];
        if (oldTexture == null)
            throw new IllegalArgumentException("Material " + baseRow.getPath() + " has no diffuse texture to replace.");

        if (gmat.wrapS[slot] != cwlib.enums.TextureWrap.WRAP || gmat.wrapT[slot] != cwlib.enums.TextureWrap.WRAP)
            log.add("Note: the material doesn't repeat this texture (" + gmat.wrapS[slot] + "/" + gmat.wrapT[slot] +
                    "); UVs outside 0-1 will be clamped.");

        // Match the texture being replaced: its PS4 flags and, failing that, the material's path.
        boolean ps4 = baseRow.getPath() != null && baseRow.getPath().startsWith("gamedata_orbis/");
        FileDBRow oldTextureRow = find(database, oldTexture);
        int flags = ps4 ? TextureEncoder.FLAG_PS4 : 0;
        if (oldTextureRow != null)
        {
            byte[] oldTextureData = database.extract(oldTextureRow.getSHA1());
            if (oldTextureData != null && oldTextureData.length > 0x20 &&
                new String(oldTextureData, 0, 4).equals("GTF "))
            {
                CellGcmTexture info = new SerializedResource(oldTextureData).getTextureInfo();
                // Keep its platform bits (bit 1 PS4, bit 2 PS4-only, meaning unknown), drop the
                // normal-map bit since this is a colour texture.
                if (info != null) flags = info.getFlags() & ~0x1;
            }
        }

        TextureEncoder.EncodedTexture encoded = TextureEncoder.encode(image, flags, maxSize);
        log.add(String.format("Texture: %dx%d %s, %d mips, flags 0x%x%s, %d bytes", encoded.width(),
            encoded.height(), encoded.format(), encoded.mips(), encoded.flags(),
            (encoded.flags() & TextureEncoder.FLAG_PS4) != 0 ? " (PS4)" : "", encoded.data().length));

        String safe = name.replaceAll("[^A-Za-z0-9_\\-]+", "_").toLowerCase();
        String root = (ps4 ? "gamedata_orbis" : "gamedata") + "/custom/" + safe + "/";

        SHA1 textureSHA1 = SHA1.fromBuffer(encoded.data());
        FileDBRow textureRow = addRow(database, root + safe + "_diff.tex", encoded.data(), textureSHA1);

        // Use the dependency as the material's table has it (same type as the original slot).
        ResourceDescriptor oldDependency = null;
        for (ResourceDescriptor dependency : material.getDependencies())
            if (sameTarget(dependency, oldTexture)) oldDependency = dependency;
        if (oldDependency == null) oldDependency = oldTexture;
        ResourceDescriptor newTexture = new ResourceDescriptor(textureSHA1, oldDependency.getType());
        material.replaceDependency(oldDependency, newTexture);
        byte[] materialData = material.compress();
        SerializedResource check = new SerializedResource(materialData);
        boolean pointsAtNew = false;
        for (ResourceDescriptor dependency : check.getDependencies())
            if (newTexture.equals(dependency)) pointsAtNew = true;
        if (!pointsAtNew)
            throw new IllegalStateException("Couldn't repoint the copied material at the new texture.");

        SHA1 materialSHA1 = SHA1.fromBuffer(materialData);
        FileDBRow materialRow = addRow(database, root + safe + ".gmat", materialData, materialSHA1);
        ResourceDescriptor newMaterial = new ResourceDescriptor(materialSHA1, ResourceType.GFX_MATERIAL);
        log.add("Material: copy of " + baseRow.getPath() + " with texture slot " + slot + " (" +
                oldTexture + ") replaced");

        for (Primitive primitive : mesh.getPrimitives())
            primitive.setMaterial(newMaterial);

        return new Result(textureRow, materialRow, newMaterial, encoded, oldTexture, log);
    }

    /**
     * The texture slot sampled by the box wired into the output's diffuse port (port 0 of
     * box 0), or slot 0.
     */
    public static int findDiffuseSlot(RGfxMaterial gmat)
    {
        for (MaterialWire wire : gmat.wires)
        {
            if (wire.boxTo != 0 || wire.portTo != 0) continue;
            if (wire.boxFrom < 0 || wire.boxFrom >= gmat.boxes.size()) continue;
            MaterialBox box = gmat.boxes.get(wire.boxFrom);
            if (!box.isTexture()) continue;
            int slot = box.getParameters()[5];
            if (slot >= 0 && slot < gmat.textures.length && gmat.textures[slot] != null)
                return slot;
        }
        return 0;
    }

    private static boolean sameTarget(ResourceDescriptor a, ResourceDescriptor b)
    {
        if (a.isGUID() && b.isGUID()) return a.getGUID().equals(b.getGUID());
        return a.getSHA1() != null && a.getSHA1().equals(b.getSHA1());
    }

    private static FileDBRow find(FileDB database, ResourceDescriptor descriptor)
    {
        if (descriptor == null) return null;
        if (descriptor.isGUID()) return database.get(descriptor.getGUID());
        return descriptor.getSHA1() != null ? database.get(descriptor.getSHA1()) : null;
    }

    /**
     * Adds a row with a GUID picked from the data's hash, well above the GUIDs the games use
     * (0x800000-0x17fffff), so two mods made this way are unlikely to clash.
     */
    private static FileDBRow addRow(FileDB database, String path, byte[] data, SHA1 sha1)
    {
        byte[] hash = sha1.getHash();
        long guid = 0x800000L + (((hash[0] & 0xFFL) << 16) | ((hash[1] & 0xFFL) << 8) | (hash[2] & 0xFFL));
        while (database.get(new GUID(guid)) != null) guid++;
        database.add(data);
        FileDBRow row = database.newFileDBRow(path, new GUID(guid));
        row.setSHA1(sha1);
        row.setSize(data.length);
        return row;
    }
}
