package io.github.offlineglass.hook.adapters.chatgpt;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;
import java.util.zip.*;

/** Read-only APK contracts rooted in platform/Compose API and drawing semantics.
 * Internal descriptors are discovered outputs only, never search keys. */
public final class ChatGptNativeContract {
    enum Capability {
        GLASS("scope.content","scope.type","scope.canvasScope","scope.parameters","parameters.canvas",
            "parameters.size","parameters.direction","parameters.density","background.draw","background.shape","background.type",
            "node.coordinate","node.attached","node.next","node.delegate","node.type","layout.outer","layout.children",
            "layout.chain","layout.owner","layout.parent","layout.placed","layout.deactivated","chain.head","chain.inner",
            "owner.nodes","semantics.lookup","coordinate.layout","coordinate.relativeMatrix","coordinate.screen",
            "coordinate.size","coordinate.type","coordinate.invalidate","layout.draw","canvas.native","canvas.type",
            "shape.outline","outline.bounds","outline.round","outline.roundValue","outline.generic","outline.path","path.native",
            "rectangle.left","rectangle.top","rectangle.right","rectangle.bottom","round.left","round.top","round.right","round.bottom",
            "round.topLeft","round.topRight","round.bottomRight","round.bottomLeft"),
        NATIVE_SHADOW("shadow.draw","shadow.paint","shadow.painter","shadow.registryNode","shadow.registryDraw",
            "shadow.registry","shadow.entryPainter","shadow.entryActive"),
        EXTERIOR_SHADOW("coordinate.parent","coordinate.layer","layer.graphics","graphics.renderer","renderer.native"),
        SEARCH_GRADIENT("searchGradient.type","searchGradient.draw"),
        SCAFFOLD_GRADIENT("scaffoldGradient.draw","scaffoldGradient.builder","scaffoldGradient.factory"),
        COMPOSER_FADE("fade.tag","fade.brush","fade.gradient"),
        CONTROL_BORDER("border.draw"),
        INSET_FADE("insetFade.builder"),
        TAB_FADE("tabFade.builder"),
        SEMANTICS_CHANGES("owner.semanticsChanged");

        final List<String> roles;
        Capability(String... roles){this.roles=List.of(roles);}
        List<String> missing(Properties properties){
            return roles.stream().filter(role->properties.getProperty(role)==null).toList();
        }
    }

