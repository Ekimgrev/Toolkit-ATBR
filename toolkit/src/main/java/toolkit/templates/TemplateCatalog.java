package toolkit.templates;

import com.google.gson.Gson;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * The templates File > New > From Template can use. The built-in ones are bundled in the jar
 * (resources/templates/templates.json and the base mods beside it); more can be added without
 * rebuilding by putting a templates.json (same layout, base paths relative to it) in a
 * "templates" folder next to the jar or the working directory, or by passing a folder.
 * See TEMPLATES.md.
 */
public final class TemplateCatalog
{
    /** A model template: a retail item mod whose mesh and plan are swapped for the user's. */
    public static final class ModelTemplate
    {
        public String id, name;
        /** True: decoration (stuck on a surface). False: a placeable object with its own shape. */
        public boolean decoration;
        /** Base .mod, relative to the catalog. */
        public String base;
        /** GUIDs of the mesh row to replace and of the item's plan. */
        public long mesh, plan;
        /** "keep" the plan's PShape, or "fit" it to the new mesh (objects). */
        public String shape = "keep";
        /** Rows to leave out of the output (eg. softbody settings the new mesh doesn't use). */
        public long[] drop = new long[0];
        /** Default sizing: largest side in game units, centre x/y, which side to sit on. */
        public float fitSize = 100.0f;
        public boolean center = true;
        public String sit;
        /** Material choices offered, by id: "copy", "base", or a {@link MaterialPreset} id. */
        public String[] materials = { "copy", "base" };
        public String defaultMaterial = "copy";

        transient TemplateCatalog catalog;

        public File baseFile() throws IOException { return catalog.resolve(base, catalog.origin.get(this)); }

        @Override public String toString() { return name; }
    }

    /** A retail material that can be copied into any model template's mod. */
    public static final class MaterialPreset
    {
        public String id, name, base, verified;
        public long gmat;

        transient TemplateCatalog catalog;

        public File baseFile() throws IOException { return catalog.resolve(base, catalog.origin.get(this)); }

        @Override public String toString() { return name; }
    }

    /** A sticker template: built from scratch (base null) or from a retail sticker mod. */
    public static final class StickerTemplate
    {
        public String id, name;
        public String base;
        /** With a base: the sticker plan's GUID in it. */
        public long plan;
        public int maxSize = 512;

        transient TemplateCatalog catalog;

        public File baseFile() throws IOException { return base == null ? null : catalog.resolve(base, catalog.origin.get(this)); }

        @Override public String toString() { return name; }
    }

    /**
     * A voice clip template: a mod whose plan places an object that speaks a VoIP recording
     * (eg. a Magic Mouth). The clip row is re-encoded from the user's audio, and the plan's
     * reference to it and its length field are patched in place.
     */
    public static final class VoiceTemplate
    {
        public String id, name;
        public String base;
        /** GUIDs of the item's plan and of the VoIP recording row in the base mod. */
        public long plan, voip;
        /** Script fields on the speaking Thing: the clip length in ms, and the clip resource. */
        public String lengthField = "DialogueLengthMs", resourceField = "VoIPResource";
        /** Clips longer than this (seconds) get a warning: longer ones are untested in game. */
        public double warnSeconds = 30;
        public String verified;

        transient TemplateCatalog catalog;

        public File baseFile() throws IOException { return catalog.resolve(base, catalog.origin.get(this)); }

        @Override public String toString() { return name; }
    }

    private static final class Data
    {
        VoiceTemplate[] voices = new VoiceTemplate[0];
        ModelTemplate[] models = new ModelTemplate[0];
        MaterialPreset[] materials = new MaterialPreset[0];
        StickerTemplate[] stickers = new StickerTemplate[0];
        TemplateBases.Spec[] retailBases = new TemplateBases.Spec[0];
    }

    public final List<ModelTemplate> models = new ArrayList<>();
    public final List<MaterialPreset> materials = new ArrayList<>();
    public final List<StickerTemplate> stickers = new ArrayList<>();
    public final List<VoiceTemplate> voices = new ArrayList<>();
    /** Bases ripped from the user's game data at run time (retail items aren't shipped). */
    public final List<TemplateBases.Spec> retailBases = new ArrayList<>();
    /** Folders the catalogs came from ("jar:" for the bundled one). */
    public final List<String> sources = new ArrayList<>();

    private final java.util.Map<Object, Path> origin = new java.util.HashMap<>();
    private Path extracted;

    private TemplateCatalog() { }

