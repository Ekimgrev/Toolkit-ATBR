package cwlib.types.data;

import com.google.gson.annotations.JsonAdapter;
import cwlib.io.Serializable;
import cwlib.io.gson.NetworkPlayerIDSerializer;
import cwlib.io.serializer.Serializer;

@JsonAdapter(NetworkPlayerIDSerializer.class)
public class NetworkPlayerID implements Serializable
{
    public static final int BASE_ALLOCATION_SIZE = NetworkOnlineID.BASE_ALLOCATION_SIZE + 0x10;

    private NetworkOnlineID handle = new NetworkOnlineID();
    private byte[] opt = new byte[8];
    private byte[] reserved = new byte[8];

    public NetworkPlayerID() { }

    public NetworkPlayerID(String psid)
    {
        this.handle = new NetworkOnlineID(psid);
    }

    /**
     * An ID with its platform/region data, eg. opt "a0usps4" and reserved {1} as a PS4 profile
     * saves it (a bare ID leaves both zeroed).
     */
    public NetworkPlayerID(String psid, byte[] opt, byte[] reserved)
    {
        this.handle = new NetworkOnlineID(psid);
        this.opt = java.util.Arrays.copyOf(opt, 8);
        this.reserved = java.util.Arrays.copyOf(reserved, 8);
    }

    @Override
    public void serialize(Serializer serializer)
    {
        handle = serializer.struct(handle, NetworkOnlineID.class);

        boolean lengthPrefixed = serializer.getRevision().getVersion() < 0x234;

        if (lengthPrefixed) serializer.i32(8);
        opt = serializer.bytes(opt, 8);

        if (lengthPrefixed) serializer.i32(8);
        reserved = serializer.bytes(reserved, 8);
    }

    /**
     * This ID with another online ID, keeping the platform/region data (opt, reserved; eg.
     * "a0usps4" on a PS4 profile) that a bare {@code new NetworkPlayerID(psid)} leaves zeroed.
     */
    public NetworkPlayerID withHandle(String psid)
    {
        NetworkPlayerID id = this.clone();
        id.handle = new NetworkOnlineID(psid);
        return id;
    }

    public NetworkOnlineID getHandle()
    {
        return this.handle;
    }


    @Override
    public int getAllocatedSize()
    {
        return BASE_ALLOCATION_SIZE;
    }

    @Override
    public NetworkPlayerID clone()
    {
        NetworkPlayerID id = new NetworkPlayerID();
        id.handle = new NetworkOnlineID(this.handle.toString());
        id.opt = this.opt.clone();
        id.reserved = this.reserved.clone();
        return id;
    }

    @Override
    public boolean equals(Object other)
    {
        if (other == this) return true;
        if (!(other instanceof NetworkPlayerID otherID)) return false;
        return otherID.handle.equals(this.handle);
    }

    @Override
    public String toString()
    {
        return this.handle.toString();
    }
}
