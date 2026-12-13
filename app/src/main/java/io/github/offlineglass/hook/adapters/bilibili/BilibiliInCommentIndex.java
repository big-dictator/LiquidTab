package io.github.offlineglass.hook.adapters.bilibili;



import io.github.offlineglass.hook.adapters.bilibili.BilibiliCommentIndex.Dex;
import io.github.offlineglass.hook.adapters.bilibili.BilibiliCommentIndex.Ref;
import java.io.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.zip.*;

/** Resolves the international comment and Compose contracts from the installed APK. */
public final class BilibiliInCommentIndex {
    private static final String KEY = "Lkntr/common/comment/common/theme/CommentColorKey;";
    private static final String COMPOSER = "Landroidx/compose/runtime/Composer;";
    private static final String COMPOSE_HOST = "Landroidx/compose/ui/platform/ComposeView;";
    private static final String WRAPPED_COMPOSITION = "Landroidx/compose/ui/platform/WrappedComposition;";
    private static final String VIEW = "Landroidx/compose/ui/platform/AndroidComposeView;";
    private static final String SCOPE = "Landroidx/compose/ui/graphics/drawscope/DrawScope;";
    private static final String LAZY_STATE = "Landroidx/compose/foundation/lazy/LazyListState;";
    private static final String STATE = "Landroidx/compose/runtime/MutableState;";
    private static final String NODE = "Landroidx/compose/ui/node/LayoutNode;";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String LIST = "Ljava/util/List;";
    private static final String F0 = "Lkotlin/jvm/functions/Function0;";
    private static final String F1 = "Lkotlin/jvm/functions/Function1;";
    private static final String F2 = "Lkotlin/jvm/functions/Function2;";
    private static final Set<String> INPUT_KEYS = Set.of("SECTION_BACKGROUND", "CARD_DIVIDER", "INPUT_BAR_BACKGROUND", "SORT");
    private static final List<String> ROLES = List.of("input", "color", "background", "size", "minHeight",
        "rowPadding", "list", "lazyColumn", "bottomPadding", "consume", "localView", "emptyModifier",
        "then", "combined", "sizeElement", "wrapHeight", "drawElement", "positionElement", "drawContent",
        "drawContext", "drawSize", "getCanvas", "setCanvas", "nativeCanvas", "toRoot", "coordinatesSize",
        "newState", "policy");

    private static String fingerprint(File source) {
        return "5:" + source.getAbsolutePath() + ":" + source.length() + ":" + source.lastModified();
    }

    public static Properties cached(String apk, String cachePath) {
        File cache = new File(cachePath);
        if (cache.isFile()) try (InputStream in = new FileInputStream(cache)) {
            Properties cached = new Properties();
            cached.load(in);
            if (fingerprint(new File(apk)).equals(cached.getProperty("fingerprint")) &&
                ROLES.stream().allMatch(cached::containsKey)) return cached;
        } catch (IOException | IllegalArgumentException ignored) { }
        return null;
    }

    public static Properties resolve(String apk, String cachePath) throws IOException {
        Properties cached = cached(apk, cachePath);
        if (cached != null) return cached;
        File source = new File(apk);
        File cache = new File(cachePath);
        Properties roles = new Properties();
        try (Index index = new Index(source)) {
            bindComments(index, roles);
            bindCompose(index, roles);
            try {
                bindViewport(index, roles);
            } catch (IOException failure) {
                roles.setProperty("viewportFailure", failure.getMessage());
            }
            try {
                bindRecomposition(index, roles);
            } catch (IOException failure) {
                roles.setProperty("recompositionFailure", failure.getMessage());
            }
        }
        roles.setProperty("fingerprint", fingerprint(source));
        File parent = cache.getParentFile();
        if (parent != null && (parent.isDirectory() || parent.mkdirs())) {
            File temp = File.createTempFile("liquidtab-in-comments-", ".tmp", parent);
            try {
                try (OutputStream out = new FileOutputStream(temp)) {
                    roles.store(out, "International comment contracts for the installed APK");
                }
                if (!temp.renameTo(cache)) temp.delete();
            } catch (IOException ignored) {
                temp.delete();
            }
        }
        return roles;
    }

