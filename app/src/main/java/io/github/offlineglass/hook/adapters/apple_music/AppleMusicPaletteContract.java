package io.github.offlineglass.hook.adapters.apple_music;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;

/** Resolves the Apple palette from its semantic toString roles in the installed APK. */
public final class AppleMusicPaletteContract {
    private AppleMusicPaletteContract() {}

    record Palettes(String apple, String material, String provider) {}

    public static String resolve(List<String> paths) throws IOException {
        return resolvePalettes(paths).apple();
    }

    static Palettes resolvePalettes(List<String> paths) throws IOException {
        Set<String> apple = new LinkedHashSet<>();
        Set<String> material = new LinkedHashSet<>();
        Set<String> provider = new LinkedHashSet<>();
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
                    Dex dex = new Dex(bytes);
                    dex.findOwner(apple, 20, 120, true, "AppleColors(systemBlack=", ", keyColor=", ", systemBlue=");
                    dex.findOwner(material, 20, 120, true, "ColorScheme(primary=", "primaryContainer=", "surfaceTint=");
                    dex.findOwner(provider, 4, 12, false, "Unexpected form of a provided value");
                }
            }
        }
        if (apple.size() != 1) throw new IOException("AppleColors candidates: " + apple.size());
        if (provider.size() != 1) throw new IOException("Compose provided value candidates: " + provider.size());
        return new Palettes(apple.iterator().next(), material.size() == 1 ? material.iterator().next() : null,
                provider.iterator().next());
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

        void findOwner(Set<String> matches, int minFields, int maxFields, boolean description,
                       String... anchors) throws IOException {
            int[] markers = new int[anchors.length];
            for (int i = 0; i < anchors.length; i++) {
                markers[i] = findString(anchors[i]);
                if (markers[i] < 0) return;
            }
            int toString = description ? findString("toString") : -1;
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
                for (int m = 0; m < direct; m++) {
                    cursor.leb();
                    cursor.leb();
                    cursor.leb();
                }
                int method = 0;
                for (int m = 0; m < virtual; m++) {
                    method += cursor.leb();
                    cursor.leb();
                    int code = cursor.leb();
                    if (code != 0 && (!description || getInt(methods + method * 8 + 4) == toString)
                            && hasAnchors(code, markers)) {
                        matches.add(ownerName(getInt(definition)));
                    }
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
