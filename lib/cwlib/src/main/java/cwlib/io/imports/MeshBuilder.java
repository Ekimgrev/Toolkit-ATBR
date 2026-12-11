package cwlib.io.imports;

import cwlib.enums.ResourceType;
import cwlib.enums.SkeletonType;
import cwlib.io.imports.MeshGeometry.Group;
import cwlib.io.imports.MeshGeometry.Vertex;
import cwlib.io.streams.MemoryOutputStream;
import cwlib.resources.RMesh;
import cwlib.resources.custom.RBoneSet;
import cwlib.structs.custom.Skeleton;
import cwlib.structs.mesh.Bone;
import cwlib.structs.mesh.Primitive;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import cwlib.util.Bytes;
import cwlib.util.FileIO;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.*;
import java.util.regex.Matcher;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Builds an {@link RMesh} from a {@link MeshGeometry}, optionally using an existing
 * mesh as a template for everything a generic 3D file can't describe
 * (skeleton, materials, mirroring, costume flags, etc).
 */
public class MeshBuilder
{
    /** Default material used by the original importer stash when nothing else is known. */
    public static final long FALLBACK_MATERIAL_GUID = 10803;

    /** A whole token that is a SHA1 reference: h + 40 hex digits (the h is optional). */
    private static final Pattern SHA1_TOKEN = Pattern.compile("(?i)h?([0-9a-f]{40})");
    /** A whole token that is a GUID reference: g + decimal digits. */
    private static final Pattern GUID_TOKEN = Pattern.compile("(?i)g(\\d+)");
    /** Separators between tokens in a material name, eg. "Body.g12345_region2". */
    private static final Pattern TOKEN_SEPARATOR = Pattern.compile("[^0-9A-Za-z]+");
    private static final Pattern REGION_PATTERN = Pattern.compile("(?i)(?<![a-z])region[_\\- ]?(-?\\d+)(?!\\d)");
    private static final long MAX_GUID = 0xFFFFFFFFL;

    public static class Options
    {
        /** Applied to every imported position. */
        public float scale = 1.0f;
        public Vector3f offset = new Vector3f();
        /** Euler rotation in degrees (X, then Y, then Z), applied before scale/offset. */
        public Vector3f rotation = new Vector3f();
        /** Move the bounding box centre to the origin (after rotation/scale/fit). */
        public boolean center = false;
        /**
         * Shift the model so it lies on one side of the origin along an axis, touching 0,
         * eg. "-y" (where retail decorations like the screw stick out of the surface).
         */
        public String sit;

        /** Explicit material name -> GFX_MATERIAL descriptor mapping. */
        public HashMap<String, ResourceDescriptor> materialOverrides = new HashMap<>();
        /** Material used for groups that can't be resolved any other way. */
        public ResourceDescriptor defaultMaterial;
        /** Source bone name -> template bone name. */
        public HashMap<String, String> boneRemap = new HashMap<>();

        /** Assign unresolved faces to the nearest template primitive's material/region. */
        public boolean transferMaterials = true;
        /** Copy skin weights from the nearest template vertex when the source has none. */
        public boolean transferSkin = true;
        /** Built-in skeleton (characters.boneset) used when there's no template. */
        public SkeletonType skeleton;
        /** Ignore source normals and recompute smooth normals. */
        public boolean recalculateNormals = false;
        /**
         * If above 0, uniformly rescale the model (after scale/offset) so its largest
         * dimension is this many game units.
         */
        public float fitSize = 0.0f;
        /** Rescale the model so its largest dimension matches the template's. */
        public boolean fitToTemplate = false;
        /** Generate box-projected UVs when the source has none. */
        public boolean generateUVs = true;
        /**
         * Pad the vertex count to a multiple of 8 with copies of the first vertex in front,
         * like retail meshes (eg. LBP3 PS4 screws.mol: 152 vertices, the primitive starting
         * at vertex 3) and the upstream Java importer.
         */
        public boolean padVertices = true;
        /**
         * Write the edge list retail meshes carry after the indices: one quad
         * (a, b, b + numVerts, a + numVerts) per distinct triangle edge.
         */
        public boolean generateEdges = true;
    }

    /**
     * Rigid pieces parented to a bone in the source file (GltfReader) are put back on the same
     * bone of the template: file bone space -> template bone bind pose. The file's skeleton can
     * sit somewhere else than the template's (eg. Blender drops the root's scale, which moved
     * a Sackboy skeleton's head 44 units up), and a piece lined up against that skeleton would
     * otherwise end up floating above the head.
     */
    static void retargetAttached(MeshGeometry geometry, Bone[] bones)
    {
        HashMap<String, Bone> lookup = new HashMap<>();
        for (Bone bone : bones) lookup.putIfAbsent(bone.getName(), bone);
        for (Group group : geometry.groups.values())
            for (Vertex vertex : group.vertices)
            {
                if (vertex.attachBone == null || vertex.attachPosition == null) continue;
                Bone bone = lookup.get(vertex.attachBone);
                if (bone == null) continue;
                vertex.position = bone.skinPoseMatrix.transformPosition(new Vector3f(vertex.attachPosition));
                if (vertex.normal != null && vertex.attachNormal != null)
                    vertex.normal = MeshGeometry.cleanNormal(
                        bone.skinPoseMatrix.transformDirection(new Vector3f(vertex.attachNormal)));
                vertex.attachBone = null;
            }
    }

    /** Largest dimension of a set of points' bounding box. */
    private static float getMaxDimension(Iterable<Vector3f> points)
    {
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        for (Vector3f p : points) { min.min(p); max.max(p); }
        if (!Float.isFinite(min.x)) return 0.0f;
        Vector3f size = new Vector3f(max).sub(min);
        return Math.max(size.x, Math.max(size.y, size.z));
    }

    private static ArrayList<Vector3f> getPositions(MeshGeometry geometry)
    {
        ArrayList<Vector3f> points = new ArrayList<>();
        for (Group group : geometry.groups.values())
            for (Vertex vertex : group.vertices) points.add(vertex.position);
        return points;
    }

