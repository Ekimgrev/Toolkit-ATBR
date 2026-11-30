package executables;

import cwlib.singleton.ResourceSystem;
import cwlib.types.archives.FileArchive;
import cwlib.types.databases.FileDB;
import toolkit.templates.TemplateBases;
import toolkit.templates.TemplateCatalog;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the retail template bases (screw decoration, sandwich object, egg sticker) from your own
 * LBP3 PS4 game data, the command line twin of Tools &gt; Templates &gt; Build Template Bases.
 * <pre>
 * java -cp toolkit.jar executables.BuildTemplateBases --map blurayguids.map --farc data.farc [--farc ...] [--out dir]
 * </pre>
 */
public class BuildTemplateBases
{
    public static void main(String[] args) throws Exception
    {
        List<File> maps = new ArrayList<>(), farcs = new ArrayList<>();
        File out = null, templates = null;
        for (int i = 0; i < args.length; i++)
        {
            switch (args[i])
            {
                case "--map" -> maps.add(new File(args[++i]));
                case "--farc" -> farcs.add(new File(args[++i]));
                case "--out", "--bases" -> out = new File(args[++i]);
                case "--templates" -> templates = new File(args[++i]);
                case "-h", "--help" -> { usage(); return; }
                default -> { System.err.println("Unknown argument: " + args[i]); usage(); System.exit(1); }
            }
        }
        if (maps.isEmpty() || farcs.isEmpty()) { usage(); System.exit(1); }
        if (out != null) System.setProperty(TemplateBases.PROPERTY, out.getAbsolutePath());
        int loaded = loadGameData(maps, farcs);
        System.out.println("Loaded " + loaded + " game data file(s); bases go to " + TemplateBases.folder());
        List<String> log = TemplateBases.buildAll(TemplateCatalog.load(templates));
        log.forEach(line -> System.out.println("  " + line));
        if (log.stream().anyMatch(line -> line.startsWith("FAILED") || line.startsWith("No game data"))) System.exit(2);
    }

    /** Loads .map FileDBs and .farc archives into the ResourceSystem (for headless template builds). */
    public static int loadGameData(List<File> maps, List<File> farcs)
    {
        int count = 0;
        for (File map : maps)
        {
            if (!map.isFile()) throw new IllegalArgumentException("No such map: " + map);
            ResourceSystem.getDatabases().add(new FileDB(map));
            count++;
        }
        for (File farc : farcs)
        {
            if (!farc.isFile()) throw new IllegalArgumentException("No such archive: " + farc);
            ResourceSystem.getArchives().add(new FileArchive(farc));
            count++;
        }
        return count;
    }

    private static void usage()
    {
        System.out.println("""
            Usage: java -cp toolkit.jar executables.BuildTemplateBases --map <blurayguids.map> --farc <data.farc>
                       [--farc <more.farc>...] [--out <folder>] [--templates <dir>]
            Rips the retail template bases (they aren't shipped) from your own LBP3 PS4 game files.
            Default folder: ~/.toolkit-atbr/template-bases (or $TOOLKIT_ATBR_BASES).""");
    }
}
