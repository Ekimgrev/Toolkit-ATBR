package toolkit.musicengine;

import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.types.mods.ModPlatform;

import java.io.File;
import java.nio.file.Files;
import java.util.Locale;

/**
 * Writes a song back out. An unedited song is written byte for byte as loaded; an edited one is re-serialized
 * from the game objects with the original revision and compression. Never overwrites by itself: callers ask the user
 * before passing the original file.
 */
public final class SongSaver
{
    private SongSaver() { }

    /** The plan / level resource bytes: the original bytes when nothing changed. */
    public static byte[] resourceBytes(Song song)
    {
        if (!song.edited && song.originalData != null) return song.originalData;
        return reserialize(song);
    }

    /** Always re-serializes (the round-trip check uses this on an unedited song too). */
    public static byte[] reserialize(Song song)
    {
        SerializedResource res = song.resource;
        if (song.plan != null)
        {
            song.plan.setThings(song.planThings);
            return SerializedResource.compress(song.plan.build(res.getRevision(), res.getCompressionFlags()));
        }
        if (song.level != null)
            return SerializedResource.compress(song.level.build(res.getRevision(), res.getCompressionFlags()));
        throw new IllegalStateException("nothing to save");
    }

    /** Default file extension for Save As. */
    public static String extension(Song song)
    {
        if (song.kind == Song.Kind.MOD) return "mod";
        return song.plan != null ? "plan" : "bin";
    }

    /**
     * Save As: a mod song becomes a copy of its mod with the plan / level replaced (same path and GUID); otherwise
     * the plan / level file itself. Returns the bytes written for the resource.
     */
    public static byte[] saveAs(Song song, File out) throws Exception
    {
        byte[] data = resourceBytes(song);
        if (song.kind == Song.Kind.MOD && out.getName().toLowerCase(Locale.ROOT).endsWith(".mod"))
        {
            Mod mod = new Mod(song.file);
            FileDBRow row = song.modRow.getGUID() != null ? mod.get(song.modRow.getGUID()) : mod.get(song.modRow.getPath());
            if (row == null) throw new IllegalStateException("the plan isn't in " + song.file.getName() + " any more");
            if (song.edited)
            {
                mod.add(data);
                row.setSHA1(SHA1.fromBuffer(data));
                row.setSize(data.length);
            }
            if (!mod.save(out)) throw new IllegalStateException("couldn't write " + out.getName());
        }
        else Files.write(out.toPath(), data);
        song.edited = false;
        song.originalData = data;
        return data;
    }

    /**
     * Export to Game: a new PS4 .mod holding the (edited) sequencer plan or level as a new resource with a fresh GUID,
     * plus the other files of the song's own mod (samples, instruments, textures) so its references still resolve.
     * Install it like any other mod (eg. through the level-backup bot).
     */
    public static GUID exportToGame(Song song, File out, String title) throws Exception
    {
        byte[] data = resourceBytes(song);
        Mod mod = new Mod();
        if (song.kind == Song.Kind.MOD && song.file != null)
        {
            Mod source = new Mod(song.file);
            for (FileDBRow row : source)
            {
                if (song.modRow != null && row.getSHA1() != null && row.getSHA1().equals(song.modRow.getSHA1())) continue;
                byte[] bytes = source.extract(row.getSHA1());
                if (bytes == null) continue;
                mod.add(row.getPath(), bytes, row.getGUID());
            }
        }
        String safe = (title == null || title.isBlank() ? "sequencer" : title).replaceAll("[^A-Za-z0-9_-]+", "_").toLowerCase(Locale.ROOT);
        String path = song.plan != null ? "gamedata/music_engine/" + safe + ".plan" : "gamedata/music_engine/" + safe + ".bin";
        FileDBRow row = mod.add(path, data, null);
        mod.getConfig().title = title == null || title.isBlank() ? "Music Engine export" : title;
        mod.getConfig().description = "Music sequencer exported by the LBP Music Engine (Toolkit: Alternate Branch).";
        mod.getConfig().choosePlatform(ModPlatform.PS4);
        if (!mod.save(out)) throw new IllegalStateException("couldn't write " + out.getName());
        return row.getGUID();
    }
}