    public record Ref(String owner,String name,String result,List<String> args) {
        public String key(){return owner+"|"+name+"|"+result+"|"+String.join(",",args);}
    }
    public record Field(String owner,String name,String type) { public String key(){return owner+"|"+name+"|"+type;} }
    static final class Body {
        final Ref ref;final int flags;final Set<String> strings=new HashSet<>();
        final Map<String,List<Field>> castReads=new HashMap<>();
        final Map<String,List<Field>> labelled=new HashMap<>();final List<Ref> calls=new ArrayList<>();final List<Field> reads=new ArrayList<>(),writes=new ArrayList<>();
        Body(Ref r,int f){ref=r;flags=f;}
    }
    static final class Type {
        final List<String> interfaces=new ArrayList<>();final String name,parent;final List<Field> fields=new ArrayList<>();final List<Body> methods=new ArrayList<>();
        Type(String n,String p){name=n;parent=p;}
    }
    static class Index {
        final Map<String,Type> types=new LinkedHashMap<>();
        final Map<Ref,Body> methods=new LinkedHashMap<>();
        Type getType(String name) { return types.get(name); }
        boolean hasType(String name) { return types.containsKey(name); }
        Body getBody(Ref ref) { return methods.get(ref); }
        List<Type> withField(String fieldType) {
            return types.values().stream().filter(t -> t.fields.stream().anyMatch(f -> f.type.equals(fieldType))).toList();
        }
        List<Type> subtypes(String parent) {
            return types.values().stream().filter(t -> parent.equals(t.parent)).toList();
        }
    }
    static final String LAYOUT="Landroidx/compose/ui/node/LayoutNode;",VIEW="Landroidx/compose/ui/platform/AndroidComposeView;";
    private final Index index;private final Properties roles=new Properties();
    private ChatGptNativeContract(Index i){index=i;}
    public static Properties inspect(String[] apks)throws IOException {
        List<DexInput> inputs = new ArrayList<>();
        for(String apk:apks)try(ZipFile z=new ZipFile(apk)){
            var entries=z.entries();while(entries.hasMoreElements()){
                var e=entries.nextElement();if(!e.getName().matches("classes[0-9]*\\.dex"))continue;
                if(e.getSize()<112||e.getSize()>64*1024*1024)throw new IOException("DEX size");
                inputs.add(new DexInput(apk, e.getName(), (int)e.getSize()));
            }
        }
        CompactIndex index = new CompactIndex();
        index.scan(inputs);
        ChatGptNativeContract contract = new ChatGptNativeContract(index);
        contract.bind();
        return contract.roles;
    }
    private Type type(String name){Type t=index.getType(name);if(t==null)throw new IllegalStateException("Missing dependency type");return t;}
    private Collection<Body> all(){return index.methods.values();}
    private <T> T unique(String role,Collection<T> values){
        List<T> list=new ArrayList<>(new LinkedHashSet<>(values));roles.setProperty(role+".candidates",Integer.toString(list.size()));
        if(list.size()!=1)return null;T value=list.get(0);
        roles.setProperty(role,value instanceof Ref?((Ref)value).key():value instanceof Field?((Field)value).key():value.toString());return value;
    }
    private Ref method(String role,String owner,Predicate<Body> match){
        return unique(role,type(owner).methods.stream().filter(match).map(b->b.ref).toList());
    }
    private Field field(String role,String owner,Predicate<Field> match){return unique(role,type(owner).fields.stream().filter(match).toList());}
    private void bindChainField(String role,Type chain,Predicate<String> valueType){
        Set<Field> candidates=new LinkedHashSet<>();
        for(Field field:chain.fields)if(valueType.test(field.type))candidates.add(field);
        for(Type owner:List.of(type(LAYOUT),chain)){
            for(Body method:owner.methods)method.castReads.forEach((cast,fields)->{
                if(valueType.test(cast))for(Field field:fields)
                    if(field.owner.equals(chain.name)&&field.type.equals("Ljava/lang/Object;")&&chain.fields.contains(field))candidates.add(field);
            });
        }
        unique(role,candidates);
    }
    private static boolean args(Ref r,String... args){return r.args.equals(List.of(args));}
    private Body body(Ref r){return index.getBody(r);}
    private void bind(){
        try { bindDrawing(); } catch(RuntimeException e) { roles.setProperty("failure",e.toString()); }
    }
    // Kotlin internal accessor names include a build-specific module suffix.
    // Require the actual LayoutNode -> chain -> coordinator -> LayoutNode cycle.
    private static boolean getter(Body b){
        return (b.flags & (8 | 64)) == 0 && args(b.ref) && b.writes.isEmpty();
    }
    private boolean outerGetter(Body b){
        if(!getter(b)||!b.ref.result.startsWith("L")||b.reads.size()!=2||!b.calls.isEmpty())return false;
        Field chain=b.reads.get(0), outer=b.reads.get(1);
        return chain.owner.equals(LAYOUT)&&outer.owner.equals(chain.type)
            && (outer.type.equals(b.ref.result) || (outer.type.equals("Ljava/lang/Object;")
                && b.castReads.getOrDefault(b.ref.result,List.of()).contains(outer)))
            &&index.hasType(b.ref.result)&&type(b.ref.result).fields.stream().filter(f->f.type.equals(LAYOUT)).count()==1;
    }
    // Children are the list view of the vector returned by the layout's own accessor.
    private boolean childrenGetter(Body b){
        if(!getter(b)||!b.ref.result.equals("Ljava/util/List;")||!b.reads.isEmpty()||b.calls.size()!=2)return false;
        Ref vector=b.calls.get(0), list=b.calls.get(1);
        return vector.owner.equals(LAYOUT)&&args(vector)&&args(list)&&vector.result.equals(list.owner)
            &&list.result.equals(b.ref.result)&&type(LAYOUT).fields.stream().anyMatch(f->f.type.equals(vector.result));
    }
    private void bindDrawing(){
        Ref content=unique("scope.content",all().stream().filter(b->args(b.ref)&&b.ref.result.equals("V")&&
            b.strings.stream().anyMatch(s->s.startsWith("Attempting to drawContent for a `null` node"))).map(b->b.ref).toList());
        if(content==null)return;String scope=content.owner;unique("scope.type",List.of(scope));
        Ref direction=method("scope.direction",scope,b->b.ref.name.equals("getLayoutDirection")&&args(b.ref));
        Ref outer=method("layout.outer",LAYOUT,this::outerGetter);
        if(direction==null||outer==null)return;
        String coord=outer.result;unique("coordinate.type",List.of(coord));
        Field chain=unique("layout.chain",body(outer).reads.stream().filter(f->f.owner.equals(LAYOUT)).toList());
        if(chain==null)return;
        Field coordLayout=field("coordinate.layout",coord,f->f.type.equals(LAYOUT));
        Ref detach=unique("node.detach",all().stream().filter(b->b.strings.contains("Cannot detach a node that is not attached")&&args(b.ref)&&b.ref.result.equals("V")).map(b->b.ref).toList());
        if(detach==null)return;String node=detach.owner;unique("node.type",List.of(node));
        Field attached=unique("node.attached",body(detach).writes.stream().filter(f->f.owner.equals(node)&&f.type.equals("Z")).toList());
        field("node.coordinate",node,f->f.type.equals(coord));
        Type chainType=index.getType(chain.type);
        if(chainType==null)return;
        bindChainField("chain.head",chainType,t->t.equals(node));
        bindChainField("chain.inner",chainType,t->index.hasType(t)&&coord.equals(type(t).parent));
        unique("node.next",body(content).reads.stream().filter(f->f.owner.equals(node)&&f.type.equals(node)&&type(node).methods.stream().filter(b->b.ref.name.equals("<init>")).noneMatch(b->b.writes.contains(f))).distinct().toList());
        // Resolve the draw dispatcher through its single concrete Canvas wrapper.
        List<String> wrappers=index.withField("Landroid/graphics/Canvas;").stream().map(t->t.name).toList();
        List<Body> layoutDraws=type(LAYOUT).methods.stream().filter(b->b.ref.result.equals("V")&&b.ref.args.size()==2&&
            b.calls.contains(outer)&&b.calls.stream().anyMatch(c->c.owner.equals(coord)&&c.result.equals("V")&&c.args.equals(b.ref.args))).toList();
        Ref layoutDraw=unique("layout.draw",layoutDraws.stream().map(b->b.ref).toList());
        if(layoutDraw==null)return;
        String canvasApi=layoutDraw.args.get(0);
        String wrapper=unique("canvas.type",wrappers.stream().filter(w->type(w).interfaces.contains(canvasApi)&&
            type(w).methods.stream().anyMatch(b->b.calls.stream().anyMatch(c->c.owner.equals("Landroid/graphics/Canvas;")&&c.name.equals("drawPath")))).toList());
        if(wrapper!=null)field("canvas.native",wrapper,f->f.type.equals("Landroid/graphics/Canvas;"));
        // A Background draws content, caches an outline, and has a Shape field
        // with the packed-size/layout-direction/density -> outline contract.
        List<Body> backgrounds=all().stream().filter(b->b.ref.result.equals("V")&&args(b.ref,scope)&&b.calls.contains(content)&&
            type(b.ref.owner).fields.stream().filter(f->f.type.equals("F")).count()==1&&
            type(b.ref.owner).fields.stream().filter(f->f.type.equals("J")).count()>=2&&
            type(b.ref.owner).fields.stream().anyMatch(f->index.hasType(f.type)&&type(f.type).methods.stream().anyMatch(m->
                m.ref.args.size()==3&&m.ref.args.get(0).equals("J")&&m.ref.args.get(1).equals(direction.result)&&
                index.hasType(m.ref.args.get(2))&&type(m.ref.args.get(2)).methods.stream().anyMatch(d->d.ref.name.equals("getDensity"))))).toList();
        Ref draw=unique("background.draw",backgrounds.stream().map(b->b.ref).toList());
        if(draw==null)return;String background=draw.owner;unique("background.type",List.of(background));
        List<Field> shapes=type(background).fields.stream().filter(f->index.hasType(f.type)&&type(f.type).methods.stream().anyMatch(m->m.ref.args.size()==3&&m.ref.args.get(0).equals("J")&&m.ref.args.get(1).equals(direction.result))).toList();
        Field shape=unique("background.shape",shapes.stream().filter(f->!body(draw).writes.contains(f)).toList());
        if(shape!=null)try { bindComposerFade(node,background,shape.type); }
        catch(RuntimeException e){roles.setProperty("fade.failure",e.toString());}
        if(shape!=null)method("shape.outline",shape.type,b->b.ref.args.size()==3&&b.ref.args.get(0).equals("J")&&b.ref.args.get(1).equals(direction.result));
        Field canvasScope=unique("scope.canvasScope",body(direction).reads.stream().filter(f->f.owner.equals(scope)).toList());
        if(canvasScope!=null){
            Field params=unique("scope.parameters",body(direction).reads.stream().filter(f->f.owner.equals(canvasScope.type)).toList());
            if(params!=null){
                field("parameters.size",params.type,f->f.type.equals("J"));
                field("parameters.direction",params.type,f->f.type.equals(direction.result));
                if(shape!=null){Ref outline=type(shape.type).methods.get(0).ref;if(outline.args.size()==3)field("parameters.density",params.type,f->f.type.equals(outline.args.get(2)));}
                field("parameters.canvas",params.type,f->f.type.equals(canvasApi));
            }
        }
        List<Body> invalidations=type(coord).methods.stream().filter(b->args(b.ref)&&b.ref.result.equals("V")&&b.calls.contains(b.ref)&&
            b.reads.stream().anyMatch(f->f.owner.equals(coord)&&f.type.equals(coord))&&
            b.calls.stream().anyMatch(c->!c.owner.equals(coord)&&c.result.equals("V")&&args(c))).toList();
        Ref invalidation=unique("coordinate.invalidate",invalidations.stream().map(b->b.ref).toList());
        if(invalidation!=null){
            unique("coordinate.parent",body(invalidation).reads.stream().filter(f->f.owner.equals(coord)&&f.type.equals(coord)).toList());
            unique("coordinate.layer",body(invalidation).reads.stream().filter(f->f.owner.equals(coord)&&!f.type.equals(coord)).toList());
        }
        List<Body> packed=type(coord).methods.stream().filter(b->b.ref.result.equals("J")&&args(b.ref,"J")).toList();
        roles.setProperty("coordinate.packedTransforms.candidates",Integer.toString(packed.size()));
        Ref root=unique("coordinate.root",packed.stream().filter(b->b.calls.stream().anyMatch(c->c.owner.equals("Landroidx/compose/ui/node/Owner;")&&c.name.equals("getRectManager"))).map(b->b.ref).toList());
        if(root!=null)unique("coordinate.screen",packed.stream().filter(b->b.calls.contains(root)&&b.reads.stream().anyMatch(f->f.owner.equals(VIEW)&&f.type.equals("[F"))).map(b->b.ref).toList());
        Ref matrix=method("coordinate.relativeMatrix",coord,b->b.ref.result.equals("V")&&b.ref.args.size()==2&&b.ref.args.get(1).equals("[F")&&!b.ref.args.get(0).equals(coord));
        if(matrix!=null){String coordsApi=matrix.args.get(0);method("coordinate.size",coordsApi,b->args(b.ref)&&b.ref.result.equals("J"));}
        field("layout.owner",LAYOUT,f->f.type.equals("Landroidx/compose/ui/node/Owner;"));
        Ref placed=method("layout.placed",LAYOUT,b->args(b.ref)&&b.ref.result.equals("Ljava/lang/Boolean;"));
        method("layout.children",LAYOUT,this::childrenGetter);
        unique("node.delegate",body(content).reads.stream().filter(f->f.type.equals(node)&&!f.owner.equals(node)).toList());
        Ref text=method("layout.description",LAYOUT,b->b.ref.name.equals("toString")&&args(b.ref)&&b.strings.contains(" deactivated: "));
        if(text!=null)unique("layout.deactivated",body(text).labelled.getOrDefault(" deactivated: ",List.of()).stream().filter(f->f.owner.equals(LAYOUT)&&f.type.equals("Z")).toList());
        if(text!=null){
            var virtualFields=body(text).labelled.getOrDefault(" isVirtual: ",List.of());
            Field virtual=unique("layout.virtual",virtualFields.stream().filter(f->f.owner.equals(LAYOUT)&&f.type.equals("Z")).toList());
            if(virtual!=null)method("layout.parent",LAYOUT,b->args(b.ref)&&b.ref.result.equals(LAYOUT)
                &&b.calls.isEmpty()&&b.writes.isEmpty()&&b.reads.contains(virtual)
                &&b.reads.stream().filter(f->f.owner.equals(LAYOUT)&&f.type.equals(LAYOUT)).count()>=2);
        }
        Ref nodes=method("owner.nodes",VIEW,b->b.ref.name.equals("getLayoutNodes")&&args(b.ref)&&(b.flags&64)==0);
        if(nodes!=null){String map=nodes.result;
            while(map!=null){List<Body> gets=type(map).methods.stream().filter(b->args(b.ref,"I")&&b.ref.result.equals("Ljava/lang/Object;")&&b.writes.isEmpty()&&b.calls.stream().allMatch(c->c.owner.startsWith("Ljava/lang/"))&&b.reads.stream().anyMatch(f->f.type.equals("[Ljava/lang/Object;"))&&b.reads.stream().anyMatch(f->f.type.equals("[I"))).toList();
                if(!gets.isEmpty()){unique("semantics.lookup",gets.stream().map(b->b.ref).toList());break;}map=type(map).parent;}
        }
        try {
            bindSemanticsChanges();
        } catch (RuntimeException error) {
            roles.setProperty("semanticsChangesFailure", error.toString());
        }
        Ref outline=shape==null?null:type(shape.type).methods.stream().filter(b->b.ref.args.size()==3&&b.ref.args.get(0).equals("J")&&b.ref.args.get(1).equals(direction.result)).map(b->b.ref).findFirst().orElse(null);
        if(outline!=null){
            // A border draws content first, then outlines the shape and rounds its stroke to pixels.
            unique("border.draw",all().stream().filter(m->args(m.ref,scope)&&m.ref.result.equals("V")
                &&m.calls.contains(content)&&m.calls.indexOf(content)<m.calls.indexOf(outline)
                &&m.calls.stream().anyMatch(r->r.owner.equals("Ljava/lang/Math;")&&r.name.equals("ceil")&&args(r,"D"))
                &&node.equals(type(m.ref.owner).parent)
                &&type(m.ref.owner).methods.stream().anyMatch(ctor->ctor.ref.name.equals("<init>")
                    &&ctor.ref.args.size()==3&&ctor.ref.args.get(0).equals("F")&&ctor.ref.args.get(2).equals(shape.type)))
                .map(m->m.ref).toList());
            Ref bounds=method("outline.bounds",outline.result,b->args(b.ref)&&b.ref.result.startsWith("L"));
            if(bounds!=null){
                Ref ctor=method("rectangle.constructor",bounds.result,b->b.ref.name.equals("<init>")&&args(b.ref,"F","F","F","F"));
                if(ctor!=null){List<Field> fs=body(ctor).writes.stream().filter(f->f.owner.equals(bounds.result)&&f.type.equals("F")).distinct().toList();
                    if(fs.size()==4)for(int j=0;j<4;j++)unique("rectangle."+List.of("left","top","right","bottom").get(j),List.of(fs.get(j)));}
            }
            for(Type t:index.subtypes(outline.result)){
                for(Field value:t.fields){Type g=index.getType(value.type);if(g==null)continue;
                    var ctors=g.methods.stream().filter(b->b.ref.name.equals("<init>")&&args(b.ref,"F","F","F","F","J","J","J","J")).toList();
                    if(ctors.size()==1){unique("outline.round",List.of(t.name));unique("outline.roundValue",List.of(value));
                        List<Field> fs=ctors.get(0).writes.stream().filter(f->f.owner.equals(g.name)).distinct().toList();
                        if(fs.size()==8)for(int j=0;j<8;j++)unique("round."+List.of("left","top","right","bottom","topLeft","topRight","bottomRight","bottomLeft").get(j),List.of(fs.get(j)));
                    }
                    if(t.fields.size()==1&&g.fields.stream().filter(f->f.type.equals("Landroid/graphics/Path;")).count()==1){
                        unique("outline.generic",List.of(t.name));unique("outline.path",List.of(value));field("path.native",g.name,f->f.type.equals("Landroid/graphics/Path;"));
                    }
                }
            }
        }
        try {
            bindSearchGradient(node, scope, content);
        } catch(RuntimeException e) {
            roles.setProperty("searchGradientFailure", e.toString());
        }
        try {
            bindScaffoldGradient(node, scope);
        } catch(RuntimeException e) {
            roles.setProperty("scaffoldGradientFailure", e.toString());
        }
        try {
            if(shape!=null)bindNativeShadow(scope,content,shape);
        } catch(RuntimeException e) {
            roles.setProperty("nativeShadowFailure",e.toString());
        }
        try {
            if(invalidation!=null)bindExteriorShadow(coord,invalidation);
        } catch(RuntimeException e) {
            roles.setProperty("exteriorShadowFailure",e.toString());
        }
    }
    private void bindSemanticsChanges() {
        String owner = "Landroidx/compose/ui/node/Owner;";
        // The view receives the same notification after semantics are
        // recalculated and after a semantics-bearing layout is removed.
        Set<Ref> recomputed = new LinkedHashSet<>();
        Set<Ref> removed = new LinkedHashSet<>();
        for (Body layoutMethod : type(LAYOUT).methods) {
            if (layoutMethod.calls.stream().noneMatch(call -> call.owner.equals(owner)
                && call.name.equals("getSemanticsOwner") && args(call))) continue;
            List<Ref> callbacks = layoutMethod.calls.stream().filter(call ->
                call.owner.equals(VIEW) && call.result.equals("V") && args(call)).toList();
            if (layoutMethod.calls.stream().anyMatch(call -> call.owner.equals(owner)
                && call.name.equals("getSnapshotObserver") && args(call))) recomputed.addAll(callbacks);
            if (layoutMethod.calls.stream().anyMatch(call -> call.owner.equals(owner)
                && call.name.equals("getRectManager") && args(call))) removed.addAll(callbacks);
        }
        recomputed.retainAll(removed);
        unique("owner.semanticsChanged", recomputed.stream().filter(ref -> body(ref) != null).toList());
    }
    private void bindSearchGradient(String node, String scope, Ref content) {
        Ref element = unique("searchGradient.element", all().stream()
            .filter(body -> body.strings.contains("elevatedContentGradient"))
            .flatMap(body -> body.calls.stream())
            .filter(call -> call.name.equals("<init>") && call.args.size() == 4
                && call.args.get(0).startsWith("L") && call.args.subList(1, 4).equals(List.of("I", "J", "Z")))
            .toList());
        if (element == null || !index.hasType(element.owner)) return;
        Ref created = unique("searchGradient.nodeConstructor", type(element.owner).methods.stream()
            .filter(body -> args(body.ref) && body.ref.result.equals(node))
            .flatMap(body -> body.calls.stream())
            .filter(call -> call.name.equals("<init>") && call.args.equals(element.args)
                && index.hasType(call.owner) && node.equals(type(call.owner).parent))
            .toList());
        if (created == null) return;
        Ref drawing = method("searchGradient.draw", created.owner, body ->
            body.ref.result.equals("V") && args(body.ref, scope) && body.calls.contains(content)
                && body.calls.stream().filter(call -> call.owner.equals(created.owner) && args(call))
                    .map(this::body).filter(Objects::nonNull)
                    .anyMatch(helper -> helper.reads.stream().anyMatch(
                        field -> field.owner.equals(created.owner) && field.type.equals("J"))));
        if (drawing != null) unique("searchGradient.type", List.of(created.owner));
    }

