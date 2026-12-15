package toolkit.musicengine;

import cwlib.resources.RInstrument;
import org.joml.Vector2f;

/**
 * Everything the engine knows about how an LBP instrument's settings shape the sound, one documented function per
 * setting, so each can be tuned on its own against PS4 recordings.
 *
 * <p>An .rinst stores 27 synth parameters ({@code RInstrument.getParams()}), each a pair of floats. The pair looks
 * like the value at the lowest and highest note <b>timbre</b> (a note's timbre morphs between them), so
 * {@link #value} interpolates by timbre. The game never names the parameters; the names below are guesses from
 * the values across all 86 retail instruments (eg. parameter 26 is only non-zero on distorted / power guitars).
 * {@link Param#applied} says which ones phase 1 actually uses.</p>
 */
public final class SynthModel
{
    private SynthModel() { }

    public record Param(int index, String name, String evidence, boolean applied) { }

    /** All 27 parameters. "applied" = the renderer uses it today; the rest are shown but not yet heard. */
    public static final Param[] PARAMS = {
        new Param(0, "Attack (guess)", "0 on 57 of 86; 0.76 on Record Static (a slow fade-in), 0.15 Honky Tonk", true),
        new Param(1, "Param 1 (decay?)", "0 on 71; Piano 0.03, Honky Tonk 0.15, Ghost 0.15/0", false),
        new Param(2, "Param 2", "1.0 on every drum kit, 0 on most melodic instruments", false),
        new Param(3, "Param 3 (sustain level?)", "1.0 most often; Bass Guitar 0.40/0.95, Distorted 0.44/0.18", false),
        new Param(4, "Param 4", "0 on 40; Distorted 0/0.87, Space Piano 0.65/0.75", false),
        new Param(5, "Param 5", "1.0 on 53; Bass Guitar 0.54, Harpsichord 0/1", false),
        new Param(6, "Param 6 (filter env?)", "0 on 46; Distorted 0.98, Harp 0/0.94", false),
        new Param(7, "Param 7", "0 on 60; Ghost 0.51/0.19, Space Piano 0.16/0.86", false),
        new Param(8, "Param 8", "0 on 53; Bass Guitar 0/1, Distorted 1/0.8", false),
        new Param(9, "Param 9", "1.0 on 57; drum kits 1/0, Bass Guitar 0.98/0", false),
        new Param(10, "Param 10", "0 on 49; Bass Guitar 0.09/0.80", false),
        new Param(11, "Param 11", "0 on 66; Bass Guitar 0/0.72, Noise 0.12", false),
        new Param(12, "Param 12 (filter cutoff?)", "spread 0-1 on 49 instruments; Piano 0.53/0.57", false),
        new Param(13, "Param 13", "1.0 on 40; pianos 0.07", false),
        new Param(14, "Param 14 (brightness?)", "57 distinct values; Piano 0.15/0.47", false),
        new Param(15, "Param 15 (centred, 0.5)", "0.5 on 60 (a bipolar setting)", false),
        new Param(16, "Stack detune (guess)", "Honky Tonk 0.03 (stack 4), Electric Piano 0.06/0.14, Mosquito 0/0.6", true),
        new Param(17, "Param 17 (vibrato?)", "0 on 80; Synth Strings 0/1, Electric Piano 0/0.66", false),
        new Param(18, "Param 18 (centred, 0.5)", "0.5 on 56", false),
        new Param(19, "Param 19", "0 on 62; Clean Muted 0/0.35, Electric Piano 0/0.3", false),
        new Param(20, "Param 20", "0 on 81; Electric Piano 0/0.82", false),
        new Param(21, "Param 21 (centred, 0.5)", "0.5 on 73; drum kits 0.49, Record Static 0.62", false),
        new Param(22, "Param 22 (noise level?)", "0 on 79; Record Static 0.76, Noise 0.24, Ghost 0.27", false),
        new Param(23, "Param 23 (on/off)", "only 0 or 1; 1 on Noise, Record Static, Ghost, Synth Strings, Power Guitar", false),
        new Param(24, "Output level (guess)", "79 distinct values 0.07-1.0, default 0.5; Piano 0.21, Bass Guitar 0.45/0.68", true),
        new Param(25, "Param 25", "0 on 43; Space Piano 0.23/0.34, Harp 0.18/0.07", false),
        new Param(26, "Drive / distortion (guess)", "only on Distorted 0.57/0.70, Power Guitar 0.73, Space Piano 0.51", false),
    };

    /** Release after note-off, seconds. Not read from the instrument yet (generic). */
    public static final double DEFAULT_RELEASE = 0.12;
    /** Shortest attack, seconds (avoids clicks). */
    public static final double MIN_ATTACK = 0.002;

