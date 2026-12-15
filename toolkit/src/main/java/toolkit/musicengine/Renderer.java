package toolkit.musicengine;

import cwlib.resources.RInstrument;
import cwlib.structs.instrument.Sample;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Offline renderer: plays every note of a song through its instrument's samples and mixes to stereo 48 kHz.
 * Sample choice by key split, re-pitching from the sample's base note, loop points, a simple attack / release
 * envelope, note volume, instrument level and pan, stack detune and chained-note glides. Every sound-shaping
 * rule lives in {@link SynthModel}.
 */
public final class Renderer
{
    public static final int RATE = 48000;
    /** Longest a single note may ring (seconds), so a held looping sample can't run away. */
    public static final double MAX_VOICE_SECONDS = 30;
    /** Peak the mix is scaled down to when it would clip. */
    public static final float CEILING = 0.98f;

    public static final class Result
    {
        public float[] left, right;
        public int rate = RATE;
        /** Length of the song itself (last note end), seconds. The audio also holds the release tail. */
        public double songSeconds;
        /** Peak before any scaling, and the gain applied to keep it under {@link #CEILING}. */
        public double rawPeak, gain = 1;
        public int notes, silentNotes;
        public final List<String> warnings = new ArrayList<>();

        public int frames() { return left.length; }

        public double seconds() { return left.length / (double) rate; }

        public double peak()
        {
            double p = 0;
            for (int i = 0; i < left.length; i++) p = Math.max(p, Math.max(Math.abs(left[i]), Math.abs(right[i])));
            return p;
        }

        public double rms()
        {
            double s = 0;
            for (int i = 0; i < left.length; i++) s += left[i] * left[i] + right[i] * right[i];
            return Math.sqrt(s / Math.max(1, 2.0 * left.length));
        }

