package cwlib.io.audio;

import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.io.serializer.SerializationData;
import cwlib.resources.RPlan;
import cwlib.structs.things.Thing;
import cwlib.structs.things.components.script.ScriptObject;
import cwlib.structs.things.parts.PScript;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.util.Bytes;
import cwlib.util.Matcher;
import cwlib.util.PlanCheck;

import cwlib.io.imports.ReferenceUpdater;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;

import java.io.File;
import java.util.ArrayList;
import java.util.function.BiConsumer;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Replacing the audio of a VoIP recording, and repointing what speaks it.
 * <ul>
 *   <li>{@link #formatOf}: the format of an existing clip (container, revision, compression
 *       flags, the Speex quality its frames were recorded at, length);</li>
 *   <li>{@link #encodeLike}: new audio encoded in that format;</li>
 *   <li>{@link #repoint}: a resource that references the old clip by hash (a Magic Mouth plan,
 *       a level...) pointed at the new one, with the speaking script's {@code DialogueLengthMs}
 *       (always frames x 20 ms in game-saved data) set to the new length.</li>
 * </ul>
 * Thing data is never re-serialized (cwlib can't write LBP3 script instances back byte for
 * byte): references and the length are patched in place, the plan's other fields are rebuilt
 * only when that round-trips exactly, and the result is parsed back and checked.
 */
public final class VoipReplace
{
    public static final String LENGTH_FIELD = "DialogueLengthMs", RESOURCE_FIELD = "VoIPResource";
    /** The length field sits just before the clip reference in the speech script's fields. */
    private static final int LENGTH_WINDOW = 48;
    /** Speex NB: the highest quality (0-8) that encodes with each submode. */
    private static final int[] SUBMODE_QUALITY = { 0, 0, 2, 4, 6, 8, 8, 8, 1 };

    private VoipReplace() { }

    public record Format(boolean resource, Revision revision, byte compressionFlags, int quality, int frames)
    {
        public int lengthMs() { return frames * 20; }
    }

    /** The format of an existing clip (full resource or bare payload). */
    public static Format formatOf(byte[] clip)
    {
        byte[] payload = VoipRecording.payloadOf(clip);
        VoipRecording.Info info = VoipRecording.inspect(payload);
        // The submode most frames use, ignoring submode 8 (the low-rate frames the game's
        // encoder uses for near-silence).
        int best = 5, count = -1;
        for (int submode = 1; submode <= 7; submode++)
            if (info.submodeCounts()[submode] > count) { count = info.submodeCounts()[submode]; best = submode; }
        int quality = count <= 0 ? VoipRecording.MAX_QUALITY : SUBMODE_QUALITY[best];
        if (!VoipRecording.isResource(clip)) return new Format(false, null, (byte) 0, quality, info.frames());
        SerializedResource resource = new SerializedResource(clip);
        return new Format(true, resource.getRevision(), resource.getCompressionFlags(), quality, info.frames());
    }

    /** Reads audio (WAV, or anything ffmpeg reads) as 8 kHz mono, normalized/gained. */
    public static float[] readAudio(File file, boolean normalize, float gainDb) throws IOException
    {
        AudioIO.Clip clip = AudioIO.read(file);
        float[] samples = AudioIO.resample(clip.samples(), clip.sampleRate(), VoipRecording.SAMPLE_RATE);
        if (normalize) samples = AudioIO.normalize(samples, (float) Math.pow(10, -1 / 20.0));
        if (gainDb != 0)
        {
            float gain = (float) Math.pow(10, gainDb / 20.0);
            for (int i = 0; i < samples.length; i++) samples[i] *= gain;
        }
        if (samples.length == 0) throw new IllegalArgumentException(file.getName() + " has no audio.");
        return samples;
    }

    /**
     * 8 kHz samples encoded as a clip in the original's format: the same Speex quality (unless
     * {@code quality} is 0-8), and the same container (full resource with the original's
     * revision and compression flags, or a bare payload).
     *
     * @param frames pad/trim to this many frames, or 0 to keep the audio's length
     */
    public static byte[] encodeLike(byte[] original, float[] samples, int quality, int frames)
    {
        Format format = formatOf(original);
        if (frames > 0) samples = Arrays.copyOf(samples, frames * VoipRecording.FRAME_SAMPLES);
        byte[] payload = VoipRecording.encode(samples, quality >= 0 ? quality : format.quality(), 10);
        return format.resource() ? VoipRecording.toResource(payload, original, null, (byte) 0) : payload;
    }

    /**
     * A resource that references {@code oldClip} by hash, pointed at {@code newClip}, with the
     * speaking script's length field set to {@code newLengthMs} wherever it was
     * {@code oldLengthMs}. Returns null if the resource doesn't reference the old clip.
     */
    public static byte[] repoint(byte[] data, SHA1 oldClip, SHA1 newClip, int oldLengthMs, int newLengthMs,
                                 List<String> log)
    {
        SerializedResource resource = new SerializedResource(data);
        ResourceDescriptor oldDescriptor = new ResourceDescriptor(oldClip, ResourceType.VOIP_RECORDING);
        ResourceDescriptor newDescriptor = new ResourceDescriptor(newClip, ResourceType.VOIP_RECORDING);
        if (!Arrays.asList(resource.getDependencies()).contains(oldDescriptor)) return null;
        Revision revision = resource.getRevision();
        byte flags = resource.getCompressionFlags();
        byte[] oldRef = Bytes.getResourceReference(oldDescriptor, revision, flags);
        byte[] newRef = Bytes.getResourceReference(newDescriptor, revision, flags);
        byte[] payload = resource.getStream().getBuffer();
        boolean isPlan = resource.getResourceType() == ResourceType.PLAN;

        // Plans that rebuild byte for byte get the Thing data patched through RPlan (so the
        // length may change size); anything else is patched in place, same size only.
        RPlan plan = isPlan ? resource.loadResource(RPlan.class) : null;
        boolean exact = isPlan && Arrays.equals(plan.build(revision, flags).getBuffer(), payload);
        byte[] newPayload;
        if (exact)
        {
            plan.thingData = Bytes.replace(plan.thingData, oldRef, newRef);
            plan.thingData = patchLengths(plan.thingData, newRef, oldLengthMs, newLengthMs, flags, log, true);
            newPayload = plan.build(revision, flags).getBuffer();
        }
        else
        {
            newPayload = Bytes.replace(payload, oldRef, newRef);
            newPayload = patchLengths(newPayload, newRef, oldLengthMs, newLengthMs, flags, log, false);
        }
        ResourceDescriptor[] dependencies = resource.getDependencies().clone();
        for (int i = 0; i < dependencies.length; i++)
            if (oldDescriptor.equals(dependencies[i])) dependencies[i] = newDescriptor;
        data = SerializedResource.compress(new SerializationData(newPayload, revision, flags,
            resource.getResourceType(), SerializationType.BINARY, dependencies));
        if (isPlan)
        {
            RPlan check = new SerializedResource(data).loadResource(RPlan.class);
            verify(check, newClip, -1);
            List<String> problems = PlanCheck.problems(check);
            if (!problems.isEmpty()) throw new IllegalStateException(String.join("; ", problems));
        }
        return data;
    }

    /**
     * Replaces a clip row in a database and repoints every resource that speaks it (see
     * {@link #repoint}); resources that referenced those by hash are updated in turn.
     *
     * @return paths of the resources that were updated
     */
    public static List<String> replaceInDatabase(FileDB database, FileDBRow row, byte[] clip,
                                                 BiConsumer<FileDBRow, byte[]> replacer, List<String> log)
    {
        byte[] original = database.extract(row.getSHA1());
        int oldLength = VoipRecording.inspect(VoipRecording.payloadOf(original)).frames() * 20;
        int newLength = VoipRecording.inspect(VoipRecording.payloadOf(clip)).frames() * 20;
        SHA1 oldHash = row.getSHA1();
        replacer.accept(row, clip);
        SHA1 newHash = row.getSHA1();
        renameBundle(row);
        ArrayList<String> updated = new ArrayList<>();
        if (oldHash.equals(newHash)) return updated;
        ArrayList<FileDBRow> rows = new ArrayList<>();
        for (FileDBRow other : database) if (other != row) rows.add(other);
        for (FileDBRow other : rows)
        {
            byte[] data = database.extract(other.getSHA1());
            if (data == null || data.length < 4) continue;
            try { new SerializedResource(data); }
            catch (RuntimeException ex) { continue; } // not a resource (eg. raw texture data)
            byte[] patched = repoint(data, oldHash, newHash, oldLength, newLength, log);
            if (patched == null) continue;
            SHA1 before = other.getSHA1();
            ResourceType type = new SerializedResource(patched).getResourceType();
            replacer.accept(other, patched);
            updated.add(other.getPath());
            renameBundle(other);
            updated.addAll(ReferenceUpdater.update(database, before, other.getSHA1(), type, replacer));
        }
        return updated;
    }

    /** Rows named after their hash (bundles/resources/<type>/<sha1>.<ext>) are renamed after the new one. */
    public static void renameBundle(FileDBRow row)
    {
        String path = row.getPath();
        if (path != null && path.startsWith("bundles/") && path.matches(".*/[0-9a-f]{40}\\.[a-z]+$"))
            row.setPath(path.replaceFirst("[0-9a-f]{40}(\\.[a-z]+)$", row.getSHA1().toString() + "$1"));
    }

    /** Patches the length varint before each occurrence of {@code ref}; returns the same array if unchanged. */
    private static byte[] patchLengths(byte[] data, byte[] ref, int oldLengthMs, int newLengthMs, byte flags,
                                       List<String> log, boolean resize)
    {
        int[] refs = Matcher.indicesOf(data, ref);
        if (refs.length == 0) throw new IllegalStateException("The clip reference isn't in the data.");
        if (oldLengthMs == newLengthMs) return data;
        byte[] from = Bytes.getIntegerBuffer(oldLengthMs, flags), to = Bytes.getIntegerBuffer(newLengthMs, flags);
        byte[] out = data;
        int patched = 0;
        for (int r = refs.length - 1; r >= 0; r--) // from the end, so earlier offsets stay valid
        {
            int before = refs[r], found = -1, matches = 0;
            for (int i = Math.max(0, before - LENGTH_WINDOW); i + from.length <= before; i++)
                if (Arrays.equals(out, i, i + from.length, from, 0, from.length)) { found = i; matches++; }
            if (matches != 1)
            {
                if (log != null) log.add("warning: couldn't find " + LENGTH_FIELD + " (" + oldLengthMs +
                                         ") before a clip reference; left as it was");
                continue;
            }
            if (from.length != to.length && !resize)
            {
                if (log != null) log.add("warning: " + LENGTH_FIELD + " " + oldLengthMs + " -> " + newLengthMs +
                                         " changes size here; left at " + oldLengthMs + " (use --match-length)");
                continue;
            }
            byte[] next = new byte[out.length - from.length + to.length];
            System.arraycopy(out, 0, next, 0, found);
            System.arraycopy(to, 0, next, found, to.length);
            System.arraycopy(out, found + from.length, next, found + to.length, out.length - found - from.length);
            out = next;
            patched++;
        }
        if (log != null && patched > 0)
            log.add(LENGTH_FIELD + " " + oldLengthMs + " -> " + newLengthMs + " ms (" + patched + " place(s))");
        return out;
    }

    /** Some speech script must point at the clip, each with this length (unless it's -1). */
    public static void verify(RPlan plan, SHA1 clip, int lengthMs)
    {
        int speaking = 0;
        for (Thing thing : plan.getThings())
        {
            if (thing == null || !thing.hasPart(Part.SCRIPT)) continue;
            PScript script = thing.getPart(Part.SCRIPT);
            if (script.instance == null) continue;
            var resourceField = script.instance.getField(RESOURCE_FIELD);
            var lengthField = script.instance.getField(LENGTH_FIELD);
            if (resourceField == null || lengthField == null) continue;
            Object value = resourceField.value instanceof ScriptObject object ? object.value : resourceField.value;
            if (!(value instanceof ResourceDescriptor descriptor) || !descriptor.isHash() ||
                !clip.equals(descriptor.getSHA1())) continue;
            speaking++;
            if (lengthMs >= 0 && (!(lengthField.value instanceof Number number) || number.intValue() != lengthMs))
                throw new IllegalStateException("A script speaking the clip has " + LENGTH_FIELD + " " +
                                                lengthField.value + ", expected " + lengthMs);
        }
        if (speaking == 0) throw new IllegalStateException("No script in the plan speaks the new clip.");
    }
}
