package toolkit.windows.utilities;

import cwlib.enums.CostumePieceCategory;
import cwlib.enums.Part;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Plain-English explanations of what the parts of a Thing and the common fields of plans, meshes and
 * materials mean, shown by {@link FieldTreeDialog} (hover tooltips, the description panel, and the
 * Add Part picker). Only things that are known are described; everything else is shown as "not described yet".
 * Field lookups try "Parent.field" first and then the bare field name, so a general name such as "name"
 * can mean something more precise under a specific parent.
 */
public final class FieldDescriptions
{
    /** Short title + explanation of every Part type that can be serialized. */
    private static final Map<Part, String[]> PARTS = new EnumMap<>(Part.class);
    private static final Map<String, String> FIELDS = new HashMap<>();

    private FieldDescriptions() { }

    private static void part(Part part, String title, String text)
    {
        PARTS.put(part, new String[] { title, text });
    }

    private static void field(String key, String text)
    {
        FIELDS.put(key, text);
    }

    static
    {
        part(Part.BODY, "Body", "Physics state of the object: how fast it is moving and spinning, whether it is frozen in place, and which player is editing it.");
        part(Part.JOINT, "Joint", "A connection between two objects (bolt, string, rod, spring, piston, winch...). Holds how it is attached, its length and its strength.");
        part(Part.WORLD, "World", "The level itself: all the things in it, the current frame, backdrop and lighting, water level, player count and more. Only the level's world Thing has this.");
        part(Part.RENDER_MESH, "Render Mesh", "Draws a 3D model on this object: which mesh to show, an animation to play on it, its tint colour, whether it casts shadows and who can see it.");
        part(Part.POS, "Position", "Where the object is: its position and rotation in the level, or the bone it follows if it is part of a character.");
        part(Part.TRIGGER, "Trigger", "A zone that notices what is inside it (eg. a player or an object). Used by switches, scoreboards and checkpoints. Has its size, whether it is on and the score it gives.");
        part(Part.YELLOWHEAD, "Player (Yellowhead)", "A player's Sackboy/Sackgirl: which player number, their poppet, jetpack, recorded movement and which form they spawn as.");
        part(Part.AUDIO_WORLD, "Audio Source", "A sound placed in the level: which sound plays, how it is triggered, its volume/pitch controls and whether it is hidden while playing.");
        part(Part.ANIMATION, "Animation", "Plays an animation on the object and remembers where in the animation it currently is.");
        part(Part.GENERATED_MESH, "Generated Mesh (Shape Material)", "The look of a shape drawn in the level: its bevel, how its texture is placed and scaled, how it animates and whether the sides are drawn.");
        part(Part.LEVEL_SETTINGS, "Level Settings", "Look and sound of the whole level: lighting and fog presets, the backdrop mesh and backdrop ambience, and the sky height.");
        part(Part.SPRITE_LIGHT, "Sprite Light", "A light source: colour, brightness, how far it reaches, spotlight shape, fog glow, and whether it follows or tracks something.");
        part(Part.SCRIPT_NAME, "Script Name", "The name this object is known by to scripts (so a script or a plan can find it).");
        part(Part.CREATURE, "Creature", "A living character such as a Sackboy or a Sackbot: its state, the ground under it, what it is holding, its gun and its AI settings.");
        part(Part.CHECKPOINT, "Checkpoint", "A place players respawn. Holds how many respawns are left (or infinite), who can use it, whether it is the start point and what creature players come back as.");
        part(Part.STICKERS, "Stickers", "Stickers, decals and paint put on the object, including costume stickers and photo (Eyetoy) data.");
        part(Part.DECORATIONS, "Decorations", "Decorations attached to the object: stickers, bits of fabric or other decorations and where they sit.");
        part(Part.SCRIPT, "Script", "A gameplay script attached to the object, together with its saved settings (script instance).");
        part(Part.SHAPE, "Shape", "The solid outline of an object: the polygon that makes its collision shape and what it is made of, its thickness, colour, bevel, whether it is grabbable, climbable, deadly or ghostly.");
        part(Part.EFFECTOR, "Effector", "Changes how things behave inside it, eg. a gravity zone, water or a thick liquid: density, gravity and how much it slows or lets things float.");
        part(Part.EMITTER, "Emitter", "Creates copies of an object over time: what it creates, how many at once and in total, how long they last and how fast they come out.");
        part(Part.REF, "Reference", "Points at another object or a plan (a stand-in), used for example by object instances and by the things pulled out of a plan.");
        part(Part.METADATA, "Metadata", "How the object shows up in the inventory and popit: its title and description keys, category, type, creation date and icon. Costume and sticker items have this.");
        part(Part.COSTUME, "Costume", "A costume piece or outfit: the mesh and material to wear, which of Sackboy's body parts it hides, and the costume piece slots (head, torso, legs...). Horns, hats and outfits have this.");
        part(Part.CAMERA_TWEAK, "Camera Tweak", "A camera zone: where the camera should look, how close and at what angle, with options for cutscenes (fades, holds, skippable...).");
        part(Part.SWITCH, "Switch", "A switch or sensor output: it turns on when its conditions are met (sensors, timers, counters, logic, random...) and sends that signal to what it is wired to.");
        part(Part.SWITCH_KEY, "Switch Key", "A key that sets off a switch (a key or tag that matches a lock).");
        part(Part.GAMEPLAY_DATA, "Gameplay Data", "What this object is in gameplay terms: a prize bubble, a score bubble, a key, a treasure and so on. Also holds fluff cost and links to eggs or keys.");
        part(Part.ENEMY, "Enemy", "An enemy or a part of one: what kind of part it is, its size, how it reacts to touch and its animation settings.");
        part(Part.GROUP, "Group", "A group of objects that move and are selected together (also used for the objects that a plan puts into the level).");
        part(Part.PHYSICS_TWEAK, "Movement Tweak", "Makes an object move: gravity, buoyancy, damping, following keys, fleeing or pushing and how strongly it speeds up and slows down.");
        part(Part.NPC, "NPC / Sackbot", "A computer-controlled Sackbot or character: its recorded movement and speech, what it follows, how it behaves and which costume it copies.");
        part(Part.SWITCH_INPUT, "Switch Input", "Where a switch gets its on/off signal from, how it reacts (once, held...) and whether it is lethal or hidden while playing.");
        part(Part.MICROCHIP, "Microchip", "A circuit board object: the things placed on the board, its size and whether the wires are visible.");
        part(Part.MATERIAL_TWEAK, "Material Tweak", "Extra physical properties of the material: bounciness, friction, stickiness, how grabbable or climbable it is, and whether it is touchable or casts shadows.");
        part(Part.MATERIAL_OVERRIDE, "Material Override", "Replaces the look of parts of a mesh with another material, colour and brightness.");
        part(Part.INSTRUMENT, "Instrument", "A musical instrument object: which instrument, the notes it plays, whether it loops and its icon.");
        part(Part.SEQUENCER, "Sequencer", "A music or animation sequencer: its channels, play head position, whether it loops and echo/reverb settings.");
        part(Part.CONTROLINATOR, "Controlinator", "Lets a player take control of an object: who may ride it, which colour/radius, the bone it is attached to, tilt limits and whether it kills the rider if the creature dies.");
        part(Part.POPPET_POWERUP, "Poppet Powerup", "Tools and items the poppet (the editing cursor) has: which tools are allowed, grid snapping and the maximum layer.");
        part(Part.POCKET_ITEM, "Pocket Item", "An item a player can carry in their pocket: how it is used, its aim and how long it lasts.");
        part(Part.TRANSITION, "Transition", "A level transition (eg. a door or portal into another area) with its label and colour.");
        part(Part.FADER, "Fader", "Fades things in and out: how long the fade takes, whether lights and connectors are included and what controls it.");
        part(Part.ANIMATION_TWEAK, "Animation Tweak", "Controls an animation on an object: which animation, how fast, whether it loops, its blend time and root rotation.");
        part(Part.WIND_TWEAK, "Wind Tweak", "A wind or blower: its strength, direction, how far it reaches and whether it affects characters.");
        part(Part.POWER_UP, "Powerup", "A powerup a player can pick up (eg. a grappling hook or a jetpack) and its current state.");
        part(Part.HUD_ELEM, "HUD Element", "A piece of on-screen display (score, timer or text) with its colour, size and the decals it uses.");
        part(Part.TAG_SYNCHRONIZER, "Tag Synchronizer", "Keeps objects with the same tag in step with each other (eg. matching colours or names), with its tag name and visibility.");
        part(Part.WORMHOLE, "Wormhole", "A portal that moves players or things somewhere else, with its type, who can use it and the exit delay.");
        part(Part.QUEST, "Quest", "A quest or objective in the level: its id, its text key and its progress value.");
        part(Part.CONNECTOR_HOOK, "Connector Hook", "A hook that other things can connect to: its type, speed, friction, whether it is reversed or collidable.");
        part(Part.ATMOSPHERIC_TWEAK, "Atmospheric Tweak", "Weather or atmosphere effects: the type of effect (eg. rain or snow), its intensity, direction and the maximum number of particles.");
        part(Part.STREAMING_DATA, "Streaming Data", "Marks an object as part of a streamed level and says which object it came from.");
        part(Part.STREAMING_HINT, "Streaming Hint", "A hint to the game about when to load a piece of a streamed level, with its size and what it is relative to.");
        // Deprecated parts that never serialize have no class and are not described.

        // ---- Thing (an object inside a plan or level) ----
        field("things", "Every object (Thing) in this plan or level. Each Thing is made of optional parts (PCostume, PShape, PRenderMesh...). A plan holds the objects it will place in the world when you use it.");
        field("UID", "The object's ID number inside this file. Other objects point at this number when they refer to it (parent, group...), so keep it unique.");
        field("planGUID", "The GUID of the plan this object came from (so the game knows what item it is).");
        field("parent", "The object this one belongs to (its ID number), or empty if it is at the top.");
        field("group", "The group head this object belongs to (its ID number), or empty if it is not in a group.");
        field("isUsedForStreaming", "Whether this plan is used for streaming a level (a piece of a larger streamed world).");
        field("inventoryData", "How this item looks in the inventory and popit: its title, description, category, icon and where it is listed. Same information as Edit Item Details.");

        // ---- Inventory item details ----
        field("translationTag", "The translation key for this item's name.");
        field("titleKey", "The text key (LAMS) for the item's name. 0 means the name is not from the game's text tables.");
        field("descriptionKey", "The text key (LAMS) for the item's description. 0 means none.");
        field("userCreatedDetails", "A custom name and description typed in by the creator, used when the item has no game text key.");
        field("userCreatedDetails.name", "The custom name of the item.");
        field("userCreatedDetails.description", "The custom description of the item.");
        field("dateAdded", "When the item was added to the inventory.");
        field("levelUnlockSlotID", "The level (slot) that unlocks this item, if any.");
        field("highlightSound", "The sound played when the item is highlighted in the popit.");
        field("colour", "The colour of the item's tile in the inventory.");
        field("type", "What kind of thing this is. The exact meaning depends on where it appears (item type, resource type, joint type...).");
        field("subType", "A more specific kind within the item type (eg. which kind of costume piece or object).");
        field("icon", "The picture shown for this item (a texture or plan reference).");
        field("photoData", "The photo shown with the item (used by photos and decorations).");
        field("eyetoyData", "A camera (Eyetoy) picture used on the item, with its colour/alpha and the frame it covers.");
        field("locationIndex", "Which place in the game the item is listed under in the popit.");
        field("primaryIndex", "Sort position of the item within its category.");
        field("numUses", "How many times the item can be used (0 means unlimited).");
        field("fluffCost", "How much Fluff (the in-game score currency) the item is worth or costs.");
        field("allowEmit", "Whether the item may be put in an emitter.");
        field("shareable", "Whether the item can be shared with other players.");
        field("copyright", "Copyright / ownership information of the item.");
        field("creator", "The name or ID of the player who created this item or object.");
        field("toolType", "Which poppet tool the item gives (eg. a sticker, a paint tool or a gadget).");
        field("flags", "A set of on/off options stored as a number (each bit is one option). Change only if you know what the bits mean.");
        field("makeSizeProportional", "Keeps the item's proportions when it is resized in the popit.");
        field("category", "The category the item is listed under in the popit.");
        field("categoryTag", "The text key of the category the item is listed under.");
        field("translatedTitle", "The item's name already translated into the player's language.");
        field("translatedDescription", "The item's description already translated into the player's language.");
        field("translatedLocation", "The name of the popit location, already translated.");
        field("translatedCategory", "The name of the category, already translated.");
        field("creationHistory", "The names of the players who made or changed this item.");
        field("value", "The value held here. For a resource reference this is the GUID (a number) or the SHA1 hash (a text) of the file it refers to.");

        // ---- Mesh (.mol) ----
        field("regionIDsToHide", "Which regions of Sackboy's body this costume hides while it is worn. Each number is a region ID. A helmet hides the back of the head; clear this list (Clear List) so the head stays visible. An empty list hides nothing.");
        field("costumeCategoriesUsed", "Which costume slots (head, torso, legs...) this mesh fills, stored as one number where each bit is a slot. 256 is the head slot. Wearing the piece replaces what is in those slots.");
        field("hairMorphs", "How Sackboy's hair is reshaped when this piece is worn: HAT (hair squashed under a hat), HELMET (flattened for a helmet) or FRINGE (fringe pulled back).");
        field("skeletonType", "Which skeleton the mesh is made for. SACKBOY is the normal Sackboy skeleton.");
        field("bones", "The skeleton (bones) of the mesh with each bone's name, position and parent. Moving a bone moves everything skinned to it.");
        field("primitives", "The parts of the mesh. Each one draws a range of triangles using one material; costume pieces can hide or swap them individually.");
        field("morphNames", "Names of the blend shapes (morphs) the mesh has, such as facial expressions.");
        field("minUV", "The smallest texture coordinate (UV) used by the mesh.");
        field("maxUV", "The largest texture coordinate (UV) used by the mesh.");
        field("areaScaleFactor", "A scale used by the game to measure how much texture area the mesh covers.");
        field("streams", "The raw vertex data of the mesh (positions, bone weights, normals...). Very large; shown only in part.");
        field("attributes", "The raw per-vertex attribute data (UVs, colours) of the mesh. Very large; shown only in part.");
        field("indices", "The raw list of vertex numbers that make up the triangles of the mesh. Very large; shown only in part.");
        field("triangleAdjacencyInfos", "Extra triangle neighbour data used for drawing. Very large; shown only in part.");
        field("vertexColors", "Colour tint for each vertex of the mesh.");
        field("cullBones", "Bones used by the game to decide when the mesh can be skipped because it is off screen.");
        field("mirrorBones", "Which bone is the left/right mirror of each bone.");
        field("mirrorBoneFlipTypes", "How a bone is flipped when it is mirrored.");
        field("mirrorMorphs", "Which blend shape is the mirror of each blend shape.");
        field("softbodyCluster", "Physics data that lets the mesh wobble like a soft body.");
        field("bevelVertexCount", "Number of vertices on the bevelled edge of the mesh.");
        field("implicitBevelSprings", "Whether bevel springs are generated automatically.");
        field("implicitEllipsoids", "Simple ellipsoid shapes the soft body physics collides with.");
        field("softPhysSettings", "The physics settings file used by the soft body.");
        field("primitiveType", "How the triangle indices are read (triangle strip or list).");

        // ---- Primitive (a mesh part) ----
        field("Primitive.material", "The material (look) this mesh part is drawn with.");
        field("Primitive.minVert", "First vertex number this part uses.");
        field("Primitive.maxVert", "Last vertex number this part uses.");
        field("Primitive.firstIndex", "Where in the index list this part starts.");
        field("Primitive.numIndices", "How many indices this part has.");
        field("Primitive.region", "The body region ID of this part. Used with regionIDsToHide to hide this part or the body underneath.");

        // ---- Costume ----
        field("PCostume.mesh", "The 3D model of the costume.");
        field("PCostume.material", "The material (look) of the costume. Empty uses the materials stored in the mesh.");
        field("materialPlan", "A plan that supplies the costume's material.");
        field("meshPartsHidden", "Mesh part numbers that are hidden while the costume is worn.");
        field("creatureFilter", "Which kind of creature may wear it (0 means all).");
        field("costumePieces", "One entry for each costume slot: beard, feet, eyes, glasses, mouth, moustache, nose, hair, head, neck, torso, legs, hands, waist. An empty slot has no mesh.");
        field("costumePieces[]", "One costume slot. See which slot it is below: it holds the mesh that fills the slot and which categories it uses.");
        field("temporaryCostumePiece", "A costume piece worn only temporarily (eg. from a powerup).");
        field("CostumePiece.mesh", "The 3D model that fills this slot, or empty if the slot is not used.");
        field("categoriesUsed", "Which costume slots this piece fills (one bit each, like costumeCategoriesUsed).");
        field("morphParamRemap", "Remaps which blend shapes of Sackboy's face and body this piece controls.");
        field("CostumePiece.primitives", "The mesh parts that belong to this piece.");
        field("CostumePiece.plan", "The plan of the item this piece came from.");

        // ---- Resource references and generic ----
        field("hash", "The SHA1 hash that identifies a file. The game finds the file by this.");
        field("guid", "The GUID (a number) that identifies a file in the game's data.");
        field("name", "A name (for a bone, an object, an instrument, a switch or a script).");
        field("mesh", "A 3D model (mesh) reference.");
        field("material", "A material (look) reference.");
        field("plan", "A plan (item) reference.");
        field("bevel", "How rounded the edges of the shape are.");
        field("color", "A colour, shown as a number or as red/green/blue/alpha values.");
        field("colorIndex", "Which of the game's palette colours (and so which wire/sensor colour) is used.");
        field("brightness", "How bright the colour is.");
        field("isUsed", "Whether this entry is turned on.");
        field("location", "Where something is placed or listed.");
        field("descriptionKey", "The text key (LAMS) of the description.");
        field("hideInPlayMode", "If on, the object is hidden once the level is playing (it only shows while editing).");
        field("behavior", "A number that picks how the object behaves; its exact meaning depends on the part.");
        field("enabled", "Whether this is turned on.");
        field("inverted", "If on, the signal is flipped: it is on when it would be off.");
        field("position", "A position or point in the level.");
        field("localPosition", "Position relative to what the object is attached to.");
        field("worldPosition", "Position in the level.");
        field("thingOfWhichIAmABone", "The object (ID number) whose bone this object follows.");
        field("revision", "The format version the file is saved in. Changing it can make the file unreadable by the game.");
        field("branch", "The game branch the file is saved for.");
        field("resource", "The contents of the resource (the thing you opened).");

        // ---- Shape ----
        field("polygon", "The corner points of the shape's outline.");
        field("thickness", "How far the shape reaches into the screen (how thick it is).");
        field("bevelSize", "How big the bevelled (rounded) edge is.");
        field("grabFilter", "Who is allowed to grab it (a number of player flags).");
        field("lethalType", "What kind of deadly it is (fire, electric, gas...). 0 means not deadly.");
        field("ghosty", "If on, things pass through it.");
        field("ethereal", "If on, it is not solid.");
        field("zBias", "Moves the drawing of the shape forward or back to avoid overlap flicker.");
        field("collidableSackboy", "Whether Sackboy collides with it.");
        field("touchability", "Who can touch it (a number).");

        // ---- Render mesh ----
        field("PRenderMesh.mesh", "The 3D model that is drawn.");
        field("boneThings", "The objects that move each of the mesh's bones.");
        field("animPos", "How far through the animation it currently is.");
        field("animLoop", "Whether the animation repeats.");
        field("castShadows", "Whether the model casts shadows.");
        field("editorColor", "Tint colour used while editing.");
        field("visibilityFlags", "Who can see it (a number of player flags).");
        field("poppetRenderScale", "Size of the model when it is shown on the poppet.");

        // ---- Metadata ----
        field("PMetadata.value", "A value attached to the object (eg. a sound or text reference).");
        field("descTranslationTag", "The text key for the description.");
        field("creationDate", "When this was created.");
        field("referencable", "Whether other plans may refer to it.");
        field("photoMetadata", "Information about a photo (who took it and what is in it).");

        // ---- Gameplay data ----
        field("gameplayType", "What the object is for in gameplay: NONE, PRIZE bubble, SCORE bubble, key, checkpoint, and so on.");
        field("eggLink", "A link to the egg (collectable) this object gives.");
        field("keyLink", "A link to the key and lock this object works with.");
        field("treasureType", "What the treasure is (eg. its bubble type).");
        field("treasureCount", "How many pieces of treasure it holds.");

        // ---- Checkpoint ----
        field("spawnsLeft", "How many respawns players have left here.");
        field("maxSpawnsLeft", "The most respawns this checkpoint can ever give.");
        field("instanceInfiniteSpawns", "If on, players can respawn here without limit.");
        field("isStartPoint", "If on, the level starts at this checkpoint.");
        field("teamFilter", "Which team may use it (0 means everyone).");
        field("creatureToSpawnAs", "What the player becomes when they respawn here.");
        field("enableAudio", "Whether it plays its sounds.");
        field("persistLives", "If on, the respawn counter is kept between uses.");

        // ---- Emitter ----
        field("lifetime", "How long (in frames) something lasts before it disappears.");
        field("maxEmitted", "How many it will create in total.");
        field("maxEmittedAtOnce", "How many can exist at the same time.");
        field("speedScale", "How fast emitted things are launched.");
        field("recycleEmittedObjects", "If on, the oldest emitted object is reused when the maximum is reached.");
        field("emitFlip", "Flips the emitted object.");
        field("emitBackZ", "Emits objects onto the layer behind.");

        // ---- Trigger, switch ----
        field("triggerType", "What the trigger watches for (any thing, only players, an object kind...).");
        field("radiusMultiplier", "How much larger or smaller the trigger zone is than normal.");
        field("scoreValue", "How many points the trigger gives.");
        field("radius", "How far it reaches.");
        field("minRadius", "The smallest distance at which it works.");
        field("outputs", "Where the signal goes (the things it is wired to).");
        field("logicType", "Which logic gate or sensor type the switch is (AND, OR, NOT, timer...).");
        field("activationHoldTime", "How long the signal stays on after it is triggered.");
        field("requireAll", "If on, every input must be on for it to turn on.");
        field("inputList", "The inputs this switch listens to.");
        field("timerCount", "The number the timer or counter has reached or counts to.");

        // ---- Level settings / world ----
        field("presets", "The saved lighting/fog preset the level uses.");
        field("nonLinearFog", "Whether the fog gets thicker with distance in a curve rather than evenly.");
        field("backdropAmbience", "The background sound of the level.");
        field("backdropMesh", "The 3D backdrop behind the level.");
        field("backgroundSkyHeight", "How tall the sky background is.");
        field("backgroundRepeatFlags", "Which sides the background repeats on.");
        field("gravity", "How strongly things are pulled downwards.");
        field("maxNumPlayers", "The most players the level allows.");
        field("deathCount", "How many times players have died.");
        field("frame", "The current game frame (time) of the level.");
        field("randy", "The level's random number generator state.");
        field("materials", "Materials the level uses.");
        field("targetWaterLevel", "The height the water is moving to.");
        field("cameraSettings", "Default camera settings for the level.");
        field("selections", "What players currently have selected.");

        // ---- Script ----
        field("instance", "The script's saved values (its settings).");
        field("script", "The script file attached to this object.");

        // ---- Pos / joint / body ----
        field("posVel", "How fast the object is moving.");
        field("angVel", "How fast the object is spinning.");
        field("frozen", "If on, the object is frozen in place.");
        field("editingPlayer", "The player who is editing this object.");
        field("boneIdx", "Which bone of the mesh this joint is for.");
        field("length", "How long it is.");
        field("strength", "How strong it is.");
        field("stiff", "How stiff it is (does not bend).");

        // ---- Sprite light ----
        field("multiplier", "How strong the light is.");
        field("glowRadius", "How big the glow around the light is.");
        field("farDist", "How far the light reaches.");
        field("spotlight", "If on, the light shines in a cone instead of all directions.");
        field("fogAmount", "How much fog glow the light makes.");

        // ---- Costume-related PMaterialOverride ----
        field("overrides", "The list of materials to swap in.");

        // ---- Controlinator, NPC, misc ----
        field("parentBoneIndex", "The bone the object is attached to.");
        field("actorName", "The name of the character or animation actor.");
        field("costumeToCopy", "The costume that this character copies.");
        field("notes", "The notes of the instrument or sequence.");
        field("loops", "Whether it plays over and over.");
        field("instrument", "Which instrument sound is used.");
        field("anim", "The animation file being played.");
        field("animSpeed", "How fast the animation plays (1 is normal).");
        field("animLoop", "Whether the animation repeats.");
        field("windStrength", "How strong the wind is.");
        field("direction", "Which way it points or pushes.");
        field("intensity", "How strong the effect is.");
        field("atmosType", "The kind of weather effect.");
        field("maxParticles", "The most particles the effect can show.");
        field("fadeTimeSeconds", "How many seconds the fade takes.");
        field("fadeAmount", "How far it fades (0 is not at all).");
        field("label", "The text shown for it.");
    }

