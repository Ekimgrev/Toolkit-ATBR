import cwlib.types.data.SHA1;
import cwlib.types.save.LittleProfile;
import cwlib.types.save.LittleProfile.Colour;
import cwlib.util.FileIO;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Headless checks for little-profile save safety: in-memory original bytes,
 * FileIO null-data refusal, atomic writes, and timestamped backups.
 *
 *   java -cp toolkit.jar LittleProfileSaveTest.java <sample.toot> <outdir>
 */
public class LittleProfileSaveTest
{
    static int failures = 0;
    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        if (args.length < 2)
        {
            System.err.println("Usage: LittleProfileSaveTest <sample.toot> <outdir>");
            System.exit(1);
        }
        File sample = new File(args[0]).getAbsoluteFile();
        File out = new File(args[1]).getAbsoluteFile();
        out.mkdirs();
        byte[] original = Files.readAllBytes(sample.toPath());
        check(original.length > 0, "sample is non-empty (" + original.length + " bytes)");

        // --- FileIO.write: null data must not create or truncate ---
        File missing = new File(out, "should-not-be-created.bin");
        if (missing.exists()) missing.delete();
        check(!FileIO.write(null, missing.getAbsolutePath()), "write(null, new path) returns false");
        check(!missing.exists(), "write(null, new path) does not create the file");

        File existing = new File(out, "must-not-truncate.bin");
        byte[] existingBytes = "keep-me-please".getBytes();
        Files.write(existing.toPath(), existingBytes);
        check(!FileIO.write(null, existing.getAbsolutePath()), "write(null, existing path) returns false");
        check(Arrays.equals(existingBytes, Files.readAllBytes(existing.toPath())),
            "write(null, existing path) leaves the file untouched");

        File written = new File(out, "atomic-write.bin");
        byte[] payload = "atomic-payload".getBytes();
        check(FileIO.write(payload, written.getAbsolutePath()), "write(data) succeeds");
        check(Arrays.equals(payload, Files.readAllBytes(written.toPath())),
            "write(data) stores the exact bytes");

        // --- timestamped backups ---
        File emptyTarget = new File(out, "empty.toot");
        Files.write(emptyTarget.toPath(), new byte[0]);
        check(FileIO.timestampedBackup(emptyTarget) == null, "backup skips a 0-byte target");
        boolean emptyBak = Files.list(out.toPath())
            .anyMatch(p -> p.getFileName().toString().startsWith("empty.toot.") &&
                p.getFileName().toString().endsWith(".bak"));
        check(!emptyBak, "backup of 0-byte target creates no .bak file");

        File good = new File(out, "profile.toot");
        Files.write(good.toPath(), original);
        File bak = FileIO.timestampedBackup(good);
        check(bak != null && bak.isFile(), "backup of a real file is created");
        check(bak.getName().startsWith("profile.toot.") && bak.getName().endsWith(".bak"),
            "backup name is name.yyyyMMdd-HHmmss.bak (" + bak.getName() + ")");
        check(Arrays.equals(original, Files.readAllBytes(bak.toPath())),
            "backup is byte-identical to the source");

        // A second backup in the same second must not shrink / replace the first.
        File bak2 = FileIO.timestampedBackup(good);
        check(bak2 != null && bak2.isFile() && !bak2.equals(bak),
            "a second backup uses a unique name (" + bak2.getName() + ")");
        check(bak.isFile() && bak.length() == original.length,
            "the first backup is still intact");

        // --- Unmodified save after the source is deleted ---
        File source = new File(out, "source.toot");
        Files.write(source.toPath(), original);
        LittleProfile profile = new LittleProfile(source);
        int[] originals = new int[profile.storedColours().length];
        for (int i = 0; i < originals.length; i++)
            originals[i] = profile.getColour(profile.storedColours()[i]);
        check(!profile.isModified(), "freshly loaded profile is unmodified");
        check(source.delete(), "deleted the source after load");
        check(!source.exists(), "source is gone");