    /**
     * Box-projects UVs for models without texture coordinates: each vertex is projected
     * along the dominant axis of its normal (or its direction from the centre), scaled by
     * the largest dimension so the aspect is kept and everything lands in 0..1.
     * Without this every UV is (0, 0), which samples a single texel of the material.
     */
    private static void generateBoxUVs(MeshGeometry geometry)
    {
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        for (Vector3f p : getPositions(geometry)) { min.min(p); max.max(p); }
        Vector3f size = new Vector3f(max).sub(min);
        float dim = Math.max(1e-6f, Math.max(size.x, Math.max(size.y, size.z)));
        Vector3f centre = new Vector3f(min).add(max).mul(0.5f);
        for (Group group : geometry.groups.values())
        {
            for (Vertex vertex : group.vertices)
            {
                Vector3f d = vertex.normal != null ? vertex.normal : new Vector3f(vertex.position).sub(centre);
                Vector3f p = new Vector3f(vertex.position).sub(min).div(dim);
                float ax = Math.abs(d.x), ay = Math.abs(d.y), az = Math.abs(d.z);
                Vector2f uv;
                if (ax >= ay && ax >= az) uv = new Vector2f(d.x >= 0 ? 1.0f - p.z : p.z, 1.0f - p.y);
                else if (ay >= az) uv = new Vector2f(p.x, d.y >= 0 ? p.z : 1.0f - p.z);
                else uv = new Vector2f(d.z >= 0 ? p.x : 1.0f - p.x, 1.0f - p.y);
                vertex.uvs[0] = uv;
            }
        }
        geometry.uvChannels = 1;
    }

    private record PrimitiveKey(ResourceDescriptor material, int region) { }

    private static class OutGroup
    {
        final PrimitiveKey key;
        final ArrayList<Vertex> vertices = new ArrayList<>();
        final ArrayList<int[]> triangles = new ArrayList<>();
        final HashMap<Vertex, Integer> lookup = new HashMap<>();

        OutGroup(PrimitiveKey key) { this.key = key; }

        void sortVertices()
        {
            ArrayList<Vertex> sorted = new ArrayList<>(this.vertices);
            sorted.sort(Comparator.comparingLong(v -> v.sortKey));
            HashMap<Vertex, Integer> remap = new HashMap<>();
            for (int i = 0; i < sorted.size(); ++i) remap.put(sorted.get(i), i);
            for (int[] triangle : this.triangles)
                for (int k = 0; k < 3; ++k)
                    triangle[k] = remap.get(this.vertices.get(triangle[k]));
            this.vertices.clear();
            this.vertices.addAll(sorted);
            this.lookup.clear();
            this.lookup.putAll(remap);
        }

        int add(Vertex vertex)
        {
            return this.lookup.computeIfAbsent(vertex, v -> {
                this.vertices.add(v);
                return this.vertices.size() - 1;
            });
        }
    }

    public final ArrayList<String> warnings = new ArrayList<>();
    private final Options options;

    public MeshBuilder(Options options)
    {
        this.options = options == null ? new Options() : options;
    }

    private void warn(String message)
    {
        this.warnings.add(message);
        System.err.println("[MeshBuilder] " + message);
    }

    /**
     * Result of looking for a resource reference in a material name.
     *
     * @param descriptor The reference found, or null
     * @param warnings   Tokens that looked like references but were invalid (eg. g0, a GUID
     *                   bigger than 32 bits, an all-zero SHA1) and were ignored
     */
    public record ReferenceMatch(ResourceDescriptor descriptor, List<String> warnings) { }

    /**
     * Looks for a g&lt;guid&gt; or h&lt;sha1&gt; reference in a material name. Only whole tokens
     * count (the name is split on anything that isn't a letter or digit), so names like
     * "g0m0", "Material.001", "signage" or "mesh_g123abc" never match. Tokens that are
     * shaped like a reference but out of range are ignored with a warning instead of throwing,
     * and the caller falls back to normal material resolution.
     */
    public static ReferenceMatch findMaterialReference(String name)
    {
        ArrayList<String> warnings = new ArrayList<>();
        if (name == null || name.isBlank()) return new ReferenceMatch(null, warnings);
        for (String token : TOKEN_SEPARATOR.split(name))
        {
            if (token.isEmpty()) continue;
            try
            {
                ResourceDescriptor descriptor = parseReferenceToken(token);
                if (descriptor != null) return new ReferenceMatch(descriptor, warnings);
            }
            catch (IllegalArgumentException ex)
            {
                warnings.add("Material name \"" + name + "\": ignored \"" + token + "\" (" +
                             ex.getMessage() + ")");
            }
        }
        return new ReferenceMatch(null, warnings);
    }

    /**
     * @return The reference in a material name, or null (never throws)
     */
    public static ResourceDescriptor parseMaterialName(String name)
    {
        return findMaterialReference(name).descriptor();
    }

    /**
     * Parses a value that must be exactly a material reference (eg. a command line argument).
     *
     * @throws IllegalArgumentException with a description of what's wrong
     */
    public static ResourceDescriptor parseMaterialReference(String value)
    {
        String token = value == null ? "" : value.trim();
        ResourceDescriptor descriptor;
        try { descriptor = parseReferenceToken(token); }
        catch (IllegalArgumentException ex)
        {
            throw new IllegalArgumentException("\"" + value + "\" is not a valid material reference: " +
                                               ex.getMessage());
        }
        if (descriptor == null)
            throw new IllegalArgumentException("\"" + value + "\" is not a material reference " +
                                               "(expected g<guid> or h<sha1>)");
        return descriptor;
    }

    /**
     * @return The reference if the whole token is shaped like one, null if it isn't
     * @throws IllegalArgumentException if it's shaped like one but invalid
     */
    private static ResourceDescriptor parseReferenceToken(String token)
    {
        Matcher sha1 = SHA1_TOKEN.matcher(token);
        if (sha1.matches())
        {
            String hex = sha1.group(1).toLowerCase();
            if (hex.chars().allMatch(c -> c == '0'))
                throw new IllegalArgumentException("all-zero SHA1");
            return new ResourceDescriptor("h" + hex, ResourceType.GFX_MATERIAL);
        }
        Matcher guid = GUID_TOKEN.matcher(token);
        if (guid.matches())
        {
            String digits = guid.group(1).replaceFirst("^0+(?=\\d)", "");
            long value = digits.length() > 10 ? -1 : Long.parseLong(digits);
            if (value <= 0 || value > MAX_GUID)
                throw new IllegalArgumentException("GUID must be between 1 and " + MAX_GUID);
            return new ResourceDescriptor(value, ResourceType.GFX_MATERIAL);
        }
        return null;
    }

