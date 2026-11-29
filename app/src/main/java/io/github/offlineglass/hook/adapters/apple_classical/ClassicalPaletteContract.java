package io.github.offlineglass.hook.adapters.apple_classical;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;

/** Resolves Classical contracts from diagnostic strings used by the native implementations. */
public final class ClassicalPaletteContract {
    private ClassicalPaletteContract() {}

    static String resolve(List<String> paths) throws IOException {
        return resolve(paths, 4, 12, false, false, "Unexpected form of a provided value");
    }

    static String resolveConstraintScope(List<String> paths) throws IOException {
        return resolve(paths, 3, 8, false, false, "no object found for key <");
    }

    static String resolvePlayerContent(List<String> paths) throws IOException {
        return resolve(paths, 0, 8, true, true, "miniPlayerTitle", "miniPlayerSubtitle", "miniPlayerPlay", "miniPlayerNext");
    }

    static Set<String> resolvePlayerPadding(List<String> paths) throws IOException {
        return candidates(paths, 4, 4, true, false, "Padding must be non-negative");
    }

    private static String resolve(List<String> paths, int minFields, int maxFields, boolean directMethods,
                                  boolean includeMethod, String... anchors) throws IOException {
        var matches = candidates(paths, minFields, maxFields, directMethods, includeMethod, anchors);
        if (matches.size() != 1) throw new IOException("Native contract candidates: " + matches.size());
        return matches.iterator().next();
    }

    static record Scaffold(String measure, Set<String> padding) {}

    static Scaffold resolveScaffold(List<String> paths) throws IOException {
        var measures = new LinkedHashSet<String>();
        var padding = new LinkedHashSet<String>();
        forEachDex(paths, dex -> {
            var slots = new LinkedHashSet<String>();
            dex.findOwner(slots, 0, 1, true, false, "TopBar", "MainContent", "Snackbar", "Fab", "BottomBar");
            if (slots.size() == 1) dex.findScaffoldMeasure(slots.iterator().next(), measures);
            dex.findOwner(padding, 4, 4, true, false, "Padding must be non-negative");
        });
        if (measures.size() != 1) throw new IOException("Scaffold measure candidates: " + measures.size());
        return new Scaffold(measures.iterator().next(), padding);
    }

    private interface ReadDex { void accept(Dex dex) throws IOException; }

    private static Set<String> candidates(List<String> paths, int minFields, int maxFields, boolean directMethods,
                                          boolean includeMethod, String... anchors) throws IOException {
        Set<String> matches = new LinkedHashSet<>();
        forEachDex(paths, dex -> dex.findOwner(matches, minFields, maxFields, directMethods, includeMethod, anchors));
        return matches;
    }

    private static void forEachDex(List<String> paths, ReadDex read) throws IOException {
        for (String path : paths) {
            try (ZipFile zip = new ZipFile(path)) {
                var entries = zip.entries();
                int dexCount = 0;
                while (entries.hasMoreElements()) {
                    var entry = entries.nextElement();
                    if (!entry.getName().matches("classes[0-9]*\\.dex")) continue;
                    if (++dexCount > 64 || entry.getSize() < 112 || entry.getSize() > 64L * 1024 * 1024) {
                        throw new IOException("Unexpected palette DEX size/count");
                    }
                    byte[] bytes = new byte[(int) entry.getSize()];
                    try (DataInputStream stream = new DataInputStream(zip.getInputStream(entry))) {
                        stream.readFully(bytes);
                    }
                    read.accept(new Dex(bytes));
                }
            }
        }
    }

    private static final class Dex {
        private final byte[] bytes;
        private final ByteBuffer buffer;
        private final int strings;
        private final int types;
        private final int methods;

        Dex(byte[] bytes) throws IOException {
            this.bytes = bytes;
            buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            if (buffer.getInt(0) != 0x0a786564 || getInt(32) != bytes.length) throw new IOException("Invalid DEX");
            strings = getInt(60);
            types = getInt(68);
            methods = getInt(92);
        }

        private int getInt(int offset) { return buffer.getInt(offset); }
        private int getShort(int offset) { return Short.toUnsignedInt(buffer.getShort(offset)); }

        private int stringData(int id) {
            int offset = getInt(strings + id * 4);
            while ((bytes[offset++] & 0x80) != 0) { /* encoded UTF-16 length */ }
            return offset;
        }

        private int findString(String wanted) {
            int count = getInt(56);
            for (int i = 0; i < count; i++) {
                int offset = stringData(i);
                if (offset + wanted.length() >= bytes.length || bytes[offset + wanted.length()] != 0) continue;
                int j = 0;
                while (j < wanted.length() && bytes[offset + j] == wanted.charAt(j)) j++;
                if (j == wanted.length()) return i;
            }
            return -1;
        }

        private String ownerName(int type) {
            int start = stringData(getInt(types + type * 4));
            int end = start;
            while (bytes[end] != 0) end++;
            return new String(bytes, start + 1, end - start - 2, StandardCharsets.UTF_8).replace('/', '.');
        }

