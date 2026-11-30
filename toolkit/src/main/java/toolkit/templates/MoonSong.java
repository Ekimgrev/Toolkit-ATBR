package toolkit.templates;

import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.io.audio.VoipRecording;
import cwlib.io.audio.VoipReplace;
import cwlib.io.serializer.SerializationData;
import cwlib.resources.RPlan;
import cwlib.structs.things.Thing;
import cwlib.structs.things.components.npc.ActingData;
import cwlib.structs.things.parts.PSwitchInput;
import cwlib.types.SerializedResource;
import cwlib.types.archives.SaveArchive;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.util.Bytes;
import cwlib.util.Crypto;
import cwlib.util.GsonUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Moon Song (Pod Sackbot Glitch): a custom moon (an LBP2-format USER_PLANET item, sub type
 * MOON) with a Sackbot glued to it whose "Act" behaviour holds a recording. A Sackbot
 * recording is a performance (inputs, 30 per second) plus a VoIP clip; the glitch item has a
 * one-byte input buffer replayed for as many frames as the clip lasts, so the Sackbot stands
 * still and just "talks": when the moon shows in your Pod, its clip plays.
 * <p>
 * The template swaps the clip and sets the recording's length (its offset buffer: one entry
 * per 1/30 s, {@code ceil(clip frames x 0.6)} in both glitch items known) and nothing else.
 * The base mod's database has a hash-only row (GUID 0) for the clip, which {@link cwlib.types.mods.Mod}
 * doesn't keep, so the mod is edited at the file level: data.map rows keep their order,
 * paths, timestamps and GUIDs; data.farc is rebuilt like the original (FAR4, same save key,
 * hashinate); config.json and the zip keep their entry order.
 */
public final class MoonSong
{
    public static final String BUNDLED_BASE = "/templates/moon-song-sackbot.mod";
    /** The base mod's clip: 9017 frames, the longest Sackbot clip known to play on a moon. */
    public static final double PROVEN_SECONDS = 180.34;
    /** Longer clips are refused: nothing that long is known to load. */
    public static final double MAX_SECONDS = 600;

    private MoonSong() { }

    public static final class Request
    {
        /** WAV, OGG, MP3 (anything ffmpeg reads), or a .vop clip used as-is. */
        public File audio;
        /** Null: the bundled base (the community moon). */
        public File base;
        public ModTemplates.Details details = new ModTemplates.Details("Moon Song",
            "A custom moon whose Sackbot plays a song in your Pod.", "");
        /** Leave the item's name, description and creator exactly as in the base. */
        public boolean keepDetails;
        public int quality = -1;
        public boolean normalize = true;
        public float gainDb = 0;
    }

    public record Result(byte[] mod, List<String> log, List<String> warnings, SHA1 clip, SHA1 plan,
                         int clipFrames, int recordingFrames) { }

    /** Recording frames (30 per second) that cover a clip of this many 20 ms frames. */
    public static int recordingFrames(int clipFrames)
    {
        return (clipFrames * 3 + 4) / 5;
    }

    /** One data.map row. */
    static final class Row
    {
        String path; long timestamp; long size; SHA1 sha1; long guid;
    }

    public static byte[] readBase(File base) throws IOException
    {
        if (base != null) return Files.readAllBytes(base.toPath());
        try (InputStream in = MoonSong.class.getResourceAsStream(BUNDLED_BASE))
        {
            if (in == null) throw new IOException("The Moon Song base mod isn't bundled (" + BUNDLED_BASE + ")");
            return in.readAllBytes();
        }
    }