    private Integer parseRegion(String name)
    {
        if (name == null) return null;
        Matcher matcher = REGION_PATTERN.matcher(name);
        if (!matcher.find()) return null;
        try { return Integer.parseInt(matcher.group(1)); }
        catch (NumberFormatException ex)
        {
            warn("Material name \"" + name + "\": ignored region \"" + matcher.group(1) +
                 "\" (out of range)");
            return null;
        }
    }

    /**
     * Builds the mesh.
     *
     * @param geometry    Source geometry
     * @param template    Optional template mesh (eg. the original .mol being replaced)
     * @param customBones Optional skeleton read from the source file, used without template
     * @return Built mesh
     */
    public RMesh build(MeshGeometry geometry, RMesh template, Bone[] customBones)
    {
        if (geometry.getTriangleCount() == 0)
            throw new IllegalArgumentException("Model doesn't contain any triangles!");

        if (template != null) retargetAttached(geometry, template.getBones());

        for (Group group : geometry.groups.values())
            for (Vertex vertex : group.vertices)
            {
                if (this.options.rotation.lengthSquared() != 0.0f)
                {
                    org.joml.Quaternionf q = new org.joml.Quaternionf().rotateXYZ(
                        (float) Math.toRadians(this.options.rotation.x),
                        (float) Math.toRadians(this.options.rotation.y),
                        (float) Math.toRadians(this.options.rotation.z));
                    q.transform(vertex.position);
                    if (vertex.normal != null) q.transform(vertex.normal);
                }
                vertex.position.mul(this.options.scale).add(this.options.offset);
            }

        // Size checks. LBP units are large: a layer is ~100 units thick, Sackboy is roughly
        // 80 units tall, so a model exported in metres/inches can end up a speck in game.
        float modelSize = getMaxDimension(getPositions(geometry));
        float templateSize = template != null && template.getNumVerts() != 0 ?
            getMaxDimension(java.util.Arrays.asList(template.getVertices())) : 0.0f;
        float fit = this.options.fitSize > 0.0f ? this.options.fitSize :
            (this.options.fitToTemplate ? templateSize : 0.0f);
        if (this.options.fitToTemplate && this.options.fitSize <= 0.0f && templateSize <= 0.0f)
            warn("Fit to template requested, but there is no template geometry to fit to.");
        if (fit > 0.0f && modelSize > 0.0f)
        {
            float factor = fit / modelSize;
            // Scale about the model's own centre so it stays where it was placed. Scaling about
            // the origin (the feet, for a costume) also moved it by (factor - 1) x its position,
            // so a horn fitted to a helmet's size floated far above the head.
            Vector3f fitMin = new Vector3f(Float.POSITIVE_INFINITY), fitMax = new Vector3f(Float.NEGATIVE_INFINITY);
            for (Vector3f p : getPositions(geometry)) { fitMin.min(p); fitMax.max(p); }
            Vector3f pivot = fitMin.add(fitMax).mul(0.5f);
            for (Group group : geometry.groups.values())
                for (Vertex vertex : group.vertices)
                    vertex.position.sub(pivot).mul(factor).add(pivot);
            ResourceSystemLog.println(String.format("Rescaled model by %.4f about its centre (%.3f -> %.3f units).",
                factor, modelSize, fit));
            if (this.options.fitSize <= 0.0f && (factor > 1.5f || factor < 1.0f / 1.5f))
                warn(String.format("Fit to template rescaled the model by %.2fx to match the template's largest side. " +
                                   "If the model was made in the template's own space (eg. a piece modelled around " +
                                   "an exported costume), keep the file's units instead.", factor));
            modelSize = fit;
        }
        else if (templateSize > 0.0f && modelSize > 0.0f &&
                 (modelSize * 8.0f < templateSize || modelSize > templateSize * 8.0f))
            warn(String.format("Model is %.2f units across but the template is %.2f units; it " +
                               "will look %.1fx %s in game. Use --scale %.3f or --fit-template.",
                modelSize, templateSize, Math.max(modelSize / templateSize, templateSize / modelSize),
                modelSize < templateSize ? "smaller" : "bigger", templateSize / modelSize));
        else if (templateSize <= 0.0f && modelSize > 0.0f && modelSize < 10.0f)
            warn(String.format("Model is only %.2f game units across (Sackboy is ~80); it may be " +
                               "too small to see. Use --scale or --fit-size.", modelSize));

        if (this.options.center || this.options.sit != null)
        {
            Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
            for (Vector3f p : getPositions(geometry)) { min.min(p); max.max(p); }
            Vector3f shift = new Vector3f();
            if (this.options.center) shift.set(min).add(max).mul(-0.5f);
            if (this.options.sit != null)
            {
                String sit = this.options.sit.trim().toLowerCase(Locale.ROOT);
                boolean negative = sit.startsWith("-");
                char axis = sit.charAt(sit.length() - 1);
                int a = axis == 'x' ? 0 : axis == 'y' ? 1 : 2;
                shift.setComponent(a, negative ? -max.get(a) : -min.get(a));
            }
            for (Group group : geometry.groups.values())
                for (Vertex vertex : group.vertices) vertex.position.add(shift);
        }

        if (geometry.uvChannels == 0)
        {
            if (this.options.generateUVs)
            {
                generateBoxUVs(geometry);
                warn("Model has no texture coordinates; generated box-projected UVs. " +
                     "UV-unwrap the model for proper texturing.");
            }
            else warn("Model has no texture coordinates; every UV will be (0, 0).");
        }

        // Skeleton
        Bone[] bones;
        Skeleton skeleton = null;
        if (template != null) bones = template.getBones();
        else if (this.options.skeleton != null)
        {
            RBoneSet set = new SerializedResource(cwlib.util.UserGameFiles.read("characters.boneset",
                "the built-in Sackboy skeletons (--skeleton)",
                "Or skip --skeleton and give a template mesh from your own game data (-t <costume .mol>) to take the skeleton from.")).loadResource(RBoneSet.class);
            skeleton = set.getSkeletons().get(this.options.skeleton.getValue());
            bones = skeleton.bones;
        }
        else if (customBones != null && customBones.length != 0) bones = customBones;
        else bones = new Bone[] { new Bone("Root") };

        HashMap<String, Integer> boneLookup = new HashMap<>();
        for (int i = 0; i < bones.length; ++i)
            boneLookup.putIfAbsent(bones[i].getName(), i);

        TemplateData data = template != null ? new TemplateData(template) : null;
        if (template != null && template.getMorphCount() != 0)
            warn("Template has " + template.getMorphCount() + " morph(s); morphs are not " +
                 "imported and will be dropped.");
        if (template != null && template.hasSoftbodyData())
            warn("Template has softbody data; it is tied to the old vertex order and will " +
                 "be dropped.");

        // Assign every triangle to an output primitive.
        LinkedHashMap<PrimitiveKey, OutGroup> outGroups = new LinkedHashMap<>();
        int transferred = 0, degenerate = 0;
        for (Group group : geometry.groups.values())
        {
            ResourceDescriptor resolved = this.options.materialOverrides.get(group.material);
            if (resolved == null)
            {
                ReferenceMatch match = findMaterialReference(group.material);
                match.warnings().forEach(this::warn);
                resolved = match.descriptor();
            }
            Integer region = parseRegion(group.material);

            for (int[] triangle : group.triangles)
            {
                Vertex a = group.vertices.get(triangle[0]);
                Vertex b = group.vertices.get(triangle[1]);
                Vertex c = group.vertices.get(triangle[2]);
                // Strip-stitching / collapsed triangles (eg. from an exported strip mesh).
                if (a == b || b == c || a == c) { degenerate++; continue; }

                PrimitiveKey key;
                Primitive nearest = null;
                if (data != null && (resolved == null || region == null))
                {
                    Vector3f centroid =
                        new Vector3f(a.position).add(b.position).add(c.position).div(3.0f);
                    nearest = data.nearestPrimitive(centroid);
                }

                if (resolved != null)
                    key = new PrimitiveKey(resolved, region != null ? region :
                        (nearest != null ? nearest.getRegion() : 0));
                else if (nearest != null && this.options.transferMaterials)
                {
                    key = new PrimitiveKey(nearest.getMaterial(), region != null ? region :
                        nearest.getRegion());
                    transferred++;
                }
                else
                {
                    ResourceDescriptor material = this.options.defaultMaterial;
                    if (material == null && template != null && !template.getPrimitives().isEmpty())
                        material = template.getPrimitives().get(0).getMaterial();
                    if (material == null)
                        material = new ResourceDescriptor(FALLBACK_MATERIAL_GUID,
                            ResourceType.GFX_MATERIAL);
                    key = new PrimitiveKey(material, region != null ? region : 0);
                }

                OutGroup out = outGroups.computeIfAbsent(key, OutGroup::new);
                out.triangles.add(new int[] { out.add(a), out.add(b), out.add(c) });
            }
        }
        if (degenerate != 0)
            ResourceSystemLog.println("Dropped " + degenerate + " degenerate triangle(s).");
        if (transferred != 0)
            ResourceSystemLog.println("Assigned " + transferred + " triangle(s) to template " +
                                      "materials by proximity.");

        // Keep the source vertex order inside each primitive (stable for re-imports).
        for (OutGroup group : outGroups.values()) group.sortVertices();

        // Keep the template's primitive order where possible.
        ArrayList<OutGroup> ordered = new ArrayList<>(outGroups.values());
        if (data != null)
        {
            ordered.sort(Comparator.comparingInt(g -> {
                int index = data.indexOf(g.key);
                return index == -1 ? Integer.MAX_VALUE : index;
            }));
        }

        int numVerts = 0, numIndices = 0;
        for (OutGroup group : ordered)
        {
            numVerts += group.vertices.size();
            numIndices += group.triangles.size() * 3;
        }
        if (numVerts >= 0xFFFF)
            throw new IllegalArgumentException("Max vertex count is 65,534, model has " + numVerts + "!");

        // Flatten
        Vertex[] vertices = new Vertex[numVerts];
        int[] indices = new int[numIndices];
        ArrayList<Primitive> primitives = new ArrayList<>();
        {
            int v = 0, i = 0;
            for (OutGroup group : ordered)
            {
                int minVert = v, firstIndex = i;
                for (Vertex vertex : group.vertices) vertices[v++] = vertex;
                for (int[] triangle : group.triangles)
                    for (int index : triangle) indices[i++] = index + minVert;
                Primitive primitive = new Primitive(group.key.material(), minVert, v - 1,
                    firstIndex, i - firstIndex);
                primitive.region = group.key.region();
                primitives.add(primitive);
            }
        }

        // Pad the vertex count to a multiple of 8 (copies of the first vertex in front).
        if (this.options.padVertices && numVerts % 8 != 0)
        {
            int pad = 8 - (numVerts % 8);
            if (numVerts + pad < 0xFFFF)
            {
                Vertex[] padded = new Vertex[numVerts + pad];
                for (int p = 0; p < pad; ++p) padded[p] = vertices[0];
                System.arraycopy(vertices, 0, padded, pad, numVerts);
                vertices = padded;
                numVerts += pad;
                for (int k = 0; k < indices.length; ++k) indices[k] += pad;
                for (Primitive primitive : primitives)
                {
                    primitive.minVert += pad;
                    primitive.maxVert += pad;
                }
            }
        }

        // Retail data (and cwlib) treat maxVert as inclusive, but some custom meshes store
        // it exclusive. Follow whatever the template does.
        if (data != null && data.exclusiveMaxVert)
            for (Primitive primitive : primitives) primitive.maxVert += 1;

        Vector3f[] normals = this.computeNormals(vertices, indices, !this.options.recalculateNormals, data);
        Vector3f[] smoothNormals = computeSmoothNormals(vertices, normals);
        Vector3f[] tangents = computeTangents(vertices, normals, indices);

        // At least two channels: almost every retail mesh has 2 or 3 (12 of 5,941 have one),
        // and the game uses channel 1 as the decal/sticker space on meshes.
        // With a template, follow its channel count.
        int uvChannels = Math.max(template != null ? 1 : 2, geometry.uvChannels);
        if (template != null) uvChannels = Math.max(uvChannels, template.getAttributeCount());
        uvChannels = Math.min(uvChannels, 3);

        // Streams
        MemoryOutputStream vertexStream = new MemoryOutputStream(numVerts * 0x10);
        MemoryOutputStream skinStream = new MemoryOutputStream(numVerts * 0x10);
        MemoryOutputStream attributeStream = new MemoryOutputStream(numVerts * uvChannels * 0x8);
        MemoryOutputStream indexStream = new MemoryOutputStream(numIndices * 0x2 + numIndices * 0x8);

        Vector2f minUV = new Vector2f(Float.POSITIVE_INFINITY);
        Vector2f maxUV = new Vector2f(Float.NEGATIVE_INFINITY);
        HashSet<String> unknownBones = new HashSet<>();
        int skinTransferred = 0;

        for (int v = 0; v < numVerts; ++v)
        {
            Vertex vertex = vertices[v];
            vertexStream.v3(vertex.position);
            int softbody = Math.max(0, Math.min(0xFF, Math.round(vertex.softbodyWeight * 0xFF)));
            vertexStream.i32(softbody, true);

            byte[] skin; // w2, w1, w0, j0, j1, j2, j3
            if (vertex.joints != null)
            {
                int[] joints = new int[4];
                for (int j = 0; j < 4; ++j)
                {
                    String name = vertex.joints[j];
                    name = this.options.boneRemap.getOrDefault(name, name);
                    Integer index = boneLookup.get(name);
                    if (index == null)
                    {
                        if (vertex.weights[j] > 0.0f) unknownBones.add(name);
                        index = 0;
                    }
                    joints[j] = index;
                }
                skin = packSkin(joints, vertex.weights);
            }
            else if (bones.length > 1 && data != null && this.options.transferSkin)
            {
                skin = data.nearestSkin(vertex.position);
                skinTransferred++;
            }
            else skin = packSkin(new int[] { 0, 0, 0, 0 }, new float[] { 1, 0, 0, 0 });

            skinStream.u8(skin[0]);
            skinStream.u8(skin[1]);
            skinStream.u8(skin[2]);
            skinStream.u8(skin[3]);
            skinStream.u24(Bytes.packNormal24(normals[v]));
            skinStream.u8(skin[4]);
            // Retail LBP3 meshes keep the tangent in the pack at byte 12 (not 8, despite the
            // old cwlib comment); the game reads it from there for normal-mapped materials.
            skinStream.u24(Bytes.packNormal24(smoothNormals[v]));
            skinStream.u8(skin[5]);
            skinStream.u24(Bytes.packNormal24(tangents[v]));
            skinStream.u8(skin[6]);

            for (int c = 0; c < uvChannels; ++c)
            {
                Vector2f uv = vertex.uvs[c] != null ? vertex.uvs[c] : vertex.uvs[0];
                if (uv == null) uv = new Vector2f(0.0f, 0.0f);
                minUV.min(uv);
                maxUV.max(uv);
                attributeStream.v2(uv);
            }
        }
        for (int index : indices) indexStream.u16(index);
        int numEdgeIndices = 0;
        if (this.options.generateEdges)
        {
            LinkedHashMap<Long, int[]> edges = new LinkedHashMap<>();
            for (int i = 0; i + 2 < indices.length; i += 3)
            {
                for (int k = 0; k < 3; ++k)
                {
                    int a = indices[i + k], b = indices[i + (k + 1) % 3];
                    if (a == b) continue;
                    long key = ((long) Math.min(a, b) << 32) | Math.max(a, b);
                    edges.putIfAbsent(key, new int[] { a, b });
                }
            }
            if ((long) numVerts * 2 <= 0xFFFF)
            {
                for (int[] edge : edges.values())
                {
                    indexStream.u16(edge[0]);
                    indexStream.u16(edge[1]);
                    indexStream.u16(edge[1] + numVerts);
                    indexStream.u16(edge[0] + numVerts);
                }
                numEdgeIndices = edges.size() * 4;
            }
            else warn("Mesh has more than 32,767 vertices; no edge list written.");
        }
        indexStream.shrink();

        if (!unknownBones.isEmpty())
            warn("Bones not found in skeleton (weighted to bone 0 instead): " + unknownBones);
        if (skinTransferred != 0)
            ResourceSystemLog.println("Copied skin weights for " + skinTransferred + " " +
                                      "vertices from nearest template vertices.");

        RMesh mesh = new RMesh(
            new byte[][] { vertexStream.getBuffer(), skinStream.getBuffer() },
            attributeStream.getBuffer(),
            indexStream.getBuffer(),
            bones,
            numIndices, numEdgeIndices, numIndices / 3
        );

        mesh.setPrimitiveType(cwlib.enums.CellGcmPrimitive.TRIANGLES);
        mesh.setPrimitives(primitives);
        // Templates keep their UV range (it's what the game already accepted for this
        // mesh, eg. 0..1 for decal placement), otherwise use the actual range.
        if (template != null && template.getMinUV() != null && template.getMaxUV() != null)
        {
            mesh.setMinUV(template.getMinUV());
            mesh.setMaxUV(template.getMaxUV());
        }
        else
        {
            mesh.setMinUV(minUV);
            mesh.setMaxUV(maxUV);
        }

        if (template != null)
        {
            short[] mirror = template.getMirrorBones();
            if (mirror != null)
                for (int i = 0; i < Math.min(mirror.length, bones.length); ++i)
                    mesh.setBoneMirror(i, mirror[i]);
            if (template.getMirrorTypes() != null)
                for (int i = 0; i < Math.min(template.getMirrorTypes().length, bones.length); ++i)
                    mesh.setBoneFlipType(i, template.getMirrorTypes()[i]);
            mesh.setAreaScaleFactor(template.getAreaScaleFactor());
            mesh.setSkeletonType(template.getSkeletonType());
            mesh.setCostumeCategoriesUsed(template.getCostumeCategoriesUsed());
            mesh.setHairMorphs(template.getHairMorphs());
            mesh.setRegionIDsToHide(template.getRegionIDsToHide());
            mesh.setImplicitEllipsoids(template.getImplicitEllipsoids());
            mesh.setInsideImplicitEllipsoids(template.getInsideImplicitEllipsoids());
            mesh.setImplicitPlanes(template.getImplicitPlanes());
            mesh.setSoftbodyContainingBoundBoxMin(template.getSoftbodyContainingBoundBoxMin());
            mesh.setSoftbodyContainingBoundBoxMax(template.getSoftbodyContainingBoundBoxMax());
        }
        else
        {
            if (skeleton != null)
            {
                mesh.applySkeleton(skeleton);
                mesh.setSkeletonType(this.options.skeleton);
            }
            float extent = 0.0f;
            for (Vertex vertex : vertices)
                extent = Math.max(extent, Math.max(Math.abs(vertex.position.x),
                    Math.max(Math.abs(vertex.position.y), Math.abs(vertex.position.z))));
            mesh.setSoftbodyContainingBoundBoxMin(new Vector4f(-extent, -extent, -extent, 1.0f));
            mesh.setSoftbodyContainingBoundBoxMax(new Vector4f(extent, extent, extent, 1.0f));
        }

        mesh.calculateBoundBoxes(skeleton == null);
        if (data != null && data.modelSpaceBounds)
            applyModelSpaceBounds(mesh);
        return mesh;
    }

