package cwlib.io.imports.anim;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reader for binary FBX files (the format Mixamo downloads use), versions 6100 to 7700.
 * Produces a plain node tree; {@link FbxAnimationReader} interprets it.
 */
public final class FbxReader
{
    public static final String MAGIC = "Kaydara FBX Binary  ";

    /** One FBX record: a name, its properties and its children. */
    public static final class Node
    {
        public final String name;
        public final List<Object> props = new ArrayList<>();
        public final List<Node> children = new ArrayList<>();

        Node(String name) { this.name = name; }

        public Node child(String name)
        {
            for (Node n : children) if (n.name.equals(name)) return n;
            return null;
        }

        public List<Node> all(String name)
        {
            List<Node> out = new ArrayList<>();
            for (Node n : children) if (n.name.equals(name)) out.add(n);
            return out;
        }

        public Object prop(int i) { return i < props.size() ? props.get(i) : null; }

        public long id() { Object o = prop(0); return o instanceof Number n ? n.longValue() : 0; }

        /** The object name without the "\0\1Class" suffix FBX appends. */
        public String objectName()
        {
            Object o = prop(1);
            if (!(o instanceof String s)) return "";
            int z = s.indexOf('\0');
            return z >= 0 ? s.substring(0, z) : s;
        }

        public String subClass() { Object o = prop(2); return o instanceof String s ? s : ""; }

        @Override public String toString() { return name + props; }
    }

    public final int version;
    public final List<Node> top = new ArrayList<>();
    private final ByteBuffer buf;

    private FbxReader(byte[] data) throws IOException
    {
        if (!isBinaryFbx(data))
        {
            String head = new String(data, 0, Math.min(data.length, 64), StandardCharsets.ISO_8859_1);
            if (head.contains("FBX") || head.trim().startsWith(";"))
                throw new IOException("This is an ASCII FBX. Re-download it from Mixamo (Format: FBX Binary) " +
                                      "or save it as binary FBX or .glb.");
            throw new IOException("Not a binary FBX file");
        }
        buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        buf.position(23);
        version = buf.getInt();
        boolean big = version >= 7500;
        while (buf.remaining() > (big ? 25 : 13))
        {
            Node n = readNode(big);
            if (n == null) break;
            top.add(n);
        }
    }

    public static boolean isBinaryFbx(byte[] data)
    {
        if (data.length < 27) return false;
        return new String(data, 0, 20, StandardCharsets.ISO_8859_1).equals(MAGIC);
    }

    public static FbxReader read(byte[] data) throws IOException
    {
        try { return new FbxReader(data); }
        catch (RuntimeException ex) { throw new IOException("Corrupt or unsupported FBX: " + ex, ex); }
    }

    public Node find(String name)
    {
        for (Node n : top) if (n.name.equals(name)) return n;
        return null;
    }

    private Node readNode(boolean big) throws IOException
    {
        long end = big ? buf.getLong() : Integer.toUnsignedLong(buf.getInt());
        long count = big ? buf.getLong() : Integer.toUnsignedLong(buf.getInt());
        long listLen = big ? buf.getLong() : Integer.toUnsignedLong(buf.getInt());
        int nameLen = buf.get() & 0xff;
        if (end == 0) return null; // null record
        if (end > buf.capacity()) throw new IOException("FBX record runs past the end of the file");
        byte[] nb = new byte[nameLen];
        buf.get(nb);
        Node node = new Node(new String(nb, StandardCharsets.UTF_8));
        long propStart = buf.position();
        for (long i = 0; i < count; i++) node.props.add(readProp());
        buf.position((int) (propStart + listLen));
        int sentinel = big ? 25 : 13;
        while (buf.position() < end)
        {
            if (end - buf.position() == sentinel) { buf.position((int) end); break; }
            Node c = readNode(big);
            if (c == null) break;
            node.children.add(c);
        }
        buf.position((int) end);
        return node;
    }

    private Object readProp() throws IOException
    {
        char t = (char) buf.get();
        switch (t)
        {
            case 'Y': return (int) buf.getShort();
            case 'C': return buf.get() != 0;
            case 'I': return buf.getInt();
            case 'F': return (double) buf.getFloat();
            case 'D': return buf.getDouble();
            case 'L': return buf.getLong();
            case 'S':
            case 'R':
            {
                int len = buf.getInt();
                byte[] b = new byte[len];
                buf.get(b);
                return t == 'S' ? new String(b, StandardCharsets.UTF_8) : b;
            }
            case 'f': case 'd': case 'l': case 'i': case 'b':
            {
                int length = buf.getInt(), encoding = buf.getInt(), compressed = buf.getInt();
                byte[] raw = new byte[compressed];
                buf.get(raw);
                int elem = (t == 'd' || t == 'l') ? 8 : (t == 'b' ? 1 : 4);
                byte[] data = raw;
                if (encoding == 1)
                {
                    data = new byte[length * elem];
                    Inflater inf = new Inflater();
                    inf.setInput(raw);
                    try
                    {
                        int got = 0;
                        while (got < data.length && !inf.finished())
                        {
                            int n = inf.inflate(data, got, data.length - got);
                            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                            got += n;
                        }
                    }
                    catch (DataFormatException ex) { throw new IOException("Bad compressed FBX array", ex); }
                    finally { inf.end(); }
                }
                ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
                switch (t)
                {
                    case 'f': { double[] a = new double[length]; for (int i = 0; i < length; i++) a[i] = b.getFloat(); return a; }
                    case 'd': { double[] a = new double[length]; for (int i = 0; i < length; i++) a[i] = b.getDouble(); return a; }
                    case 'l': { long[] a = new long[length]; for (int i = 0; i < length; i++) a[i] = b.getLong(); return a; }
                    case 'i': { long[] a = new long[length]; for (int i = 0; i < length; i++) a[i] = b.getInt(); return a; }
                    default: { long[] a = new long[length]; for (int i = 0; i < length; i++) a[i] = b.get(); return a; }
                }
            }
            default: throw new IOException("Unknown FBX property type '" + t + "'");
        }
    }
}
