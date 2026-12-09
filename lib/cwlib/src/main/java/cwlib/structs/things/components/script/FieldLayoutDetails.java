package cwlib.structs.things.components.script;

import java.util.EnumSet;

import com.google.gson.annotations.JsonAdapter;

import cwlib.enums.BuiltinType;
import cwlib.enums.MachineType;
import cwlib.enums.ModifierType;
import cwlib.io.Serializable;
import cwlib.io.gson.FieldSerializer;
import cwlib.io.gson.GsonRevision;
import cwlib.io.serializer.Serializer;

@JsonAdapter(FieldSerializer.class)
public class FieldLayoutDetails implements Serializable
{
    public static final int BASE_ALLOCATION_SIZE = 0x20;

    public String name;
    public EnumSet<ModifierType> modifiers = EnumSet.noneOf(ModifierType.class);
    public MachineType machineType = MachineType.VOID;

    @GsonRevision(min = 0x145)
    public BuiltinType fishType = BuiltinType.VOID;

    public byte dimensionCount;
    public MachineType arrayBaseMachineType = MachineType.VOID;
    public int instanceOffset;

    public Object value;

    public FieldLayoutDetails() { }

    public FieldLayoutDetails(FieldLayoutDetails details)
    {
        this.name = details.name;
        this.modifiers = details.modifiers.clone();
        this.machineType = details.machineType;
        this.fishType = details.fishType;
        this.dimensionCount = details.dimensionCount;
        this.arrayBaseMachineType = details.arrayBaseMachineType;
        this.instanceOffset = details.instanceOffset;
    }

    @Override
    public void serialize(Serializer serializer)
    {
        int version = serializer.getRevision().getVersion();

        name = serializer.str(name);

        if (serializer.isWriting())
        {
            short flags = ModifierType.getFlags(modifiers);
            if (version >= 0x3d9) serializer.getOutput().i16(flags);
            else serializer.getOutput().i32(flags);
        }
        else
        {
            int flags = (version >= 0x3d9) ? serializer.getInput().i16() :
                serializer.getInput().i32();
            modifiers = ModifierType.fromValue(flags);
        }

        // From 0x3d9 (with the 16-bit modifier flags) the machine and fish types are single
        // bytes; seen in LBP3 PS4 streaming chunks (r35128313).
        boolean small = version >= 0x3d9;
        machineType = small ? MachineType.fromValue(serializer.u8(machineType.getValue()) & 0xFF)
            : serializer.enum32(machineType);
        if (version >= 0x145)
            fishType = small ? BuiltinType.fromValue(serializer.u8(fishType.getValue()) & 0xFF)
                : serializer.enum32(fishType);

        dimensionCount = serializer.i8(dimensionCount);
        arrayBaseMachineType = small ?
            MachineType.fromValue(serializer.u8(arrayBaseMachineType.getValue()) & 0xFF)
            : serializer.enum32(arrayBaseMachineType);

        instanceOffset = serializer.i32(instanceOffset);
    }

    @Override
    public int getAllocatedSize()
    {
        int size = FieldLayoutDetails.BASE_ALLOCATION_SIZE;
        if (this.name != null) size += (this.name.length());
        return size;
    }
}