    /**
     * Per-bone model (bind pose) space AABBs of the vertices each bone influences.
     *
     * @return { min[], max[] } indexed by bone, entries null for bones without vertices
     */
    private static Vector3f[][] getModelSpaceBounds(RMesh mesh)
    {
        Bone[] bones = mesh.getBones();
        Vector3f[] min = new Vector3f[bones.length], max = new Vector3f[bones.length];
        Vector3f[] vertices = mesh.getVertices();
        Vector4f[] weights = mesh.getWeights();
        byte[][] joints = mesh.getJoints();
        for (int i = 0; i < vertices.length; ++i)
        {
            for (int j = 0; j < 4; ++j)
            {
                if (weights[i].get(j) == 0.0f) continue;
                int bone = joints[i][j] & 0xff;
                if (bone >= bones.length) continue;
                if (min[bone] == null)
                {
                    min[bone] = new Vector3f(vertices[i]);
                    max[bone] = new Vector3f(vertices[i]);
                }
                else
                {
                    min[bone].min(vertices[i]);
                    max[bone].max(vertices[i]);
                }
            }
        }
        return new Vector3f[][] { min, max };
    }

    /**
     * Rewrites bone/cull bounding boxes in model space, for templates that store them
     * that way (cwlib's calculateBoundBoxes stores them in bone-local space).
     */
    private static void applyModelSpaceBounds(RMesh mesh)
    {
        Vector3f[][] bounds = getModelSpaceBounds(mesh);
        Bone[] bones = mesh.getBones();
        for (int i = 0; i < bones.length; ++i)
        {
            if (bounds[0][i] == null) continue;
            Vector4f min = new Vector4f(bounds[0][i], 1.0f);
            Vector4f max = new Vector4f(bounds[1][i], 1.0f);
            Bone bone = bones[i];
            bone.boundBoxMin = min;
            bone.boundBoxMax = max;
            bone.obbMin = new Vector4f(min);
            bone.obbMax = new Vector4f(max);
            Vector4f center = new Vector4f(max).add(min).div(2.0f);
            float radius = new Vector3f(max.x, max.y, max.z).distance(center.x, center.y, center.z);
            center.w = radius;
            bone.boundSphere = center;
            if (mesh.getCullBones() != null && i < mesh.getCullBones().length)
            {
                mesh.getCullBones()[i].boundBoxMin = new Vector4f(min);
                mesh.getCullBones()[i].boundBoxMax = new Vector4f(max);
            }
        }
    }