    // The inset-aware scaffold builds a gradient brush from height and packed colour.
    // Verify the cache lambda and its draw closure before touching any shared cache node.
    private void bindComposerFade(String node,String background,String shape){
        List<Body> fades=all().stream().filter(m->m.strings.contains("ComposerSurfaceFade")
            &&m.ref.result.equals("V")&&m.calls.stream().anyMatch(c->args(c,"Ljava/util/List;","F","F","I"))).toList();
        if(fades.size()!=1)return;
        Body fade=fades.get(0);
        Ref fill=unique("fade.fill",fade.calls.stream().filter(r->r.args.size()==4&&r.args.get(0).equals(r.result)
            &&r.args.get(2).equals(shape)&&r.args.get(3).equals("I")).toList());
        if(fill==null)return;
        field("fade.brush",background,f->f.type.equals(fill.args.get(1)));
        unique("fade.gradient",fade.calls.stream().filter(r->args(r,"Ljava/util/List;","F","F","I")
            &&index.hasType(r.result)&&fade.calls.indexOf(r)<fade.calls.indexOf(fill)).map(r->r.result).toList());
        Set<Field> tags=new HashSet<>();
        for(Ref r:fade.calls)if(args(r,fill.result,"Ljava/lang/String;")&&r.result.equals(fill.result)&&body(r)!=null)
            for(Ref ctor:body(r).calls)if(ctor.name.equals("<init>")&&args(ctor,"Ljava/lang/String;")&&index.hasType(ctor.owner))
                for(Body create:type(ctor.owner).methods)if(args(create.ref)&&index.hasType(create.ref.result)
                    &&node.equals(type(create.ref.result).parent)&&create.reads.stream().anyMatch(f->f.owner.equals(ctor.owner)&&f.type.equals("Ljava/lang/String;")))
                    for(Field f:create.writes)if(f.owner.equals(create.ref.result)&&f.type.equals("Ljava/lang/String;"))tags.add(f);
        unique("fade.tag",tags);
    }