        void findOwner(Set<String> matches, int minFields, int maxFields, boolean directMethods, boolean includeMethod,
                       String... anchors) throws IOException {
            int[] markers = new int[anchors.length];
            for (int i = 0; i < anchors.length; i++) {
                markers[i] = findString(anchors[i]);
                if (markers[i] < 0) return;
            }

            int count = getInt(96);
            int definitions = getInt(100);
            for (int i = 0; i < count; i++) {
                int definition = definitions + i * 32;
                int data = getInt(definition + 24);
                if (data == 0) continue;
                Cursor cursor = new Cursor(data);
                int statics = cursor.leb();
                int fields = cursor.leb();
                int direct = cursor.leb();
                int virtual = cursor.leb();
                if (fields < minFields || fields > maxFields) continue;
                for (int f = 0; f < statics + fields; f++) {
                    cursor.leb();
                    cursor.leb();
                }
                int directIndex = 0;
                for (int m = 0; m < direct; m++) {
                    directIndex += cursor.leb();
                    cursor.leb();
                    int code = cursor.leb();
                    if (directMethods && code != 0 && hasAnchors(code, markers)) {
                        String owner = ownerName(getInt(definition));
                        if (includeMethod) {
                            int start = stringData(getInt(methods + directIndex * 8 + 4));
                            int end = start;
                            while (bytes[end] != 0) end++;
                            owner += "#" + new String(bytes, start, end - start, StandardCharsets.UTF_8);
                        }
                        matches.add(owner);
                    }
                }
                int method = 0;
                for (int m = 0; m < virtual; m++) {
                    method += cursor.leb();
                    cursor.leb();
                    int code = cursor.leb();
                    if (!directMethods && code != 0
                            && hasAnchors(code, markers)) {
                        matches.add(ownerName(getInt(definition)));
                    }
                }
            }
        }

        void findScaffoldMeasure(String slotOwner, Set<String> matches) throws IOException {
            int count = getInt(96);
            int definitions = getInt(100);
            int fieldTable = getInt(84);
            for (int i = 0; i < count; i++) {
                int definition = definitions + i * 32;
                int data = getInt(definition + 24);
                if (data == 0) continue;
                Cursor cursor = new Cursor(data);
                int statics = cursor.leb();
                int fields = cursor.leb();
                int direct = cursor.leb();
                int virtual = cursor.leb();
                if (fields < 7 || fields > 16 || virtual > 12) continue;
                for (int f = 0; f < statics + fields; f++) { cursor.leb(); cursor.leb(); }
                for (int m = 0; m < direct; m++) { cursor.leb(); cursor.leb(); cursor.leb(); }
                for (int m = 0; m < virtual; m++) {
                    cursor.leb();
                    cursor.leb();
                    int code = cursor.leb();
                    if (code == 0) continue;
                    int units = getInt(code + 12);
                    int start = code + 16;
                    if (units < 0 || start + units * 2L > bytes.length) throw new IOException("Invalid DEX body");
                    var reads = new LinkedHashSet<Integer>();
                    for (int pos = 0; pos < units;) {
                        int address = start + pos * 2;
                        int word = getShort(address);
                        int width = instructionWidth(word, address);
                        if (width <= 0 || width > units - pos) throw new IOException("Invalid DEX instruction");
                        if ((word & 255) == 0x62) {
                            int field = getShort(address + 2);
                            int declaring = getShort(fieldTable + field * 8);
                            int type = getShort(fieldTable + field * 8 + 2);
                            if (declaring == type && ownerName(declaring).equals(slotOwner)) reads.add(field);
                        }
                        pos += width;
                    }
                    if (reads.size() == 5) matches.add(ownerName(getInt(definition)));
                }
            }
        }

        private boolean hasAnchors(int code, int[] markers) throws IOException {
            int units = getInt(code + 12);
            int start = code + 16;
            if (units < 0 || start + units * 2L > bytes.length) throw new IOException("Invalid DEX body");
            int roles = 0;
            for (int position = 0; position < units;) {
                int address = start + position * 2;
                int word = getShort(address);
                int op = word & 255;
                int width = instructionWidth(word, address);
                if (width <= 0 || width > units - position) throw new IOException("Invalid DEX instruction");
                int string = switch (op) {
                    case 0x1a -> getShort(address + 2);
                    case 0x1b -> getInt(address + 2);
                    default -> -1;
                };
                for (int i = 0; i < markers.length; i++) if (string == markers[i]) roles |= 1 << i;
                if (roles == (1 << markers.length) - 1) return true;
                position += width;
            }
            return false;
        }

        private int instructionWidth(int word, int address) {
            int op = word & 255;
            if (word == 0x100) return 4 + getShort(address + 2) * 2;
            if (word == 0x200) return 2 + getShort(address + 2) * 4;
            if (word == 0x300) return 4 + (int) ((getShort(address + 2) * Integer.toUnsignedLong(getInt(address + 4)) + 1) / 2);
            if (op == 0x18) return 5;
            if (op == 0xfa || op == 0xfb) return 4;
            if ((op >= 0x6e && op <= 0x72) || (op >= 0x74 && op <= 0x78)) return 3;
            if ((op >= 0x2d && op <= 0x3d) || (op >= 0x44 && op <= 0x6d) ||
                    (op >= 0x90 && op <= 0xaf) || (op >= 0xd0 && op <= 0xe2)) return 2;
            return switch (op) {
                case 3, 6, 9, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c, 0xfc, 0xfd -> 3;
                case 2, 5, 8, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20, 0x22, 0x23, 0x29, 0xfe, 0xff -> 2;
                default -> 1;
            };
        }

        private final class Cursor {
            int position;
            Cursor(int position) { this.position = position; }
            int leb() throws IOException {
                int value = 0;
                for (int shift = 0; shift < 35; shift += 7) {
                    int item = Byte.toUnsignedInt(bytes[position++]);
                    value |= (item & 127) << shift;
                    if (item < 128) return value;
                }
                throw new IOException("Invalid DEX integer");
            }
        }
    }
}