    private static void bindComments(Index index, Properties out) throws IOException {
        var input = index.find(KEY, r -> r.result().equals("V") && r.args().size() == 10 &&
            r.args().get(0).equals("Ljava/lang/String;") && r.args().subList(2, 4).equals(List.of("Z", F1)) &&
            r.args().subList(5, 7).equals(List.of(F0, "Z")) && r.args().subList(8, 10).equals(List.of(COMPOSER, "I")))
            .stream().filter(body -> body.keys.containsAll(INPUT_KEYS)).toList();
        Code entry = one("input", input);
        record(out, "input", entry.ref);
        String modifier = entry.ref.args().get(4);
        Ref colors = method(out, "color", entry.calls, r -> signature(r, "J", KEY));
        method(out, "background", entry.calls, r -> r.result().equals(modifier) && r.args().size() == 3 &&
            r.args().subList(0, 2).equals(List.of(modifier, "J")));
        Ref minimum = method(out, "minHeight", entry.calls, r -> signature(r, modifier, "F", "F", "I", modifier));
        method(out, "rowPadding", entry.calls, r -> signature(r, modifier, modifier, "F", "F", "F", "F", "I"));
        Ref then = method(out, "then", entry.calls, r -> r.owner().equals(modifier) && signature(r, modifier, modifier));

        var sizeCalls = entry.calls.stream().filter(r -> r.owner().equals(minimum.owner()) &&
            signature(r, modifier, modifier, "F")).toList();
        var sizeHelpers = new ArrayList<Ref>();
        var elements = new LinkedHashSet<Ref>();
        for (Ref candidate : sizeCalls) {
            var code = index.body(candidate);
            var constructors = code.calls.stream().filter(r -> r.name().equals("<init>") &&
                signature(r, "V", "F", "F", "F", "F", "Z")).toList();
            if (constructors.size() != 1 || !code.calls.contains(then)) continue;
            sizeHelpers.add(candidate);
            elements.add(constructors.get(0));
        }
        record(out, "size", one("fixed comment button size", sizeHelpers));
        record(out, "sizeElement", one("size element", elements));

        List<Code> listRoots = index.find(KEY, r -> r.result().equals("V") &&
            r.args().containsAll(Set.of(COMPOSER, LAZY_STATE, LIST))).stream()
            .filter(code -> code.calls.contains(colors)).toList();
        Set<Ref> renderers = new LinkedHashSet<>();
        Set<Ref> lazyColumns = new LinkedHashSet<>();
        Set<Ref> bottom = new LinkedHashSet<>();
        for (Code root : listRoots) {
            for (Ref factory : root.calls) {
                if (!factory.name().equals("<init>") ||
                    !factory.args().containsAll(Set.of(LIST, LAZY_STATE, colors.owner()))) continue;
                for (Code renderer : index.owner(factory.owner()).methods) {
                    if (!renderer.ref.name().equals("invoke")) continue;
                    for (Ref lazy : renderer.calls) {
                        int composer = lazy.args().indexOf(COMPOSER);
                        if (!lazy.result().equals("V") || composer < 7 || lazy.args().size() != composer + 3 ||
                            !lazy.args().subList(0, 2).equals(List.of(modifier, LAZY_STATE)) ||
                            !lazy.args().subList(composer - 1, composer + 3).equals(List.of(F1, COMPOSER, "I", "I"))) continue;
                        String padding = lazy.args().get(2);
                        if (!factory.args().contains(padding)) continue;
                        renderers.add(renderer.ref);
                        lazyColumns.add(lazy);
                        root.calls.stream().filter(r -> r.owner().equals(padding) && signature(r, "F")).forEach(bottom::add);
                    }
                }
            }
        }
        record(out, "list", one("comment list renderer", renderers));
        record(out, "lazyColumn", one("comment LazyColumn", lazyColumns));
        record(out, "bottomPadding", one("comment content bottom padding", bottom));
    }