    private boolean insetBrushBuilder(Ref ctor) {
        if(!ctor.name.equals("<init>") || ctor.args.size()!=4 || !ctor.args.get(0).equals("J")
            || !index.hasType(ctor.owner) || !type(ctor.owner).interfaces.contains("Lkotlin/jvm/functions/Function1;"))return false;
        for(Body lambda:type(ctor.owner).methods){
            if(!args(lambda.ref,"Ljava/lang/Object;") || !lambda.ref.result.equals("Ljava/lang/Object;"))continue;
            for(Ref brush:lambda.calls){
                if(!args(brush,"F","J") || !brush.result.startsWith("L") || body(brush)==null)continue;
                if(body(brush).calls.stream().noneMatch(r->r.result.equals(brush.result)&&r.args.size()==3
                    &&r.args.get(0).startsWith("[L")&&r.args.get(1).equals("F")&&r.args.get(2).equals("I")))continue;
                for(Ref draw:lambda.calls)if(draw.name.equals("<init>")&&draw.args.size()==5
                    &&draw.args.get(3).equals("F")&&draw.args.get(4).equals(brush.result)
                    &&draw.args.get(2).equals(ctor.args.get(2))&&draw.args.get(0).equals(ctor.args.get(3))
                    &&draw.args.get(1).equals(ctor.args.get(3)))return true;
            }
        }
        return false;
    }

