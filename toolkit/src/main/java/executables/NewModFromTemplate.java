package executables;

import cwlib.io.imports.MeshBuilder;
import cwlib.io.imports.TextureEncoder;
import toolkit.templates.ModTemplates;
import toolkit.templates.TemplateCatalog;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;

/**
 * Command line version of File > New > From Template: makes a PS4 LBP3 sticker mod from an
 * image, a decoration/object mod from a model, a texture and a material, or a Magic Mouth mod
 * speaking an audio clip. See TEMPLATES.md.
 */
public class NewModFromTemplate
{
    private static void usage()
    {
        System.out.println("""
            Usage:
              java -cp toolkit.jar executables.NewModFromTemplate list [--templates <dir>]
              java -cp toolkit.jar executables.NewModFromTemplate sticker <image> -o <out.mod> [options]
              java -cp toolkit.jar executables.NewModFromTemplate model <model> -o <out.mod> [options]
              java -cp toolkit.jar executables.NewModFromTemplate mouth <audio> -o <out.mod> [options]
              java -cp toolkit.jar executables.NewModFromTemplate moon <audio> -o <out.mod> [options]
              java -cp toolkit.jar executables.NewModFromTemplate shirt <base-image> --logo <image>
                   -o <out.mod> --map <file> --farc <file> [options]

            Common options:
              --title <text>  --description <text>  --author <text>
              --map <file> --farc <file>   Your LBP3 PS4 game data (repeatable): the retail bases
                                       (screw, sandwich, egg sticker) are built from it if they
                                       aren't in the base cache yet (they aren't shipped)
              --bases <dir>            Base cache folder (default ~/.toolkit-atbr/template-bases,
                                       or $TOOLKIT_ATBR_BASES); see BuildTemplateBases
              --template <id>          Template id (see "list"); default: the first of its kind
              --templates <dir>        Also load templates from <dir>/templates.json

            Sticker options:
              --size <n>               Largest texture side (power of two, default 512)
              --new-item               A new sticker with its own plan GUID (install into a
                                       profile) instead of overriding the template's sticker
              --plan-guid <g>          sticker-scratch template only: the plan's GUID

            Model options (<model> is .obj, .glb or .gltf):
              --texture <image>        The model's texture (PNG/JPG, top-left UV origin)
              --decoration             Make a decoration (screw template, the default)
              --no-decoration          Make a placeable object (sandwich template)
              --material <m>           copy (default: the template's material copied with your
                                       texture), base (the template's, untouched), a preset id
                                       (see "list"), or g<guid> of a PS4 gmat in your game
              --new-item               Fresh GUIDs for the plan and mesh (install into a profile)
                                       instead of overriding the template's item
              --texture-size <n>       Largest texture side (default 1024)
              --no-icon                Keep the template's inventory icon
              --keep-unused            Keep template rows the new item doesn't use
            Magic Mouth options ("mouth" or "voice"; <audio> is WAV, anything ffmpeg reads, or a
            .vop VoIP clip, eg. one of your own game recordings, used as-is without re-encoding):
              --quality <0-8>          Speex quality (default 8, what the game records at)
              --gain <dB>              Gain after normalizing (default 0)
              --no-normalize           Don't scale the clip's peak to -1 dBFS
              --icon <image>           A new inventory icon (default: keep the template's)
              --new-item               Fresh GUIDs for the plan and clip (install into a profile)
                                       instead of overriding the template's demo mouth

            Moon Song options ("moon" or "moon-song": the Pod Sackbot glitch moon, see MOON_SONG.md;
            --title defaults to "Moon Song"; --quality, --gain, --no-normalize as above):
              --keep-details           Keep the base moon's name, description and creator exactly
              --base <mod>             Another glitch moon mod to use as the base
            Clips over 180.3 s (the base's) get a warning; over 600 s are refused.

            Custom Shirt options ("shirt": the LBP Loves Chile torso costumes, one per character,
            re-textured; needs your game data via --map/--farc; --title defaults to "Custom Shirt"):
              --logo <image>           The logo image (PNG/JPG; transparency is kept)
              --list                   Only show the shirts and shared textures found, and exit
              --plan g<guid>           Use this shirt plan instead of searching (repeatable)
              --base-texture g<guid>   Which shared texture is the shirt base (default: guessed)
              --logo-texture g<guid>   Which shared texture is the logo (default: guessed)
              --no-logo                Leave the logo texture as it is

            Every ImportModel option that shapes the mesh works too (--fit-size, --rotate,
            --center, --sit, --scale, ...); without any, the template's sizing is used.
            """);
    }

