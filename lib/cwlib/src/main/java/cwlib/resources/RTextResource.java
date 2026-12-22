package cwlib.resources;

import cwlib.enums.ResourceType;
import cwlib.enums.SerializationType;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * A text-based resource: a 4-byte header made of the 3-letter resource magic and 't' (for example "SSPt",
 * soft physics settings .sph), then the text itself, usually starting with a line break.
 * The header bytes and the original text bytes are kept so saving unchanged text gives back the exact file.
 */
public class RTextResource
{
    private final byte[] header;
    private final byte[] original;
    private final Charset charset;
    private final String text;

    private RTextResource(byte[] header, byte[] original, Charset charset, String text)
    {
        this.header = header;
        this.original = original;
        this.charset = charset;
        this.text = text;
    }

    /** Whether the buffer starts with a known resource magic followed by 't'. */
    public static boolean isTextResource(byte[] data)
    {
        if (data == null || data.length < 4 || data[3] != 't') return false;
        return ResourceType.fromMagic(new String(data, 0, 3, StandardCharsets.ISO_8859_1)) != ResourceType.INVALID;
    }

    /** Reads a text resource, or returns null if the buffer isn't one. */
    public static RTextResource parse(byte[] data)
    {
        if (!isTextResource(data)) return null;
        byte[] header = Arrays.copyOfRange(data, 0, 4);
        byte[] body = Arrays.copyOfRange(data, 4, data.length);
        Charset charset = StandardCharsets.UTF_8;
        String text;
        try
        {
            text = charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body)).toString();
        }
        catch (CharacterCodingException ex)
        {
            charset = StandardCharsets.ISO_8859_1;
            text = new String(body, charset);
        }
        return new RTextResource(header, data.clone(), charset, text);
    }

    /** The text after the 4-byte header, exactly as stored (line breaks included). */
    public String getText() { return this.text; }

    /** The 4 header bytes as text, for example "SSPt". */
    public String getHeader() { return new String(this.header, StandardCharsets.ISO_8859_1); }

    public Charset getCharset() { return this.charset; }

    public ResourceType getType()
    {
        return ResourceType.fromMagic(new String(this.header, 0, 3, StandardCharsets.ISO_8859_1));
    }

    public SerializationType getMethod() { return SerializationType.TEXT; }

    /** The original file bytes. */
    public byte[] getOriginal() { return this.original.clone(); }

    /**
     * Builds the file for the given text. If the text is the same as the original, the original bytes are
     * returned unchanged; otherwise the original 4-byte header is kept and the text is written after it.
     */
    public byte[] build(String newText)
    {
        if (newText == null || newText.equals(this.text)) return this.original.clone();
        byte[] body = newText.getBytes(this.charset);
        byte[] out = new byte[this.header.length + body.length];
        System.arraycopy(this.header, 0, out, 0, this.header.length);
        System.arraycopy(body, 0, out, this.header.length, body.length);
        return out;
    }
}
