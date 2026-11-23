package cwlib.structs.things.parts;

import cwlib.io.Serializable;
import cwlib.io.gson.GsonRevision;
import cwlib.io.serializer.Serializer;

public class PQuest implements Serializable
{
    public static final int BASE_ALLOCATION_SIZE = 0x100;

    public int type;

    // This is a guess really
    @GsonRevision(lbp3 = true, min = 0x9d)
    public String questID, objectiveID;

    @GsonRevision(lbp3 = true, min = 0x141)
    public int questKey, objectiveKey;

    /**
     * Type-specific data. Type 1: two strings and one or two flags; type 2: one string;
     * types 3 and 4 (eg. a quest goal): an int and three names, which LBP3 PS4 objects
     * store as "Unnamed Goal", "Unnamed Page", "Unnamed Quest" by default.
     */
    @GsonRevision(lbp3 = true, min = 0x47)
    public String text1, text2, text3;
    @GsonRevision(lbp3 = true, min = 0x47)
    public int value;
    @GsonRevision(lbp3 = true, min = 0x47)
    public boolean flag1, flag2;

    @Override
    public void serialize(Serializer serializer)
    {
        int subVersion = serializer.getRevision().getSubVersion();

        type = serializer.i32(type);

        if (subVersion > 0x9c)
        {
            questID = serializer.wstr(questID);
            objectiveID = serializer.wstr(objectiveID);
        }

        if (subVersion > 0x140)
        {
            questKey = serializer.i32(questKey);
            objectiveKey = serializer.i32(objectiveKey);
        }

        if (subVersion < 0x52)
            serializer.u8(0);

        // Older builds only threw on anything but type 5 (quest objectives); other types
        // (eg. type 3 goals in user objects) carry these extra fields.
        if (subVersion >= 0x47)
        {
            switch (type)
            {
                case 1:
                {
                    text1 = serializer.wstr(text1);
                    text2 = serializer.wstr(text2);
                    flag1 = serializer.bool(flag1);
                    if (subVersion >= 0x5e && subVersion < 0x127)
                        flag2 = serializer.bool(flag2);
                    break;
                }
                case 2:
                {
                    text1 = serializer.wstr(text1);
                    break;
                }
                case 3:
                case 4:
                {
                    value = serializer.i32(value);
                    text1 = serializer.wstr(text1);
                    text2 = serializer.wstr(text2);
                    text3 = serializer.wstr(text3);
                    break;
                }
                default:
                    break;
            }
        }
    }

    @Override
    public int getAllocatedSize()
    {
        int size = PQuest.BASE_ALLOCATION_SIZE;
        if (this.questID != null)
            size += (this.questID.length() * 0x2);
        if (this.objectiveID != null)
            size += (this.objectiveID.length() * 0x2);
        for (String text : new String[] { text1, text2, text3 })
            if (text != null) size += (text.length() * 0x2) + 0x8;
        return size;
    }
}
