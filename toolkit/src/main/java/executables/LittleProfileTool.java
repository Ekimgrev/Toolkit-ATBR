package executables;

import cwlib.types.save.LittleProfile;

import java.io.File;
import java.util.Map;

/**
 * Little profile (littlefart / .toot) colour tool.
 *
 *   java -cp toolkit.jar executables.LittleProfileTool info  <littlefart|.toot>
 *   java -cp toolkit.jar executables.LittleProfileTool set   <in> <out> [--primary AARRGGBB]
 *        [--secondary AARRGGBB] [--tertiary AARRGGBB] [--emphasis AARRGGBB]
 */
public class LittleProfileTool
{
    public static void main(String[] args)
    {
        if (args.length < 2)
        {
            System.out.println("usage: info <littlefart>\n       set <in> <out> [--primary|--secondary|--tertiary|--emphasis AARRGGBB]...");
            System.exit(1);
        }
        LittleProfile profile = new LittleProfile(new File(args[1]));
        if (args[0].equals("info"))
        {
            for (Map.Entry<String, String> e : profile.describe().entrySet())
                System.out.printf("%-20s %s%n", e.getKey(), e.getValue());
            return;
        }
        if (!args[0].equals("set") || args.length < 3) { System.err.println("bad arguments"); System.exit(1); }
        for (int i = 3; i + 1 < args.length; i += 2)
        {
            int index = switch (args[i]) {
                case "--primary" -> 0;
                case "--secondary" -> 1;
                case "--tertiary" -> 2;
                case "--emphasis" -> 3;
                default -> throw new IllegalArgumentException("unknown option " + args[i]);
            };
            profile.setColour(index, LittleProfile.parseHex(args[i + 1]));
        }
        File out = new File(args[2]);
        System.out.println("Synced profile now " + profile.save(out));
        LittleProfile check = new LittleProfile(out);
        for (int i = 0; i < 4; i++)
            System.out.printf("%-10s #%s%n", LittleProfile.COLOUR_NAMES[i], LittleProfile.hex(check.getColours()[i]));
    }
}