    public static void main(String[] args) throws Exception
    {
        if (args.length < 1 || args[0].equals("-h") || args[0].equals("--help"))
        {
            usage();
            return;
        }
        try { run(args); }
        catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException ex)
        {
            System.err.println("Error: " + ex.getMessage());
            System.exit(1);
        }
        catch (toolkit.templates.TemplateBases.MissingBaseException ex)
        {
            System.err.println("Error: " + ex.getMessage().replace("Tools > Templates > Build Template Bases from My Game " +
                "Files", "--map/--farc here, or Tools > Templates > Build Template Bases in the GUI"));
            System.exit(3);
        }
    }

    private static void moon(String[] args) throws Exception
    {
        toolkit.templates.MoonSong.Request request = new toolkit.templates.MoonSong.Request();
        request.audio = new File(args[1]);
        File output = null;
        String title = "Moon Song", description = request.details.description, author = "";
        for (int i = 2; i < args.length; ++i)
        {
            switch (args[i])
            {
                case "-o", "--output" -> output = new File(args[++i]);
                case "--title" -> title = args[++i];
                case "--description" -> description = args[++i];
                case "--author" -> author = args[++i];
                case "--quality" -> request.quality = Integer.parseInt(args[++i]);
                case "--gain" -> request.gainDb = Float.parseFloat(args[++i]);
                case "--no-normalize" -> request.normalize = false;
                case "--keep-details" -> request.keepDetails = true;
                case "--base" -> request.base = new File(args[++i]);
                case "--templates" -> ++i;
                default -> throw new IllegalArgumentException("Unknown argument: " + args[i]);
            }
        }
        if (output == null) throw new IllegalArgumentException("-o <out.mod> is required");
        if (!request.audio.isFile()) throw new IllegalArgumentException("No such file: " + request.audio);
        if (request.quality > cwlib.io.audio.VoipRecording.MAX_QUALITY) throw new IllegalArgumentException("--quality must be 0-8");
        request.details = new ModTemplates.Details(title, description, author);
        toolkit.templates.MoonSong.Result result = toolkit.templates.MoonSong.build(request);
        java.nio.file.Files.write(output.toPath(), result.mod());
        System.out.println("Wrote " + output);
        for (String line : result.log()) System.out.println("  " + line);
        for (String warning : result.warnings()) System.out.println("  WARNING: " + warning);
    }

    private static long guid(String text)
    {
        return Long.decode(text.replaceFirst("(?i)^g", ""));
    }

    private static void shirt(String[] args) throws Exception
    {
        toolkit.templates.ChileShirt.Request request = new toolkit.templates.ChileShirt.Request();
        File base = null, logo = null, output = null;
        String title = "Custom Shirt", description = "", author = "";
        boolean list = false;
        ArrayList<Long> plans = new ArrayList<>();
        for (int i = 1; i < args.length; ++i)
        {
            switch (args[i])
            {
                case "-o", "--output" -> output = new File(args[++i]);
                case "--title" -> title = args[++i];
                case "--description" -> description = args[++i];
                case "--author" -> author = args[++i];
                case "--logo" -> logo = new File(args[++i]);
                case "--list" -> list = true;
                case "--plan" -> plans.add(guid(args[++i]));
                case "--base-texture" -> request.baseTexture = guid(args[++i]);
                case "--logo-texture" -> request.logoTexture = guid(args[++i]);
                case "--no-logo" -> request.logoTexture = -1;
                case "--templates" -> ++i;
                default ->
                {
                    if (args[i].startsWith("-") || base != null) throw new IllegalArgumentException("Unknown argument: " + args[i]);
                    base = new File(args[i]);
                }
            }
        }
        toolkit.templates.ChileShirt.Scan scan;
        try { scan = toolkit.templates.ChileShirt.scan(plans.stream().mapToLong(Long::longValue).toArray()); }
        catch (toolkit.templates.ChileShirt.ShirtException ex)
        {
            System.err.println("Error: " + ex.getMessage().replace(" (CLI: --map/--farc)", "").replace("File > Load > " +
                "Gamedata > FileDB (.MAP) (blurayguids.map), then File Archive (.FARC) for your .farc archives",
                "--map <blurayguids.map> --farc <file.farc>"));
            System.exit(3);
            return;
        }
        if (list)
        {
            for (String line : scan.log()) System.out.println(line);
            return;
        }
        if (base == null) throw new IllegalArgumentException("The shirt base image is required (shirt <base-image> --logo <image> -o <out.mod>)");
        if (output == null) throw new IllegalArgumentException("-o <out.mod> is required");
        request.base = readImage(base);
        if (logo != null) request.logo = readImage(logo);
        else if (request.logoTexture >= 0)
        {
            request.logoTexture = -1;
            System.out.println("  (no --logo: the logo texture is left as it is)");
        }
        request.details = new ModTemplates.Details(title, description, author);
        ModTemplates.Output result = toolkit.templates.ChileShirt.build(request, scan);
        for (String line : result.log()) System.out.println("  " + line);
        for (String warning : result.warnings()) System.out.println("  warning: " + warning);
        int rows = ModTemplates.saveAndCheck(result.mod(), output);
        System.out.println("Wrote " + output + " (" + rows + " rows, all with data)");
    }

    private static java.awt.image.BufferedImage readImage(File file) throws java.io.IOException
    {
        if (!file.isFile()) throw new IllegalArgumentException("No such file: " + file);
        java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(file);
        if (image == null) throw new IllegalArgumentException(file + " isn't an image Java can read (use PNG or JPG)");
        return image;
    }

    private static void run(String[] args) throws Exception
    {
        String kind = args[0].toLowerCase();
        File templatesDir = null;
        ArrayList<File> maps = new ArrayList<>(), farcs = new ArrayList<>();
        ArrayList<String> rest = new ArrayList<>();
        for (int i = 0; i < args.length; ++i)
        {
            if (i + 1 < args.length && args[i].equals("--map")) { maps.add(new File(args[++i])); continue; }
            if (i + 1 < args.length && args[i].equals("--farc")) { farcs.add(new File(args[++i])); continue; }
            if (i + 1 < args.length && args[i].equals("--bases"))
            {
                System.setProperty(toolkit.templates.TemplateBases.PROPERTY, new File(args[++i]).getAbsolutePath());
                continue;
            }
            rest.add(args[i]);
        }
        args = rest.toArray(String[]::new);
        BuildTemplateBases.loadGameData(maps, farcs);
        for (int i = 1; i < args.length - 1; ++i)
            if (args[i].equals("--templates")) templatesDir = new File(args[i + 1]);
        TemplateCatalog catalog = TemplateCatalog.load(templatesDir);

        if (kind.equals("list"))
        {
            System.out.println("Catalogs: " + String.join(", ", catalog.sources));
            System.out.println("Model templates:");
            for (TemplateCatalog.ModelTemplate t : catalog.models)
                System.out.printf("  %-12s %s%s  materials: %s (default %s)%n", t.id, t.name,
                    t.decoration ? " [decoration]" : " [object]", String.join(", ", t.materials), t.defaultMaterial);
            System.out.println("Material presets:");
            for (TemplateCatalog.MaterialPreset m : catalog.materials)
                System.out.printf("  %-12s %s (g%d)%n      %s%n", m.id, m.name, m.gmat, m.verified);
            System.out.println("Sticker templates:");
            for (TemplateCatalog.StickerTemplate s : catalog.stickers)
                System.out.printf("  %-12s %s%n", s.id, s.name);
            System.out.println("Voice clip templates:");
            for (TemplateCatalog.VoiceTemplate v : catalog.voices)
                System.out.printf("  %-12s %s%n      %s%n", v.id, v.name, v.verified);
            System.out.println("Retail bases (built from your game files into " + toolkit.templates.TemplateBases.folder() + "):");
            for (toolkit.templates.TemplateBases.Spec b : catalog.retailBases)
                System.out.printf("  %-22s %s%s%n", b.file, b.name,
                    toolkit.templates.TemplateBases.find(b) != null ? " [built]" : " [not built: --map/--farc or BuildTemplateBases]");
            System.out.println("Moon Song (kind \"moon\"):");
            System.out.printf("  %-12s %s%n      %s%n", "moon-song", "Moon Song (Pod Sackbot Glitch)",
                "community glitch moon (LBP2 format, plays in LBP3); a Sackbot's Act recording holds the clip");
            System.out.println("Custom Shirt (kind \"shirt\"):");
            System.out.printf("  %-12s %s%n      %s%n", "chile-shirt", "Custom Shirt (LBP Loves Chile)",
                "every character's LBP Loves Chile torso costume with your base and logo images; found in your " +
                "game data (--map/--farc), not shipped");
            return;
        }
        if (args.length < 2) throw new IllegalArgumentException("Missing input file");
        if (kind.equals("voice")) kind = "mouth";
        if (kind.equals("moon") || kind.equals("moon-song")) { moon(args); return; }
        if (kind.equals("shirt") || kind.equals("custom-shirt")) { shirt(args); return; }
        if (!kind.equals("sticker") && !kind.equals("model") && !kind.equals("mouth"))
            throw new IllegalArgumentException("Unknown template kind \"" + args[0] + "\" (sticker, model, mouth, moon, shirt or list)");

        File input = new File(args[1]);
        File output = null, texture = null, iconImage = null;
        int quality = cwlib.io.audio.VoipRecording.MAX_QUALITY;
        float gain = 0;
        boolean normalize = true;
        String title = null, description = "", author = "", templateId = null, material = "default";
        Boolean decoration = null;
        boolean newItem = false, icon = true, prune = true, builderOptions = false;
        int size = 0, textureSize = TextureEncoder.DEFAULT_MAX_SIZE;
        long planGUID = 0;
        MeshBuilder.Options options = new MeshBuilder.Options();
        ArrayList<String> builderArgs = new ArrayList<>();

        for (int i = 2; i < args.length; ++i)
        {
            if (kind.equals("model"))
            {
                int consumed = ImportModel.parseBuilderOption(args, i, options);
                if (consumed != -1)
                {
                    for (int k = i; k <= consumed; ++k) builderArgs.add(args[k]);
                    builderOptions = true;
                    i = consumed;
                    continue;
                }
            }
            switch (args[i])
            {
                case "-o", "--output" -> output = new File(args[++i]);
                case "--title" -> title = args[++i];
                case "--description" -> description = args[++i];
                case "--author" -> author = args[++i];
                case "--template" -> templateId = args[++i];
                case "--templates" -> ++i;
                case "--size" -> size = Integer.parseInt(args[++i]);
                case "--plan-guid" -> planGUID = Long.parseLong(args[++i].replaceFirst("(?i)^g", ""));
                case "--texture" -> texture = new File(args[++i]);
                case "--texture-size" -> textureSize = Integer.parseInt(args[++i]);
                case "--decoration" -> decoration = true;
                case "--no-decoration" -> decoration = false;
                case "--material" -> material = args[++i];
                case "--new-item" -> newItem = true;
                case "--no-icon" -> icon = false;
                case "--keep-unused" -> prune = false;
                case "--quality" -> quality = Integer.parseInt(args[++i]);
                case "--gain" -> gain = Float.parseFloat(args[++i]);
                case "--no-normalize" -> normalize = false;
                case "--icon" -> iconImage = new File(args[++i]);
                default -> throw new IllegalArgumentException("Unknown argument: " + args[i]);
            }
        }
        if (output == null) throw new IllegalArgumentException("-o <out.mod> is required");
        if (!input.isFile()) throw new IllegalArgumentException("No such file: " + input);
        String name = input.getName().replaceFirst("\\.[^.]*$", "");
        ModTemplates.Details details = new ModTemplates.Details(title != null ? title : name, description, author);

        ModTemplates.Output result;
        if (kind.equals("mouth"))
        {
            ModTemplates.VoiceRequest request = new ModTemplates.VoiceRequest();
            request.template = templateId != null ? catalog.voice(templateId) :
                catalog.voices.isEmpty() ? null : catalog.voices.get(0);
            if (request.template == null) throw new IllegalArgumentException("No voice clip template " + templateId);
            if (quality < 0 || quality > cwlib.io.audio.VoipRecording.MAX_QUALITY)
                throw new IllegalArgumentException("--quality must be 0-8");
            request.audio = input;
            request.details = details;
            request.quality = quality;
            request.gainDb = gain;
            request.normalize = normalize;
            request.newItem = newItem;
            if (iconImage != null)
            {
                request.icon = ImageIO.read(iconImage);
                if (request.icon == null) throw new IllegalArgumentException("Couldn't read image " + iconImage);
            }
            result = ModTemplates.buildVoice(request);
        }
        else if (kind.equals("sticker"))
        {
            ModTemplates.StickerRequest request = new ModTemplates.StickerRequest();
            request.template = templateId != null ? catalog.sticker(templateId) :
                catalog.stickers.isEmpty() ? null : catalog.stickers.get(0);
            if (request.template == null) throw new IllegalArgumentException("No sticker template " + templateId);
            BufferedImage image = ImageIO.read(input);
            if (image == null) throw new IllegalArgumentException("Couldn't read image " + input);
            request.image = image;
            request.name = name;
            request.details = details;
            request.maxSize = size;
            request.planGUID = planGUID;
            request.newItem = newItem;
            result = ModTemplates.buildSticker(request);
        }
        else
        {
            ModTemplates.ModelRequest request = new ModTemplates.ModelRequest();
            if (templateId != null)
            {
                request.template = catalog.model(templateId);
                if (request.template == null) throw new IllegalArgumentException("No model template " + templateId);
                if (decoration != null && request.template.decoration != decoration)
                    throw new IllegalArgumentException("Template " + templateId + " is " +
                        (request.template.decoration ? "a decoration" : "an object") + "; drop --template or " +
                        "--decoration/--no-decoration");
            }
            else
            {
                request.template = catalog.model(decoration == null || decoration);
                if (request.template == null) throw new IllegalArgumentException("No " +
                    (decoration == null || decoration ? "decoration" : "object") + " template");
            }
            request.model = Path.of(input.getPath());
            request.texture = texture;
            request.material = material;
            request.details = details;
            request.textureSize = textureSize;
            request.newItem = newItem;
            request.icon = icon;
            request.prune = prune;
            if (builderOptions)
            {
                // The template's sizing, then the given options on top.
                MeshBuilder.Options merged = ModTemplates.defaultOptions(request.template);
                if (builderArgs.contains("--fit-template") || builderArgs.contains("--scale")) merged.fitSize = 0;
                String[] extra = builderArgs.toArray(String[]::new);
                for (int i = 0; i < extra.length; ++i) i = ImportModel.parseBuilderOption(extra, i, merged);
                request.options = merged;
            }
            result = ModTemplates.buildModel(request);
        }

        for (String line : result.log()) System.out.println("  " + line);
        for (String warning : result.warnings()) System.out.println("  warning: " + warning);
        int rows = ModTemplates.saveAndCheck(result.mod(), output);
        System.out.println("Wrote " + output + " (" + rows + " rows, all with data)");
    }
}
