package toolkit.lsharp;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.security.SecureRandom;
import java.util.*;
import java.util.List;

import javax.swing.ImageIcon;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import cwlib.enums.InventoryObjectType;
import cwlib.enums.Part;
import cwlib.enums.ResourceType;
import cwlib.enums.SwitchBehavior;
import cwlib.enums.SwitchLogicType;
import cwlib.enums.SwitchType;
import cwlib.io.imports.MeshTexturer;
import cwlib.io.imports.TextureEncoder;
import cwlib.resources.RPlan;
import cwlib.structs.inventory.CreationHistory;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.inventory.UserCreatedDetails;
import cwlib.structs.things.Thing;
import cwlib.structs.things.components.CompactComponent;
import cwlib.structs.things.components.switches.SwitchOutput;
import cwlib.structs.things.components.switches.SwitchSignal;
import cwlib.structs.things.components.switches.SwitchTarget;
import cwlib.structs.things.parts.*;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.NetworkPlayerID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.Revision;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.types.mods.ModPlatform;
import toolkit.lsharp.Circuit.Kind;
import toolkit.lsharp.Circuit.Node;
import toolkit.lsharp.Circuit.Src;

/**
 * Turns a compiled {@link Circuit} into an LBP3 PS4 plan: one microchip (with its circuit board)
 * holding the logic parts, and wires stored the game's way. The layouts are copied from logic
 * saved by the game (LBP3 PS4 levels and plans):
 * <ul>
 * <li>A wire is stored on the part it comes from: output k's target list holds (part, input port).</li>
 * <li>A microchip's input port 0 is its on/off input; its own input k is port k + 1. Inside, the
 *     circuit board's output k carries that input to the parts on the board.</li>
 * <li>A part inside wires to chip output k by targeting the circuit board with port k; the
 *     microchip's own output k then leads outside.</li>
 * <li>Parts on a board have only a switch (no position); their place is the microchip's
 *     component list (x, y on a 52.5 grid, scale 1.4666666).</li>
 * <li>Gates: bulletsRequired = number of inputs; timer: bulletsRequired = frames (30/s), port 0
 *     start, port 1 reset; counter: bulletsRequired = target, port 0 count, port 1 reset;
 *     selector: bulletsRequired = outputs, port 0 cycles, port k + 1 selects output k.</li>
 * </ul>
 */
public final class PlanWriter
{
    /** Revision and compression of the LBP3 PS4 plans the layouts were copied from (r35128313). */
    public static final Revision PS4_REVISION = new Revision(0x021803F9);
    public static final byte PS4_COMPRESSION = 7;
    /** "Gadgets" inventory category key of a game-saved LBP3 PS4 microchip gadget. */
    public static final long CATEGORY_KEY = 3423480070L;

    // Plan GUIDs the game stores on placed logic parts (where each part came from).
    public static final long PLAN_MICROCHIP = 75319, PLAN_AND = 72708, PLAN_OR = 73154, PLAN_NOT = 73941,
        PLAN_TIMER = 73790, PLAN_COUNTER = 73789, PLAN_SELECTOR = 100663, PLAN_TAG_SENSOR = 31756,
        PLAN_TAG = 31755, PLAN_ALWAYS_ON = 78607,
        // Phase 2, from The Creator's Toolkit packs and LBP3 saves:
        PLAN_XOR = 73155, PLAN_SPLITTER = 77783, PLAN_COMBINER = 73657, PLAN_RANDOMISER = 73799,
        PLAN_PLAYER_SENSOR = 31752, PLAN_ROTATOR = 73978, PLAN_ADVANCED_MOVER = 78192;
    /** Colour the game gives sensors and batteries. */
    static final int SENSOR_COLOUR = -2130738945;

    private static final int GATE_COLOUR = -32513, CHIP_COLOUR = 16646399, ALWAYS_ON_COLOUR = -2130738945,
        TAG_SENSOR_COLOUR = 1073725439;

    /** One item of an exported mod. */
    public record Item(String name, String description, Circuit circuit) { }

