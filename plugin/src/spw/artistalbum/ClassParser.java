package spw.artistalbum;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.util.ArrayList;
import java.util.List;

/** Minimal class-file reader: internal name, method table and a pinyin-helper reference flag. */
final class ClassParser {
    private static final String PINYIN = "getPinyinGroupChar";

    String name;
    private final List<String> methodNames = new ArrayList<>();
    private final List<String> methodDescs = new ArrayList<>();
    private final List<Integer> methodAccess = new ArrayList<>();
    private boolean pinyinReference;

    private ClassParser(byte[] data) throws Exception {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        if (in.readInt() != 0xCAFEBABE) throw new IllegalStateException("not a class file");
        in.readUnsignedShort(); // minor
        in.readUnsignedShort(); // major
        int constantPoolCount = in.readUnsignedShort();
        String[] utf8 = new String[constantPoolCount];
        int[] classRef = new int[constantPoolCount];
        for (int i = 1; i < constantPoolCount; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> {
                    utf8[i] = in.readUTF();
                    if (PINYIN.equals(utf8[i])) pinyinReference = true;
                }
                case 7 -> classRef[i] = in.readUnsignedShort();
                case 8, 16, 19, 20 -> in.skipBytes(2);
                case 15 -> in.skipBytes(3);
                case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipBytes(4);
                case 5, 6 -> {
                    in.skipBytes(8);
                    i++;
                }
                default -> throw new IllegalStateException("bad cp tag " + tag);
            }
        }
        in.readUnsignedShort(); // access flags
        int thisClass = in.readUnsignedShort();
        name = utf8[classRef[thisClass]];
        in.readUnsignedShort(); // super class
        int interfaces = in.readUnsignedShort();
        in.skipBytes(2 * interfaces);
        int fields = in.readUnsignedShort();
        for (int i = 0; i < fields; i++) {
            in.readUnsignedShort();
            in.readUnsignedShort();
            in.readUnsignedShort();
            skipAttributes(in);
        }
        int methods = in.readUnsignedShort();
        for (int i = 0; i < methods; i++) {
            int access = in.readUnsignedShort();
            String methodName = utf8[in.readUnsignedShort()];
            String descriptor = utf8[in.readUnsignedShort()];
            skipAttributes(in);
            if (methodName != null && descriptor != null) {
                methodNames.add(methodName);
                methodDescs.add(descriptor);
                methodAccess.add(access);
            }
        }
    }

    private static void skipAttributes(DataInputStream in) throws Exception {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            in.readUnsignedShort();
            long length = in.readInt() & 0xFFFFFFFFL;
            in.skipBytes((int) length);
        }
    }

    static ClassParser parse(byte[] data) {
        try {
            return new ClassParser(data);
        } catch (Throwable t) {
            return null;
        }
    }

    boolean referencesPinyinHelper() {
        return pinyinReference;
    }

    /** Whether the class declares a section-sorter method: {@code public static Map method(List, SomeEnum)}. */
    boolean hasSorterMethod() {
        return !sorterMethods().isEmpty();
    }

    /** The section-sorter methods: {@code public static Map method(List, SomeEnum)}. */
    List<String> sorterMethods() {
        List<String> out = new ArrayList<>(2);
        for (int i = 0; i < methodNames.size(); i++) {
            int access = methodAccess.get(i);
            if ((access & 0x0008) == 0) continue; // static
            if ((access & 0x0001) == 0) continue; // public
            String descriptor = methodDescs.get(i);
            if (!descriptor.startsWith("(Ljava/util/List;")) continue;
            if (!descriptor.endsWith(")Ljava/util/Map;")) continue;
            out.add(methodNames.get(i));
        }
        return out;
    }
}