    public static Result build(Request request) throws IOException
    {
        if (request.audio == null) throw new IllegalArgumentException("No audio file chosen.");
        ArrayList<String> log = new ArrayList<>(), warnings = new ArrayList<>();

        // The base mod, entry by entry, in order.
        LinkedHashMap<String, byte[]> entries = new LinkedHashMap<>();
        LinkedHashMap<String, Long> times = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(readBase(request.base))))
        {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; )
            {
                entries.put(entry.getName(), zip.readAllBytes());
                times.put(entry.getName(), entry.getTime());
            }
        }
        byte[] map = entries.get("data.map"), farc = entries.get("data.farc");
        if (map == null || farc == null) throw new IOException("The base mod has no data.map/data.farc");
        int mapRevision = ByteBuffer.wrap(map).getInt();
        List<Row> rows = readMap(map);
        SaveArchive archive = new SaveArchive(farc);
        if (!Arrays.equals(buildFar4(farc, contents(archive)), farc))
            throw new IllegalStateException("The base mod's data.farc doesn't rebuild byte for byte; can't edit it safely.");

        Row planRow = null, clipRow = null;
        for (Row row : rows)
        {
            byte[] data = archive.extract(row.sha1);
            if (data == null) throw new IOException("data.farc is missing " + row.path);
            if (VoipRecording.isResource(data)) { if (clipRow != null) throw new IllegalStateException("The base has two clips."); clipRow = row; }
            else if (data.length > 4 && new String(data, 0, 4, StandardCharsets.ISO_8859_1).equals("PLNb"))
            { if (planRow != null) throw new IllegalStateException("The base has two plans."); planRow = row; }
        }
        if (planRow == null || clipRow == null) throw new IllegalStateException("The base needs one plan and one VoIP clip.");
        byte[] oldClip = archive.extract(clipRow.sha1), basePlan = archive.extract(planRow.sha1);
        log.add("Base: " + planRow.path + " + " + clipRow.path + String.format(Locale.ROOT, " (%.2f s)",
            VoipReplace.formatOf(oldClip).frames() * 0.02));

        // The clip.
        byte[] input = Files.readAllBytes(request.audio.toPath());
        byte[] clip;
        String source;
        if (VoipRecording.isResource(input))
        {
            clip = input;
            source = request.audio.getName() + " (a VoIP clip, used as-is)";
        }
        else
        {
            float[] samples = VoipReplace.readAudio(request.audio, request.normalize, request.gainDb);
            double seconds = samples.length / (double) VoipRecording.SAMPLE_RATE;
            if (seconds > MAX_SECONDS)
                throw new IllegalArgumentException(String.format(Locale.ROOT,
                    "The audio is %.1f s; Moon Song clips are limited to %.0f s (the longest known to work is %.1f s).",
                    seconds, MAX_SECONDS, PROVEN_SECONDS));
            clip = VoipReplace.encodeLike(oldClip, samples, request.quality, 0);
            source = String.format(Locale.ROOT, "%s -> Speex NB 8 kHz quality %d", request.audio.getName(),
                request.quality >= 0 ? request.quality : VoipReplace.formatOf(oldClip).quality());
        }
        byte[] payload = VoipRecording.payloadOf(clip);
        if (!VoipRecording.isTerminated(payload))
            warnings.add("The clip's Speex frames lack the game's terminator padding (made by an old encoder); " +
                         "clips like that crashed LBP3 in a Magic Mouth.");
        int frames = VoipRecording.inspect(payload).frames();
        double seconds = frames * 0.02;
        if (seconds > MAX_SECONDS)
            throw new IllegalArgumentException(String.format(Locale.ROOT, "The clip is %.1f s; the limit is %.0f s.", seconds, MAX_SECONDS));
        if (seconds > PROVEN_SECONDS + 0.01)
            warnings.add(String.format(Locale.ROOT, "The clip is %.1f s, longer than the %.1f s base clip, the longest " +
                                                    "known to play on a moon; untested.", seconds, PROVEN_SECONDS));
        SHA1 oldHash = clipRow.sha1, newHash = SHA1.fromBuffer(clip);
        int newCount = recordingFrames(frames);
        log.add(String.format(Locale.ROOT, "Clip: %s, %.2f s (%d frames), %d bytes", source, seconds, frames, clip.length));

        // The plan: clip reference and recording length patched in the Thing data.
        SerializedResource resource = new SerializedResource(basePlan);
        Revision revision = resource.getRevision();
        byte flags = resource.getCompressionFlags();
        RPlan plan = resource.loadResource(RPlan.class);
        if (!Arrays.equals(rebuild(plan, revision, flags, resource.getDependencies()), basePlan))
            throw new IllegalStateException("The base plan doesn't rebuild byte for byte; can't edit it safely.");
        ActingData acting = acting(plan, oldHash);
        int oldCount = acting.recording.offsetBuffer.length;
        boolean glitchShape = acting.recording.inputBuffer != null && acting.recording.inputBuffer.length == 1 &&
                              Arrays.stream(acting.recording.offsetBuffer).allMatch(x -> x == 0);
        if (!glitchShape)
            throw new IllegalStateException("The base Sackbot's recording has real moves (not the one-input glitch " +
                                            "recording); its length can't just be stretched.");
        byte[] things = plan.thingData;
        byte[] oldRef = Bytes.getResourceReference(new ResourceDescriptor(oldHash, ResourceType.VOIP_RECORDING), revision, flags);
        byte[] newRef = Bytes.getResourceReference(new ResourceDescriptor(newHash, ResourceType.VOIP_RECORDING), revision, flags);
        int ref = only(things, oldRef, 0, things.length, "the clip reference");
        // inputBuffer (1 byte), then offsetBuffer: count, and 0 bytes per entry (all zero).
        byte[] oldOffsets = concat(varint(1), new byte[] { acting.recording.inputBuffer[0] }, varint(oldCount), new byte[] { 0 });
        int at = only(things, oldOffsets, Math.max(0, ref - 512), ref, "the recording's input/offset buffers");
        byte[] newOffsets = concat(varint(1), new byte[] { acting.recording.inputBuffer[0] }, varint(newCount), new byte[] { 0 });
        ByteArrayOutputStream patched = new ByteArrayOutputStream();
        patched.write(things, 0, at);
        patched.write(newOffsets);
        int refAt = ref + (newOffsets.length - oldOffsets.length);
        patched.write(things, at + oldOffsets.length, ref - at - oldOffsets.length);
        patched.write(newRef);
        patched.write(things, ref + oldRef.length, things.length - ref - oldRef.length);
        String expected = describe(plan, oldHash, newHash, newCount);
        plan.thingData = patched.toByteArray();
        ActingData check = acting(plan, newHash);
        if (check.recording.offsetBuffer.length != newCount || !expected.equals(describe(plan, null, null, 0)))
            throw new IllegalStateException("The patched Sackbot doesn't read back as expected.");
        log.add(String.format(Locale.ROOT, "Plan: Sackbot Act recording -> the new clip; recording %d -> %d frames " +
            "(1/30 s each; covers %.2f s). Thing data byte-patched at 2 places (+%d bytes); everything else as saved.",
            oldCount, newCount, newCount / 30.0, refAt - ref));

        if (!request.keepDetails)
            ModTemplates.applyDetails(plan.inventoryData, request.details, warnings, null);
        ArrayList<ResourceDescriptor> dependencies = new ArrayList<>();
        for (ResourceDescriptor dependency : resource.getDependencies())
            dependencies.add(dependency.isHash() && oldHash.equals(dependency.getSHA1()) ?
                new ResourceDescriptor(newHash, ResourceType.VOIP_RECORDING) : dependency);
        byte[] planData = rebuild(plan, revision, flags, dependencies.toArray(ResourceDescriptor[]::new));
        RPlan built = new SerializedResource(planData).loadResource(RPlan.class);
        if (!Arrays.equals(built.thingData, plan.thingData) || acting(built, newHash).recording.offsetBuffer.length != newCount)
            throw new IllegalStateException("The plan didn't rebuild as patched.");
        if (!cwlib.util.PlanCheck.problems(built).isEmpty())
            throw new IllegalStateException(String.join("; ", cwlib.util.PlanCheck.problems(built)));
        SHA1 planHash = SHA1.fromBuffer(planData);
        log.add("Item: \"" + built.inventoryData.userCreatedDetails.name + "\" by " + built.inventoryData.creator +
                " (moon, " + built.inventoryData.type + ")");

        // data.farc and data.map: the same rows, two of them pointing at new data.
        ArrayList<byte[]> data = new ArrayList<>();
        for (Row row : rows)
        {
            byte[] bytes = row == clipRow ? clip : row == planRow ? planData : archive.extract(row.sha1);
            if (row == clipRow) { row.sha1 = newHash; row.size = clip.length; }
            if (row == planRow) { row.sha1 = planHash; row.size = planData.length; }
            data.add(bytes);
        }
        entries.put("data.farc", buildFar4(farc, data));
        entries.put("data.map", writeMap(mapRevision, rows));

        Map<String, Object> config = GsonUtils.fromJSON(new String(entries.get("config.json"), StandardCharsets.UTF_8),
            LinkedHashMap.class);
        if (!request.keepDetails)
        {
            config.put("ID", ModTemplates.safeName(request.details.title));
            config.put("title", request.details.title);
            config.put("description", request.details.description.isEmpty() ? "Made with New from Template (moon-song)" :
                request.details.description);
            if (!request.details.author.isEmpty()) config.put("author", request.details.author);
        }
        entries.put("config.json", new com.google.gson.Gson().toJson(config).getBytes(StandardCharsets.UTF_8));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out))
        {
            for (var entry : entries.entrySet())
            {
                ZipEntry zipEntry = new ZipEntry(entry.getKey());
                zipEntry.setMethod(ZipEntry.STORED);
                zipEntry.setSize(entry.getValue().length);
                CRC32 crc = new CRC32();
                crc.update(entry.getValue());
                zipEntry.setCrc(crc.getValue());
                Long time = times.get(entry.getKey());
                if (time != null && time > 0) zipEntry.setTime(time);
                zip.putNextEntry(zipEntry);
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return new Result(out.toByteArray(), log, warnings, newHash, planHash, frames, newCount);
    }

    /** The Act recording (sackbot behaviour) that plays this clip. */
    static ActingData acting(RPlan plan, SHA1 clip)
    {
        ActingData found = null;
        for (Thing thing : plan.getThings())
        {
            if (thing == null || !thing.hasPart(Part.SWITCH_INPUT)) continue;
            PSwitchInput input = thing.getPart(Part.SWITCH_INPUT);
            if (input.sackbotBehavior == null || input.sackbotBehavior.actingData == null) continue;
            ActingData acting = input.sackbotBehavior.actingData;
            if (acting.VoIPRecording != null && acting.VoIPRecording.isHash() && clip.equals(acting.VoIPRecording.getSHA1()))
            {
                if (found != null) throw new IllegalStateException("Two Sackbot recordings play the clip.");
                found = acting;
            }
        }
        if (found == null) throw new IllegalStateException("No Sackbot Act recording plays " + clip);
        return found;
    }

    /** The plan's Things as JSON, with the clip and recording length set as given (for diffing). */
    private static String describe(RPlan plan, SHA1 oldClip, SHA1 newClip, int count)
    {
        Thing[] things = plan.getThings();
        if (oldClip != null)
            for (Thing thing : things)
            {
                if (thing == null || !thing.hasPart(Part.SWITCH_INPUT)) continue;
                PSwitchInput input = thing.getPart(Part.SWITCH_INPUT);
                if (input.sackbotBehavior == null || input.sackbotBehavior.actingData == null) continue;
                ActingData acting = input.sackbotBehavior.actingData;
                if (acting.VoIPRecording != null && acting.VoIPRecording.isHash() && oldClip.equals(acting.VoIPRecording.getSHA1()))
                {
                    acting.VoIPRecording = new ResourceDescriptor(newClip, ResourceType.VOIP_RECORDING);
                    acting.recording.offsetBuffer = new int[count];
                }
            }
        return GsonUtils.toJSON(things);
    }

    private static byte[] rebuild(RPlan plan, Revision revision, byte flags, ResourceDescriptor[] dependencies)
    {
        return SerializedResource.compress(new SerializationData(plan.build(revision, flags).getBuffer(), revision,
            flags, ResourceType.PLAN, SerializationType.BINARY, dependencies));
    }

    private static List<byte[]> contents(SaveArchive archive)
    {
        ArrayList<byte[]> list = new ArrayList<>();
        for (var fat : archive) list.add(archive.extract(fat.getSHA1()));
        return list;
    }

    /**
     * A FAR4 archive like {@code like}: resources sorted by hash, the same save key, a fresh
     * FAT, and the hashinate (HMAC) if the original has one.
     */
    static byte[] buildFar4(byte[] like, List<byte[]> resources)
    {
        ByteBuffer tail = ByteBuffer.wrap(like);
        int count = tail.getInt(like.length - 8);
        if (!new String(like, like.length - 4, 4, StandardCharsets.ISO_8859_1).equals("FAR4"))
            throw new IllegalStateException("data.farc isn't a FAR4 archive");
        int fatOffset = like.length - 8 - 0x14 - count * 0x1c;
        byte[] saveKey = Arrays.copyOfRange(like, fatOffset - 0x84, fatOffset);
        byte[] oldHashinate = Arrays.copyOfRange(like, like.length - 8 - 0x14, like.length - 8);
        boolean hashinate = !Arrays.equals(oldHashinate, new byte[0x14]);

        LinkedHashMap<String, byte[]> unique = new LinkedHashMap<>();
        for (byte[] resource : resources) unique.put(SHA1.fromBuffer(resource).toString(), resource);
        String[] hashes = unique.keySet().toArray(String[]::new);
        Arrays.sort(hashes);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteBuffer fat = ByteBuffer.allocate(hashes.length * 0x1c);
        int offset = 0;
        for (String hash : hashes)
        {
            byte[] resource = unique.get(hash);
            out.writeBytes(resource);
            fat.put(new SHA1(hash).getHash()).putInt(offset).putInt(resource.length);
            offset += resource.length;
        }
        if (offset % 4 != 0) out.writeBytes(new byte[4 - offset % 4]);
        out.writeBytes(saveKey);
        out.writeBytes(fat.array());
        int hashinateOffset = out.size();
        out.writeBytes(new byte[0x14]);
        out.writeBytes(ByteBuffer.allocate(4).putInt(hashes.length).array());
        out.writeBytes("FAR4".getBytes(StandardCharsets.ISO_8859_1));
        byte[] archive = out.toByteArray();
        if (hashinate)
            System.arraycopy(Crypto.HMAC(archive, Crypto.HASHINATE_KEY).getHash(), 0, archive, hashinateOffset, 0x14);
        return archive;
    }

    static List<Row> readMap(byte[] map)
    {
        ByteBuffer in = ByteBuffer.wrap(map);
        int revision = in.getInt();
        if ((revision >> 0x10) < 0x148) throw new IllegalStateException("data.map isn't in the LBP3 format");
        int count = in.getInt();
        ArrayList<Row> rows = new ArrayList<>();
        for (int i = 0; i < count; i++)
        {
            Row row = new Row();
            byte[] path = new byte[in.getShort() & 0xFFFF];
            in.get(path);
            row.path = new String(path, StandardCharsets.UTF_8);
            row.timestamp = in.getInt() & 0xFFFFFFFFL;
            row.size = in.getInt() & 0xFFFFFFFFL;
            byte[] sha1 = new byte[20];
            in.get(sha1);
            row.sha1 = new SHA1(sha1);
            row.guid = in.getInt() & 0xFFFFFFFFL;
            rows.add(row);
        }
        if (in.hasRemaining()) throw new IllegalStateException("data.map has trailing bytes");
        return rows;
    }

    static byte[] writeMap(int revision, List<Row> rows)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteBuffer head = ByteBuffer.allocate(8).putInt(revision).putInt(rows.size());
        out.writeBytes(head.array());
        for (Row row : rows)
        {
            byte[] path = row.path.getBytes(StandardCharsets.UTF_8);
            out.writeBytes(ByteBuffer.allocate(2).putShort((short) path.length).array());
            out.writeBytes(path);
            out.writeBytes(ByteBuffer.allocate(8).putInt((int) row.timestamp).putInt((int) row.size).array());
            out.writeBytes(row.sha1.getHash());
            out.writeBytes(ByteBuffer.allocate(4).putInt((int) row.guid).array());
        }
        return out.toByteArray();
    }

    private static int only(byte[] data, byte[] pattern, int from, int to, String what)
    {
        int found = -1;
        for (int i = from; i + pattern.length <= to; i++)
        {
            boolean match = true;
            for (int j = 0; j < pattern.length && match; j++) match = data[i + j] == pattern[j];
            if (!match) continue;
            if (found != -1) throw new IllegalStateException("Found " + what + " twice in the Thing data.");
            found = i;
        }
        if (found == -1) throw new IllegalStateException("Couldn't find " + what + " in the Thing data.");
        return found;
    }

    private static byte[] varint(int value)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long v = value & 0xFFFFFFFFL;
        do
        {
            int b = (int) (v & 0x7F);
            v >>>= 7;
            out.write(v != 0 ? b | 0x80 : b);
        }
        while (v != 0);
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... parts)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.writeBytes(part);
        return out.toByteArray();
    }

    /** Reads the clip of a Moon Song mod (for checks and tests). */
    public static byte[][] planAndClip(byte[] mod) throws IOException
    {
        byte[] map = null, farc = null;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(mod)))
        {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; )
            {
                if (entry.getName().equals("data.map")) map = zip.readAllBytes();
                if (entry.getName().equals("data.farc")) farc = zip.readAllBytes();
            }
        }
        SaveArchive archive = new SaveArchive(farc);
        byte[] plan = null, clip = null;
        for (Row row : readMap(map))
        {
            byte[] data = archive.extract(row.sha1);
            if (data == null || !SHA1.fromBuffer(data).equals(row.sha1) || data.length != row.size)
                throw new IllegalStateException("data.map row " + row.path + " doesn't match data.farc");
            if (VoipRecording.isResource(data)) clip = data;
            else plan = data;
        }
        return new byte[][] { plan, clip };
    }
}