        /** 16-bit stereo PCM WAV. */
        public byte[] toWav()
        {
            int frames = this.left.length;
            ByteBuffer b = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN);
            b.put("RIFF".getBytes()).putInt(36 + frames * 4).put("WAVE".getBytes());
            b.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 2).putInt(this.rate)
                .putInt(this.rate * 4).putShort((short) 4).putShort((short) 16);
            b.put("data".getBytes()).putInt(frames * 4);
            for (int i = 0; i < frames; i++)
            {
                b.putShort(pcm16(this.left[i]));
                b.putShort(pcm16(this.right[i]));
            }
            return b.array();
        }

        public void writeWav(File file) throws IOException { Files.write(file.toPath(), toWav()); }

        /** Interleaved 16-bit little-endian frames from {@code start} (for live playback). */
        public byte[] pcm(int start, int count)
        {
            count = Math.max(0, Math.min(count, this.left.length - start));
            byte[] out = new byte[count * 4];
            for (int i = 0; i < count; i++)
            {
                short l = pcm16(this.left[start + i]), r = pcm16(this.right[start + i]);
                out[i * 4] = (byte) l;
                out[i * 4 + 1] = (byte) (l >> 8);
                out[i * 4 + 2] = (byte) r;
                out[i * 4 + 3] = (byte) (r >> 8);
            }
            return out;
        }

        private static short pcm16(float v)
        {
            int s = Math.round(Math.max(-1f, Math.min(1f, v)) * 32767f);
            return (short) s;
        }
    }

    private Renderer() { }

    public static Result render(Song song)
    {
        Result result = new Result();
        double spt = song.secondsPerTick();
        double swing = SynthModel.swingTicks(song.swing(), Song.TICKS_PER_STEP);
        long lastTick = song.lastTick();
        result.songSeconds = lastTick * spt;
        int capacity = (int) ((result.songSeconds + MAX_VOICE_SECONDS / 3 + 1) * RATE) + 1;
        float[] left = new float[capacity], right = new float[capacity];
        int end = (int) Math.ceil(result.songSeconds * RATE);

        for (Song.Track track : song.tracks)
        {
            if (track.muted) continue;
            LoadedInstrument inst = track.instrument;
            for (Song.SongNote note : track.notes())
            {
                result.notes++;
                if (inst == null || !inst.playable()) { result.silentNotes++; continue; }
                int last = renderNote(inst, track, note, spt, swing, left, right);
                if (last < 0) result.silentNotes++;
                end = Math.max(end, Math.min(capacity, last));
            }
        }
        if (result.silentNotes > 0)
            result.warnings.add(result.silentNotes + " of " + result.notes + " notes are silent (instrument or sample missing).");
        end = Math.max(1, Math.min(capacity, end + RATE / 20));
        result.left = java.util.Arrays.copyOf(left, end);
        result.right = java.util.Arrays.copyOf(right, end);
        result.rawPeak = result.peak();
        if (result.rawPeak > CEILING)
        {
            float g = (float) (CEILING / result.rawPeak);
            result.gain = g;
            for (int i = 0; i < end; i++) { result.left[i] *= g; result.right[i] *= g; }
        }
        return result;
    }

    private static double seconds(long tick, double spt, double swing)
    {
        long step = tick / Song.TICKS_PER_STEP;
        double t = tick;
        if (swing > 0 && (step & 1) == 1) t += swing;
        return t * spt;
    }

    /** Mixes one note in; returns the frame after its last sound, or -1 when it made none. */
    static int renderNote(LoadedInstrument inst, Song.Track track, Song.SongNote note, double spt, double swing,
                          float[] left, float[] right)
    {
        int zone = inst.zoneFor(note.pitch);
        if (zone < 0 || inst.zones[zone] == null) return -1;
        SampleData smp = inst.zones[zone];
        Sample info = inst.sampleInfo(zone);
        RInstrument rinst = inst.rinst;

        double on = seconds(note.onTick, spt, swing);
        double off = seconds(note.offTick, spt, swing);
        double held = Math.max(0.001, off - on);
        boolean oneShot = SynthModel.oneShot(inst);
        double attack = SynthModel.attackSeconds(rinst, note.timbre);
        double release = SynthModel.releaseSeconds(rinst, note.timbre);
        double gain = SynthModel.noteGain(note.volume) * SynthModel.levelGain(track.level())
                      * SynthModel.outputGain(rinst, note.timbre);
        double[] pan = SynthModel.panGains(track.pan());
        int voices = SynthModel.stackVoices(rinst);
        gain /= Math.sqrt(voices);
        if (gain <= 0) return -1;

        // Glide / volume points in seconds relative to the note start.
        int np = note.points.size();
        double[] pt = new double[np], pp = new double[np], pv = new double[np];
        for (int i = 0; i < np; i++)
        {
            Song.Point p = note.points.get(i);
            pt[i] = seconds(p.tick(), spt, swing) - on;
            pp[i] = p.pitch();
            pv[i] = note.volume == 0 ? 1 : p.volume() / (double) note.volume;
        }

        int start = (int) Math.round(on * RATE);
        double maxLen = oneShot ? MAX_VOICE_SECONDS : Math.min(MAX_VOICE_SECONDS, held + release);
        int maxFrames = (int) (maxLen * RATE);
        double step0 = smp.rate / (double) RATE;
        int lastFrame = -1;
        for (int v = 0; v < voices; v++)
        {
            double detune = SynthModel.stackDetuneSemitones(rinst, note.timbre, v, voices);
            double pos = 0;
            int seg = 0;
            double ratio = 0, volMul = 1;
            for (int k = 0; k < maxFrames; k++)
            {
                int frame = start + k;
                if (frame >= left.length) break;
                double t = k / (double) RATE;
                if ((k & 31) == 0)
                {
                    while (seg + 1 < np && t >= pt[seg + 1]) seg++;
                    double pitch = pp[seg], vol = pv[seg];
                    if (seg + 1 < np)
                    {
                        double span = pt[seg + 1] - pt[seg];
                        double f = span <= 0 ? 0 : (t - pt[seg]) / span;
                        pitch += (pp[seg + 1] - pp[seg]) * f;
                        vol += (pv[seg + 1] - pv[seg]) * f;
                    }
                    ratio = step0 * SynthModel.pitchRatio(pitch + detune, info.baseNote, info.fineTune, info.pitched);
                    volMul = vol;
                }
                int i0 = (int) pos;
                if (smp.loops() && i0 >= smp.loopEnd)
                {
                    pos -= (smp.loopEnd - smp.loopStart);
                    i0 = (int) pos;
                }
                if (i0 + 1 >= smp.pcm.length) break;
                double frac = pos - i0;
                double s = smp.pcm[i0] + (smp.pcm[i0 + 1] - smp.pcm[i0]) * frac;
                double env = t < attack ? t / attack : 1;
                if (!oneShot && t > held)
                {
                    double r = 1 - (t - held) / release;
                    if (r <= 0) break;
                    env *= r;
                }
                double out = s * env * gain * volMul;
                left[frame] += (float) (out * pan[0]);
                right[frame] += (float) (out * pan[1]);
                lastFrame = Math.max(lastFrame, frame + 1);
                pos += ratio;
            }
        }
        return lastFrame;
    }
}