    public static final class Options
    {
        public String title = "L# Logic";
        public String description = "";
        /** PSN ID shown as the creator (3-16 letters, digits, - or _). */
        public String author = "";
        public String modId;
    }

    private PlanWriter() { }

    // ----------------------------------------------------------------- mod

    public static Mod buildMod(List<Item> items, Options options)
    {
        if (items.isEmpty()) throw new IllegalArgumentException("Nothing to export.");
        Mod mod = new Mod();
        Set<String> paths = new HashSet<>();
        SecureRandom random = new SecureRandom();
        BufferedImage firstIcon = null;
        for (Item item : items)
        {
            String safe = safeName(item.name());
            String path = "gamedata/custom/lsharp/" + safe;
            for (int i = 2; paths.contains(path); i++) path = "gamedata/custom/lsharp/" + safe + "_" + i;
            paths.add(path);
            BufferedImage icon = icon(item.name());
            if (firstIcon == null) firstIcon = icon;
            TextureEncoder.EncodedTexture texture = TextureEncoder.encode(icon, TextureEncoder.FLAG_PS4, 128, true);
            FileDBRow iconRow = MeshTexturer.addRow(mod, path.replace("gamedata/", "gamedata_orbis/") + "_icon.tex", texture.data());
            ResourceDescriptor iconRef = new ResourceDescriptor(iconRow.getSHA1(), ResourceType.TEXTURE);
            byte[] plan = buildPlan(item.circuit(), item.name(), item.description(), options.author, iconRef);
            // A fresh GUID for every export, above the games' range, so each export is a new item.
            GUID guid;
            do guid = new GUID(0x900000L + random.nextInt(0x600000));
            while (mod.get(guid) != null);
            mod.add(path + ".plan", plan, guid);
        }
        var config = mod.getConfig();
        config.title = options.title;
        config.description = options.description == null || options.description.isBlank() ?
            "L# logic made with Toolkit: Alternate Branch (" + items.size() + " item" + (items.size() == 1 ? "" : "s") + ")" : options.description;
        config.author = options.author == null || options.author.isBlank() ? "L#" : options.author;
        config.ID = options.modId != null && !options.modId.isBlank() ? options.modId :
            "lsharp-" + safeName(options.title).toLowerCase(Locale.ROOT).replace('_', '-') + "-" + UUID.randomUUID().toString().substring(0, 8);
        config.type = "pack";
        config.version = "1.0";
        config.choosePlatform(ModPlatform.PS4);
        if (firstIcon != null) mod.setIcon(new ImageIcon(firstIcon));
        return mod;
    }

    /** Builds and saves the mod, then reopens it to check every row. */
    public static Mod export(List<Item> items, Options options, File output)
    {
        Mod mod = buildMod(items, options);
        if (!mod.save(output)) throw new IllegalStateException("Couldn't write " + output);
        Mod check = new Mod(output);
        for (FileDBRow row : check)
            if (check.extract(row.getSHA1()) == null) throw new IllegalStateException(row.getPath() + " lost its data writing " + output);
        return check;
    }

    public static String safeName(String name)
    {
        String s = name == null ? "" : name.trim().replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return s.isEmpty() ? "lsharp" : s.length() > 48 ? s.substring(0, 48) : s;
    }

    // ----------------------------------------------------------------- plan

    public static byte[] buildPlan(Circuit circuit, String name, String description, String author, ResourceDescriptor icon)
    {
        Builder b = new Builder(author);
        Thing[] things = b.build(circuit, name);
        InventoryItemDetails details = new InventoryItemDetails();
        details.type = EnumSet.of(InventoryObjectType.USER_OBJECT);
        details.userCreatedDetails = new UserCreatedDetails(name, description == null ? "" : description);
        details.icon = icon;
        details.category = CATEGORY_KEY;
        details.location = 0;
        if (b.creator != null)
        {
            details.creator = b.creator;
            details.creationHistory = new CreationHistory(author);
        }
        RPlan plan = new RPlan(PS4_REVISION, PS4_COMPRESSION, things, details);
        return SerializedResource.compress(plan.build(PS4_REVISION, PS4_COMPRESSION));
    }