    /**
     * Packs up to 4 influences into the LBP skinning layout.
     *
     * @return { w2, w1, w0, j0, j1, j2, j3 }
     */
    static byte[] packSkin(int[] joints, float[] weights)
    {
        // Merge duplicate joints and sort influences by weight, descending.
        LinkedHashMap<Integer, Float> merged = new LinkedHashMap<>();
        for (int i = 0; i < 4; ++i)
            if (weights[i] > 0.0f) merged.merge(joints[i], weights[i], Float::sum);
        ArrayList<Map.Entry<Integer, Float>> influences = new ArrayList<>(merged.entrySet());
        influences.sort((x, y) -> Float.compare(y.getValue(), x.getValue()));
        if (influences.isEmpty())
            influences.add(Map.entry(joints[0], 1.0f));

        float total = 0.0f;
        for (Map.Entry<Integer, Float> e : influences) total += e.getValue();

        int[] j = new int[4];
        int[] w = new int[3];
        for (int i = 0; i < influences.size() && i < 4; ++i)
            j[i] = influences.get(i).getKey();

        if (influences.size() == 1) w[0] = 0xFF;
        else
        {
            for (int i = 0; i < 3 && i < influences.size(); ++i)
                w[i] = Math.round((influences.get(i).getValue() / total) * 0xFF);
            w[0] = Math.min(w[0], 0xFE);
            while (w[0] + w[1] + w[2] > 0xFF)
            {
                if (w[2] > 0) w[2]--;
                else if (w[1] > 0) w[1]--;
                else w[0]--;
            }
        }

        return new byte[] {
            (byte) w[2], (byte) w[1], (byte) w[0],
            (byte) j[0], (byte) j[1], (byte) j[2], (byte) j[3]
        };
    }

