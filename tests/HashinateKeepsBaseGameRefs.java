import cwlib.enums.ResourceType;
import cwlib.resources.RPlan;
import cwlib.singleton.ResourceSystem;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.save.BigSave;
import cwlib.types.data.GatherData;
import cwlib.util.PlanCheck;
import cwlib.util.Resources;

import java.io.File;
import java.util.Arrays;

/**
 * Export > Mod (hashinate) of a profile item whose base-game files aren't loaded must keep
 * those GUID references (it used to null them: a Magic Mouth lost its mesh g22542 and animation
 * g22545 and crashed LBP3 when placed):
 *   java -cp toolkit.jar tests/HashinateKeepsBaseGameRefs.java <bigprofile> <plan sha1>
 */
public class HashinateKeepsBaseGameRefs
{
    public static void main(String[] args) throws Exception
    {
        ResourceSystem.reset();
        BigSave save = new BigSave(new File(args[0]));
        ResourceSystem.getDatabases().add(save);
        SHA1 hash = new SHA1(args[1]);
        byte[] original = save.extract(hash);
        SerializedResource before = new SerializedResource(original);
        GatherData[] gathered = Resources.hashinate(original, new ResourceDescriptor(hash, ResourceType.PLAN));
        byte[] exported = gathered[gathered.length - 1].getData();
        SerializedResource after = new SerializedResource(exported);
        RPlan a = before.loadResource(RPlan.class), b = after.loadResource(RPlan.class);
        boolean ok = true;
        for (ResourceDescriptor d : before.getDependencies())
            if (d.isGUID() && !Arrays.asList(after.getDependencies()).contains(d))
            { System.out.println("FAIL lost " + d + " " + d.getType()); ok = false; }
        if (!Arrays.equals(a.thingData, b.thingData)) { System.out.println("FAIL Thing data changed"); ok = false; }
        if (!PlanCheck.problems(b).isEmpty()) { System.out.println("FAIL " + PlanCheck.problems(b)); ok = false; }
        System.out.println(ok ? "PASS hashinated export keeps every base-game GUID reference and the Thing data" : "HASHINATE TEST FAILED");
        System.exit(ok ? 0 : 1);
    }
}
