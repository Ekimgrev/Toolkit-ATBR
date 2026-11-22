package cwlib.io.imports;

import cwlib.io.imports.MeshGeometry.Group;
import cwlib.io.imports.MeshGeometry.Vertex;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Minimal Wavefront OBJ reader.
 * <p>
 * Supports v/vt/vn, polygonal faces (fan triangulated), negative indices
 * and usemtl groups. Texture coordinates are flipped on V (1 - v) to undo
 * the flip done by {@link cwlib.io.exports.MeshExporter.OBJ}.
 */
public class ObjReader
{
    public static MeshGeometry read(Path path) throws IOException
    {
        return read(Files.readAllLines(path, StandardCharsets.UTF_8));
    }

    public static MeshGeometry read(List<String> lines)
    {
        ArrayList<Vector3f> positions = new ArrayList<>();
        ArrayList<Vector3f> normals = new ArrayList<>();
        ArrayList<Vector2f> uvs = new ArrayList<>();

        MeshGeometry geometry = new MeshGeometry();
        Group group = null;
        HashMap<Group, HashMap<String, Integer>> lookups = new HashMap<>();

        boolean anyUV = false, missingNormal = false;

        for (int lineNumber = 1; lineNumber <= lines.size(); ++lineNumber)
        {
            String raw = lines.get(lineNumber - 1);
            String line = raw.trim();
            int comment = line.indexOf('#');
            if (comment != -1) line = line.substring(0, comment).trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split("\\s+");
            try
            {
                switch (parts[0])
                {
                    case "v":
                        positions.add(new Vector3f(Float.parseFloat(parts[1]),
                            Float.parseFloat(parts[2]), Float.parseFloat(parts[3])));
                        break;
                    case "vn":
                        normals.add(MeshGeometry.cleanNormal(new Vector3f(Float.parseFloat(parts[1]),
                            Float.parseFloat(parts[2]), Float.parseFloat(parts[3]))));
                        break;
                    case "vt":
                    {
                        float u = Float.parseFloat(parts[1]);
                        float v = parts.length > 2 ? Float.parseFloat(parts[2]) : 0.0f;
                        uvs.add(new Vector2f(u, 1.0f - v));
                        break;
                    }
                    case "usemtl":
                        group = geometry.getGroup(line.substring(6).trim());
                        break;
                    case "f":
                    {
                        if (group == null) group = geometry.getGroup("");
                        HashMap<String, Integer> lookup =
                            lookups.computeIfAbsent(group, k -> new HashMap<>());
                        int[] face = new int[parts.length - 1];
                        for (int i = 1; i < parts.length; ++i)
                        {
                            String[] idx = parts[i].split("/", -1);
                            int vi = resolve(idx[0], positions.size());
                            int ti = idx.length > 1 && !idx[1].isEmpty() ?
                                resolve(idx[1], uvs.size()) : -1;
                            int ni = idx.length > 2 && !idx[2].isEmpty() ?
                                resolve(idx[2], normals.size()) : -1;
                            if (ti != -1) anyUV = true;
                            if (ni == -1) missingNormal = true;

                            String key = vi + "/" + ti + "/" + ni;
                            Integer local = lookup.get(key);
                            if (local == null)
                            {
                                Vertex vertex = new Vertex();
                                vertex.sortKey = vi;
                                vertex.position = new Vector3f(positions.get(vi));
                                if (ni != -1 && normals.get(ni) != null)
                                    vertex.normal = new Vector3f(normals.get(ni));
                                if (ti != -1) vertex.uvs[0] = new Vector2f(uvs.get(ti));
                                local = group.vertices.size();
                                group.vertices.add(vertex);
                                lookup.put(key, local);
                            }
                            face[i - 1] = local;
                        }
                        for (int i = 1; i + 1 < face.length; ++i)
                            group.triangles.add(new int[] { face[0], face[i], face[i + 1] });
                        break;
                    }
                    default:
                        // o, g, s, mtllib, l, p... are ignored
                        break;
                }
            }
            catch (RuntimeException ex)
            {
                throw new IllegalArgumentException("OBJ line " + lineNumber + " (\"" + line + "\"): " +
                                      (ex.getMessage() != null ? ex.getMessage() : ex.toString()), ex);
            }
        }

        geometry.groups.values().removeIf(g -> g.triangles.isEmpty());
        geometry.uvChannels = anyUV ? 1 : 0;
        geometry.hasNormals = !missingNormal;
        geometry.hasSkinning = false;
        return geometry;
    }

    private static int resolve(String token, int size)
    {
        int index = Integer.parseInt(token);
        return index < 0 ? size + index : index - 1;
    }
}
