package cwlib.resources;

import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.io.Resource;
import cwlib.io.serializer.SerializationData;
import cwlib.io.serializer.Serializer;
import cwlib.structs.streaming.StreamingChunkObject;
import cwlib.types.data.Revision;

import java.util.ArrayList;

/**
 * A streaming chunk (CHKb): the part of a streamed LBP3 level that holds its objects. Levels list
 * their chunks in PWorld > streamingManager > levelData > chunkFileList. Each object's things are
 * an embedded plan; see {@link StreamingChunkObject}. Read for JSON export; written back unchanged.
 */
public class RStreamingChunk implements Resource
{
    public static final int BASE_ALLOCATION_SIZE = 0x10;

    public ArrayList<StreamingChunkObject> objects = new ArrayList<>();
    /** Value after the objects; 0 in known data. */
    public int trailingValue;

    @Override
    public void serialize(Serializer serializer)
    {
        objects = serializer.arraylist(objects, StreamingChunkObject.class);
        trailingValue = serializer.i32(trailingValue);
    }

    /** Things across all objects that could be read. */
    public int getThingCount()
    {
        int count = 0;
        for (StreamingChunkObject object : objects)
            if (object.thingCount > 0) count += object.thingCount;
        return count;
    }

    /** Objects whose embedded plan couldn't be read. */
    public int getFailedObjectCount()
    {
        int count = 0;
        for (StreamingChunkObject object : objects)
            if (object.parseError != null) count++;
        return count;
    }

    @Override
    public int getAllocatedSize()
    {
        int size = BASE_ALLOCATION_SIZE;
        for (StreamingChunkObject object : objects) size += object.getAllocatedSize();
        return size;
    }

    @Override
    public SerializationData build(Revision revision, byte compressionFlags)
    {
        Serializer serializer = new Serializer(this.getAllocatedSize(), revision, compressionFlags);
        serializer.struct(this, RStreamingChunk.class);
        return new SerializationData(
            serializer.getBuffer(),
            revision,
            compressionFlags,
            ResourceType.STREAMING_CHUNK,
            SerializationType.BINARY,
            serializer.getDependencies()
        );
    }
}