    private void bindScaffoldGradient(String node, String scope) {
        String function = "Lkotlin/jvm/functions/Function1;";
        String object = "Ljava/lang/Object;";
        Predicate<Ref> buildsFade = call -> call.args.size() == 8 && call.result.equals(call.args.get(0))
            && call.args.subList(1, 5).equals(List.of("J", function, function, function))
            && call.args.subList(6, 8).equals(List.of("I", "I")) && body(call) != null;
        // The scaffold's dock modifier and MainTabBarHost independently
        // reach the same cached bitmap fade factory.
        Set<Ref> factories = new LinkedHashSet<>();
        for (Body entry : index.methods.values()) {
            if (entry.strings.contains("MainTabBarHost") && entry.strings.contains("main-tab-bar")) {
                entry.calls.stream().filter(buildsFade).forEach(factories::add);
            }
            if (entry.strings.contains("ScaffoldLayout")) {
                entry.calls.stream().filter(r -> r.args.size()==3 && r.result.equals(r.args.get(0))
                    && r.args.get(1).equals("Z") && body(r)!=null
                    && body(r).calls.stream().anyMatch(this::insetBrushBuilder)).forEach(factories::add);
                entry.calls.stream()
                    .filter(call -> call.args.size() == 4 && call.args.get(0).equals("I")
                        && call.result.equals(call.args.get(2)) && call.args.get(3).equals("Z"))
                    .map(this::body).filter(Objects::nonNull)
                    .flatMap(modifier -> modifier.calls.stream().filter(call -> call.result.equals(modifier.ref.result)))
                    .filter(buildsFade).forEach(factories::add);
            }
        }
        Ref factory = unique("scaffoldGradient.composition", factories);
        if (factory == null) return;
        String modifier = factory.result;
        Body composition = body(factory);
        Ref builder = unique("scaffoldGradient.builderConstructor", composition.calls.stream()
            .filter(call -> insetBrushBuilder(call) || call.name.equals("<init>") && call.args.size() == 4
                && call.args.get(0).equals(function) && call.args.subList(2, 4).equals(List.of(function, function))
                && index.hasType(call.owner) && type(call.owner).interfaces.contains(function)
                && type(call.owner).methods.stream().anyMatch(method -> args(method.ref, object)
                    && method.ref.result.equals(object)
                    && method.calls.stream().anyMatch(c -> c.owner.equals("Landroid/graphics/Canvas;") && c.name.equals("drawRect"))
                    && method.calls.stream().anyMatch(c -> c.owner.equals("Landroid/graphics/Bitmap;") && c.name.equals("getHeight"))))
            .toList());
        if (builder == null) return;
        Ref cache = unique("scaffoldGradient.cacheModifier", composition.calls.stream()
            .skip(composition.calls.indexOf(builder)+1L)
            .filter(call -> args(call, modifier, function) && call.result.equals(modifier) && body(call) != null)
            .toList());
        if (cache == null) return;
        Ref element = unique("scaffoldGradient.cacheElement", body(cache).calls.stream()
            .filter(call -> call.name.equals("<init>") && args(call, function) && index.hasType(call.owner))
            .toList());
        if (element == null) return;
        Ref created = unique("scaffoldGradient.cacheNode", type(element.owner).methods.stream()
            .filter(method -> args(method.ref) && method.ref.result.equals(node))
            .flatMap(method -> method.calls.stream())
            .filter(call -> call.name.equals("<init>") && call.args.size() == 2 && call.args.get(1).equals(function)
                && index.hasType(call.owner) && node.equals(type(call.owner).parent))
            .toList());
        if (created == null) return;
        Ref draw = method("scaffoldGradient.draw", created.owner, method ->
            args(method.ref, scope) && method.ref.result.equals("V")
                && method.strings.contains("DrawResult not defined, did you forget to call onDraw?"));
        if (draw != null) {
            unique("scaffoldGradient.builder", List.of(builder.owner));
            // The tab host paints its own brush on a sibling of the conversation dock.
            // Both builders must use the same cache factory and the same gradient recipe.
            Set<Ref> recipes = new HashSet<>();
            for(Body m:type(builder.owner).methods) for(Ref r:m.calls)
                if(args(r,"F","J") && r.result.startsWith("L")) recipes.add(r);
            // A separate inset mask lives on the page, not on the dock. Its
            // callback clips a brush to the gap above the navigation insets.
            Set<String> insetBuilders = new HashSet<>();
            for(Body modifierFactory:type(factory.owner).methods){
                Ref r=modifierFactory.ref;
                if(!r.result.equals(modifier)||r.args.size()!=4||!r.args.get(0).equals("I")
                    ||!r.args.get(2).equals(modifier)||!r.args.get(3).equals("Z")||!modifierFactory.calls.contains(cache))continue;
                for(Ref ctor:modifierFactory.calls){
                    if(!ctor.name.equals("<init>")||ctor.owner.equals(builder.owner)||!ctor.args.equals(builder.args)
                        ||!index.hasType(ctor.owner)||!type(ctor.owner).interfaces.contains(function))continue;
                    for(Body lambda:type(ctor.owner).methods)if(args(lambda.ref,object)&&lambda.ref.result.equals(object)
                        &&lambda.calls.stream().anyMatch(recipes::contains)
                        &&lambda.calls.stream().anyMatch(v->v.name.equals("<init>")&&v.args.size()==5
                            &&v.args.get(0).equals(ctor.args.get(2))&&v.args.get(1).equals("F")
                            &&v.args.get(2).equals(ctor.args.get(3))&&v.args.get(3).equals("I")
                            &&recipes.stream().anyMatch(p->p.result.equals(v.args.get(4)))))insetBuilders.add(ctor.owner);
                }
            }
            unique("insetFade.builder",insetBuilders);
            Set<String> tabs = new HashSet<>();
            for(Body entry:index.methods.values()){
                if(!entry.strings.contains("MainTabBarHost") || !entry.strings.contains("main-tab-bar"))continue;
                for(Ref r:entry.calls){
                    if(!r.result.equals(modifier)||r.args.size()!=3||!r.args.get(0).equals(modifier)
                        ||!r.args.get(1).equals("J")||body(r)==null||!body(r).calls.contains(cache))continue;
                    for(Ref ctor:body(r).calls){
                        if(!ctor.name.equals("<init>")||!ctor.args.contains("J")||!index.hasType(ctor.owner)
                            ||!type(ctor.owner).interfaces.contains(function))continue;
                        for(Body lambda:type(ctor.owner).methods)
                            if(args(lambda.ref,object)&&lambda.ref.result.equals(object)
                                &&lambda.calls.stream().anyMatch(recipes::contains)
                                &&lambda.calls.stream().anyMatch(v->v.name.equals("<init>")&&v.args.size()==2
                                    &&v.args.get(0).equals("F")&&recipes.stream().anyMatch(p->p.result.equals(v.args.get(1)))))
                                tabs.add(ctor.owner);
                    }
                }
            }
            unique("tabFade.builder",tabs);
            unique("scaffoldGradient.factory", body(created).writes.stream()
                .filter(field -> field.owner.equals(created.owner) && field.type.equals(function)).toList());
        }
    }