    private static String positionKey(Vector3f v)
    {
        return Math.round(v.x * 1000.0f) + "," + Math.round(v.y * 1000.0f) + "," + Math.round(v.z * 1000.0f);
    }

    private Vector3f[] computeNormals(Vertex[] vertices, int[] indices, boolean useSource,
                                      TemplateData data)
    {
        Vector3f[] normals = new Vector3f[vertices.length];
        boolean missing = false;
        int recovered = 0;
        for (int i = 0; i < vertices.length; ++i)
        {
            Vector3f normal = useSource && vertices[i].normal != null ?
                MeshGeometry.cleanNormal(new Vector3f(vertices[i].normal)) : null;
            // Missing/broken normal (eg. NaN from older OBJ exports): reuse the normal of
            // a template vertex at the exact same spot, if there is one.
            if (normal == null && useSource && data != null)
            {
                normal = data.normalAt(vertices[i]);
                if (normal != null) recovered++;
            }
            if (normal != null) normals[i] = normal;
            else missing = true;
        }
        if (recovered != 0)
            ResourceSystemLog.println("Recovered " + recovered + " missing normal(s) from the " +
                                      "template.");
        if (!missing) return normals;

        // Area-weighted smooth normals, shared between vertices at the same position.
        HashMap<String, Vector3f> accumulated = new HashMap<>();
        for (int i = 0; i < indices.length; i += 3)
        {
            Vector3f a = vertices[indices[i]].position;
            Vector3f b = vertices[indices[i + 1]].position;
            Vector3f c = vertices[indices[i + 2]].position;
            Vector3f face = new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a));
            for (int k = 0; k < 3; ++k)
                accumulated.computeIfAbsent(positionKey(vertices[indices[i + k]].position),
                    x -> new Vector3f()).add(face);
        }
        for (int i = 0; i < vertices.length; ++i)
        {
            if (normals[i] != null) continue;
            Vector3f n = accumulated.get(positionKey(vertices[i].position));
            normals[i] = (n == null || n.lengthSquared() == 0) ? new Vector3f(0, 1, 0) :
                new Vector3f(n).normalize();
        }
        return normals;
    }

    private static Vector3f[] computeSmoothNormals(Vertex[] vertices, Vector3f[] normals)
    {
        HashMap<String, Vector3f> accumulated = new HashMap<>();
        for (int i = 0; i < vertices.length; ++i)
            accumulated.computeIfAbsent(positionKey(vertices[i].position),
                x -> new Vector3f()).add(normals[i]);
        Vector3f[] smooth = new Vector3f[vertices.length];
        for (int i = 0; i < vertices.length; ++i)
        {
            Vector3f n = accumulated.get(positionKey(vertices[i].position));
            smooth[i] = n.lengthSquared() == 0 ? new Vector3f(normals[i]) :
                new Vector3f(n).normalize();
        }
        return smooth;
    }

    private static Vector3f[] computeTangents(Vertex[] vertices, Vector3f[] normals,
                                              int[] indices)
    {
        Vector3f[] accumulated = new Vector3f[vertices.length];
        for (int i = 0; i < vertices.length; ++i) accumulated[i] = new Vector3f();
        for (int i = 0; i < indices.length; i += 3)
        {
            Vertex a = vertices[indices[i]], b = vertices[indices[i + 1]], c =
                vertices[indices[i + 2]];
            if (a.uvs[0] == null || b.uvs[0] == null || c.uvs[0] == null) continue;
            Vector3f e1 = new Vector3f(b.position).sub(a.position);
            Vector3f e2 = new Vector3f(c.position).sub(a.position);
            float du1 = b.uvs[0].x - a.uvs[0].x, dv1 = b.uvs[0].y - a.uvs[0].y;
            float du2 = c.uvs[0].x - a.uvs[0].x, dv2 = c.uvs[0].y - a.uvs[0].y;
            float det = du1 * dv2 - du2 * dv1;
            if (Math.abs(det) < 1e-12f) continue;
            float r = 1.0f / det;
            Vector3f tangent = new Vector3f(e1).mul(dv2).sub(new Vector3f(e2).mul(dv1)).mul(r);
            for (int k = 0; k < 3; ++k) accumulated[indices[i + k]].add(tangent);
        }

        Vector3f[] tangents = new Vector3f[vertices.length];
        for (int i = 0; i < vertices.length; ++i)
        {
            Vector3f n = normals[i];
            Vector3f t = accumulated[i];
            // Gram-Schmidt orthogonalize
            t.sub(new Vector3f(n).mul(n.dot(t)));
            if (t.lengthSquared() < 1e-12f)
            {
                t = Math.abs(n.x) < 0.9f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
                t.sub(new Vector3f(n).mul(n.dot(t)));
            }
            tangents[i] = t.normalize();
        }
        return tangents;
    }

    /**
     * Spatial lookups into the template mesh.
     */
    private static class TemplateData
    {
        final RMesh mesh;
        final PointGrid triangleGrid;
        final int[] trianglePrimitive;
        final PointGrid vertexGrid;
        final byte[] skin;

        TemplateData(RMesh mesh)
        {
            this.mesh = mesh;
            ArrayList<Vector3f> centroids = new ArrayList<>();
            ArrayList<Integer> owners = new ArrayList<>();
            Vector3f[] vertices = mesh.getVertices();
            ArrayList<Primitive> primitives = mesh.getPrimitives();
            for (int p = 0; p < primitives.size(); ++p)
            {
                int[] triangles = mesh.getTriangles(primitives.get(p));
                for (int i = 0; i + 2 < triangles.length; i += 3)
                {
                    centroids.add(new Vector3f(vertices[triangles[i]])
                        .add(vertices[triangles[i + 1]])
                        .add(vertices[triangles[i + 2]]).div(3.0f));
                    owners.add(p);
                }
            }
            this.triangleGrid = new PointGrid(centroids.toArray(Vector3f[]::new));
            this.trianglePrimitive = owners.stream().mapToInt(Integer::intValue).toArray();
            this.vertexGrid = new PointGrid(vertices);
            this.skin = mesh.getSkinningStream();
            this.normals = mesh.getNormals();
            Vector2f[] uvs = mesh.getAttributeCount() != 0 ? mesh.getUVs(0) : null;
            for (int i = 0; i < vertices.length; ++i)
            {
                String key = positionKey(vertices[i]);
                this.positionLookup.putIfAbsent(key, i);
                this.exactLookup.putIfAbsent(key + "|" + uvKey(uvs != null ? uvs[i] : null), i);
            }

            // Figure out which space the template stores its bone bounding boxes in.
            Vector3f[][] bounds = getModelSpaceBounds(mesh);
            float modelError = 0.0f, localError = 0.0f;
            Bone[] bones = mesh.getBones();
            for (int i = 0; i < bones.length; ++i)
            {
                Bone bone = bones[i];
                if (bounds[0][i] == null || bone.boundBoxMin == null || bone.boundBoxMax == null)
                    continue;
                Vector3f storedMin = new Vector3f(bone.boundBoxMin.x, bone.boundBoxMin.y,
                    bone.boundBoxMin.z);
                Vector3f storedMax = new Vector3f(bone.boundBoxMax.x, bone.boundBoxMax.y,
                    bone.boundBoxMax.z);
                modelError += storedMin.distance(bounds[0][i]) + storedMax.distance(bounds[1][i]);

                Vector4f a = new Vector4f(bounds[0][i], 1.0f).mul(bone.invSkinPoseMatrix);
                Vector4f b = new Vector4f(bounds[1][i], 1.0f).mul(bone.invSkinPoseMatrix);
                Vector3f localMin = new Vector3f(Math.min(a.x, b.x), Math.min(a.y, b.y),
                    Math.min(a.z, b.z));
                Vector3f localMax = new Vector3f(Math.max(a.x, b.x), Math.max(a.y, b.y),
                    Math.max(a.z, b.z));
                localError += storedMin.distance(localMin) + storedMax.distance(localMax);
            }
            this.modelSpaceBounds = modelError + 1e-3f < localError;

            boolean exclusive = false;
            for (int p = 0; p < primitives.size(); ++p)
            {
                Primitive primitive = primitives.get(p);
                if (primitive.getMaxVert() >= mesh.getNumVerts()) exclusive = true;
                if (p + 1 < primitives.size() && primitive.getMaxVert() == primitives.get(p + 1).getMinVert())
                    exclusive = true;
            }
            this.exclusiveMaxVert = exclusive;
        }

        final boolean modelSpaceBounds;
        final HashMap<String, Integer> exactLookup = new HashMap<>();
        final HashMap<String, Integer> positionLookup = new HashMap<>();
        final Vector3f[] normals;

        private static String uvKey(Vector2f uv)
        {
            return uv == null ? "-" : Math.round(uv.x * 10000.0f) + "," + Math.round(uv.y * 10000.0f);
        }

        Vector3f normalAt(Vertex vertex)
        {
            String key = positionKey(vertex.position);
            Integer index = this.exactLookup.get(key + "|" + uvKey(vertex.uvs[0]));
            if (index == null) index = this.positionLookup.get(key);
            return index == null ? null : new Vector3f(this.normals[index]);
        }
        final boolean exclusiveMaxVert;

        Primitive nearestPrimitive(Vector3f point)
        {
            int index = this.triangleGrid.nearest(point);
            return index == -1 ? null : this.mesh.getPrimitives().get(this.trianglePrimitive[index]);
        }

        int indexOf(PrimitiveKey key)
        {
            ArrayList<Primitive> primitives = this.mesh.getPrimitives();
            for (int i = 0; i < primitives.size(); ++i)
            {
                Primitive primitive = primitives.get(i);
                if (Objects.equals(primitive.getMaterial(), key.material()) && primitive.getRegion() == key.region())
                    return i;
            }
            return -1;
        }

        byte[] nearestSkin(Vector3f point)
        {
            int v = this.vertexGrid.nearest(point) * 0x10;
            return new byte[] {
                this.skin[v], this.skin[v + 1], this.skin[v + 2],
                this.skin[v + 3], this.skin[v + 7], this.skin[v + 11], this.skin[v + 15]
            };
        }
    }

    /**
     * Tiny uniform grid for nearest-point queries.
     */
    static class PointGrid
    {
        private final Vector3f[] points;
        private final Vector3f min = new Vector3f(Float.POSITIVE_INFINITY);
        private final Vector3f max = new Vector3f(Float.NEGATIVE_INFINITY);
        private final float cell;
        private final int nx, ny, nz;
        private final HashMap<Long, ArrayList<Integer>> cells = new HashMap<>();

        PointGrid(Vector3f[] points)
        {
            this.points = points;
            for (Vector3f p : points)
            {
                this.min.min(p);
                this.max.max(p);
            }
            if (points.length == 0)
            {
                this.cell = 1;
                this.nx = this.ny = this.nz = 1;
                return;
            }
            Vector3f size = new Vector3f(this.max).sub(this.min);
            float largest = Math.max(size.x, Math.max(size.y, size.z));
            float resolution = Math.max(1.0f, (float) Math.cbrt(points.length));
            this.cell = Math.max(largest / resolution, 1e-4f);
            this.nx = (int) (size.x / this.cell) + 1;
            this.ny = (int) (size.y / this.cell) + 1;
            this.nz = (int) (size.z / this.cell) + 1;
            for (int i = 0; i < points.length; ++i)
                this.cells.computeIfAbsent(this.key(this.cx(points[i].x, this.min.x, this.nx),
                    this.cx(points[i].y, this.min.y, this.ny),
                    this.cx(points[i].z, this.min.z, this.nz)), k -> new ArrayList<>()).add(i);
        }

        private int cx(float v, float origin, int count)
        {
            return Math.max(0, Math.min(count - 1, (int) ((v - origin) / this.cell)));
        }

        private long key(int x, int y, int z)
        {
            return ((long) x * 73856093L) ^ ((long) y * 19349663L) ^ ((long) z * 83492791L) ^ (((long) x) << 42) ^ (((long) y) << 21) ^ z;
        }

        int nearest(Vector3f point)
        {
            if (this.points.length == 0) return -1;
            int x = this.cx(point.x, this.min.x, this.nx);
            int y = this.cx(point.y, this.min.y, this.ny);
            int z = this.cx(point.z, this.min.z, this.nz);
            int best = -1;
            float bestDistance = Float.POSITIVE_INFINITY;
            int maxRing = Math.max(this.nx, Math.max(this.ny, this.nz));
            for (int ring = 0; ring <= maxRing; ++ring)
            {
                for (int i = x - ring; i <= x + ring; ++i)
                    for (int j = y - ring; j <= y + ring; ++j)
                        for (int k = z - ring; k <= z + ring; ++k)
                        {
                            if (Math.max(Math.abs(i - x), Math.max(Math.abs(j - y),
                                Math.abs(k - z))) != ring) continue;
                            if (i < 0 || j < 0 || k < 0 || i >= this.nx || j >= this.ny || k >= this.nz)
                                continue;
                            ArrayList<Integer> list = this.cells.get(this.key(i, j, k));
                            if (list == null) continue;
                            for (int index : list)
                            {
                                float d = this.points[index].distanceSquared(point);
                                if (d < bestDistance)
                                {
                                    bestDistance = d;
                                    best = index;
                                }
                            }
                        }
                // Anything in further rings is at least ring * cell away.
                if (best != -1 && Math.sqrt(bestDistance) <= ring * this.cell) break;
            }
            return best;
        }
    }

    /**
     * Logging shim so the builder can run outside of the toolkit.
     */
    private static class ResourceSystemLog
    {
        static void println(String message)
        {
            System.out.println("[MeshBuilder] " + message);
        }
    }
}