    private static void bindViewport(Index index, Properties out) throws IOException {
        String view = "Landroid/view/View;";
        String frame = "Landroid/widget/FrameLayout;";
        String fragment = "Lcom/bilibili/ship/theseus/united/page/comment/TheseusCommentFragment;";
        Code create = one("comment fragment view factory", index.owner(fragment).methods.stream()
            .filter(c -> c.ref.name().equals("onCreateView") &&
                signature(c.ref, view, "Landroid/view/LayoutInflater;", "Landroid/view/ViewGroup;", "Landroid/os/Bundle;"))
            .toList());

        // The same viewport is installed by the native comments and replies routes.
        // Join its factory's content setter to the actual native measurement pass.
        Map<Ref, Ref> layouts = new LinkedHashMap<>();
        Map<Ref, Ref> viewportReaders = new LinkedHashMap<>();
        for (Ref setter : create.calls) {
            if (!signature(setter, "V", view) || !index.ancestors(setter.owner()).contains(frame)) continue;
            Type host = index.owner(setter.owner());
            if (host.methods.stream().noneMatch(c -> c.commentViewportAnchor)) continue;
            for (Code layout : host.methods) {
                if (!layout.ref.name().equals("onLayout") || !signature(layout.ref, "V", "Z", "I", "I", "I", "I")) continue;
                for (Ref compute : layout.calls) {
                    if (!compute.owner().equals(setter.owner()) || !signature(compute, "V")) continue;
                    Code geometry = index.body(compute);
                    boolean readsRoot = geometry.calls.stream().anyMatch(r -> r.name().equals("getRootView") && signature(r, view));
                    boolean readsScreen = geometry.calls.stream().anyMatch(r -> r.name().equals("getLocationOnScreen") && signature(r, "V", "[I"));
                    if (!readsRoot || !readsScreen) continue;
                    var readers = geometry.calls.stream().filter(reader -> reader.args().equals(List.of(view)) &&
                        reader.result().startsWith("L") && index.owner(reader.owner()).methods.stream().anyMatch(c ->
                        c.ref.equals(reader) && c.calls.stream().anyMatch(BilibiliInCommentIndex::readsRootInsets))).toList();
                    boolean readsDirectly = geometry.calls.stream().anyMatch(BilibiliInCommentIndex::readsRootInsets);
                    if (!readsDirectly && readers.size() != 1) continue;
                    Ref previous = layouts.putIfAbsent(layout.ref, compute);
                    if (previous != null && !previous.equals(compute)) throw new IOException("Ambiguous native comment viewport measurement");
                    if (readers.size() == 1) viewportReaders.put(layout.ref, readers.get(0));
                }
            }
        }
        Ref layout = one("native comment viewport layout", layouts.keySet());
        record(out, "viewportLayout", layout);
        record(out, "viewportMeasure", layouts.get(layout));
        Ref reader = viewportReaders.get(layout);
        if (reader != null) record(out, "viewportInsetsReader", reader);
    }

    private static boolean readsRootInsets(Ref ref) {
        return ref.name().equals("getRootWindowInsets") && signature(ref, "Landroid/view/WindowInsets;");
    }

    private static void bindRecomposition(Index index, Properties out) throws IOException {
        Type host = index.owner(index.owner(COMPOSE_HOST).parent);
        Field wrapper = one("Compose view composition holder", host.fields.stream()
            .filter(f -> !f.isStatic && f.type.equals(WRAPPED_COMPOSITION)).toList());
        Type wrapped = index.owner(WRAPPED_COMPOSITION);
        Code dispose = one("wrapped composition lifecycle", wrapped.methods.stream()
            .filter(c -> c.ref.name().equals("dispose") && signature(c.ref, "V")).toList());
        Field composition = one("native composition delegate", dispose.fields.stream()
            .filter(f -> !f.isStatic && f.owner.equals(WRAPPED_COMPOSITION) && dispose.calls.stream().anyMatch(r ->
                r.owner().equals(f.type) && r.name().equals("dispose") && signature(r, "V"))).toList());
        Ref invalidate = one("recompose all existing scopes", index.owner(composition.type).methods.stream()
            .filter(c -> signature(c.ref, "V") && c.calls.stream().anyMatch(r -> r.name().equals("invalidate") &&
                signature(r, "V") && c.casts.contains(r.owner()))).map(c -> c.ref).toList());
        field(out, "wrappedComposition", List.of(wrapper));
        field(out, "composition", List.of(composition));
        record(out, "invalidateComposition", invalidate);
    }