    private void bindNativeShadow(String scope,Ref content,Field shape){
            List<Body> shadowDraws=all().stream().filter(b->args(b.ref,scope)&&b.ref.result.equals("V")&&b.calls.contains(content)&&
                type(b.ref.owner).fields.stream().anyMatch(f->f.type.equals(shape.type))&&
                type(b.ref.owner).fields.stream().anyMatch(f->f.type.equals("Lkotlin/jvm/functions/Function0;"))&&
                b.calls.stream().anyMatch(c->c.result.equals("V")&&args(c,scope,"F")&&type(b.ref.owner).fields.stream().anyMatch(f->f.type.equals(c.owner)))).toList();
            Ref shadow=unique("shadow.draw",shadowDraws.stream().map(b->b.ref).toList());
            if(shadow!=null){Ref painter=unique("shadow.paint",body(shadow).calls.stream().filter(c->c.result.equals("V")&&args(c,scope,"F")).toList());
                if(painter!=null){field("shadow.painter",shadow.owner,f->f.type.equals(painter.owner));
                    Ref registry=unique("shadow.registryDraw",all().stream().filter(b->args(b.ref,scope)&&b.ref.result.equals("V")&&b.calls.contains(painter)&&
                        b.calls.stream().anyMatch(c->c.owner.equals("Ljava/util/Map$Entry;")&&c.name.equals("getValue"))).map(b->b.ref).toList());
                    if(registry!=null){field("shadow.registryNode",shadow.owner,f->f.type.equals(registry.owner));
                        field("shadow.registry",registry.owner,f->index.hasType(f.type)&&type(f.type).interfaces.contains("Ljava/util/Map;"));
                        Field entry=unique("shadow.entryPainter",body(registry).reads.stream().filter(f->f.type.equals(painter.owner)).toList());
                        if(entry!=null)unique("shadow.entryActive",body(registry).reads.stream().filter(f->f.owner.equals(entry.owner)&&f.type.equals("Z")&&!body(registry).writes.contains(f)).toList());
                    }
                }
            }
    }
    private void bindExteriorShadow(String coord,Ref invalidation){
        Ref alpha=unique("renderer.alphaSetter",all().stream().filter(b->b.ref.result.equals("V")&&args(b.ref,"F")&&
            b.calls.stream().anyMatch(c->c.owner.equals("Landroid/graphics/RenderNode;")&&c.name.equals("setAlpha")&&args(c,"F"))).map(b->b.ref).toList());
        if(alpha!=null){
            field("renderer.native",alpha.owner,f->f.type.equals("Landroid/graphics/RenderNode;"));
            List<String> rendererInterfaces=type(alpha.owner).interfaces;
            Field implementation=unique("graphics.renderer",index.withField("Landroid/graphics/Outline;").stream()
                .flatMap(t->t.fields.stream()).filter(f->rendererInterfaces.contains(f.type)).toList());
            Field owned=body(invalidation).reads.stream().filter(f->f.owner.equals(coord)&&!f.type.equals(coord)).findFirst().orElse(null);
            if(implementation!=null&&owned!=null)unique("layer.graphics",index.withField(VIEW).stream().filter(t->t.interfaces.contains(owned.type))
                .flatMap(t->t.fields.stream()).filter(f->f.type.equals(implementation.owner)).toList());
        }
        // Delegated nodes are found via their parent-side modifier chain role;
        // shadow registry and animation alpha need independent unique contracts.
    }
    private record DexInput(String apk, String entry, int size) {
        Dex read() throws IOException {
            byte[] data = new byte[size];
            try (ZipFile zip = new ZipFile(apk);
                 DataInputStream stream = new DataInputStream(zip.getInputStream(zip.getEntry(entry)))) {
                stream.readFully(data);
            }
            return new Dex(data);
        }
    }

    /** Keep class offsets and only the global candidates used by the resolver. */
    private static final class CompactIndex extends Index {
        private record Location(DexInput input, int definition, String parent) {}
        private static final List<String> ANCHORS = List.of(
            "Cannot detach a node that is not attached", "elevatedContentGradient",
            "MainTabBarHost", "ScaffoldLayout", "ComposerSurfaceFade");
        private static final String CONTENT_PREFIX = "Attempting to drawContent for a `null` node";
        private static final Set<String> FIELD_TYPES = Set.of("Landroid/graphics/Canvas;", "Landroid/graphics/Outline;", VIEW);
        private final Map<String, Location> classes = new LinkedHashMap<>();
        private final Map<String, Set<String>> fieldOwners = new HashMap<>();
        // Large bytecode arrays never accumulate across the entire APK.
        private final Map<DexInput, Dex> buffers = new LinkedHashMap<>(4, .75f, true);

