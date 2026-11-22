import cwlib.types.mods.Mod; import cwlib.types.databases.FileDBRow; import cwlib.types.SerializedResource; import cwlib.types.data.ResourceDescriptor;
import cwlib.resources.*; import cwlib.enums.ResourceType; import java.io.File;
/** TemplateCheck <mod>...: reloads each mod and parses every row; every hash dependency must be in the mod. */
public class TemplateCheck { public static void main(String[] a) throws Exception { int bad = 0;
 for (String f : a) { Mod m = new Mod(new File(f)); System.out.println(f + ": " + m.getEntryCount() + " rows, title \"" + m.getConfig().title + "\" author \"" + m.getConfig().author + "\" desc \"" + m.getConfig().description + "\" icon " + (m.getIcon() != null));
  for (FileDBRow r : m) { byte[] d = m.extract(r.getSHA1()); if (d == null) { System.out.println("  MISSING " + r.getPath()); bad++; continue; }
   String magic = new String(d, 0, 4); String what;
   try {
    if (magic.equals("GTF ")) { var img = new RTexture(d).getImage(); what = "texture " + img.getWidth() + "x" + img.getHeight(); }
    else { SerializedResource s = new SerializedResource(d); ResourceType t = s.getResourceType(); what = String.valueOf(t);
     if (t == ResourceType.PLAN) { RPlan p = s.loadResource(RPlan.class); what += " things=" + p.getThings().length + " type=" + p.inventoryData.type + " name=\"" + (p.inventoryData.userCreatedDetails == null ? null : p.inventoryData.userCreatedDetails.name) + "\""; }
     else if (t == ResourceType.MESH) { RMesh mesh = s.loadResource(RMesh.class); what += " verts=" + mesh.getNumVerts(); }
     else if (t == ResourceType.GFX_MATERIAL) { RGfxMaterial g = s.loadResource(RGfxMaterial.class); what += " boxes=" + g.boxes.size(); }
     ResourceDescriptor[] deps = s.getDependencies(); if (deps != null) for (ResourceDescriptor dep : deps) {
      if (dep.isHash() && m.get(dep.getSHA1()) == null) { System.out.println("  " + r.getPath() + " -> MISSING hash " + dep); bad++; }
      if (dep.isGUID() && m.get(dep.getGUID()) == null) System.out.println("  " + r.getPath() + " -> retail GUID " + dep + " (from the game)"); } }
   } catch (Exception ex) { what = "FAILED " + ex; bad++; }
   System.out.println("  g" + r.getGUID().getValue() + " " + r.getPath() + ": " + what); } }
 System.out.println(bad == 0 ? "ALL OK" : bad + " PROBLEM(S)"); if (bad != 0) System.exit(1); } }
