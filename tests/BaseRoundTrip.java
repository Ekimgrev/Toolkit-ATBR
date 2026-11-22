import cwlib.types.SerializedResource; import cwlib.resources.*; import cwlib.io.serializer.SerializationData; import java.nio.file.*; import java.util.*;
/** BaseRoundTrip <file>...: re-serialises meshes/plans and compares the decompressed payload and the dependency set with the original. */
public class BaseRoundTrip { public static void main(String[] a) throws Exception { int bad = 0; for (String f : a) {
 byte[] d = Files.readAllBytes(Path.of(f)); SerializedResource r = new SerializedResource(d); byte[] out;
 switch (r.getResourceType()) {
  case MESH -> out = SerializedResource.compress(r.loadResource(RMesh.class).build(r.getRevision(), r.getCompressionFlags()));
  case PLAN -> { RPlan p = r.loadResource(RPlan.class); p.setThings(p.getThings()); out = SerializedResource.compress(p.build(r.getRevision(), r.getCompressionFlags())); }
  default -> { System.out.println("skip " + f); continue; } }
 SerializedResource o = new SerializedResource(out);
 boolean payload = Arrays.equals(r.getStream().getBuffer(), o.getStream().getBuffer());
 boolean deps = new HashSet<>(Arrays.asList(r.getDependencies())).equals(new HashSet<>(Arrays.asList(o.getDependencies())));
 boolean file = Arrays.equals(d, out);
 System.out.printf("%s %s: payload %s, dependencies %s, whole file %s%n", r.getResourceType(), f, payload ? "identical" : "DIFFERENT", deps ? "same set" : "DIFFERENT", file ? "identical" : "differs (dependency order)");
 if (!payload || !deps) bad++; }
 System.out.println(bad == 0 ? "ROUND TRIP OK" : bad + " FAILED"); } }
