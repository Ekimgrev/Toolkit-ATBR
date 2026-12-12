package cwlib.io.imports.anim;

import java.util.*;

/**
 * Source bone to target (Sackboy Bip01) bone mapping: an exact table for Mixamo rigs and
 * keyword-based fuzzy matching for anything else. Several source bones may map to one target
 * bone (Mixamo Spine1 + Spine2 -> Bip01 Spine1); the retargeter combines them.
 */
public final class BoneMapping
{
    public static final String UNMAPPED = "(not mapped)";

    private static final Map<String, String> MIXAMO = new LinkedHashMap<>();
    static
    {
        MIXAMO.put("Hips", "Bip01 Pelvis");
        MIXAMO.put("Spine", "Bip01 Spine");
        MIXAMO.put("Spine1", "Bip01 Spine1");
        MIXAMO.put("Spine2", "Bip01 Spine1");
        MIXAMO.put("Neck", "Bip01 Neck");
        MIXAMO.put("Head", "Bip01 Head");
        for (String[] side : new String[][] { { "Left", "L" }, { "Right", "R" } })
        {
            String s = side[0], b = "Bip01 " + side[1] + " ";
            MIXAMO.put(s + "Shoulder", b + "Clavicle");
            MIXAMO.put(s + "Arm", b + "UpperArm");
            MIXAMO.put(s + "ForeArm", b + "Forearm");
            MIXAMO.put(s + "Hand", b + "Hand");
            MIXAMO.put(s + "HandThumb1", b + "Finger0");
            MIXAMO.put(s + "HandIndex1", b + "Finger1");
            MIXAMO.put(s + "HandMiddle1", b + "Finger2");
            MIXAMO.put(s + "HandRing1", b + "Finger3");
            MIXAMO.put(s + "HandPinky1", b + "Finger4");
            MIXAMO.put(s + "UpLeg", b + "Thigh");
            MIXAMO.put(s + "Leg", b + "Calf");
            MIXAMO.put(s + "Foot", b + "Foot");
            MIXAMO.put(s + "ToeBase", b + "Toe0");
        }
    }

    /** The exact Mixamo table (Mixamo name without "mixamorig:" -> Bip01 name). */
    public static Map<String, String> mixamoTable() { return Collections.unmodifiableMap(MIXAMO); }

    /** Strips namespaces ("mixamorig:", "mixamorig1:", "Armature|", "mixamorig_"). */
    public static String strip(String name)
    {
        String n = name;
        int c = Math.max(n.lastIndexOf(':'), n.lastIndexOf('|'));
        if (c >= 0) n = n.substring(c + 1);
        if (n.toLowerCase(Locale.ROOT).startsWith("mixamorig")) n = n.replaceFirst("(?i)^mixamorig\\d*[_:]?", "");
        return n;
    }

    /** True when the bone names are a Mixamo rig (mixamorig: prefix, or most of the standard Mixamo names). */
    public static boolean isMixamo(Collection<String> sourceNames)
    {
        int prefixed = 0, known = 0;
        for (String n : sourceNames)
        {
            if (n.toLowerCase(Locale.ROOT).contains("mixamorig")) prefixed++;
            if (MIXAMO.containsKey(strip(n))) known++;
        }
        return (prefixed >= 10 && known >= 15) || known >= 30;
    }

    /** Automatic mapping: the Mixamo table when it is a Mixamo rig, else exact names, else keywords. */
    public static LinkedHashMap<String, String> auto(List<String> sourceNames, Set<String> targetNames)
    {
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        boolean mixamo = isMixamo(sourceNames);
        Set<String> used = new HashSet<>();
        for (String src : sourceNames)
        {
            String tgt = null;
            if (mixamo) tgt = MIXAMO.get(strip(src));
            if (tgt == null && targetNames.contains(src) && !used.contains(src)) tgt = src;
            if (tgt == null && !mixamo) tgt = fuzzy(src);
            if (tgt != null && !targetNames.contains(tgt)) tgt = null;
            // one source per target, except spine chains which combine
            if (tgt != null && used.contains(tgt) && !tgt.endsWith("Spine1")) tgt = null;
            if (tgt != null) used.add(tgt);
            map.put(src, tgt == null ? UNMAPPED : tgt);
        }
        return map;
    }

    /** Keyword guess for one source bone name, or null. */
    public static String fuzzy(String name)
    {
        String raw = strip(name);
        String n = raw.toLowerCase(Locale.ROOT);
        String side = null;
        String spaced = raw.replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
        List<String> tokens = Arrays.asList(spaced.split(" "));
        if (n.startsWith("left") || tokens.contains("left") || tokens.contains("l") || n.matches(".*[._ ]l$") || n.matches("^l[._ ].*")) side = "L";
        if (n.startsWith("right") || tokens.contains("right") || tokens.contains("r") || n.matches(".*[._ ]r$") || n.matches("^r[._ ].*")) side = side == null ? "R" : side;
        String flat = n.replaceAll("[^a-z0-9]", "");
        if (flat.endsWith("end") || flat.contains("nub") || flat.contains("top") || flat.contains("twist") || flat.contains("ik")
            || flat.contains("pole") || flat.contains("target")) return null;

        String[] fingers = { "thumb", "index", "middle", "ring", "pinky" };
        for (int f = 0; f < fingers.length; f++)
            if (flat.contains(fingers[f]) || (f == 4 && flat.contains("little")))
            {
                if (side == null) return null;
                String digits = flat.replaceAll("[^0-9]", "");
                if (!digits.isEmpty() && !(digits.equals("1") || digits.equals("01") || digits.equals("0") || digits.endsWith("1") && digits.length() <= 2 && f == 0))
                    if (!digits.equals("1") && !digits.equals("01")) return null;
                return "Bip01 " + side + " Finger" + f;
            }
        if (side != null)
        {
            String b = "Bip01 " + side + " ";
            if (flat.contains("toe") || flat.contains("ball")) return b + "Toe0";
            if (flat.contains("foot") || flat.contains("ankle")) return b + "Foot";
            if (flat.contains("calf") || flat.contains("shin") || flat.contains("knee") || flat.contains("lowerleg") || flat.contains("lowleg")) return b + "Calf";
            if (flat.contains("thigh") || flat.contains("upleg") || flat.contains("upperleg")) return b + "Thigh";
            if (flat.contains("leg")) return b + "Calf";
            if (flat.contains("hand") || flat.contains("wrist")) return b + "Hand";
            if (flat.contains("forearm") || flat.contains("lowerarm") || flat.contains("lowarm") || flat.contains("elbow")) return b + "Forearm";
            if (flat.contains("clavicle") || flat.contains("shoulder") || flat.contains("collar")) return b + "Clavicle";
            if (flat.contains("arm")) return b + "UpperArm";
            return null;
        }
        if (flat.contains("pelvis") || flat.contains("hips") || flat.equals("hip")) return "Bip01 Pelvis";
        if (flat.contains("neck")) return "Bip01 Neck";
        if (flat.contains("head")) return "Bip01 Head";
        if (flat.contains("chest")) return "Bip01 Spine1";
        if (flat.contains("spine"))
        {
            String digits = flat.replaceAll("[^0-9]", "");
            return digits.isEmpty() || digits.matches("0+") || digits.equals("01") ? "Bip01 Spine" : "Bip01 Spine1";
        }
        return null;
    }
}
