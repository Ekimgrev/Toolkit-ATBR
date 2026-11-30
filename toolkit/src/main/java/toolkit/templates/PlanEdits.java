package toolkit.templates;

import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.io.serializer.SerializationData;
import cwlib.resources.RPlan;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Plans in a template mod, for the review step before saving (see PlanReviewDialog). Only the
 * plan's item details (inventory data) are meant to change: a plan is rebuilt only if they did,
 * its Thing data must stay byte for byte, and the dependency table keeps the original order
 * (the game is picky about it, see the Magic Mouth notes in CHANGELOG.md).
 */
public final class PlanEdits
{
    private PlanEdits() { }

    /** A plan row, its original bytes and the parsed plan the user edits. */
    public static final class Entry
    {
        public final FileDBRow row;
        public final byte[] original;
        public final RPlan plan;
        public final cwlib.types.data.SHA1 originalDetails;
        final Revision revision;
        final byte flags;
        final ResourceDescriptor[] dependencies;

        Entry(FileDBRow row, byte[] original) throws Exception
        {
            this.row = row;
            this.original = original;
            SerializedResource resource = new SerializedResource(original);
            this.revision = resource.getRevision();
            this.flags = resource.getCompressionFlags();
            this.dependencies = resource.getDependencies() == null ? new ResourceDescriptor[0] : resource.getDependencies();
            this.plan = resource.loadResource(RPlan.class);
            this.originalDetails = this.plan.inventoryData.generateHashCode(this.revision);
        }

        public boolean changed()
        {
            return !this.plan.inventoryData.generateHashCode(this.revision).equals(this.originalDetails);
        }

        public String title()
        {
            var details = this.plan.inventoryData;
            if (details.userCreatedDetails != null && details.userCreatedDetails.name != null
                && !details.userCreatedDetails.name.isEmpty()) return details.userCreatedDetails.name;
            return details.titleKey != 0 ? "(title key " + details.titleKey + ")" : "(no title)";
        }

        public String description()
        {
            var details = this.plan.inventoryData;
            if (details.userCreatedDetails != null && details.userCreatedDetails.description != null)
                return details.userCreatedDetails.description;
            return details.descriptionKey != 0 ? "(description key " + details.descriptionKey + ")" : "";
        }

        public String creator()
        {
            var creator = this.plan.inventoryData.creator;
            return creator == null ? "" : creator.toString();
        }
    }

    /** Every row in the mod that holds a plan. */
    public static List<Entry> plans(Mod mod)
    {
        ArrayList<Entry> plans = new ArrayList<>();
        for (FileDBRow row : mod)
        {
            byte[] data = mod.extract(row.getSHA1());
            if (data == null || data.length < 4 || data[0] != 'P' || data[1] != 'L' || data[2] != 'N') continue;
            try { plans.add(new Entry(row, data)); }
            catch (Exception ex) { System.err.println("[PlanEdits] Couldn't read " + row.getPath() + ": " + ex); }
        }
        return plans;
    }

    /** The plan's bytes with its new details: same Thing data, original dependency order. */
    public static byte[] rebuild(Entry entry)
    {
        SerializationData built = entry.plan.build(entry.revision, entry.flags);
        LinkedHashSet<ResourceDescriptor> now = new LinkedHashSet<>(Arrays.asList(
            built.getDependencies() == null ? new ResourceDescriptor[0] : built.getDependencies()));
        ArrayList<ResourceDescriptor> ordered = new ArrayList<>();
        for (ResourceDescriptor dependency : entry.dependencies)
            if (now.remove(dependency)) ordered.add(dependency);
        ordered.addAll(now);
        byte[] data = SerializedResource.compress(new SerializationData(built.getBuffer(), entry.revision, entry.flags,
            ResourceType.PLAN, SerializationType.BINARY, ordered.toArray(ResourceDescriptor[]::new)));
        RPlan check = new SerializedResource(data).loadResource(RPlan.class);
        if (!Arrays.equals(check.thingData, new SerializedResource(entry.original).loadResource(RPlan.class).thingData))
            throw new IllegalStateException(entry.row.getPath() + ": the plan's Thing data changed while saving its details");
        return data;
    }

    /** Writes every changed plan back into the mod; unchanged plans keep their exact bytes. */
    public static List<String> apply(Mod mod, List<Entry> entries)
    {
        ArrayList<String> log = new ArrayList<>();
        for (Entry entry : entries)
        {
            if (!entry.changed()) continue;
            ReferenceUpdater.replaceRow(mod, entry.row, rebuild(entry));
            log.add("Plan details edited: " + entry.row.getPath() + " (\"" + entry.title() + "\")");
        }
        return log;
    }
}
