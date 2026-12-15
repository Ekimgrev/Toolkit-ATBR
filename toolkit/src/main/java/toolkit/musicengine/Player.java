package toolkit.musicengine;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.util.function.Consumer;

/** Plays a rendered song through the default audio output, from any position, optionally looping. */
public final class Player
{
    private volatile Thread thread;
    private volatile boolean stop;
    private volatile int position;
    public volatile boolean loop;

    public boolean playing() { return this.thread != null; }

    /** Current position in frames. */
    public int position() { return this.position; }

    public void seek(int frame) { this.position = Math.max(0, frame); }

    /**
     * Starts playback of {@code audio} from the current position. {@code onEnd} gets null when it finished or was
     * stopped, or the error message when there's no usable audio output.
     */
    public synchronized void play(Renderer.Result audio, int loopEndFrame, Consumer<String> onEnd)
    {
        stop();
        this.stop = false;
        Thread t = new Thread(() ->
        {
            String error = null;
            AudioFormat format = new AudioFormat(audio.rate, 16, 2, true, false);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format))
            {
                line.open(format, audio.rate / 5 * 4);
                line.start();
                int chunk = audio.rate / 50;
                int end = this.loop && loopEndFrame > 0 ? Math.min(loopEndFrame, audio.frames()) : audio.frames();
                while (!this.stop)
                {
                    if (this.position >= end)
                    {
                        if (!this.loop) break;
                        this.position = 0;
                    }
                    int n = Math.min(chunk, end - this.position);
                    byte[] pcm = audio.pcm(this.position, n);
                    line.write(pcm, 0, pcm.length);
                    this.position += n;
                }
                if (!this.stop) line.drain();
                line.stop();
            }
            catch (Throwable ex)
            {
                error = "No audio output available (" + ex.getMessage() + "). Export WAV still works.";
            }
            this.thread = null;
            if (onEnd != null) onEnd.accept(error);
        }, "Music Engine playback");
        t.setDaemon(true);
        this.thread = t;
        t.start();
    }

    public synchronized void stop()
    {
        Thread t = this.thread;
        this.stop = true;
        if (t != null)
        {
            try { t.join(1000); } catch (InterruptedException ignored) { }
        }
        this.thread = null;
    }
}
