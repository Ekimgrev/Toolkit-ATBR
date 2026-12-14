package cwlib.types.mods;

public class ModInfo
{
    public String ID = "sample";
    public String type = "pack";
    public String title = "Untitled Mod";
    public String version = "1.0";
    public String author = "Sackthing";
    public String description = "No description was provided.";

    /**
     * Console the mod's data was made for ("ps3", "ps4", "vita" or "unknown" in config.json).
     * Missing in mods made before this field existed, which read as {@link ModPlatform#UNKNOWN}.
     * Read it through {@link #getPlatform()}: a value Gson couldn't map is null here.
     */
    public ModPlatform platform = ModPlatform.UNKNOWN;

    /**
     * True when the platform was chosen on purpose (the Mod Manager) in this session. Not saved.
     * Auto-detection only ever fills in an {@link ModPlatform#UNKNOWN} platform and never when
     * this is set, so choosing Unknown by hand keeps it for the session.
     */
    public transient boolean platformChosen = false;

    public ModPlatform getPlatform()
    {
        return ModPlatform.orUnknown(this.platform);
    }

    /** Sets the platform as a deliberate choice, which auto-detection never overwrites. */
    public void choosePlatform(ModPlatform platform)
    {
        this.platform = ModPlatform.orUnknown(platform);
        this.platformChosen = true;
    }
}