    /** Builds the Things for one chip plan (exposed for tests). */
    public static Thing[] things(Circuit circuit, String name, String author)
    {
        return new Builder(author).build(circuit, name);
    }

    private static final class Builder
    {
        final List<Thing> things = new ArrayList<>();
        final NetworkPlayerID creator;
        int uid = 1;

        Builder(String author)
        {
            // A PS4 profile saves IDs with platform data "a0usps4" (a blank ID was one difference in a mod that crashed LBP3).
            creator = author != null && author.matches("[A-Za-z][A-Za-z0-9_\\-]{2,15}") ?
                new NetworkPlayerID(author, "a0usps4".getBytes(), new byte[] { 1 }) : null;
        }

        Thing[] build(Circuit circuit, String name)
        {
            Thing chip = new Thing(uid++);
            Thing group = new Thing(uid++);
            things.add(chip);
            things.add(group);
            PGroup outer = new PGroup();
            if (creator != null) outer.creator = creator.clone();
            group.setPart(Part.GROUP, outer);

            // Like a game-saved microchip gadget: identity local position, the board scale in world space.
            Matrix4f world = new Matrix4f().identity().scale((float) Layout.PART_SCALE);
            chip.setPart(Part.POS, new PPos(world, new Matrix4f().identity()));
            chip.groupHead = group;
            chip(circuit, chip, group, name);
            return things.toArray(new Thing[0]);
        }

        /** Fills a microchip Thing (switch, group, microchip parts), its board and everything on it. */
        void chip(Circuit circuit, Thing chip, Thing groupHead, String name)
        {
            chip.planGUID = new GUID(PLAN_MICROCHIP);
            PSwitch chipSwitch = baseSwitch(SwitchType.MICROCHIP, CHIP_COLOUR, 1);
            chipSwitch.isLbp3Switch = true;
            chipSwitch.outputs = outputs(circuit.outputs);
            chip.setPart(Part.SWITCH, chipSwitch);
            PGroup group = new PGroup();
            group.planDescriptor = new ResourceDescriptor(new GUID(PLAN_MICROCHIP), ResourceType.PLAN);
            if (creator != null) group.creator = creator.clone();
            group.aliveFrames = 11;
            group.flags = 2;
            chip.setPart(Part.GROUP, group);

            Thing board = new Thing(uid++);
            things.add(board);
            board.parent = chip;
            board.groupHead = chip;
            board.planGUID = new GUID(PLAN_MICROCHIP);
            PSwitch boardSwitch = baseSwitch(SwitchType.CIRCUIT_BOARD, CHIP_COLOUR, 1);
            boardSwitch.isLbp3Switch = true;
            boardSwitch.outputs = outputs(circuit.inputs);
            board.setPart(Part.SWITCH, boardSwitch);

            PMicrochip microchip = new PMicrochip();
            microchip.circuitBoardThing = board;
            microchip.hideInPlayMode = true;
            microchip.wiresVisible = true;
            microchip.offset = new Vector4f(0, 250, 50, 0);
            microchip.name = name == null ? "" : name;
            microchip.circuitBoardSizeX = (float) circuit.halfWidth;
            microchip.circuitBoardSizeY = (float) circuit.halfHeight;
            chip.setPart(Part.MICROCHIP, microchip);

            Map<Node, Thing> placed = new HashMap<>();
            List<CompactComponent> components = new ArrayList<>();
            for (Node node : circuit.nodes)
            {
                Thing t = new Thing(uid++);
                things.add(t);
                t.parent = board;
                t.groupHead = groupHead;
                part(node, t, groupHead);
                placed.put(node, t);
                CompactComponent c = new CompactComponent();
                c.thing = t;
                c.x = (float) node.x;
                c.y = (float) node.y;
                c.scaleX = (float) Layout.PART_SCALE;
                c.scaleY = (float) (Layout.PART_SCALE * node.scaleY);
                components.add(c);
            }
            microchip.components = components.toArray(new CompactComponent[0]);

            // Wires: on the source's output, pointing at (target, port).
            Map<SwitchOutput, List<SwitchTarget>> targets = new LinkedHashMap<>();
            for (Node node : circuit.nodes)
            {
                Thing target = placed.get(node);
                for (int port = 0; port < node.inputs.size(); port++)
                {
                    Src src = node.inputs.get(port);
                    if (src == null) continue;
                    SwitchOutput from = src.isInput() ? boardSwitch.outputs[src.index] :
                        ((PSwitch) placed.get(src.node).getPart(Part.SWITCH)).outputs[src.index];
                    SwitchTarget st = new SwitchTarget(target);
                    st.port = port;
                    targets.computeIfAbsent(from, k -> new ArrayList<>()).add(st);
                }
            }
            for (int k = 0; k < circuit.outputDrivers.size(); k++)
            {
                Src src = circuit.outputDrivers.get(k);
                if (src == null) continue;
                SwitchOutput from = src.isInput() ? boardSwitch.outputs[src.index] :
                    ((PSwitch) placed.get(src.node).getPart(Part.SWITCH)).outputs[src.index];
                SwitchTarget st = new SwitchTarget(board);
                st.port = k;
                targets.computeIfAbsent(from, x -> new ArrayList<>()).add(st);
            }
            for (Map.Entry<SwitchOutput, List<SwitchTarget>> e : targets.entrySet())
            {
                List<SwitchTarget> list = new ArrayList<>(Arrays.asList(e.getKey().targetList));
                list.addAll(e.getValue());
                e.getKey().targetList = list.toArray(new SwitchTarget[0]);
            }
        }

