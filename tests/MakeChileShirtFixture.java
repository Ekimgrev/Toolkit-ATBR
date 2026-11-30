import cwlib.types.mods.Mod; import cwlib.types.databases.*; import cwlib.types.archives.FileArchive; import cwlib.types.data.*; import cwlib.types.*; import java.io.File; import java.nio.file.*; import java.util.*;
/**
 * Stand-in LBP3 game data for tests/ChileShirtFromGameData.java, made from your own profile copies
 * of the LBP Loves Chile shirts (eg. a profile restore exported as mods), plus one other costume as a
 * decoy. Hash references are turned back into row GUIDs (the game's form). Plan paths are made up
 * (the real ones aren't known), so the template's search can't rely on them. Keep the output
 * OUTSIDE the repo:
 * <pre>
 * java -cp toolkit.jar tests/MakeChileShirtFixture.java <out-dir> costumes-torso-01.mod costumes-torso-02.mod
 * </pre>
 * Or, from Export > Mod > Hash exports of the retail shirts (every row, real GUIDs and paths):
 * <pre>
 * java -cp toolkit.jar tests/MakeChileShirtFixture.java --all <out-dir> cos_chileshirt_shirt*_torso.mod [decoy.mod]
 * </pre>
 */
public class MakeChileShirtFixture { public static void main(String[] a) throws Exception {
 if (a[0].equals("--all")) { all(a); return; }
 Path out = Path.of(a[0]); Files.createDirectories(out);
 String[][] pick = { {a[1], "3c4a915279676dacabbe2023b0b9c5fe7aaf3561", "a7c2fcd1938f9a7639f670c782dbcae3aec19612"}, {a[2], "e919a7deec2ba9d6bc76dab119c9a4d2b0e8ab47","b66b1294e3f080af81f704516d152ddd6c5770e3","7d208f59d6ad75e61d09972accbf755cf871c6e7","82bdf3703fc11df654a746ed7356a67f47a8bda0"} };
 FileDB map = new FileDB(0x01480100); File farcFile = out.resolve("data.farc").toFile(); Files.write(farcFile.toPath(), new byte[]{0,0,0,0,0x46,0x41,0x52,0x43}); FileArchive farc = new FileArchive(farcFile);
 int n = 0;
 for (String[] p : pick) { Mod mod = new Mod(new File(p[0])); Map<SHA1, GUID> guids = new HashMap<>(); for (FileDBRow r : mod) guids.put(r.getSHA1(), r.getGUID());
  for (int i = 1; i < p.length; i++) { ArrayDeque<SHA1> q = new ArrayDeque<>(); q.add(new SHA1(p[i])); Set<SHA1> seen = new HashSet<>();
   while (!q.isEmpty()) { SHA1 s = q.poll(); if (!seen.add(s)) continue; FileDBRow r = mod.get(s); byte[] d = mod.extract(s); if (r == null || d == null) continue;
    if (d.length > 4 && d[3] == 'b') { var res = new SerializedResource(d); for (var dep : res.getDependencies()) if (dep.isHash()) q.add(dep.getSHA1()); }
    if (map.get(r.getGUID()) != null) continue;
    byte[] g = gameForm(d, guids); String path = r.getPath().endsWith(".plan") ? "gamedata/lbp3/costumes/torso/item_" + (n++) + ".plan" : "gamedata_orbis/" + r.getPath();
    map.newFileDBRow(path, r.getGUID()).setDetails(g); farc.add(g); } } }
 map.save(out.resolve("blurayguids.map").toFile()); farc.save(); System.out.println("rows " + map.getEntryCount()); }
 static void all(String[] a) throws Exception {
  Path out = Path.of(a[1]); Files.createDirectories(out);
  FileDB map = new FileDB(0x01480100); File farcFile = out.resolve("data.farc").toFile(); Files.write(farcFile.toPath(), new byte[]{0,0,0,0,0x46,0x41,0x52,0x43}); FileArchive farc = new FileArchive(farcFile);
  for (int i = 2; i < a.length; i++) { Mod mod = new Mod(new File(a[i])); Map<SHA1, GUID> guids = new HashMap<>(); for (FileDBRow r : mod) guids.put(r.getSHA1(), r.getGUID());
   for (FileDBRow r : mod) { if (map.get(r.getGUID()) != null) continue; byte[] d = mod.extract(r.getSHA1()); if (d == null) continue; byte[] g = gameForm(d, guids); map.newFileDBRow(r.getPath(), r.getGUID()).setDetails(g); farc.add(g); } }
  map.save(out.resolve("blurayguids.map").toFile()); farc.save(); System.out.println("rows " + map.getEntryCount()); }
 static byte[] gameForm(byte[] data, Map<SHA1, GUID> guids) { if (data.length < 4 || data[3] != 'b') return data; SerializedResource r; try { r = new SerializedResource(data); } catch (Exception e) { return data; }
  boolean ch = false; for (var dep : r.getDependencies()) { if (dep == null || !dep.isHash() || !guids.containsKey(dep.getSHA1())) continue; r.replaceDependency(dep, new ResourceDescriptor(guids.get(dep.getSHA1()), dep.getType())); ch = true; }
  return ch ? r.compress(r.getStream().getBuffer()) : data; } }
