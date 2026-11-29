package executables;

import cwlib.types.save.LittleProfile;
import cwlib.types.save.LittleProfile.Colour;

import java.io.File;
import java.util.Map;

/**
 * Command-line viewer and colour editor for little profiles (littlefart / .toot).
 * <pre>
 *   java -cp toolkit.jar executables.LittleProfileTool info &lt;profile&gt;
 *   java -cp toolkit.jar executables.LittleProfileTool set  &lt;in&gt; &lt;out&gt; [--primary AARRGGBB]
 *        [--secondary AARRGGBB] [--tertiary AARRGGBB] [--emphasis AARRGGBB]
 * </pre>
 */
public class LittleProfileTool
{
    private static final String USAGE = String.join("\n",
        "usage: LittleProfileTool info <profile>",
        "       LittleProfileTool set  <in> <out> [--primary|--secondary|--tertiary|--emphasis AARRGGBB]...",
        "colours (AARRGGBB, or RRGGBB for opaque):",
        "  --primary    Popit accents: section labels, selection box, page dots, arrows",
        "  --secondary  top of the Popit background gradient",
        "  --tertiary   Popit background / gradient bottom (main panel colour)",
        "  --emphasis   emphasised (<em>) text, per the wiki; unconfirmed in-game");

    public static void main(String[] args)
    {
        try
        {
            if (args.length == 2 && args[0].equals("info")) info(new File(args[1]));
            else if (args.length >= 3 && args.length % 2 == 1 && args[0].equals("set")) set(args);
            else fail(null);
        }
        catch (IllegalArgumentException ex) { fail(ex.getMessage()); }
    }

    private static void info(File file)
    {
        for (Map.Entry<String, String> entry : new LittleProfile(file).describe().entrySet())
            System.out.printf("%-42s %s%n", entry.getKey(), entry.getValue());
    }

    private static void set(String[] args)
    {
        LittleProfile profile = new LittleProfile(new File(args[1]));
        File output = new File(args[2]);
        for (int i = 3; i < args.length; i += 2)
            profile.setColour(colourForOption(args[i]), LittleProfile.parseHex(args[i + 1]));

        System.out.println("Synced profile now " + profile.save(output));
        LittleProfile written = LittleProfile.verifySaved(output);
        for (Colour colour : written.storedColours())
            System.out.printf("%-10s #%s%n", colour.name, LittleProfile.hex(written.getColour(colour)));
    }

    private static Colour colourForOption(String option)
    {
        for (Colour colour : Colour.values())
            if (colour.option().equals(option)) return colour;
        throw new IllegalArgumentException("unknown option " + option);
    }

    private static void fail(String message)
    {
        if (message != null) System.err.println(message);
        System.err.println(USAGE);
        System.exit(1);
    }
}