        void part(Node node, Thing t, Thing groupHead)
        {
            switch (node.kind)
            {
                case AND, OR, XOR, NOT ->
                {
                    SwitchType type = switch (node.kind)
                    {
                        case AND -> SwitchType.AND;
                        case OR -> SwitchType.OR;
                        case XOR -> SwitchType.XOR;
                        default -> SwitchType.NOT;
                    };
                    PSwitch sw = baseSwitch(type, GATE_COLOUR, node.inputCount());
                    if (node.kind != Kind.NOT) sw.randomOffTimeMax = 1;
                    sw.outputs = outputs(1);
                    t.setPart(Part.SWITCH, sw);
                    long plan = switch (node.kind) { case AND -> PLAN_AND; case OR -> PLAN_OR; case NOT -> PLAN_NOT; default -> PLAN_XOR; };
                    if (plan != 0) t.planGUID = new GUID(plan);
                }
                case TIMER ->
                {
                    PSwitch sw = baseSwitch(SwitchType.TIMER, GATE_COLOUR, (int) Math.round(node.param * Compiler.FRAMES_PER_SECOND));
                    sw.radius = 450;
                    sw.colorIndex = 3;
                    // Input Action "Start Counting Forwards": stored value 2, the 3rd option in the game's list
                    // (On/Off, Forwards/Backwards, Start Counting Forwards, Start Counting Backwards, Speed
                    // Scale, Positional). Value 3 was Start Counting Backwards (tested in game). cwlib names
                    // value 2 DIRECTION.
                    sw.manualActivation = new SwitchSignal(1);
                    sw.manualActivation.ternary = 1;
                    sw.activationHoldTime = 3;
                    sw.behavior = SwitchBehavior.DIRECTION;
                    sw.outputs = outputs(1);
                    t.setPart(Part.SWITCH, sw);
                    t.planGUID = new GUID(PLAN_TIMER);
                }
                case COUNTER ->
                {
                    PSwitch sw = baseSwitch(SwitchType.COUNTDOWN, GATE_COLOUR, (int) node.param);
                    sw.radius = 450;
                    sw.colorIndex = 3;
                    sw.outputs = outputs(1);
                    t.setPart(Part.SWITCH, sw);
                    t.planGUID = new GUID(PLAN_COUNTER);
                }
                case SELECTOR ->
                {
                    PSwitch sw = baseSwitch(SwitchType.SELECTOR, GATE_COLOUR, node.outputs);
                    sw.outputs = outputs(node.outputs);
                    // The first output starts selected.
                    sw.outputs[0].activation = new SwitchSignal(1.0f);
                    sw.outputs[0].activation.ternary = 1;
                    t.setPart(Part.SWITCH, sw);
                    t.planGUID = new GUID(PLAN_SELECTOR);
                }
                case ALWAYS_ON ->
                {
                    // 'on' is a full battery; battery(n) stores n% as -1..1 (the packs have 0.05, 0.1, 0.2 ...).
                    PSwitch sw = baseSwitch(SwitchType.ALWAYS_ON, ALWAYS_ON_COLOUR, 1);
                    sw.manualActivation = new SwitchSignal((float) node.param);
                    sw.manualActivation.ternary = node.param > 0 ? 1 : node.param < 0 ? -1 : 0;
                    sw.outputs = outputs(1);
                    t.setPart(Part.SWITCH, sw);
                    t.planGUID = new GUID(PLAN_ALWAYS_ON);
                }
                case TAG_SENSOR ->
                {
                    PSwitch sw = baseSwitch(SwitchType.KEY, TAG_SENSOR_COLOUR, 1);
                    sw.radius = -21;
                    sw.colorIndex = node.color;
                    sw.name = node.text;
                    sw.detectUnspawnedPlayers = true;
                    sw.layerRange = 16;
                    sw.outputs = outputs(1);
                    t.setPart(Part.SWITCH, sw);
                    t.planGUID = new GUID(PLAN_TAG_SENSOR);
                }
                case TAG ->
                {
                    PSwitchKey key = new PSwitchKey();
                    key.colorIndex = node.color;
                    key.name = node.text;
                    t.setPart(Part.SWITCH_KEY, key);
                    t.planGUID = new GUID(PLAN_TAG);
                }
                case CHIP -> chip(node.chip, t, groupHead, node.chip.name);
                case SPLIT ->
                {
                    // Signal Splitter: output 0 = positive part, output 1 = negative part.
                    PSwitch sw = baseSwitch(SwitchType.SIGN_SPLIT, GATE_COLOUR, 1);
                    sw.outputs = outputs(2);
                    t.setPart(Part.SWITCH, sw);
                    t.planGUID = new GUID(PLAN_SPLITTER);
                }
                case COMBINE ->
                {
                    // Direction Combiner: port 0 = +, port 1 = -.
                    PSwitch sw = baseSwitch(SwitchType.DIRECTION, GATE_COLOUR, 1);
                    sw.outputs = outputs(1);
                    t.setPart(Part.SWITCH, sw);
                    t.planGUID = new GUID(PLAN_COMBINER);
                }
                case RANDOM ->
                {
                    PSwitch sw = baseSwitch(SwitchType.RANDOM, GATE_COLOUR, node.outputs);
                    sw.randomBehavior = 0;
                    sw.randomPattern = 0; // One at a Time
                    sw.randomOnTimeMin = (int) node.values[0];
                    sw.randomOnTimeMax = (int) node.values[1];
                    sw.randomOffTimeMin = (int) node.values[2];
                    sw.randomOffTimeMax = (int) node.values[3];
                    sw.outputs = outputs(node.outputs);
                    t.setPart(Part.SWITCH, sw);
                    t.planGUID = new GUID(PLAN_RANDOMISER);
                }
                case PROXIMITY ->
                {
                    PSwitch sw = baseSwitch(SwitchType.PROXIMITY, SENSOR_COLOUR, 1);
                    sw.radius = (float) node.values[0];
                    sw.angleRange = (float) node.values[1];
                    sw.colorIndex = 3;
                    sw.outputs = outputs(1);
                    t.setPart(Part.SWITCH, sw);
                    t.planGUID = new GUID(PLAN_PLAYER_SENSOR);
                }
                case ROTATOR ->
                {
                    PPhysicsTweak tw = physicsTweak(1);
                    tw.velRange = (float) node.param; // radians per second
                    t.setPart(Part.PHYSICS_TWEAK, tw);
                    t.planGUID = new GUID(PLAN_ROTATOR);
                }
                case MOVER ->
                {
                    PPhysicsTweak tw = physicsTweak(8);
                    tw.middleVel = new Vector3f((float) node.values[0], (float) node.values[1], 0);
                    tw.velRange = 28;
                    tw.decelStrength = 1;
                    t.setPart(Part.PHYSICS_TWEAK, tw);
                    t.planGUID = new GUID(PLAN_ADVANCED_MOVER);
                }
            }
        }
    }

