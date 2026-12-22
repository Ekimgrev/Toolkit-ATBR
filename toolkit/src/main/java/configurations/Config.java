package configurations;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import cwlib.CwlibConfiguration;
import cwlib.util.FileIO;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class Config
{
    public static Path path = Paths.get(CwlibConfiguration.JAR_DIRECTORY.getAbsolutePath(),
        "config.json");
    public static Config instance;

    public List<Profile> profiles = new ArrayList<>();
    public int currentProfile = 0;

    public boolean isDebug = false;
    public boolean useLegacyFileDialogue = !CwlibConfiguration.IS_WINDOWS;
    public boolean displayWarningOnDeletingEntry = true;
    public boolean displayWarningOnZeroEntry = true;
    public boolean addToArchiveOnCopy = true;
    /** Absolute paths of FARCs / profiles / FileDBs marked read-only. */
    public List<String> readOnlyPaths = new ArrayList<>();
    /** Paths we have already asked about auto-suggesting read-only. */
    public List<String> readOnlyPromptedPaths = new ArrayList<>();
    /** Show the welcome popup on launch (unticked with "Don't show this again"). */
    public boolean showWelcome = true;
    /** Review the plans in a template mod before it's saved (File > Settings > Templates). */
    public boolean reviewTemplatePlans = true;
    /** Program that Edit in External Editor opens textures with (blank = the system's default image editor). */
    public String externalEditorPath = "";
    /**
     * What to do when replacing a resource in a mod changes its hash and other resources reference
     * it by hash: "ask", "guid" (change them to a GUID reference) or "hash" (rewrite the hash).
     */
    public String guidReferences = "ask";
    /** Show unfinished or experimental tools, such as Music Sequencer MIDI export and the SDF Texture Previewer (File > Settings > Experimental). */
    public boolean enableExperimentalFeatures = false;
    /** Look for a newer release on GitHub when Toolkit starts (File > Settings > General). */
    public boolean checkForUpdates = true;
    /** The release tag the user chose "Skip This Version" for ("" = none). */
    public String skippedUpdateVersion = "";

    /** Default language table per database/mod/archive file (absolute path), loaded when that file is opened. */
    public Map<String, LanguageRef> archiveLanguages = new LinkedHashMap<>();
    /** Bookmarked files and folders (Bookmarks menu). */
    public List<Bookmark> bookmarks = new ArrayList<>();

    /** Import Animation bone-mapping presets: preset name -> (source bone -> target bone). */
    public Map<String, Map<String, String>> animationMappingPresets = new LinkedHashMap<>();

    public static Profile newProfile()
    {
        Profile profile = new Profile();
        Config.instance.profiles.add(profile);
        return profile;
    }

    public static void removeProfile(int index)
    {
        Config.instance.profiles.remove(index);
    }

    public Profile getCurrentProfile()
    {
        return this.profiles.get(this.currentProfile);
    }

    public static void generate()
    {
        Config config = new Config();

        Config.instance = config;
        config.currentProfile = 0;
        config.profiles.add(new Profile("Default"));

        Config.save();
    }

    public static boolean save()
    {
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        return FileIO.write(gson.toJson(Config.instance).getBytes(), Config.path.toString());
    }

    public static void initialize()
    {
        if (Files.exists(Config.path))
        {
            try
            {
                Config.instance = new Gson().fromJson(FileIO.readString(Config.path),
                    Config.class);
                // Generate default profiles if they don't exist.
                if (Config.instance.profiles == null || Config.instance.profiles.size() == 0)
                    Config.generate();
                ReadOnlyFiles.install();
            }
            catch (Exception ex)
            {
                System.err.println("Config is invalid, generating a new one.");
                Config.generate();
            }
        }
        else Config.generate();
        ReadOnlyFiles.install();
    }
}
