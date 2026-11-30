package cwlib.util;

import cwlib.enums.Part;
import cwlib.resources.RPlan;
import cwlib.structs.things.Thing;
import cwlib.structs.things.parts.PRenderMesh;

import java.util.ArrayList;
import java.util.List;

/**
 * Structural checks on a plan's Things for defects known to crash the game when the item is
 * placed. Currently: a render mesh part with no mesh (what a hashinated export of an item whose
 * base-game mesh wasn't loaded used to produce).
 */
public final class PlanCheck
{
    private PlanCheck() { }

    /** Problems found in the plan's Things; empty if none (or if the Things can't be parsed). */
    public static List<String> problems(RPlan plan)
    {
        ArrayList<String> problems = new ArrayList<>();
        Thing[] things;
        try { things = plan.getThings(); }
        catch (Exception ex)
        {
            problems.add("The plan's Things don't parse: " + ex.getMessage());
            return problems;
        }
        for (Thing thing : things)
        {
            if (thing == null || !thing.hasPart(Part.RENDER_MESH)) continue;
            PRenderMesh mesh = thing.getPart(Part.RENDER_MESH);
            String name = "Thing " + thing.UID + (thing.planGUID != null ? " (plan " + thing.planGUID + ")" : "");
            if (mesh.mesh == null)
                problems.add(name + " has a render mesh part with no mesh (null reference): the game crashes " +
                             "when the item is placed");
        }
        return problems;
    }
}
