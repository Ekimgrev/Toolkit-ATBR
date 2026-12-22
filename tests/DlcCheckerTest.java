import cwlib.enums.CompressionFlags;
import cwlib.enums.DLCFileFlags;
import cwlib.enums.InventoryObjectType;
import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.io.serializer.SerializationData;
import cwlib.resources.RDLC;
import cwlib.resources.RPlan;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.dlc.DLCFile;
import cwlib.structs.dlc.DLCGUID;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PStickers;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.DlcChecker;
import cwlib.types.mods.Mod;
import cwlib.util.Resources;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

/**
 * Checks the DLC Dependency Checker with synthetic RDLC manifests, plans and mods (no game files):
 *   java -cp toolkit.jar tests/DlcCheckerTest.java
 */
public class DlcCheckerTest
{
    static int failures = 0;
    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static final Revision REV = new Revision(0x027203f9);
    static final byte COMPRESSION = CompressionFlags.USE_NO_COMPRESSION;

    static final long PACK_PLAN = 5001, PACK_ASSET = 5002, BUNDLE_SHARED = 5001, LIST_GUID = 5003, TRANSITIVE = 5004;

    static byte[] dlc()
    {
        RDLC dlc = new RDLC();
        DLCFile pack = new DLCFile();
        pack.directory = "dlc/pack_a";
        pack.file = "pack_a.edat";
        pack.contentID = "EP0000-TEST_00-PACKAAAA00000000";
        pack.inGameCommerceID = "PACK_A";
        pack.categoryID = "CAT_A";
        pack.flags = DLCFileFlags.OWNED;
        pack.guids.add(new GUID(PACK_PLAN));
        pack.nonPlanGuids.add(new GUID(PACK_ASSET));
        pack.nonPlanGuids.add(new GUID(TRANSITIVE));
        dlc.files.add(pack);

        DLCFile bundle = new DLCFile();
        bundle.directory = "dlc/bundle";
        bundle.file = "bundle.edat";
        bundle.contentID = "EP0000-TEST_00-BUNDLE0000000000";
        bundle.flags = DLCFileFlags.IS_GOTY_GIVEAWAY;
        bundle.guids.add(new GUID(BUNDLE_SHARED));
        dlc.files.add(bundle);

        DLCGUID listed = new DLCGUID();
        listed.guid = new GUID(LIST_GUID);
        listed.flags = DLCFileFlags.IS_BETA;
        dlc.guids.add(listed);
        return SerializedResource.compress(dlc.build(REV, COMPRESSION));
    }

    static byte[] plan(ResourceDescriptor... deps)
    {
        Thing thing = new Thing(1);
        InventoryItemDetails details = new InventoryItemDetails();
        details.type = EnumSet.of(InventoryObjectType.STICKER);
        RPlan plan = new RPlan(REV, COMPRESSION, thing, details);
        byte[] data = SerializedResource.compress(plan.build());
        if (deps.length == 0) return data;
        SerializedResource parsed = new SerializedResource(data);
        List<ResourceDescriptor> all = new ArrayList<>(Arrays.asList(parsed.getDependencies()));
        all.addAll(Arrays.asList(deps));
        return SerializedResource.compress(new SerializationData(plan.build(REV, COMPRESSION).getBuffer(), REV,
            COMPRESSION, ResourceType.PLAN, SerializationType.BINARY, all.toArray(ResourceDescriptor[]::new)));
    }

    /** A non-plan resource with the given dependency table: a plan-shaped blob is fine for table walking,
     *  but use a mesh magic so it isn't counted as a plan. */
    static byte[] blob(ResourceType type, ResourceDescriptor... deps)
    {
        byte[] data = plan(deps);
        // Rewrite the 3-byte magic so the resource looks like the requested type.
        String magic = null;
        for (ResourceType t : ResourceType.values()) if (t == type) magic = headerOf(t);
        byte[] copy = data.clone();
        byte[] m = magic.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(m, 0, copy, 0, 3);
        return copy;
    }

    static String headerOf(ResourceType t)
    {
        try
        {
            var f = ResourceType.class.getDeclaredField("header");
            f.setAccessible(true);
            return (String) f.get(t);
        }
        catch (Exception ex) { throw new RuntimeException(ex); }
    }

