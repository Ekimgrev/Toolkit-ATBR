package cwlib.structs.streaming;

import cwlib.io.Serializable;
import cwlib.io.serializer.Serializer;
import cwlib.resources.RPlan;
import cwlib.structs.profile.CollectableData;
import cwlib.structs.things.Thing;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import org.joml.Vector3f;

import java.util.ArrayList;

/**
 * One object (island) of a streaming chunk ({@link cwlib.resources.RStreamingChunk}): its bounds and
 * the things that make it up, stored as an embedded plan (a PLNb resource), plus the same per-object
 * lists a level's {@link ChunkFile} has (checkpoints, quests, collectables, GUIDs and hashes used).
 * Worked out from LBP3 PS4 level backups (r35128313, head 0x3f9 / sub-revision 0x218); the names of
 * the first three values are guesses.
 */
public class StreamingChunkObject implements Serializable
{
    public static final int BASE_ALLOCATION_SIZE = 0x80;

    /** 1-based index of the object in the chunk. */
    public int index;
    /** Always -1 in known data. */
    public int parentIndex = -1;
    /** 0x80 or 0x81 in known data. */
    public int flags;
    public Vector3f min, max;

    /** Things in the embedded plan that could be read (-1 if it couldn't be read). */
    public int thingCount = -1;
    /** Why the embedded plan couldn't be read, else null. */
    public String parseError;
    /** The object's things, read from the embedded plan (JSON only). */
    public Thing[] things;

    public ArrayList<StreamingCheckpoint> checkpointList = new ArrayList<>();
    public ArrayList<QuestTracker> questTrackerList = new ArrayList<>();
    public ArrayList<QuestSwitch> questSwitchList = new ArrayList<>();
    public ArrayList<CollectableData> collectablesList = new ArrayList<>();
    public ArrayList<GUID> guids = new ArrayList<>();
    public ArrayList<SHA1> hashes = new ArrayList<>();

    /** The embedded plan exactly as stored (written back unchanged). Not in JSON. */
    public transient byte[] planData;

    @Override
    public void serialize(Serializer serializer)
    {
        int subVersion = serializer.getRevision().getSubVersion();

        index = serializer.i32(index);
        parentIndex = serializer.i32(parentIndex);
        flags = serializer.i32(flags);
        min = serializer.v3(min);
        max = serializer.v3(max);

        planData = serializer.bytearray(planData);

        if (subVersion > 0x72)
            checkpointList = serializer.arraylist(checkpointList, StreamingCheckpoint.class);
        if (subVersion > 0xeb)
            questTrackerList = serializer.arraylist(questTrackerList, QuestTracker.class);
        if (subVersion > 0x118)
            questSwitchList = serializer.arraylist(questSwitchList, QuestSwitch.class);
        if (subVersion > 0x11d)
            collectablesList = serializer.arraylist(collectablesList, CollectableData.class);

        int numGuids = serializer.i32(guids != null ? guids.size() : 0);
        if (serializer.isWriting())
        {
            for (GUID guid : guids) serializer.getOutput().guid(guid);
        }
        else
        {
            guids = new ArrayList<>(numGuids);
            for (int i = 0; i < numGuids; ++i) guids.add(serializer.getInput().guid());
        }

        int numHashes = serializer.i32(hashes != null ? hashes.size() : 0);
        if (serializer.isWriting())
        {
            for (SHA1 sha1 : hashes) serializer.getOutput().sha1(sha1);
        }
        else
        {
            hashes = new ArrayList<>(numHashes);
            for (int i = 0; i < numHashes; ++i) hashes.add(serializer.getInput().sha1());
        }

        if (serializer.isWriting())
        {
            // The chunk lists what its embedded plans use.
            try
            {
                for (ResourceDescriptor descriptor : new SerializedResource(planData).getDependencies())
                    if (descriptor != null) serializer.addDependency(descriptor);
            }
            catch (Exception ex) { /* unreadable plan: nothing to list */ }
        }
        else readThings();
    }

    /** Reads {@link #things} from the embedded plan; failures are kept in {@link #parseError}. */
    public void readThings()
    {
        things = null;
        thingCount = -1;
        parseError = null;
        if (planData == null || planData.length == 0)
        {
            thingCount = 0;
            things = new Thing[0];
            return;
        }
        try
        {
            RPlan plan = new SerializedResource(planData).loadResource(RPlan.class);
            things = plan.getThings();
            int count = 0;
            for (Thing thing : things) if (thing != null) count++;
            thingCount = count;
        }
        catch (Throwable ex)
        {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            parseError = cause.getClass().getSimpleName() + ": " + cause.getMessage();
            things = null;
            thingCount = -1;
        }
    }

    @Override
    public int getAllocatedSize()
    {
        int size = BASE_ALLOCATION_SIZE;
        if (planData != null) size += planData.length;
        if (checkpointList != null) size += checkpointList.size() * 0x80;
        if (questTrackerList != null) size += questTrackerList.size() * 0x80;
        if (questSwitchList != null) size += questSwitchList.size() * 0x80;
        if (collectablesList != null) size += collectablesList.size() * 0x40;
        if (guids != null) size += guids.size() * 0x4;
        if (hashes != null) size += hashes.size() * 0x14;
        return size;
    }
}
