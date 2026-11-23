package toolkit.functions;

import cwlib.enums.ResourceType;
import cwlib.io.audio.AudioIO;
import cwlib.io.audio.VoipRecording;
import cwlib.singleton.ResourceSystem;
import cwlib.types.data.Revision;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileEntry;
import cwlib.types.swing.FileNode;
import toolkit.utilities.FileChooser;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.io.File;
import java.nio.file.Files;

/**
 * VoIP recording (.vop) actions: export to WAV, replace from audio, and a standalone converter.
 * Clips are Speex narrowband (8 kHz mono), so imported audio is always telephone quality.
 */
public final class VoipCallbacks
{
    private static final String TITLE = "VoIP Recording";
    /** File types offered when picking audio to import; anything else needs ffmpeg. */
    private static final String AUDIO_EXTENSIONS = "wav,mp3,ogg,flac,m4a,aac,opus";

    private VoipCallbacks() { }

    private static FileEntry selectedVoip()
    {
        FileNode node = ResourceSystem.getSelected();
        if (node == null || node.getEntry() == null) return null;
        FileEntry entry = node.getEntry();
        return entry.getInfo() != null && entry.getInfo().getType() == ResourceType.VOIP_RECORDING ? entry : null;
    }

    private static String baseName(String name)
    {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** Export > WAV on a VOIP_RECORDING entry. */
    public static void exportWav()
    {
        FileEntry entry = selectedVoip();
        if (entry == null) return;
        File file = FileChooser.openFile(baseName(entry.getName()) + ".wav", "wav", true);
        if (file == null) return;
        try
        {
            float[] samples = VoipRecording.decode(VoipRecording.payloadOf(ResourceSystem.extract(entry)));
            Files.write(file.toPath(), AudioIO.writeWav(samples, VoipRecording.SAMPLE_RATE));
            ResourceSystem.println(TITLE, String.format("Exported %s (%.2f s) to %s", entry.getName(),
                samples.length / (double) VoipRecording.SAMPLE_RATE, file));
        }
        catch (Exception ex) { fail("Couldn't export " + entry.getName(), ex); }
    }

    /** Replace > VoIP from audio on a VOIP_RECORDING entry; also repoints SHA1 references in a mod. */
    public static void replaceFromAudio()
    {
        FileEntry entry = selectedVoip();
        if (entry == null) return;
        File file = FileChooser.openFile("voice.wav", AUDIO_EXTENSIONS, false);
        if (file == null) return;
        try
        {
            byte[] original = ResourceSystem.extract(entry);
            byte[] payload = encode(file);
            byte[] data = VoipRecording.isResource(original)
                ? VoipRecording.toResource(payload, original, null, (byte) 0)
                : payload;
            SHA1 oldSHA1 = entry.getSHA1();
            ResourceSystem.replace(entry, data);
            int updated = ImportCallbacks.updateReferences(entry.getSource(), oldSHA1, entry.getSHA1(),
                ResourceType.VOIP_RECORDING);
            VoipRecording.Info info = VoipRecording.inspect(payload);
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, String.format(
                "Replaced %s with %s (%.2f s, Speex 8 kHz).%s", entry.getName(), file.getName(), info.seconds(),
                updated == 0 ? "" : "\nUpdated " + updated + " resource(s) that referenced the old clip."),
                TITLE, JOptionPane.INFORMATION_MESSAGE);
        }
        catch (Exception ex) { fail("Couldn't replace " + entry.getName(), ex); }
    }

    /** Tools > VoIP Clip Converter: .vop to WAV, or audio to .vop. */
    public static void convert()
    {
        File input = FileChooser.openFile("clip.vop", null, false);
        if (input == null) return;
        try
        {
            byte[] data = Files.readAllBytes(input.toPath());
            boolean isVoip = VoipRecording.isResource(data);
            if (!isVoip)
            {
                try { VoipRecording.inspect(data); isVoip = true; }
                catch (IllegalArgumentException ignored) { }
            }
            if (isVoip)
            {
                File out = FileChooser.openFile(baseName(input.getName()) + ".wav", "wav", true);
                if (out == null) return;
                float[] samples = VoipRecording.decode(VoipRecording.payloadOf(data));
                Files.write(out.toPath(), AudioIO.writeWav(samples, VoipRecording.SAMPLE_RATE));
                JOptionPane.showMessageDialog(Toolkit.INSTANCE, String.format("Decoded %.2f s to %s",
                    samples.length / (double) VoipRecording.SAMPLE_RATE, out.getName()), TITLE,
                    JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            Object[] choices = { "Full resource (VOPb)", "Bare payload" };
            int choice = JOptionPane.showOptionDialog(Toolkit.INSTANCE,
                "Encode " + input.getName() + " as a VoIP clip (Speex 8 kHz, quality 8).\n" +
                "Full resource: for mods and archives (LBP3 revision 0x21803f9).\n" +
                "Bare payload: the length-prefixed frames only, like clips extracted without a header.",
                TITLE, JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, choices, choices[0]);
            if (choice < 0) return;
            File out = FileChooser.openFile(baseName(input.getName()) + ".vop", "vop", true);
            if (out == null) return;
            byte[] payload = encode(input);
            byte[] result = choice == 0
                ? VoipRecording.toResource(payload, null, new Revision(0x21803f9, 0, 0), (byte) 7)
                : payload;
            Files.write(out.toPath(), result);
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, String.format("Encoded %.2f s to %s",
                VoipRecording.inspect(payload).seconds(), out.getName()), TITLE, JOptionPane.INFORMATION_MESSAGE);
        }
        catch (Exception ex) { fail("Couldn't convert " + input.getName(), ex); }
    }

    private static byte[] encode(File audio) throws Exception
    {
        AudioIO.Clip clip = AudioIO.read(audio);
        float[] samples = AudioIO.resample(clip.samples(), clip.sampleRate(), VoipRecording.SAMPLE_RATE);
        return VoipRecording.encode(samples, VoipRecording.MAX_QUALITY, 10);
    }

    private static void fail(String message, Exception ex)
    {
        ex.printStackTrace();
        JOptionPane.showMessageDialog(Toolkit.INSTANCE, message + ":\n" + ex.getMessage(), TITLE,
            JOptionPane.ERROR_MESSAGE);
    }
}
