package cwlib.types.mods;

import com.google.gson.annotations.SerializedName;

/**
 * Which console a mod's data was made for, stored as the "platform" field of config.json.
 * <p>
 * The JSON values are the lower-case strings "ps3", "ps4", "vita" and "unknown". A mod without
 * the field (every mod made before the field existed), or with a value this version doesn't
 * know, is {@link #UNKNOWN}. Other Toolkits ignore the field.
 */
public enum ModPlatform
{
    @SerializedName("unknown") UNKNOWN("Unknown"),
    @SerializedName("ps3") PS3("PS3"),
    @SerializedName("ps4") PS4("PS4"),
    @SerializedName("vita") VITA("Vita");

    private final String label;

    ModPlatform(String label)
    {
        this.label = label;
    }

    /** Name shown in the UI. */
    public String getLabel()
    {
        return this.label;
    }

    /** The value written to config.json. */
    public String getJsonValue()
    {
        return this.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** null (a missing or unrecognized JSON value) reads as {@link #UNKNOWN}. */
    public static ModPlatform orUnknown(ModPlatform platform)
    {
        return platform == null ? UNKNOWN : platform;
    }

    @Override
    public String toString()
    {
        return this.label;
    }
}