    /** The bundled templates plus any in ./templates or next to the jar, plus the given folders. */
    public static TemplateCatalog load(File... extraFolders) throws IOException
    {
        TemplateCatalog catalog = new TemplateCatalog();
        try (InputStream stream = TemplateCatalog.class.getResourceAsStream("/templates/templates.json"))
        {
            if (stream == null) throw new IOException("The bundled templates are missing from the jar.");
            catalog.read(new InputStreamReader(stream, StandardCharsets.UTF_8), null);
        }
        ArrayList<File> folders = new ArrayList<>();
        folders.add(new File("templates"));
        try
        {
            File jar = new File(TemplateCatalog.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (jar.isFile()) folders.add(new File(jar.getParentFile(), "templates"));
        }
        catch (Exception ignored) { }
        if (extraFolders != null) for (File folder : extraFolders) if (folder != null) folders.add(folder);
        ArrayList<Path> seen = new ArrayList<>();
        for (File folder : folders)
        {
            File json = new File(folder, "templates.json");
            if (!json.isFile()) continue;
            Path canonical = json.getCanonicalFile().toPath();
            if (seen.contains(canonical)) continue;
            seen.add(canonical);
            try (Reader reader = Files.newBufferedReader(canonical))
            {
                catalog.read(reader, canonical.getParent());
            }
        }
        return catalog;
    }

    private void read(Reader reader, Path folder)
    {
        Data data = new Gson().fromJson(reader, Data.class);
        sources.add(folder == null ? "jar:/templates" : folder.toString());
        if (data == null) return;
        if (data.models != null) for (ModelTemplate t : data.models) { t.catalog = this; origin.put(t, folder); replace(models, t, t.id); }
        if (data.materials != null) for (MaterialPreset m : data.materials) { m.catalog = this; origin.put(m, folder); replace(materials, m, m.id); }
        if (data.stickers != null) for (StickerTemplate s : data.stickers) { s.catalog = this; origin.put(s, folder); replace(stickers, s, s.id); }
        if (data.voices != null) for (VoiceTemplate v : data.voices) { v.catalog = this; origin.put(v, folder); replace(voices, v, v.id); }
        if (data.retailBases != null)
            for (TemplateBases.Spec spec : data.retailBases)
            {
                retailBases.removeIf(other -> other.file.equals(spec.file));
                retailBases.add(spec);
            }
    }

    /** Later catalogs override earlier entries with the same id. */
    private static <T> void replace(List<T> list, T item, String id)
    {
        if (id == null) throw new IllegalArgumentException("A template has no id.");
        for (int i = 0; i < list.size(); ++i)
        {
            String other = list.get(i) instanceof ModelTemplate m ? m.id :
                list.get(i) instanceof MaterialPreset p ? p.id :
                list.get(i) instanceof VoiceTemplate v ? v.id : ((StickerTemplate) list.get(i)).id;
            if (id.equals(other)) { list.set(i, item); return; }
        }
        list.add(item);
    }

    /** The retail base spec for a base file name, or null if it's shipped. */
    public TemplateBases.Spec retailBase(String name)
    {
        for (TemplateBases.Spec spec : retailBases) if (spec.file.equals(name)) return spec;
        return null;
    }

    /**
     * Finds a base file: next to its catalog, extracted from the jar to a temporary folder, or
     * (retail bases) built from the user's game data into the per-user cache.
     */
    private File resolve(String name, Path folder) throws IOException
    {
        if (name == null) return null;
        TemplateBases.Spec retail = retailBase(name);
        if (retail != null && (folder == null || !folder.resolve(name).toFile().isFile()))
            return TemplateBases.locate(retail);
        if (folder != null)
        {
            File file = folder.resolve(name).toFile();
            if (!file.isFile()) throw new IOException("Template base " + file + " wasn't found.");
            return file;
        }
        if (extracted == null)
        {
            extracted = Files.createTempDirectory("toolkit-templates");
            extracted.toFile().deleteOnExit();
        }
        Path target = extracted.resolve(name);
        if (!Files.exists(target))
        {
            try (InputStream stream = TemplateCatalog.class.getResourceAsStream("/templates/" + name))
            {
                if (stream == null) throw new IOException("Template base " + name + " wasn't found.");
                Files.copy(stream, target, StandardCopyOption.REPLACE_EXISTING);
            }
            target.toFile().deleteOnExit();
        }
        return target.toFile();
    }

    public ModelTemplate model(String id)
    {
        for (ModelTemplate t : models) if (t.id.equalsIgnoreCase(id)) return t;
        return null;
    }

    /** The first model template that is (or isn't) a decoration. */
    public ModelTemplate model(boolean decoration)
    {
        for (ModelTemplate t : models) if (t.decoration == decoration) return t;
        return null;
    }

    public MaterialPreset material(String id)
    {
        for (MaterialPreset m : materials) if (m.id.equalsIgnoreCase(id)) return m;
        return null;
    }

    public VoiceTemplate voice(String id)
    {
        for (VoiceTemplate v : voices) if (v.id.equalsIgnoreCase(id)) return v;
        return null;
    }

    public StickerTemplate sticker(String id)
    {
        for (StickerTemplate s : stickers) if (s.id.equalsIgnoreCase(id)) return s;
        return null;
    }
}