    /** A physics tweaker with the values LBP3 saves on an LBP2-style tweaker (copied from a game-saved LBP3 PS4 Rotator). */
    static PPhysicsTweak physicsTweak(int configuration)
    {
        PPhysicsTweak tw = new PPhysicsTweak();
        tw.tweakDampening = new Vector3f();
        tw.input = new Vector3f();
        tw.middleVel = new Vector3f();
        tw.accelStrength = 1;
        tw.configuration = configuration;
        tw.name = "";
        tw.followerPlayerMode = 1;
        tw.maxRange = 1050;
        tw.angleRange = 180;
        tw.stabiliser = true;
        tw.shardPhysicsAudio = true;
        tw.isLBP2PhysicsTweak = true;
        tw.canPush = true;
        tw.gridSnap = 3;
        tw.gridStrength = 100;
        tw.gridGoal = new Vector3f();
        return tw;
    }

    /** A switch with the values the game saves on logic parts (copied from game-saved LBP3 PS4 logic). */
    static PSwitch baseSwitch(SwitchType type, int colour, int bulletsRequired)
    {
        PSwitch sw = new PSwitch();
        sw.type = type;
        sw.radius = 250;
        sw.name = "";
        sw.manualActivation = new SwitchSignal();
        sw.angleRange = 180;
        sw.bulletsRequired = bulletsRequired;
        sw.logicType = SwitchLogicType.AND;
        sw.inputList = new Thing[0];
        sw.behavior = SwitchBehavior.OFF_ON;
        sw.randomBehavior = 1;
        sw.randomOnTimeMin = 30;
        sw.randomOnTimeMax = 30;
        sw.userDefinedColour = colour;
        sw.playSwitchAudio = true;
        sw.playerMode = 1;
        sw.stickerSwitchMode = 1;
        sw.outputs = new SwitchOutput[0];
        return sw;
    }

