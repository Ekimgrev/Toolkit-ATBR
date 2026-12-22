import cwlib.enums.CompressionFlags;
import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;
import cwlib.resources.RPlan;
import cwlib.resources.RTextResource;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.things.Thing;
import cwlib.types.SerializedResource;
import cwlib.types.data.ResourceInfo;
import cwlib.types.data.Revision;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Checks text-based resources (GSBt GUID substitution, SSPt soft physics settings...) with synthetic data:
 *   java -cp toolkit.jar tests/TextResourceTest.java [optional local .sph/.gsub to read, never committed]
 */
public class TextResourceTest
{
    static int failures = 0;
    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        byte[] gsub = "GSBt\n1234\t5678\n9\t10\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] sph = "SSPt\nDamping\t0,0,0\nWindStrength\t0\n".getBytes(StandardCharsets.ISO_8859_1);

        RTextResource g = RTextResource.parse(gsub);
        check(g != null && g.getHeader().equals("GSBt"), "GSBt is read as a text resource");
        check(g != null && g.getType() == ResourceType.GUID_SUBSTITUTION, "GSBt type is GUID_SUBSTITUTION");
        check(g != null && g.getText().equals("\n1234\t5678\n9\t10\n"), "Text after the header is kept exactly");
        check(g != null && Arrays.equals(g.build(g.getText()), gsub), "Unchanged text rebuilds the exact file");
        byte[] edited = g.build("\n1234\t9999\n");
        check(Arrays.equals(Arrays.copyOf(edited, 4), "GSBt".getBytes()) && new String(edited, 4, edited.length - 4, StandardCharsets.ISO_8859_1).equals("\n1234\t9999\n"),
            "Edited text keeps the GSBt header");

        ResourceInfo info = new ResourceInfo("subtitles.gsub", gsub);
        check(info.getMethod() == SerializationType.TEXT && info.getType() == ResourceType.GUID_SUBSTITUTION, "ResourceInfo marks .gsub as text GUID_SUBSTITUTION");
        check(info.getResource() instanceof RTextResource, "ResourceInfo gathers the .gsub text (no longer unsupported)");

        ResourceInfo s = new ResourceInfo("kabuki.sph", sph);
        check(s.getResource() instanceof RTextResource && ((RTextResource) s.getResource()).getText().contains("WindStrength\t0"),
            "ResourceInfo gathers .sph soft physics text");

        byte[] tiny = "GSBt\n".getBytes(StandardCharsets.ISO_8859_1);
        ResourceInfo t = new ResourceInfo("empty.gsub", tiny);
        check(t.getResource() instanceof RTextResource && ((RTextResource) t.getResource()).getText().equals("\n"), "Short text resource (under 11 bytes) is read");

        byte[] crlf = "GSBt\r\n1\t2\r\n".getBytes(StandardCharsets.ISO_8859_1);
        RTextResource c = RTextResource.parse(crlf);
        check(c != null && Arrays.equals(c.build(c.getText()), crlf), "CRLF text round-trips exactly");

        byte[] latin = new byte[] { 'G', 'S', 'B', 't', '\n', (byte) 0xE9, '\n' };
        RTextResource l = RTextResource.parse(latin);
        check(l != null && Arrays.equals(l.build(l.getText()), latin), "Non-UTF-8 bytes round-trip exactly");

        byte[] plan = SerializedResource.compress(new RPlan(new Revision(0x021803f9), CompressionFlags.USE_NO_COMPRESSION, new Thing(1), new InventoryItemDetails()).build());
        check(!RTextResource.isTextResource(plan), "A binary plan is not a text resource");
        ResourceInfo p = new ResourceInfo("a.plan", plan);
        check(p.getResource() instanceof RPlan && p.getMethod() == SerializationType.BINARY, "Binary plans still load as before");
        check(!RTextResource.isTextResource("XXXt\nabc".getBytes()), "Unknown magic + t is not a text resource");

        for (String path : args)
        {
            byte[] data = Files.readAllBytes(new File(path).toPath());
            ResourceInfo r = new ResourceInfo(new File(path).getName(), data);
            RTextResource tr = r.getResource() instanceof RTextResource ? (RTextResource) r.getResource() : null;
            check(tr != null, "Local sample " + path + " is read as text (" + data.length + " bytes)");
            if (tr != null)
            {
                check(Arrays.equals(tr.build(tr.getText()), data), "Local sample " + path + " rebuilds byte-for-byte when unchanged");
                System.out.println("  header " + tr.getHeader() + ", " + tr.getText().split("\n").length + " lines, first line: "
                    + tr.getText().trim().split("\n")[0].replace("\t", "\\t"));
            }
        }
        System.out.println(failures == 0 ? "TEXT RESOURCE TEST PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