    private static void bindCompose(Index index, Properties out) throws IOException {
        Ref entry = Ref.decode(out.getProperty("input"));
        Ref then = Ref.decode(out.getProperty("then"));
        String modifier = then.owner();
        method(out, "combined", index.body(then).calls, r -> r.name().equals("<init>") && signature(r, "V", modifier, modifier));
        Ref minimum = Ref.decode(out.getProperty("minHeight"));
        var wrapCandidates = new ArrayList<Ref>();
        for (Code code : index.owner(minimum.owner()).methods) {
            List<String> args = code.ref.args();
            if (!code.ref.result().equals(modifier) || args.size() != 3 || !args.get(0).equals(modifier) ||
                !args.get(2).equals("Z") || !code.calls.contains(then) ||
                code.fields.stream().noneMatch(f -> f.name.equals("Vertical") &&
                    f.owner.equals("Landroidx/compose/foundation/layout/Direction;"))) continue;
            if (index.owner(args.get(1)).methods.stream().anyMatch(m -> signature(m.ref, "I", "I", "I"))) wrapCandidates.add(code.ref);
        }
        record(out, "wrapHeight", one("vertical wrap-content", wrapCandidates));
        field(out, "emptyModifier", index.body(then).fields.stream()
            .filter(f -> f.isStatic && f.owner.equals(f.type) && f.type.startsWith(modifier.substring(0, modifier.length() - 1) + "$")).toList());

        var provider = one("Android CompositionLocal provider", index.find(VIEW,
            r -> r.result().equals("V") && r.args().size() == 4 && r.args().get(0).equals(VIEW) &&
                r.args().subList(2, 4).equals(List.of(COMPOSER, "I")) &&
                (r.args().get(1).equals(F2) || r.args().get(1).equals("Landroidx/compose/runtime/internal/ComposableLambdaImpl;")))
            .stream().filter(c -> !c.viewLocals.isEmpty()).toList());
        Field local = field(out, "localView", provider.viewLocals);
        var localTypes = index.ancestors(local.type);
        method(out, "consume", index.body(entry).calls, r -> r.result().equals(OBJECT) && r.args().size() == 1 &&
            localTypes.contains(r.args().get(0)) && r.owner().startsWith("Landroidx/compose/runtime/"));

        Code drawContent = one("drawContent", index.find(SCOPE, r -> signature(r, "V"))
            .stream().filter(c -> c.drawContentAnchor).toList());
        String scope = drawContent.ref.owner();
        record(out, "drawContent", drawContent.ref);
        Ref getCanvas = one("draw context canvas read", drawContent.calls.stream().filter(r -> r.args().isEmpty() &&
            r.result().startsWith("L") && !r.owner().equals(scope) &&
            index.hasKnownType(r.owner()) && index.owner(r.owner()).methods.stream().anyMatch(c -> signature(c.ref, "V", r.result())) &&
            index.owner(r.result()).canvasWrapper != null).toList());
        record(out, "getCanvas", getCanvas);
        method(out, "setCanvas", index.owner(getCanvas.owner()).refs(), r -> signature(r, "V", getCanvas.result()));
        method(out, "drawSize", index.owner(getCanvas.owner()).refs(), r -> signature(r, "J"));
        method(out, "drawContext", index.owner(scope).refs(), r -> signature(r, getCanvas.owner()));
        field(out, "nativeCanvas", List.of(index.owner(getCanvas.result()).canvasWrapper));

        // BackwardsCompatNode dispatches legacy modifier elements through separate
        // draw and global-position contracts. Those call edges survive R8 renaming.
        Code draw = one("legacy draw dispatch", index.find(scope, r -> signature(r, "V", scope)).stream()
            .filter(c -> c.fields.stream().anyMatch(f -> f.type.startsWith(modifier.substring(0, modifier.length() - 1) + "$")) &&
                c.calls.stream().anyMatch(r -> signature(r, "V", scope) && c.casts.contains(r.owner()) &&
                    index.ancestors(r.owner()).contains(modifier))).toList());
        Ref drawElement = method(out, "drawElement", draw.calls, r -> signature(r, "V", scope) &&
            draw.casts.contains(r.owner()) && index.ancestors(r.owner()).contains(modifier));
        String element = one("legacy element interface", index.owner(drawElement.owner()).interfaces);
        var positionCalls = new LinkedHashSet<Ref>();
        Type legacy = index.owner(draw.ref.owner());
        for (Code callback : legacy.methods) {
            if (callback.ref.args().size() != 1 || !callback.ref.result().equals("V") || !callback.writes.isEmpty() ||
                !callback.fields.stream().anyMatch(f -> f.type.equals(element))) continue;
            for (Ref call : callback.calls) {
                if (!call.result().equals("V") || !call.args().equals(callback.ref.args()) ||
                    !callback.casts.contains(call.owner()) || !index.owner(call.owner()).interfaces.contains(element)) continue;
                Type argument = index.owner(call.args().get(0));
                if (argument.refs().stream().anyMatch(r -> signature(r, "J", "J"))) positionCalls.add(call);
            }
        }
        Ref position = one("legacy global-position dispatch", positionCalls);
        record(out, "positionElement", position);
        String coordinates = position.args().get(0);
        var implementations = index.find(coordinates, r -> signature(r, "J", "J") &&
            index.owner(r.owner()).interfaces.contains(coordinates) && index.owner(r.owner()).fields.stream().anyMatch(f -> f.type.equals(NODE)));
        Set<Ref> roots = new LinkedHashSet<>();
        for (Code body : implementations) {
            if (body.calls.stream().anyMatch(r -> r.name().equals("getRectManager") && r.args().isEmpty())) {
                index.owner(coordinates).refs().stream().filter(r -> r.name().equals(body.ref.name()) && signature(r, "J", "J"))
                    .forEach(roots::add);
            }
        }
        record(out, "toRoot", one("layout coordinates local-to-root", roots));
        method(out, "coordinatesSize", index.owner(coordinates).refs(), r -> signature(r, "J"));

        Code policy = one("structural snapshot policy", index.find(null, r -> r.name().equals("toString") &&
            signature(r, "Ljava/lang/String;")).stream().filter(c -> c.structuralPolicyAnchor).toList());
        field(out, "policy", index.owner(policy.ref.owner()).fields.stream().filter(f -> f.isStatic &&
            f.type.equals(policy.ref.owner())).toList());
        String policyInterface = one("snapshot policy interface", index.owner(policy.ref.owner()).interfaces);
        Ref state = one("snapshot state constructor", index.find(STATE, r -> r.name().equals("<init>") &&
            signature(r, "V", OBJECT, policyInterface) && index.ancestors(r.owner()).contains(STATE))
            .stream().map(c -> c.ref).toList());
        record(out, "newState", state);
    }