        void scan(List<DexInput> inputs) throws IOException {
            for (DexInput input : inputs) {
                Dex dex = input.read();
                Set<Integer> markers = new HashSet<>();
                for (String anchor : ANCHORS) dex.stringIds(anchor, false, markers);
                dex.stringIds(CONTENT_PREFIX, true, markers);
                Set<Integer> alphaCalls = dex.renderNodeAlphaCalls();
                for (int i = 0; i < dex.u4(96); i++) {
                    int def = dex.u4(100) + i * 32;
                    String name = dex.type(dex.u4(def));
                    String parent = dex.u4(def+8) == -1 ? null : dex.type(dex.u4(def+8));
                    classes.put(name, new Location(input, def, parent));
                    dex.members(def, id -> {
                        String fieldType = dex.type(dex.u2(dex.u4(84) + id * 8 + 2));
                        if (FIELD_TYPES.contains(fieldType))
                            fieldOwners.computeIfAbsent(fieldType, ignored -> new LinkedHashSet<>()).add(name);
                    }, (id, flags, code) -> {
                        if (code != 0 && dex.hasInstructionReference(code, markers, alphaCalls)) {
                            Ref ref = dex.ref(id);
                            methods.put(ref, dex.inspect(ref, flags, code));
                        }
                    });
                }
            }
            List<String> scopes = methods.values().stream()
                .filter(body -> args(body.ref) && body.ref.result.equals("V")
                    && body.strings.stream().anyMatch(s -> s.startsWith(CONTENT_PREFIX)))
                .map(body -> body.ref.owner).distinct().toList();
            if (scopes.size() != 1) return;
            for (DexInput input : inputs) {
                Dex dex = input.read();
                int scope = dex.typeId(scopes.get(0));
                if (scope < 0) continue;
                for (int i = 0; i < dex.u4(96); i++) {
                    dex.members(dex.u4(100) + i * 32, null, (id, flags, code) -> {
                        if (code != 0 && dex.isDrawMethod(id, scope)) {
                            Ref ref = dex.ref(id);
                            if (!methods.containsKey(ref)) methods.put(ref, dex.inspect(ref, flags, code));
                        }
                    });
                }
            }
        }

        @Override boolean hasType(String name) { return classes.containsKey(name); }
        @Override Type getType(String name) {
            Location at = classes.get(name);
            if (at == null) return null;
            return types.computeIfAbsent(name, ignored -> {
                try {
                    Dex dex = buffers.get(at.input);
                    if (dex == null) {
                        if (buffers.size() == 2) {
                            var eldest = buffers.keySet().iterator();
                            eldest.next();
                            eldest.remove();
                        }
                        dex = at.input.read();
                        buffers.put(at.input, dex);
                    }
                    return dex.readClass(at.definition);
                } catch (IOException error) {
                    throw new UncheckedIOException(error);
                }
            });
        }
        @Override Body getBody(Ref ref) {
            Body candidate = methods.get(ref);
            if (candidate != null) return candidate;
            Type owner = getType(ref.owner);
            return owner == null ? null : owner.methods.stream().filter(b -> b.ref.equals(ref)).findFirst().orElse(null);
        }
        @Override List<Type> withField(String fieldType) {
            return fieldOwners.getOrDefault(fieldType, Set.of()).stream().map(this::getType).toList();
        }
        @Override List<Type> subtypes(String parent) {
            return classes.entrySet().stream().filter(entry -> parent.equals(entry.getValue().parent))
                .map(entry -> getType(entry.getKey())).toList();
        }
    }