        File copy = new File(out, "unmodified-after-delete.toot");
        SHA1 hash = profile.save(copy);
        LittleProfile reread = LittleProfile.verifySaved(copy);
        check(copy.length() == original.length, "unmodified save is the original size");
        check(Arrays.equals(original, Files.readAllBytes(copy.toPath())),
            "unmodified save after source delete is byte-identical to the original");
        for (int i = 0; i < originals.length; i++)
            check(reread.getColour(profile.storedColours()[i]) == originals[i],
                "unmodified re-parse keeps " + profile.storedColours()[i].name);

        // Saving original colours to a new file (source still absent) is also byte-identical.
        File roundTrip = new File(out, "original-colours-roundtrip.toot");
        profile.save(roundTrip);
        check(Arrays.equals(original, Files.readAllBytes(roundTrip.toPath())),
            "round trip with the original colours is byte-identical");

        // --- Modified save after the source is deleted ---
        File source2 = new File(out, "source2.toot");
        Files.write(source2.toPath(), original);
        LittleProfile edited = new LittleProfile(source2);
        int newPrimary = originals[0] ^ 0x00AABB00;
        if (newPrimary == originals[0]) newPrimary ^= 0x000000FF;
        edited.setColour(Colour.PRIMARY, newPrimary);
        check(edited.isModified(), "changing primary marks the profile modified");
        check(source2.delete(), "deleted the source after a colour edit");

        File modifiedOut = new File(out, "modified-after-delete.toot");
        edited.save(modifiedOut);
        LittleProfile modifiedRead = LittleProfile.verifySaved(modifiedOut);
        check(modifiedOut.length() > 0, "modified save is non-empty");
        check(modifiedRead.getColour(Colour.PRIMARY) == newPrimary,
            "modified save kept the new primary #" + LittleProfile.hex(newPrimary));
        for (int i = 1; i < originals.length; i++)
            check(modifiedRead.getColour(edited.storedColours()[i]) == originals[i],
                "modified save left " + edited.storedColours()[i].name + " unchanged");
        check(!Arrays.equals(original, Files.readAllBytes(modifiedOut.toPath())),
            "modified save is not a raw copy of the original");

        // Setting the colours back and saving must reproduce the original file.
        for (int i = 0; i < originals.length; i++)
            edited.setColour(edited.storedColours()[i], originals[i]);
        check(!edited.isModified(), "restoring original colours clears modified");
        File restored = new File(out, "restored-after-edit.toot");
        edited.save(restored);
        check(Arrays.equals(original, Files.readAllBytes(restored.toPath())),
            "saving the original colours again is byte-identical");

        // --- The friend's scenario: Save As, source vanishes, Save As over the original ---
        File littlefart14 = new File(out, "littlefart14");
        Files.write(littlefart14.toPath(), original);
        LittleProfile first = new LittleProfile(littlefart14);
        first.setColour(Colour.PRIMARY, newPrimary);
        File editedToot = new File(out, "littlefart14_edited.toot");
        first.save(editedToot);
        LittleProfile reloaded = LittleProfile.verifySaved(editedToot);
        check(!reloaded.isModified(), "reload after Save As is unmodified");
        byte[] editedBytes = Files.readAllBytes(editedToot.toPath());
        check(editedToot.delete(), "edited.toot disappeared from disk");
        // Unmodified save of the reloaded profile onto the original path.
        SHA1 secondHash = reloaded.save(littlefart14);
        check(littlefart14.length() > 0, "littlefart14 is not 0 bytes after the second save");
        check(Arrays.equals(editedBytes, Files.readAllBytes(littlefart14.toPath())),
            "second save wrote the in-memory edited bytes onto littlefart14");
        LittleProfile finalRead = LittleProfile.verifySaved(littlefart14);
        check(finalRead.getColour(Colour.PRIMARY) == newPrimary,
            "littlefart14 still has the edited primary");

        // FileIO.write(null) over littlefart14 must not wipe it (the old crash).
        long before = littlefart14.length();
        check(!FileIO.write(null, littlefart14.getAbsolutePath()),
            "write(null) onto littlefart14 returns false");
        check(littlefart14.length() == before &&
            Arrays.equals(editedBytes, Files.readAllBytes(littlefart14.toPath())),
            "write(null) onto littlefart14 does not truncate it");

        System.out.println(failures == 0 ? "LITTLE PROFILE SAVE TESTS OK" : failures + " FAILED");
        if (failures != 0) System.exit(1);
    }
}