    private static boolean signature(Ref r, String result, String... args) {
        return r.result().equals(result) && r.args().equals(List.of(args));
    }

    private static void record(Properties out, String role, Ref ref) { out.setProperty(role, ref.encoded()); }
    private static Ref method(Properties out, String role, Collection<Ref> refs, Predicate<Ref> match) throws IOException {
        Ref ref = one(role, refs.stream().filter(match).toList());
        record(out, role, ref);
        return ref;
    }
    private static Field field(Properties out, String role, Collection<Field> fields) throws IOException {
        Field field = one(role, fields);
        out.setProperty(role, field.owner + "|" + field.name + "|" + field.type);
        return field;
    }
    private static <T> T one(String role, Collection<T> items) throws IOException {
        Set<T> distinct = new LinkedHashSet<>(items);
        if (distinct.size() != 1) throw new IOException("International comment " + role + " candidates=" + distinct.size());
        return distinct.iterator().next();
    }

    private record Field(String owner, String name, String type, boolean isStatic) {}

    private static final class Code {
        final Ref ref;
        final Set<Ref> calls = new LinkedHashSet<>();
        final Set<Field> fields = new LinkedHashSet<>(), writes = new LinkedHashSet<>(), viewLocals = new LinkedHashSet<>();
        final Set<String> keys = new HashSet<>(), casts = new HashSet<>();
        boolean drawContentAnchor, structuralPolicyAnchor, commentViewportAnchor;