    static final class Dex {
        final byte[] b; final Map<Integer,String> text=new HashMap<>();
        Dex(byte[] b)throws IOException{this.b=b;if(b.length<112||b[0]!='d'||b[1]!='e'||b[2]!='x'||u4(32)!=b.length)throw new IOException("DEX header");}
        int u2(int p){if(p<0||p+2>b.length)throw new IllegalArgumentException("DEX bounds");return(b[p]&255)|((b[p+1]&255)<<8);}
        int u4(int p){return u2(p)|(u2(p+2)<<16);}
        int leb(int[] p){int v=0;for(int i=0;i<5;i++){int q=b[p[0]++]&255;v|=(q&127)<<(7*i);if((q&128)==0)return v;}throw new IllegalArgumentException("ULEB");}
        String str(int id){return text.computeIfAbsent(id,k->{int[] p={u4(u4(60)+k*4)};leb(p);int end=p[0];while(b[end]!=0)end++;return new String(b,p[0],end-p[0],StandardCharsets.UTF_8);});}
        String type(int id){return str(u4(u4(68)+id*4));}
        Ref ref(int id){int m=u4(92)+id*8,proto=u4(76)+u2(m+2)*12,params=u4(proto+8);List<String>a=new ArrayList<>();if(params!=0)for(int i=0;i<u4(params);i++)a.add(type(u2(params+4+i*2)));return new Ref(type(u2(m)),str(u4(m+4)),type(u4(proto+4)),List.copyOf(a));}
        Field field(int id){int p=u4(84)+id*8;return new Field(type(u2(p)),str(u4(p+4)),type(u2(p+2)));}
        private interface MethodVisitor { void visit(int id, int flags, int code) throws IOException; }
        void members(int def, java.util.function.IntConsumer fields, MethodVisitor methods) throws IOException {
            int data = u4(def+24);
            if (data == 0) return;
            int[] p = {data};
            int staticFields = leb(p), instanceFields = leb(p), direct = leb(p), virtual = leb(p);
            for (int count : new int[]{staticFields, instanceFields}) {
                int id = 0;
                for (int n = 0; n < count; n++) {
                    id += leb(p);
                    int flags = leb(p);
                    if (fields != null && (flags & 8) == 0) fields.accept(id);
                }
            }
            for (int count : new int[]{direct, virtual}) {
                int id = 0;
                for (int n = 0; n < count; n++) {
                    id += leb(p);
                    methods.visit(id, leb(p), leb(p));
                }
            }
        }
        Type readClass(int def) throws IOException {
            Type t = new Type(type(u4(def)), u4(def+8) == -1 ? null : type(u4(def+8)));
            int interfaces = u4(def+12);
            if (interfaces != 0) for (int j = 0; j < u4(interfaces); j++) t.interfaces.add(type(u2(interfaces+4+j*2)));
            members(def, id -> t.fields.add(field(id)), (id, flags, code) -> {
                Ref ref = ref(id);
                t.methods.add(code == 0 ? new Body(ref, flags) : inspect(ref, flags, code));
            });
            return t;
        }
        void scan(Index out) throws IOException {
            for (int i = 0; i < u4(96); i++) {
                Type t = readClass(u4(100) + i * 32);
                out.types.put(t.name, t);
                t.methods.forEach(body -> out.methods.put(body.ref, body));
            }
        }
        void stringIds(String marker, boolean prefix, Set<Integer> ids) {
            int lo = 0, hi = u4(56);
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (str(mid).compareTo(marker) < 0) lo = mid + 1;
                else hi = mid;
            }
            for (int i = lo; i < u4(56); i++) {
                String value = str(i);
                if (prefix ? !value.startsWith(marker) : !value.equals(marker)) break;
                ids.add(i);
            }
        }
        int typeId(String descriptor) {
            int lo = 0, hi = u4(64);
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                int compare = type(mid).compareTo(descriptor);
                if (compare == 0) return mid;
                if (compare < 0) lo = mid + 1;
                else hi = mid;
            }
            return -1;
        }
        Set<Integer> renderNodeAlphaCalls() {
            int owner = typeId("Landroid/graphics/RenderNode;");
            Set<Integer> ids = new HashSet<>();
            if (owner < 0) return ids;
            for (int id = 0; id < u4(88); id++) {
                int entry = u4(92) + id * 8;
                if (u2(entry) == owner && str(u4(entry+4)).equals("setAlpha") && args(ref(id), "F")) ids.add(id);
            }
            return ids;
        }
        boolean isDrawMethod(int id, int scope) {
            int proto = u4(76) + u2(u4(92) + id * 8 + 2) * 12;
            int params = u4(proto+8);
            return params != 0 && u4(params) == 1 && u2(params+4) == scope && type(u4(proto+4)).equals("V");
        }
        boolean hasInstructionReference(int code, Set<Integer> markers, Set<Integer> calls) throws IOException {
            if (markers.isEmpty() && calls.isEmpty()) return false;
            int count = u4(code+12), start = code+16;
            if (count < 0 || (long)start + count * 2L > b.length) throw new IOException("DEX code bounds");
            for (int pos = 0; pos < count;) {
                int word = u2(start+pos*2), op = word & 255;
                int w = instructionWidth(start, pos, count, word);
                if (op == 0x1a && markers.contains(u2(start+(pos+1)*2))) return true;
                if (op == 0x1b && markers.contains(u4(start+(pos+1)*2))) return true;
                if (((op >= 0x6e && op <= 0x72) || (op >= 0x74 && op <= 0x78))
                    && calls.contains(u2(start+(pos+1)*2))) return true;
                pos += w;
            }
            return false;
        }
        private int instructionWidth(int start, int pos, int count, int word) throws IOException {
            int op = word & 255, w = width(op);
            if (op == 0 && word != 0) {
                if (word == 0x100) w = 4 + u2(start+(pos+1)*2)*2;
                else if (word == 0x200) w = 2 + u2(start+(pos+1)*2)*4;
                else if (word == 0x300) w = 4 + (int)(((long)u2(start+(pos+1)*2)*Integer.toUnsignedLong(u4(start+(pos+2)*2))+1)/2);
                else throw new IOException("DEX payload");
            }
            if (w < 1 || w > count - pos) throw new IOException("DEX instruction");
            return w;
        }
        Body inspect(Ref r,int flags,int code)throws IOException{
            Body body=new Body(r,flags);int count=u4(code+12),start=code+16;
            if(count<0||(long)start+count*2L>b.length)throw new IOException("DEX code bounds");
            
            String label=null;Map<Integer,Object> registers=new HashMap<>();
            for(int pos=0;pos<count;){int word=u2(start+pos*2),op=word&255,w=instructionWidth(start,pos,count,word);
                if(op==0x1a||op==0x1b){String value=str(op==0x1a?u2(start+(pos+1)*2):u4(start+(pos+1)*2));body.strings.add(value);registers.put(word>>>8,value);}
                if((op>=0x6e&&op<=0x72)||(op>=0x74&&op<=0x78)){
                    Ref call=ref(u2(start+(pos+1)*2));body.calls.add(call);
                    if(call.owner.equals("Ljava/lang/StringBuilder;")&&call.name.equals("append")&&call.args.size()==1){
                        int argument=(op>=0x74)?u2(start+(pos+2)*2)+1:(u2(start+(pos+2)*2)>>>4)&15;
                        Object value=registers.get(argument);
                        if(value instanceof String)label=(String)value;
                        else if(value instanceof Field && label!=null){body.labelled.computeIfAbsent(label,k->new ArrayList<>()).add((Field)value);label=null;}
                    }
                }
                if(op==0x01||op==0x04||op==0x07){int destination=(word>>>8)&15,source=word>>>12;registers.put(destination,registers.get(source));}
                if(op==0x02||op==0x05||op==0x08)registers.put(word>>>8,registers.get(u2(start+(pos+1)*2)));
                if((op>=0x52&&op<=0x58)||(op>=0x60&&op<=0x66)){
                    Field f=field(u2(start+(pos+1)*2));body.reads.add(f);registers.put(op<=0x58?(word>>>8)&15:word>>>8,f);
                }
                if(op==0x54&&pos+3<count){
                    int next=u2(start+(pos+2)*2);
                    if((next&255)==0x1f&&(next>>>8)==((word>>>8)&15)){
                        Field field=field(u2(start+(pos+1)*2));
                        if(field.type.equals("Ljava/lang/Object;"))
                            body.castReads.computeIfAbsent(type(u2(start+(pos+3)*2)),key->new ArrayList<>()).add(field);
                    }
                }
                if((op>=0x59&&op<=0x5f)||(op>=0x67&&op<=0x6d))body.writes.add(field(u2(start+(pos+1)*2)));
                pos+=w;
            }return body;
        }
        static int width(int op){
            if(op==0x18)return 5;if(op==0xfa||op==0xfb)return 4;
            if(op==0x03||op==0x06||op==0x09||op==0x14||op==0x17||op==0x1b||op==0x24||op==0x25||op==0x26||op==0x2a||op==0x2b||op==0x2c||(op>=0x6e&&op<=0x72)||(op>=0x74&&op<=0x78)||op==0xfc||op==0xfd)return 3;
            if(op==0x02||op==0x05||op==0x08||op==0x13||op==0x15||op==0x16||op==0x19||op==0x1a||op==0x1c||op==0x1f||op==0x20||op==0x22||op==0x23||op==0x29||(op>=0x2d&&op<=0x3d)||(op>=0x44&&op<=0x6d)||(op>=0x90&&op<=0xaf)||(op>=0xd0&&op<=0xe2)||op==0xfe||op==0xff)return 2;return 1;
        }
    }
}
