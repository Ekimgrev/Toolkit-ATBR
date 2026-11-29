package executables;

import cwlib.types.mods.HashFolderExport;
import cwlib.types.mods.Mod;

import java.io.File;

/**
 * Packs every plan in a folder into one hash-referenced .mod (see {@link HashFolderExport}).
 *
 * <pre>
 * java -cp toolkit.jar executables.QuickHashFolder &lt;folder&gt; -o &lt;out.mod&gt;
 *      [--title name] [--author name] [--description text] [--yes]
 * </pre>
 *
 * {@code --yes} continues when the folder has more than ten plans (the GUI asks instead).
 */
public class QuickHashFolder
{
    private static final String USAGE = """
        Usage: java -cp toolkit.jar executables.QuickHashFolder <folder> -o <out.mod> [options]
          --title <name>        Mod title (default: the folder's name)
          --author <name>       Mod author
          --description <text>  Mod description
          --yes                 Continue even if the folder has more than 10 plans
        Detects plans by the PLN resource header (not the file extension), skips everything
        else, bundles each plan and its custom (hash) dependencies from the folder or any
        loaded databases, and leaves GUID references as references. inventory.json carries
        each plan's title, description, icon and category for Tools > Install Mod(s).
        """;

    public static void main(String[] args)
    {
        if (args.length < 3)
        {
            System.out.print(USAGE);
            System.exit(1);
        }

        File folder = new File(args[0]);
        File output = null;
        HashFolderExport.Options options = new HashFolderExport.Options();
        boolean yes = false;
        for (int i = 1; i < args.length; ++i)
        {
            switch (args[i])
            {
                case "-o" -> output = new File(args[++i]);
                case "--title" -> options.title = args[++i];
                case "--author" -> options.author = args[++i];
                case "--description" -> options.description = args[++i];
                case "--yes", "-y", "--force" -> yes = true;
                default ->
                {
                    System.err.println("Unknown option " + args[i]);
                    System.out.print(USAGE);
                    System.exit(1);
                }
            }
        }
        if (output == null)
        {
            System.out.print(USAGE);
            System.exit(1);
        }
        if (!folder.isDirectory())
        {
            System.err.println("Not a directory: " + folder.getAbsolutePath());
            System.exit(1);
        }

        HashFolderExport.Result result = HashFolderExport.build(folder, options);
        if (result.plans.isEmpty())
        {
            System.err.println("No plan files in " + folder.getAbsolutePath() +
                " (detected by PLN header).");
            if (!result.skipped.isEmpty())
                System.err.println("Skipped: " + String.join(", ", result.skipped));
            System.exit(2);
        }

        if (result.plans.size() > HashFolderExport.PLAN_WARN_LIMIT && !yes)
        {
            System.err.println("This folder has " + result.plans.size() +
                " plans (more than " + HashFolderExport.PLAN_WARN_LIMIT +
                "). Pass --yes if you still want one mod with all of them.");
            System.exit(3);
        }
        else if (result.plans.size() > HashFolderExport.PLAN_WARN_LIMIT)
            System.err.println("Warning: packing " + result.plans.size() +
                " plans into one mod (more than " + HashFolderExport.PLAN_WARN_LIMIT + ").");

        if (!result.skipped.isEmpty())
        {
            System.out.println("Skipped " + result.skipped.size() + " non-plan file(s):");
            for (String name : result.skipped)
                System.out.println("  " + name);
        }

        for (HashFolderExport.PlanInfo plan : result.plans)
        {
            System.out.printf("  %-40s  %s  %d files  %d GUID refs%s%n",
                plan.title, plan.sha1, plan.bundled, plan.guidRefs,
                plan.missing.isEmpty() ? "" : "  missing: " + String.join(", ", plan.missing));
        }

        File parent = output.getParentFile();
        if (parent != null) parent.mkdirs();
        Mod mod = result.mod;
        if (!mod.save(output))
        {
            System.err.println("Failed to write " + output.getAbsolutePath());
            System.exit(4);
        }
        System.out.println("Wrote " + output.getAbsolutePath() + " (" + result.plans.size() +
            " plan(s), " + result.rows + " row(s), " + output.length() + " bytes).");
    }
}