    private static SwitchOutput[] outputs(int count)
    {
        SwitchOutput[] outputs = new SwitchOutput[count];
        for (int i = 0; i < count; i++)
        {
            outputs[i] = new SwitchOutput();
            outputs[i].targetList = new SwitchTarget[0];
            outputs[i].userDefinedName = "";
        }
        return outputs;
    }

    private static SwitchOutput[] outputs(List<String> names)
    {
        SwitchOutput[] outputs = outputs(names.size());
        // Port names show on the board's edge in LBP3.
        for (int i = 0; i < names.size(); i++) outputs[i].userDefinedName = names.get(i);
        return outputs;
    }

    /** A 128x128 inventory icon: "L#" on a circuit-green card with the item's name. */
    public static BufferedImage icon(String name)
    {
        BufferedImage image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x1f5d3a));
        g.fillRoundRect(4, 4, 120, 120, 24, 24);
        g.setColor(new Color(0x7fe0a0));
        g.setStroke(new BasicStroke(3));
        for (int i = 0; i < 4; i++) g.drawLine(14, 92 + i * 0, 114, 92);
        g.drawLine(30, 92, 30, 110);
        g.drawLine(64, 92, 64, 110);
        g.drawLine(98, 92, 98, 110);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 54));
        FontMetrics fm = g.getFontMetrics();
        g.drawString("L#", (128 - fm.stringWidth("L#")) / 2, 70);
        String digits = name == null ? "" : name.replaceAll(".*?L#\\s*(\\d+).*", "$1");
        if (digits.matches("\\d{1,2}"))
        {
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
            g.drawString(digits, 100, 26);
        }
        g.dispose();
        return image;
    }
}