        Code(Ref ref, Dex dex, int offset) throws IOException {
            this.ref = ref;
            if (offset == 0) return;
            Object[] values = ref.args().contains(VIEW) ? new Object[dex.u2(offset)] : null;
            final Object view = new Object();
            Object pending = null;
            int count = dex.u4(offset + 12), start = offset + 16;
            for (int pos = 0; pos < count;) {
                int word = dex.u2(start + pos * 2), op = word & 255, arg = word >>> 8;
                int next = start + (pos + 1) * 2, width = Dex.width(op);
                if (op == 0 && word != 0) {
                    if (word == 0x100) width = 4 + dex.u2(next) * 2;
                    else if (word == 0x200) width = 2 + dex.u2(next) * 4;
                    else if (word == 0x300) width = 4 + (int) (((long) dex.u2(next) * dex.u4(next + 2) + 1) / 2);
                    else throw new IOException("DEX instruction payload");
                }
                if (width < 1 || pos + width > count) throw new IOException("DEX instruction width");
                if (op == 0x1a || op == 0x1b) {
                    String string = dex.str(op == 0x1a ? dex.u2(next) : dex.u4(next));
                    drawContentAnchor |= string.startsWith("Attempting to drawContent for a `null` node");
                    structuralPolicyAnchor |= string.equals("StructuralEqualityPolicy");
                    commentViewportAnchor |= string.equals("TheseusCommentViewport");
                }
                if (op == 0x1f) casts.add(dex.type(dex.u2(next)));
                if (op >= 0x52 && op <= 0x6d) {
                    int id = dex.fields + dex.u2(next) * 8;
                    Field field = new Field(dex.type(dex.u2(id)), dex.str(dex.u4(id + 4)), dex.type(dex.u2(id + 2)), op >= 0x60);
                    fields.add(field);
                    if (op >= 0x59 && op <= 0x5f || op >= 0x67) writes.add(field);
                    if (op >= 0x60 && op <= 0x66 && field.owner.equals(KEY)) keys.add(field.name);
                    if (values != null && op >= 0x60 && op <= 0x66) values[arg] = op == 0x62 ? field : null;
                }
                if (op >= 0x6e && op <= 0x72 || op >= 0x74 && op <= 0x78) {
                    Ref call = dex.ref(dex.u2(next));
                    calls.add(call);
                    if (values != null) {
                        int registers = dex.u2(next + 2);
                        if ((op < 0x74 ? arg >>> 4 : arg) == 2 && call.args().equals(List.of(OBJECT)) &&
                            call.result().startsWith("L") && op != 0x71 && op != 0x77) {
                            int receiver = op < 0x74 ? registers & 15 : registers;
                            int value = op < 0x74 ? (registers >>> 4) & 15 : registers + 1;
                            if (values[receiver] instanceof Field f && values[value] == view && f.type.equals(call.owner())) viewLocals.add(f);
                        }
                        pending = call.owner().equals(VIEW) && call.name().equals("getView") &&
                            signature(call, "Landroid/view/View;") ? view : null;
                    }
                }
                if (values != null) {
                    if (op == 0x0c) values[arg] = pending;
                    else if (op == 0x07) values[arg & 15] = values[arg >>> 4];
                    else if (op == 0x08) values[arg] = values[dex.u2(next)];
                    else if (op == 0x09) values[dex.u2(next)] = values[dex.u2(next + 2)];
                    else if (op == 0x0a || op == 0x0b || op == 0x1a || op == 0x1b || op == 0x22) values[arg] = null;
                }
                pos += width;
            }
        }
    }

    private static final class Type {
        final String parent;
        final List<String> interfaces;
        final List<Field> fields;
        final List<Code> methods;
        Field canvasWrapper;

        Type(String parent, List<String> interfaces, List<Field> fields, List<Code> methods) {
            this.parent = parent;
            this.interfaces = interfaces;
            this.fields = fields;
            this.methods = methods;
        }
        List<Ref> refs() { return methods.stream().map(c -> c.ref).toList(); }
    }

    private static final class Index implements AutoCloseable {
        private record Site(ZipEntry entry, int definition) {}
        private final ZipFile zip;
        private final Map<String, Site> sites = new HashMap<>();
        private final Map<String, Type> types = new HashMap<>();
        private final Map<ZipEntry, Set<String>> references = new LinkedHashMap<>();
        private final Map<String, Field> wrappers = new HashMap<>();
        private final Set<String> ambiguousWrappers = new HashSet<>();
        private ZipEntry current;
        private Dex dex;

        Index(File apk) throws IOException {
            zip = new ZipFile(apk);
            try {
                for (ZipEntry entry : Collections.list(zip.entries())) {
                    if (!entry.getName().matches("classes[0-9]*\\.dex")) continue;
                    if (entry.getSize() < 112 || entry.getSize() > 64L * 1024 * 1024) throw new IOException("DEX size");
                    Dex file = load(entry);
                    Set<String> refs = new HashSet<>();
                    for (int i = 0; i < file.u4(64); i++) refs.add(file.type(i));
                    references.put(entry, refs);
                    for (int i = 0; i < file.u4(96); i++) {
                        int def = file.u4(100) + i * 32;
                        String name = file.type(file.u4(def));
                        if (sites.putIfAbsent(name, new Site(entry, def)) != null) throw new IOException("Duplicate DEX type");
                        Type metadata = read(file, def, null);
                        if (metadata.fields.stream().anyMatch(f -> f.type.equals("Landroid/graphics/Canvas;")) &&
                            !metadata.interfaces.isEmpty()) {
                            Type candidate = read(file, def, r -> true);
                            for (String contract : candidate.interfaces) {
                                if (candidate.methods.stream().noneMatch(c -> c.calls.stream().anyMatch(r ->
                                    r.owner().equals("Landroid/graphics/Canvas;") && r.name().equals("drawPath")))) continue;
                                var fields = candidate.fields.stream().filter(f -> !f.isStatic && f.type.equals("Landroid/graphics/Canvas;")).toList();
                                if (fields.size() == 1 && wrappers.putIfAbsent(contract, fields.get(0)) != null) ambiguousWrappers.add(contract);
                            }
                        }
                    }
                }
            } catch (Throwable error) {
                zip.close();
                throw error;
            }
        }