    /** Title and explanation of a part; null if this Part has no serializable class. */
    public static String[] part(Part part)
    {
        return PARTS.get(part);
    }

    /** Title and explanation of a part by its JSON key (eg. PCostume), or null. */
    public static String[] partByKey(String key)
    {
        for (Part part : Part.values())
            if (part.getSerializable() != null && part.getNameForReflection().equals(key))
                return PARTS.get(part);
        return null;
    }

    /** Whether a JSON key is the name of a part (eg. PCostume). */
    public static boolean isPartKey(String key) { return partByKey(key) != null; }

    /** Number of Part types that have a description (every serializable part). */
    public static int partCount() { return PARTS.size(); }

    /** Number of described fields (not counting parts). */
    public static int fieldCount() { return FIELDS.size(); }

    /**
     * The explanation of a node, or null if there is none. For an item of an array, pass the array's key
     * followed by "[]" as the key and the item's index.
     *
     * @param parentKey key of the object/array this node is in (may be null)
     * @param key       the node's key (or "arrayKey[]" for an array item)
     * @param index     the item's index for array items, otherwise -1
     */
    public static String describe(String parentKey, String key, int index)
    {
        if (key == null) return null;
        String[] part = partByKey(key);
        if (part != null) return part[0] + ": " + part[1];

        String text = null;
        if (parentKey != null) text = FIELDS.get(parentKey + "." + key);
        if (text == null && parentKey != null && parentKey.endsWith("[]")) text = FIELDS.get(parentKey.substring(0, parentKey.length() - 2) + "[]");
        if (text == null) text = FIELDS.get(key);

        if (key.equals("costumePieces[]") && index >= 0)
        {
            CostumePieceCategory[] categories = CostumePieceCategory.values();
            String slot = index < categories.length ? categories[index].name().toLowerCase(Locale.ROOT) : "slot " + index;
            text = "Costume slot " + index + " (" + slot + "). " + (text == null ? "" : text);
        }
        return text;
    }

    /** The description for a key written for the field tree: tries the context key first. */
    public static String describe(String parentKey, String key) { return describe(parentKey, key, -1); }
}