    static DlcChecker.Hit hit(DlcChecker.Result r, long guid)
    {
        for (DlcChecker.Hit h : r.hits) if (h.guid.getValue() == guid) return h;
        return null;
    }

    public static void main(String[] args) throws Exception
    {
        Path work = Files.createTempDirectory("dlc-checker");
        ResourceSystem.getDatabases().clear();
        ResourceSystem.getArchives().clear();

        byte[] manifest = dlc();
        check(Resources.getResourceType(manifest) == ResourceType.DOWNLOADABLE_CONTENT, "Synthetic manifest is an RDLC");

        // Game database holding the manifest and the DLC assets (paths for the report).
        Mod game = new Mod();
        game.add("gamedata/dlc/test.dlc", manifest, new GUID(9000));
        game.add("gamedata/dlc/pack_a/costume.plan", plan(), new GUID(PACK_PLAN));
        game.add("gamedata/dlc/pack_a/hat.mol", blob(ResourceType.MESH), new GUID(PACK_ASSET));
        game.add("gamedata/dlc/pack_a/deep.mol", blob(ResourceType.MESH), new GUID(TRANSITIVE));
        DlcChecker.Databases loaded = new DlcChecker.Databases().add(game);

        DlcChecker.Index index = DlcChecker.findManifests(loaded);
        check(index.sources.size() == 1, "Found the .dlc in the loaded database: " + index.describeSources());
        check(index.packs.size() == 2, "Indexed both packs");
        check(index.get(PACK_PLAN) != null && index.get(PACK_PLAN).packs.size() == 2, "A GUID in a pack and a bundle maps to both packs");
        check(index.get(PACK_ASSET) != null && index.get(PACK_ASSET).packs.size() == 1, "nonPlanGuids asset GUID indexed");
        check(index.get(LIST_GUID) != null && index.get(LIST_GUID).manifestFlags != null
            && index.get(LIST_GUID).manifestFlags == DLCFileFlags.IS_BETA, "RDLC.guids DLCGUID indexed with its flags");
        check(index.get(123456) == null, "Unknown GUID isn't DLC");

        // Manual load from disk, and rejecting a non-manifest.
        File dlcFile = work.resolve("manual.dlc").toFile();
        Files.write(dlcFile.toPath(), manifest);
        DlcChecker.Index manual = new DlcChecker.Index();
        check(DlcChecker.loadManifestFile(manual, dlcFile) && manual.sources.size() == 1, "Load a .dlc manually from disk");
        File notDlc = work.resolve("other.dlc").toFile();
        Files.write(notDlc.toPath(), plan());
        check(!DlcChecker.loadManifestFile(manual, notDlc) && manual.sources.size() == 1 && !manual.problems.isEmpty(),
            "A file that isn't an RDLC is refused with a note");

        // 1. Clean plan.
        byte[] clean = plan(new ResourceDescriptor(new GUID(15525), ResourceType.TEXTURE),
            new ResourceDescriptor(new GUID(777), ResourceType.MESH));
        DlcChecker.Result r = DlcChecker.scanPlan("clean.plan", null, clean, index, loaded);
        check(r.clean() && r.hits.isEmpty(), "Clean plan reports 0 DLC hits: " + r.summary());
        check(r.summary().startsWith("No DLC dependencies found across 1 plan"), "Clean summary text");
        check(r.guidsChecked >= 2, "Clean plan checked its GUIDs (" + r.guidsChecked + ")");

        // 2. Direct references: plan GUID list, non-plan asset, DLCGUID list.
        byte[] direct = plan(new ResourceDescriptor(new GUID(PACK_ASSET), ResourceType.MESH),
            new ResourceDescriptor(new GUID(LIST_GUID), ResourceType.GFX_MATERIAL));
        r = DlcChecker.scanPlan("direct.plan", new GUID(PACK_PLAN), direct, index, loaded);
        check(r.hits.size() == 3, "Direct plan GUID, asset GUID and DLC GUID list entry all caught (" + r.hits.size() + ")");
        DlcChecker.Hit h = hit(r, PACK_PLAN);
        check(h != null && h.direct && !h.transitive, "The plan's own GUID is a direct hit");
        check(h != null && h.packs().contains("PACKAAAA") && h.packs().contains("BUNDLE"), "Own GUID maps to pack and bundle: " + (h == null ? null : h.packs()));
        check(h != null && h.locations().contains("dlc/pack_a/pack_a.edat"), "Pack directory/file reported: " + (h == null ? null : h.locations()));
        check(h != null && h.flags().contains("OWNED") && h.flags().contains("IS_GOTY_GIVEAWAY"), "Pack flags reported: " + (h == null ? null : h.flags()));
        h = hit(r, PACK_ASSET);
        check(h != null && h.direct && h.info.packs.get(0).contentID.contains("PACKAAAA"), "nonPlanGuids asset GUID is a direct hit in pack A");
        check(h != null && "gamedata/dlc/pack_a/hat.mol".equals(h.path), "Asset path resolved from the loaded database: " + (h == null ? null : h.path));
        check(h != null && h.type.contains("MESH"), "Asset type reported: " + (h == null ? null : h.type));
        h = hit(r, LIST_GUID);
        check(h != null && h.direct && h.flags().contains("IS_BETA") && h.packs().contains("DLC GUID list"), "DLCGUID hit with IS_BETA flag");
        check(r.summary().startsWith("Found 3 DLC GUIDs across 2 packs"), "Flagged summary text: " + r.summary());

        // 3. Transitive: plan -> mesh (by hash, in the mod) -> DLC GUID.
        Mod mod = new Mod();
        byte[] mesh = blob(ResourceType.MESH, new ResourceDescriptor(new GUID(TRANSITIVE), ResourceType.GFX_MATERIAL));
        SHA1 meshHash = SHA1.fromBuffer(mesh);
        mod.add("meshes/custom.mol", mesh);
        byte[] outer = plan(new ResourceDescriptor(meshHash, ResourceType.MESH));
        mod.add("plans/outer.plan", outer);
        DlcChecker.Databases modSource = new DlcChecker.Databases().add(mod).add(game);
        r = DlcChecker.scanPlan("outer.plan", null, outer, index, modSource);
        h = hit(r, TRANSITIVE);
        check(h != null && !h.direct && h.transitive, "Transitive DLC GUID (plan -> mesh -> DLC GUID) caught as transitive");
        check(h != null && h.via.contains("meshes/custom.mol"), "Transitive hit says which resource it came through: " + (h == null ? null : h.via));

        // 4. Whole mod, several plans.
        byte[] planB = plan(new ResourceDescriptor(new GUID(PACK_ASSET), ResourceType.MESH));
        byte[] planC = plan(new ResourceDescriptor(new GUID(PACK_PLAN), ResourceType.PLAN),
            new ResourceDescriptor(meshHash, ResourceType.MESH));
        mod.add("plans/b.plan", planB);
        mod.add("plans/c.plan", planC);
        mod.add("plans/clean.plan", clean);
        File modFile = work.resolve("test.mod").toFile();
        mod.save(modFile);
        Mod reopened = new Mod(modFile);
        r = DlcChecker.scanMod("test.mod", reopened, index, loaded);
        check(r.plans == 4, "Mod scan counts its plans (" + r.plans + ")");
        h = hit(r, PACK_ASSET);
        check(h != null && h.referencedBy.stream().anyMatch(s -> s.startsWith("plans/b.plan")), "Mod scan: asset GUID referenced by plans/b.plan: " + (h == null ? null : h.referencedBy));
        h = hit(r, PACK_PLAN);
        check(h != null && h.referencedBy.stream().anyMatch(s -> s.startsWith("plans/c.plan")), "Mod scan: plan GUID referenced by plans/c.plan");
        h = hit(r, TRANSITIVE);
        check(h != null && h.referencedBy.stream().anyMatch(s -> s.startsWith("plans/outer.plan"))
            && h.referencedBy.stream().anyMatch(s -> s.startsWith("plans/c.plan")), "Mod scan: transitive GUID lists both plans that pull it in: " + (h == null ? null : h.referencedBy));
        check(r.hits.stream().noneMatch(x -> x.referencedBy.stream().anyMatch(s -> s.startsWith("plans/clean.plan"))), "Clean plan in the mod isn't blamed");
        String report = r.report(index);
        check(report.contains("Referenced by") && report.contains("plans/b.plan"), "Report names the referencing plans");

        // Plan stored under a DLC GUID itself.
        Mod mod2 = new Mod();
        mod2.add("plans/dlc_copy.plan", clean, new GUID(PACK_PLAN));
        r = DlcChecker.scanMod("m2.mod", mod2, index, loaded);
        h = hit(r, PACK_PLAN);
        check(h != null && h.direct, "A mod entry whose own GUID is DLC is reported");

        // 5. Cycles: A -> B -> A, and a plan referring to itself.
        Mod cyc = new Mod();
        byte[] a0 = plan(new ResourceDescriptor(new GUID(PACK_ASSET), ResourceType.MESH));
        // Build B referring to A's hash, A referring to B's hash: iterate once by patching.
        // Simpler: self-cycle through its own hash.
        SHA1 selfHash = null;
        byte[] selfPlan = null;
        // A plan's hash depends on its contents, so build B with a placeholder then point to itself only if stable; use two resources.
        byte[] bRes = blob(ResourceType.MESH);
        SHA1 bHash = SHA1.fromBuffer(bRes);
        byte[] aRes = blob(ResourceType.GFX_MATERIAL, new ResourceDescriptor(bHash, ResourceType.MESH));
        SHA1 aHash = SHA1.fromBuffer(aRes);
        bRes = blob(ResourceType.MESH, new ResourceDescriptor(aHash, ResourceType.GFX_MATERIAL),
            new ResourceDescriptor(new GUID(TRANSITIVE), ResourceType.MESH));
        // Changing B changes its hash, so rebuild A with B's real hash.
        // Point B back at A by GUID, so the cycle doesn't depend on A's hash.
        bRes = blob(ResourceType.MESH, new ResourceDescriptor(new GUID(7001), ResourceType.GFX_MATERIAL),
            new ResourceDescriptor(new GUID(TRANSITIVE), ResourceType.MESH));
        bHash = SHA1.fromBuffer(bRes);
        aRes = blob(ResourceType.GFX_MATERIAL, new ResourceDescriptor(bHash, ResourceType.MESH));
        cyc.add("cycle/a.gmat", aRes, new GUID(7001));
        cyc.add("cycle/b.mol", bRes);
        byte[] cycPlan = plan(new ResourceDescriptor(SHA1.fromBuffer(aRes), ResourceType.GFX_MATERIAL));
        long start = System.currentTimeMillis();
        r = DlcChecker.scanPlan("cycle.plan", null, cycPlan, index, new DlcChecker.Databases().add(cyc).add(game));
        long took = System.currentTimeMillis() - start;
        h = hit(r, TRANSITIVE);
        check(h != null && h.transitive, "Cycle A -> B -> A still finds the DLC GUID in B");
        check(took < 5000, "Cycle scan finished quickly (" + took + " ms)");

        selfPlan = plan();
        selfHash = SHA1.fromBuffer(selfPlan);

        // 6. Unresolved hash dependencies are noted separately.
        byte[] missing = plan(new ResourceDescriptor(SHA1.fromBuffer("nowhere".getBytes()), ResourceType.TEXTURE));
        r = DlcChecker.scanPlan("missing.plan", null, missing, index, loaded);
        check(r.clean() && r.unresolved.size() == 1, "Missing hash dependency listed as unresolved, not as DLC (" + r.unresolved.size() + ")");
        check(r.report(index).contains("Unresolved hash dependencies"), "Report mentions unresolved hashes");

        // 7. Files from disk.
        File planFile = work.resolve("direct.plan").toFile();
        Files.write(planFile.toPath(), direct);
        r = DlcChecker.scanFile(planFile, index, loaded);
        check(r.hits.size() == 2 && r.kind.equals("plan"), "Scan a .plan file from disk (" + r.hits.size() + " hits)");
        r = DlcChecker.scanFile(modFile, index, loaded);
        check(r.kind.equals("mod") && !r.clean(), "Scan a .mod file from disk");

        // Empty index: nothing flagged.
        r = DlcChecker.scanPlan("direct.plan", null, direct, new DlcChecker.Index(), loaded);
        check(r.clean(), "With no manifest loaded nothing is flagged");

        System.out.println(failures == 0 ? "DLC CHECKER TEST PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