    /** A parameter's value at a note timbre (0-127; 64 is the default): linear between the pair. */
    public static float value(RInstrument rinst, int index, int timbre)
    {
        if (rinst == null) return 0;
        Vector2f p = rinst.getParams()[index];
        float t = Math.max(0, Math.min(127, timbre)) / 127f;
        return p.x + (p.y - p.x) * t;
    }

    /** Parameter 0 as an attack time: 0 = instant, 1 = 2 s (squared curve). GUESS, tune against recordings. */
    public static double attackSeconds(RInstrument rinst, int timbre)
    {
        double v = value(rinst, 0, timbre);
        return Math.max(MIN_ATTACK, 2.0 * v * v);
    }

    /** Release time: generic until a parameter is matched to it. */
    public static double releaseSeconds(RInstrument rinst, int timbre) { return DEFAULT_RELEASE; }

    /** Parameter 24 as the instrument's output level: 0.5 = unity. GUESS. */
    public static double outputGain(RInstrument rinst, int timbre)
    {
        if (rinst == null) return 1.0;
        return 2.0 * value(rinst, 24, timbre);
    }

    /** How many detuned copies play each note ({@code RInstrument.numStack}, 1-5 in retail instruments). */
    public static int stackVoices(RInstrument rinst)
    {
        return rinst == null ? 1 : Math.max(1, Math.min(8, rinst.getNumStack()));
    }

    /**
     * Detune of stack voice {@code i} of {@code n}, in semitones: spread evenly over +/- parameter 16 semitones
     * (Honky Tonk: +/-0.03). GUESS.
     */
    public static double stackDetuneSemitones(RInstrument rinst, int timbre, int i, int n)
    {
        if (n <= 1) return 0;
        double spread = value(rinst, 16, timbre);
        return spread * (2.0 * i / (n - 1) - 1.0);
    }

    /** Note volume byte (default 96) to gain. Linear, 127 = 1.0. GUESS (the game may use a curve). */
    public static double noteGain(int volume)
    {
        return Math.max(0, Math.min(255, volume)) / 127.0;
    }

    /** Instrument level (PInstrument.level, 0-1, default 1) to gain. Linear. */
    public static double levelGain(float level) { return Math.max(0, level); }

    /** Pan (PInstrument.pan, 0 left .. 0.5 centre .. 1 right): equal-power left / right gains. */
    public static double[] panGains(float pan)
    {
        double p = Math.max(0, Math.min(1, pan)) * Math.PI / 2;
        return new double[] { Math.cos(p) * Math.sqrt(2) / 2 * Math.sqrt(2), Math.sin(p) * Math.sqrt(2) / 2 * Math.sqrt(2) };
    }

    /**
     * Swing (PSequencer.swing, 0-1): delays every second 16th step by up to half a step. GUESS: the game's exact
     * swing amount and grid aren't measured yet.
     */
    public static double swingTicks(float swing, int ticksPerStep)
    {
        return Math.max(0, Math.min(1, swing)) * ticksPerStep * 0.5;
    }

    /** Playback-rate ratio for a note on a sample: equal temperament from the sample's base note plus fine tune. */
    public static double pitchRatio(double note, int baseNote, float fineTune, boolean pitched)
    {
        if (!pitched) return 1.0;
        return Math.pow(2.0, (note - baseNote - fineTune) / 12.0);
    }

    /** Drum kits play each hit to the end of its sample (note-off is ignored). */
    public static boolean oneShot(LoadedInstrument inst)
    {
        return inst != null && inst.info != null && inst.info.drums;
    }

    /** What the other stored settings are, and whether phase 1 uses them (for the settings panel). */
    public static final String[][] OTHER_SETTINGS = {
        { "Sequencer tempo (BPM)", "applied", "4 steps per beat" },
        { "Sequencer swing", "applied (guess)", "delays every 2nd step" },
        { "Sequencer loop", "applied", "playback loops when Loop is on" },
        { "Sequencer echo feedback / time / mix", "not yet", "" },
        { "Sequencer reverb setting", "not yet", "" },
        { "Sequencer channel volumes (6)", "not yet", "" },
        { "Instrument level", "applied", "linear gain" },
        { "Instrument pan", "applied", "equal-power" },
        { "Instrument echo send / reverb send", "not yet", "" },
        { "Instrument key / scale", "not applied", "only the board's note snapping" },
        { "Instrument loops", "not yet", "" },
        { "Note pitch / length / triplet", "applied", "" },
        { "Note volume", "applied", "linear, 127 = full" },
        { "Note timbre", "applied", "morphs the 27 synth parameters" },
        { "Chained notes (glides, volume ramps)", "applied", "linear between points" },
        { ".rinst split notes / samples / base note / fine tune / pitched", "applied", "" },
        { ".rinst stack count", "applied", "detuned copies" },
        { ".rinst arpeggio (32 steps) / arpeggiate", "not yet", "no retail instrument arpeggiates" },
        { ".smp loop points", "applied", "" },
        { "Sample base BPM / fit BPM", "not yet", "" },
    };
}