        Dex load(ZipEntry entry) throws IOException {
            if (current != entry) {
                try (InputStream in = zip.getInputStream(entry)) { dex = new Dex(in.readAllBytes()); }
                current = entry;
            }
            return dex;
        }
        boolean hasKnownType(String name) { return sites.containsKey(name); }
        Type owner(String name) {
            Type existing = types.get(name);
            if (existing != null) return existing;
            Site site = sites.get(name);
            if (site == null) return new Type(null, List.of(), List.of(), List.of());
            try {
                Type resolved = read(load(site.entry), site.definition, r -> true);
                resolved.canvasWrapper = ambiguousWrappers.contains(name) ? null : wrappers.get(name);
                types.put(name, resolved);
                return resolved;
            } catch (IOException badDex) { throw new UncheckedIOException(badDex); }
        }
        Set<String> ancestors(String name) {
            Set<String> result = new HashSet<>();
            ArrayDeque<String> queue = new ArrayDeque<>();
            queue.add(name);
            while (!queue.isEmpty()) {
                String next = queue.removeFirst();
                if (!result.add(next)) continue;
                Type type = owner(next);
                if (type.parent != null && !type.parent.equals(OBJECT)) queue.add(type.parent);
                queue.addAll(type.interfaces);
            }
            return result;
        }
        Code body(Ref ref) throws IOException {
            return one("method definition", owner(ref.owner()).methods.stream().filter(c -> c.ref.equals(ref)).toList());
        }
        List<Code> find(String referencedType, Predicate<Ref> match) throws IOException {
            var found = new ArrayList<Code>();
            for (var entry : references.entrySet()) {
                if (referencedType != null && !entry.getValue().contains(referencedType)) continue;
                Dex file = load(entry.getKey());
                for (int i = 0; i < file.u4(96); i++) {
                    int def = file.u4(100) + i * 32;
                    found.addAll(read(file, def, match).methods);
                }
            }
            return found;
        }

        private static Type read(Dex file, int def, Predicate<Ref> match) throws IOException {
            int parentId = file.b.getInt(def + 8), interfacesOffset = file.u4(def + 12), data = file.u4(def + 24);
            String parent = parentId == -1 ? null : file.type(parentId);
            List<String> interfaces = new ArrayList<>();
            if (interfacesOffset != 0) for (int i = 0; i < file.u4(interfacesOffset); i++) {
                interfaces.add(file.type(file.u2(interfacesOffset + 4 + i * 2)));
            }
            List<Field> fields = new ArrayList<>();
            List<Code> methods = new ArrayList<>();
            if (data == 0) return new Type(parent, interfaces, fields, methods);
            Dex.Cursor c = file.new Cursor(data);
            int statics = c.leb(), instances = c.leb(), direct = c.leb(), virtual = c.leb();
            for (int pass = 0; pass < 2; pass++) {
                int id = 0;
                for (int j = 0; j < (pass == 0 ? statics : instances); j++) {
                    id += c.leb();
                    c.leb();
                    int f = file.fields + id * 8;
                    fields.add(new Field(file.type(file.u2(f)), file.str(file.u4(f + 4)), file.type(file.u2(f + 2)), pass == 0));
                }
            }
            for (int count : new int[]{ direct, virtual }) {
                int id = 0;
                for (int j = 0; j < count; j++) {
                    id += c.leb();
                    c.leb();
                    int code = c.leb();
                    if (match == null) continue;
                    Ref ref = file.ref(id);
                    if (match.test(ref)) methods.add(new Code(ref, file, code));
                }
            }
            return new Type(parent, interfaces, fields, methods);
        }

        @Override public void close() throws IOException { zip.close(); }
    }
}
