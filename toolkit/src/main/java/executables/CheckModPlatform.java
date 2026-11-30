package executables;

import cwlib.enums.ResourceType;
import cwlib.resources.RGfxMaterial;
import cwlib.types.SerializedResource;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * Lists which platform the materials and textures in a Toolkit .mod were made for.
 * GFX materials carry compiled shaders: PS3 ones are Cg binaries ("CGB"), PS4 ones are
 * ORBIS shaders (they contain "Shdr"). A PS3 material installed on PS4 can't be drawn,
 * and overriding a shared GUID (eg. g11166 palette_identity.gmat) with one breaks every
 * object using it. GTF textures re-exported for PS4 have flag bit 1 set, but retail PS4 data
 * also has GTF textures without it (eg. the sandwich's normal map under gamedata/), so a
 * texture's flags are reported, not judged: only Cg materials make a mod "PS3".
 * Plans are also checked with {@link cwlib.util.PlanCheck} (eg. a render mesh with no mesh).
 */
public class CheckModPlatform
{
    public static void main(String[] args)
    {
        if (args.length == 0)
        {
            System.out.println("Usage: java -cp toolkit.jar executables.CheckModPlatform <file.mod> ...\n\n" +
                "Prints every row of each mod with the platform its materials/textures were made for\n" +
                "(PS3: Cg shaders, gamedata/ paths; PS4: ORBIS shaders, gamedata_orbis/ paths).");
            return;
        }
        for (String path : args)
        {
            Mod mod = new Mod(new File(path));
            int ps3 = 0, ps4 = 0, problems = 0;
            System.out.println(path);
            for (FileDBRow row : mod)
            {
                byte[] data = mod.extract(row.getSHA1());
                String verdict = "";
                if (data == null) verdict = "MISSING DATA";
                else
                {
                    String magic = new String(data, 0, Math.min(4, data.length), StandardCharsets.ISO_8859_1);
                    try
                    {
                        if (magic.equals("GMTb"))
                        {
                            SerializedResource resource = new SerializedResource(data);
                            RGfxMaterial material = resource.loadResource(RGfxMaterial.class);
                            int cg = 0, orbis = 0;
                            if (material.shaders != null)
                            {
                                for (byte[] shader : material.shaders)
                                {
                                    String text = new String(shader, StandardCharsets.ISO_8859_1);
                                    if (text.startsWith("CGB")) cg++;
                                    else if (text.contains("Shdr")) orbis++;
                                }
                            }
                            if (cg != 0 && orbis == 0) { verdict = "PS3 material (Cg shaders) - won't draw on PS4"; ps3++; }
                            else if (orbis != 0 && cg == 0) { verdict = "PS4 material (ORBIS shaders)"; ps4++; }
                            else verdict = "material, shaders: " + cg + " Cg / " + orbis + " ORBIS";
                        }
                        else if (magic.equals("GTF "))
                        {
                            int flags = data[0x13] & 0xFF;
                            boolean orbis = (flags & 2) != 0;
                            verdict = String.format("GTF texture, flags 0x%x%s", flags, orbis ?
                                " (PS4 re-export bit)" : " (no PS4 bit; retail PS4 has these too)");
                        }
                        else if (magic.equals("TEX ")) verdict = "TEX (DDS) texture";
                        else
                        {
                            SerializedResource resource = new SerializedResource(data);
                            if (resource.getRevision() == null)
                                verdict = String.format("%s (text resource \"%s\")", resource.getResourceType(), magic);
                            else
                                verdict = String.format("%s rev 0x%x flags %d", resource.getResourceType(),
                                    resource.getRevision().getHead(), resource.getCompressionFlags());
                            if (resource.getResourceType() == ResourceType.VOIP_RECORDING)
                            {
                                byte[] payload = cwlib.io.audio.VoipRecording.payloadOf(data);
                                verdict += String.format(", %d frames", cwlib.io.audio.VoipRecording.inspect(payload).frames());
                                if (!cwlib.io.audio.VoipRecording.isTerminated(payload))
                                {
                                    verdict += "\n      PROBLEM: frames aren't padded like the game's (Speex terminator); " +
                                               "made by an old Toolkit-ATBR encoder; suspected of crashing LBP3 when a Magic Mouth is placed";
                                    problems++;
                                }
                            }
                            if (resource.getResourceType() == ResourceType.PLAN)
                            {
                                for (String problem : cwlib.util.PlanCheck.problems(
                                    resource.loadResource(cwlib.resources.RPlan.class)))
                                {
                                    verdict += "\n      PROBLEM: " + problem;
                                    problems++;
                                }
                            }
                        }
                    }
                    catch (Exception ex) { verdict = magic + " (" + ex.getMessage() + ")"; }
                }
                String folder = row.getPath().startsWith("gamedata_orbis/") ? "  [PS4 path]" :
                    row.getPath().startsWith("gamedata/") ? "  [PS3/shared path]" : "";
                System.out.println(String.format("  g%-8d %s  %s%s", row.getGUID().getValue(), row.getPath(), verdict, folder));
            }
            if (problems != 0)
                System.out.println("  => " + problems + " problem(s) known or suspected to crash the game: don't install this mod.");
            if (ps3 != 0)
                System.out.println("  => " + ps3 + " PS3 (Cg) material(s): they will not draw on LBP3 PS4.");
            else if (ps4 != 0)
                System.out.println("  => PS4 materials only (" + ps4 + " ORBIS gmat(s)).");
            else
                System.out.println("  => No materials in the mod (textures/plans only).");
        }
    }
}
