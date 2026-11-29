package io.github.offlineglass.hook.adapters.hongguo;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

/** Resolve the factory using the two native view branches and their video configuration. */
final class HongguoTextureContract {
    record Binding(String owner, String method, String holder) {}

    private static final String CONFIG =
            "Lcom/dragon/read/component/shortvideo/api/config/ssconfig/VideoViewConfig;";
    private static final String CONTEXT = "Landroid/content/Context;";
    private static final String BOXED_BOOLEAN = "Ljava/lang/Boolean;";
    private static final String SURFACE_VIEW = "Landroid/view/SurfaceView;";
    private static final String TEXTURE_VIEW = "Landroid/view/TextureView;";
    private static final String FACTORY_TAG = "SurfaceHolderFactory";
    private static final String VIEW_TAG = "VIDEO_VIEW_TAG";

    static Binding inspect(List<String> paths) throws IOException {
        List<Binding> matches = new ArrayList<>();
        long decoded = 0;
        for (String path : paths) try (ZipFile zip = new ZipFile(path)) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (!entry.getName().matches("classes[0-9]*\\.dex")) continue;
                long size = entry.getSize();
                if (size < 112 || size > 32L * 1024 * 1024 || (decoded += size) > 512L * 1024 * 1024) {
                    throw new IOException("APK DEX discovery limit");
                }
                try (var stream = zip.getInputStream(entry)) {
                    byte[] dex = new byte[(int) size];
                    if (stream.readNBytes(dex, 0, dex.length) != dex.length || stream.read() != -1) {
                        throw new IOException("DEX size does not match its ZIP entry");
                    }
                    matches.addAll(new Dex(dex).factories());
                }
            }
        }
        if (matches.size() != 1) throw new IOException("Video factory matches: " + matches.size());
        return matches.get(0);
    }

    private static final class Dex {
        private final byte[] bytes;
        private final ByteBuffer buffer;
        private final Map<Integer, String> decodedStrings = new HashMap<>();

        Dex(byte[] bytes) throws IOException {
            this.bytes = bytes;
            buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            if (bytes.length < 112 || bytes[0] != 'd' || bytes[1] != 'e' || bytes[2] != 'x' ||
                    u32(32) != bytes.length) throw new IOException("Invalid DEX header");
        }

        List<Binding> factories() {
            int factoryTag = findString(FACTORY_TAG);
            if (factoryTag < 0) return List.of();
            int viewTag = findString(VIEW_TAG);
            int switchName = findString("enableSurfaceView");
            if (viewTag < 0 || switchName < 0) return List.of();
            Set<Integer> switches = new HashSet<>();
            for (int i = 0; i < u32(80); i++) {
                int offset = u32(84) + i * 8;
                if (u32(offset + 4) == switchName && type(u16(offset)).equals(CONFIG) &&
                        type(u16(offset + 2)).equals("Z")) switches.add(i);
            }
            if (switches.isEmpty()) return List.of();
            Map<Integer, Integer> classes = new HashMap<>();
            for (int i = 0; i < u32(96); i++) {
                int offset = u32(100) + i * 32;
                classes.put(u32(offset), offset);
            }
            Set<Integer> methods = new HashSet<>();
            for (int i = 0; i < u32(88); i++) {
                int offset = u32(92) + i * 8;
                int proto = u32(76) + u16(offset + 2) * 12;
                int args = u32(proto + 8);
                if (args != 0 && u32(args) == 2 && type(u16(args + 4)).equals(CONTEXT) &&
                        type(u16(args + 6)).equals(BOXED_BOOLEAN) &&
                        classes.containsKey(u16(offset))) methods.add(i);
            }
            List<Binding> matches = new ArrayList<>();
            Set<Integer> owners = new HashSet<>();
            for (int method : methods) owners.add(u16(u32(92) + method * 8));
            for (int owner : owners) {
                int data = u32(classes.get(owner) + 24);
                if (data == 0) continue;
                int[] cursor = { data };
                int fields = leb(cursor) + leb(cursor);
                int direct = leb(cursor);
                int virtual = leb(cursor);
                for (int i = 0; i < fields; i++) { leb(cursor); leb(cursor); }
                for (int count : new int[] { direct, virtual }) {
                    int id = 0;
                    for (int i = 0; i < count; i++) {
                        id += leb(cursor);
                        int flags = leb(cursor);
                        int code = leb(cursor);
                        if ((flags & 8) != 0 || !methods.contains(id) || code == 0 ||
                                !isVideoFactory(code, switches, classes, factoryTag, viewTag)) continue;
                        int offset = u32(92) + id * 8;
                        int proto = u32(76) + u16(offset + 2) * 12;
                        matches.add(new Binding(type(owner), string(u32(offset + 4)), type(u32(proto + 4))));
                    }
                }
            }
            return matches;
        }

        private boolean isVideoFactory(int code, Set<Integer> switches, Map<Integer, Integer> classes,
                int factoryTag, int viewTag) {
            int count = u32(code + 12);
            if (count < 10 || count > 1200 || code + 16L + 2L * count > bytes.length) return false;
            boolean surface = false, texture = false, selection = false, factory = false, video = false;
            for (int i = 0; i < count;) {
                int p = code + 16 + i * 2;
                int word = u16(p);
                int op = word & 255;
                int length = instructionWidth(op);
                if (op == 0 && word != 0) return false;
                if (i + length > count) return false;
                if (op == 0x55) selection |= switches.contains(u16(p + 2));
                if (op == 0x1a || op == 0x1b) {
                    int index = op == 0x1a ? u16(p + 2) : u32(p + 2);
                    factory |= index == factoryTag;
                    video |= index == viewTag;
                }
                if (op == 0x22) {
                    Integer definition = classes.get(u16(p + 2));
                    if (definition != null) {
                        int superclass = u32(definition + 8);
                        if (superclass >= 0) {
                            String name = type(superclass);
                            surface |= name.equals(SURFACE_VIEW);
                            texture |= name.equals(TEXTURE_VIEW);
                        }
                    }
                }
                i += length;
            }
            return surface && texture && selection && factory && video;
        }

        private int findString(String expected) {
            byte[] target = expected.getBytes(StandardCharsets.US_ASCII);
            for (int i = 0; i < u32(56); i++) {
                int offset = u32(u32(60) + i * 4);
                if (bytes[offset] != target.length) continue;
                int j = 0;
                while (j < target.length && bytes[offset + j + 1] == target[j]) j++;
                if (j == target.length && bytes[offset + j + 1] == 0) return i;
            }
            return -1;
        }

        private String string(int index) {
            return decodedStrings.computeIfAbsent(index, key -> {
                int[] cursor = { u32(u32(60) + key * 4) };
                leb(cursor);
                int start = cursor[0];
                int end = start;
                while (bytes[end] != 0) end++;
                return new String(bytes, start, end - start, StandardCharsets.UTF_8);
            });
        }

        private String type(int index) { return string(u32(u32(68) + index * 4)); }
        private int u16(int index) { return Short.toUnsignedInt(buffer.getShort(index)); }
        private int u32(int index) { return buffer.getInt(index); }

        private int leb(int[] cursor) {
            int value = 0;
            for (int i = 0; i < 5; i++) {
                int part = Byte.toUnsignedInt(bytes[cursor[0]++]);
                value |= (part & 127) << (7 * i);
                if ((part & 128) == 0) return value;
            }
            throw new IllegalArgumentException("Invalid DEX integer");
        }

        private static int instructionWidth(int op) {
            if (op == 0x18) return 5;
            if (op == 0xfa || op == 0xfb) return 4;
            if (op == 0x03 || op == 0x06 || op == 0x09 || op == 0x14 || op == 0x17 ||
                    op == 0x1b || op == 0x24 || op == 0x25 || op == 0x26 || op == 0x2a ||
                    op == 0x2b || op == 0x2c || op >= 0x6e && op <= 0x72 ||
                    op >= 0x74 && op <= 0x78 || op == 0xfc || op == 0xfd) return 3;
            if (op == 0x02 || op == 0x05 || op == 0x08 || op == 0x13 || op == 0x15 ||
                    op == 0x16 || op == 0x19 || op == 0x1a || op == 0x1c || op == 0x1f ||
                    op == 0x20 || op == 0x22 || op == 0x23 || op == 0x29 ||
                    op >= 0x2d && op <= 0x3d || op >= 0x44 && op <= 0x6d ||
                    op >= 0x90 && op <= 0xaf || op >= 0xd0 && op <= 0xe2 || op == 0xfe ||
                    op == 0xff) return 2;
            return 1;
        }
    }
}
