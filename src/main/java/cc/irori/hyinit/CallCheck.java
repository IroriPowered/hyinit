package cc.irori.hyinit;

import cc.irori.hyinit.mixin.MixinConditions;
import cc.irori.hyinit.mixin.MixinTargets;
import cc.irori.hyinit.util.JarUtil;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.invoke.LambdaMetafactory;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.util.Annotations;

final class CallCheck {

    private static final String SHADOW = Type.getDescriptor(Shadow.class);
    private static final String LAMBDA_FACTORY = "java/lang/invoke/LambdaMetafactory";
    static final String HYTALE = "com/hypixel/hytale/";

    private CallCheck() {}

    static final String MISSING = "missing";
    static final String CHANGED = "changed";

    record Missing(String user, String owner, String member, String kind, String status) {

        Missing(String user, String owner, String member, String kind) {
            this(user, owner, member, kind, MISSING);
        }
    }

    private record Member(ClassNode owner, int access) {}

    static final class Server implements AutoCloseable {

        private final JarFile jar;
        private final Set<String> packages = new HashSet<>();
        private final Map<String, Optional<ClassNode>> classes = new HashMap<>();

        Server(Path path) throws IOException {
            jar = new JarFile(path.toFile(), false);
            for (JarEntry entry : Collections.list(jar.entries())) {
                String name = entry.getName();
                if (name.endsWith(".class") && !name.startsWith("META-INF/")) {
                    int slash = name.lastIndexOf('/');
                    packages.add(slash < 0 ? "" : name.substring(0, slash));
                }
            }
        }

        boolean owns(String name) {
            int slash = name.lastIndexOf('/');
            return packages.contains(slash < 0 ? "" : name.substring(0, slash));
        }

        synchronized ClassNode node(String name) {
            return classes.computeIfAbsent(name, key -> {
                        try {
                            byte[] bytes = JarUtil.bytes(jar, key + ".class");
                            if (bytes == null) {
                                try (InputStream in = ClassLoader.getSystemResourceAsStream(key + ".class")) {
                                    bytes = in == null ? null : in.readAllBytes();
                                }
                            }
                            if (bytes == null) {
                                return Optional.empty();
                            }
                            ClassNode node = new ClassNode();
                            new ClassReader(bytes)
                                    .accept(
                                            node,
                                            ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                            return Optional.of(node);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    })
                    .orElse(null);
        }

        boolean present(String name) {
            return jar.getEntry(name + ".class") != null;
        }

        @Override
        public void close() throws IOException {
            jar.close();
        }
    }

    record Analysis(List<Missing> mixins, List<Missing> plugin) {}

    static List<Missing> scan(Server server, Path modJar, MixinConditions.Guard guard) throws IOException {
        return analyze(server, modJar, guard, true).mixins();
    }

    static List<Missing> scanPlugin(Server server, Path pluginJar, MixinConditions.Guard guard) throws IOException {
        return analyze(server, pluginJar, guard, true).plugin();
    }

    static Analysis analyze(Server server, Path jar, MixinConditions.Guard guard, boolean registered)
            throws IOException {
        Map<String, ClassNode> classes = new LinkedHashMap<>();
        Set<String> names = new HashSet<>();
        Map<String, ClassNode> mixins;
        try (JarFile file = new JarFile(jar.toFile(), false)) {
            for (JarEntry entry : Collections.list(file.entries())) {
                String entryName = entry.getName();
                if (!entry.isDirectory() && entryName.endsWith(".class") && !entryName.startsWith("META-INF/")) {
                    ClassNode node = JarUtil.classNode(JarUtil.bytes(file, entryName));
                    names.add(entryName.substring(0, entryName.length() - ".class".length()));
                    names.add(node.name);
                    classes.put(node.name, node);
                }
            }
            mixins = Fingerprints.mixins(file, jar);
        }
        Map<String, ClassNode> applying = new LinkedHashMap<>();
        for (String name : MixinConditions.applicable(mixins, guard)) {
            applying.put(name, MixinConditions.applying(mixins.get(name), guard));
        }
        Map<String, Map<String, Set<String>>> added = added(applying);
        List<Missing> mixinMissing = new ArrayList<>();
        applying.forEach((name, mixin) -> shadows(server, name, mixin, added, mixinMissing));
        applying.forEach((name, node) -> {
            List<ClassNode> targets = MixinTargets.mixinTargets(node).stream()
                    .filter(server::present)
                    .map(server::node)
                    .toList();
            List<ClassNode> users = targets.isEmpty() ? List.of(mixins.get(name)) : targets;
            uses(server, name, node, users, classes, names, added, "call", mixinMissing, null);
        });
        Map<String, Map<String, Set<String>>> pluginAdded = registered ? added : Map.of();
        List<Missing> missing = new ArrayList<>();
        for (ClassNode node : classes.values()) {
            String className = node.name.replace('/', '.');
            if (mixins.containsKey(className) || !guard.passes(node.invisibleAnnotations, node.visibleAnnotations)) {
                continue;
            }
            Map<String, ClassNode> lambdas = new LinkedHashMap<>();
            uses(
                    server,
                    className,
                    MixinConditions.applying(node, guard),
                    List.of(node),
                    classes,
                    classes.keySet(),
                    pluginAdded,
                    "use",
                    missing,
                    lambdas);
            if (!hytale(server, node.name)) {
                if ((node.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0) {
                    unimplemented(server, classes, node, className, true, missing);
                }
                for (ClassNode lambda : lambdas.values()) {
                    unimplemented(server, classes, lambda, className, false, missing);
                }
            }
        }
        return new Analysis(mixinMissing, missing.stream().distinct().toList());
    }

    private static Map<String, Map<String, Set<String>>> added(Map<String, ClassNode> applying) {
        Map<String, Map<String, Set<String>>> added = new HashMap<>();
        applying.forEach((name, mixin) -> {
            for (String target : MixinTargets.mixinTargets(mixin)) {
                Map<String, Set<String>> members = added.computeIfAbsent(target, key -> new HashMap<>());
                for (MethodNode method : mixin.methods) {
                    if (shadow(method.visibleAnnotations) == null) {
                        members.computeIfAbsent(method.name + method.desc, key -> new HashSet<>())
                                .add(name);
                    }
                }
                for (FieldNode field : mixin.fields) {
                    if (shadow(field.visibleAnnotations) == null) {
                        members.computeIfAbsent(field.name + ":" + field.desc, key -> new HashSet<>())
                                .add(name);
                    }
                }
            }
        });
        return added;
    }

    private static void uses(
            Server server,
            String user,
            ClassNode node,
            List<ClassNode> users,
            Map<String, ClassNode> classes,
            Set<String> names,
            Map<String, Map<String, Set<String>>> added,
            String kind,
            List<Missing> missing,
            Map<String, ClassNode> lambdas) {
        Map<String, String> found = new TreeMap<>();
        List<String> types = new ArrayList<>();
        if (node.superName != null) {
            types.add(node.superName);
        }
        types.addAll(node.interfaces);
        for (MethodNode method : node.methods) {
            for (TryCatchBlockNode block : method.tryCatchBlocks) {
                if (block.type != null) {
                    types.add(block.type);
                }
            }
            for (AbstractInsnNode insn : method.instructions) {
                references(insn, types, found, users, classes, names, added, server);
                ClassNode lambda = lambdas == null ? null : lambda(insn);
                if (lambda != null) {
                    lambdas.putIfAbsent(
                            lambda.interfaces + " "
                                    + lambda.methods.stream()
                                            .map(made -> made.desc)
                                            .toList(),
                            lambda);
                }
            }
        }
        for (FieldNode field : node.fields) {
            addType(Type.getType(field.desc), types);
        }
        for (String type : types) {
            if (!names.contains(type) && owned(server, names, type) && !server.present(type)) {
                found.put(type, MISSING);
            }
        }
        found.forEach((reference, status) -> {
            int split = reference.indexOf(' ');
            missing.add(
                    split < 0
                            ? new Missing(user, reference.replace('/', '.'), null, kind, status)
                            : new Missing(
                                    user,
                                    reference.substring(0, split).replace('/', '.'),
                                    reference.substring(split + 1),
                                    kind,
                                    status));
        });
    }

    private static ClassNode lambda(AbstractInsnNode insn) {
        if (!(insn instanceof InvokeDynamicInsnNode dynamic)
                || !LAMBDA_FACTORY.equals(dynamic.bsm.getOwner())
                || dynamic.bsmArgs.length < 1
                || !(dynamic.bsmArgs[0] instanceof Type sam)
                || sam.getSort() != Type.METHOD) {
            return null;
        }
        Type made = Type.getReturnType(dynamic.desc);
        if (made.getSort() != Type.OBJECT) {
            return null;
        }
        ClassNode lambda = new ClassNode();
        lambda.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL;
        lambda.name = made.getInternalName() + "$lambda";
        lambda.superName = "java/lang/Object";
        lambda.interfaces.add(made.getInternalName());
        List<Type> methods = new ArrayList<>(List.of(sam));
        if (dynamic.bsm.getName().equals("altMetafactory")
                && dynamic.bsmArgs.length > 3
                && dynamic.bsmArgs[3] instanceof Integer flags) {
            int index = 4;
            if ((flags & LambdaMetafactory.FLAG_MARKERS) != 0
                    && index < dynamic.bsmArgs.length
                    && dynamic.bsmArgs[index] instanceof Integer count) {
                for (int i = 1; i <= count && index + i < dynamic.bsmArgs.length; i++) {
                    if (dynamic.bsmArgs[index + i] instanceof Type marker) {
                        lambda.interfaces.add(marker.getInternalName());
                    }
                }
                index += 1 + count;
            }
            if ((flags & LambdaMetafactory.FLAG_BRIDGES) != 0
                    && index < dynamic.bsmArgs.length
                    && dynamic.bsmArgs[index] instanceof Integer count) {
                for (int i = 1; i <= count && index + i < dynamic.bsmArgs.length; i++) {
                    if (dynamic.bsmArgs[index + i] instanceof Type bridge) {
                        methods.add(bridge);
                    }
                }
            }
        }
        for (Type method : methods) {
            lambda.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, dynamic.name, method.getDescriptor(), null, null));
        }
        return lambda;
    }

    private static boolean owned(Server server, Set<String> shipped, String name) {
        if (server.owns(name) || !name.startsWith(HYTALE)) {
            return server.owns(name);
        }
        int slash = name.lastIndexOf('/');
        return shipped.stream()
                .noneMatch(other -> other.lastIndexOf('/') == slash && other.startsWith(name.substring(0, slash)));
    }

    private static boolean hytale(Server server, String name) {
        return server.owns(name) && server.present(name);
    }

    private static ClassNode type(Server server, Map<String, ClassNode> classes, String name) {
        if (hytale(server, name)) {
            return server.node(name);
        }
        ClassNode local = classes.get(name);
        return local != null ? local : server.node(name);
    }

    private static boolean supertypes(
            Server server, Map<String, ClassNode> classes, ClassNode node, Map<String, ClassNode> all) {
        if (all.putIfAbsent(node.name, node) != null) {
            return true;
        }
        List<String> parents = new ArrayList<>(node.interfaces);
        if (node.superName != null) {
            parents.addFirst(node.superName);
        }
        for (String parent : parents) {
            if (all.containsKey(parent)) {
                continue;
            }
            ClassNode type = type(server, classes, parent);
            if (type == null || !supertypes(server, classes, type, all)) {
                return false;
            }
        }
        return true;
    }

    private static void unimplemented(
            Server server,
            Map<String, ClassNode> classes,
            ClassNode node,
            String user,
            boolean orphans,
            List<Missing> missing) {
        Map<String, ClassNode> all = new LinkedHashMap<>();
        if (!supertypes(server, classes, node, all)) {
            return;
        }
        Set<String> seen = new HashSet<>();
        for (ClassNode type : all.values()) {
            if (type == node || !hytale(server, type.name)) {
                continue;
            }
            for (MethodNode required : type.methods) {
                if ((required.access & Opcodes.ACC_ABSTRACT) == 0
                        || (required.access & Opcodes.ACC_STATIC) != 0
                        || !seen.add(required.name + required.desc)
                        || implemented(all, node, required.name, required.desc)) {
                    continue;
                }
                missing.add(new Missing(user, type.name.replace('/', '.'), required.name + required.desc, "implement"));
                if (orphans) {
                    orphaned(server, all, node, required, user, seen, missing);
                }
            }
        }
    }

    private static void orphaned(
            Server server,
            Map<String, ClassNode> all,
            ClassNode node,
            MethodNode required,
            String user,
            Set<String> seen,
            List<Missing> missing) {
        for (ClassNode type = node;
                type != null && !hytale(server, type.name);
                type = type.superName == null ? null : all.get(type.superName)) {
            for (MethodNode method : type.methods) {
                if (method.name.equals(required.name)
                        && !method.desc.equals(required.desc)
                        && (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC)) == 0
                        && seen.add(type.name + " " + method.name + method.desc)
                        && all.values().stream()
                                .noneMatch(other -> hytale(server, other.name)
                                        && declared(other, method.name, method.desc) != null)) {
                    missing.add(new Missing(user, type.name.replace('/', '.'), method.name + method.desc, "override"));
                }
            }
        }
    }

    private static MethodNode declared(ClassNode type, String name, String desc) {
        for (MethodNode method : type.methods) {
            if (method.name.equals(name)
                    && method.desc.equals(desc)
                    && (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0) {
                return method;
            }
        }
        return null;
    }

    private static boolean implemented(Map<String, ClassNode> all, ClassNode node, String name, String desc) {
        for (ClassNode type = node; type != null; type = type.superName == null ? null : all.get(type.superName)) {
            MethodNode method = declared(type, name, desc);
            if (method != null) {
                return (method.access & Opcodes.ACC_ABSTRACT) == 0;
            }
        }
        List<ClassNode> declaring = new ArrayList<>();
        for (ClassNode type : all.values()) {
            if ((type.access & Opcodes.ACC_INTERFACE) != 0 && declared(type, name, desc) != null) {
                declaring.add(type);
            }
        }
        for (ClassNode type : declaring) {
            if ((declared(type, name, desc).access & Opcodes.ACC_ABSTRACT) == 0
                    && declaring.stream()
                            .noneMatch(other -> other != type && extendsInterface(all, other, type.name))) {
                return true;
            }
        }
        return false;
    }

    private static boolean extendsInterface(Map<String, ClassNode> all, ClassNode type, String name) {
        for (String parent : type.interfaces) {
            ClassNode node = all.get(parent);
            if (parent.equals(name) || (node != null && extendsInterface(all, node, name))) {
                return true;
            }
        }
        return false;
    }

    private static AnnotationNode shadow(List<AnnotationNode> annotations) {
        if (annotations != null) {
            for (AnnotationNode annotation : annotations) {
                if (SHADOW.equals(annotation.desc)) {
                    return annotation;
                }
            }
        }
        return null;
    }

    private static void shadows(
            Server server,
            String name,
            ClassNode mixin,
            Map<String, Map<String, Set<String>>> added,
            List<Missing> missing) {
        for (String target : MixinTargets.mixinTargets(mixin)) {
            if (!server.present(target)) {
                continue;
            }
            ClassNode node = server.node(target);
            Map<String, Set<String>> members = added.getOrDefault(target, Map.of());
            for (FieldNode field : mixin.fields) {
                AnnotationNode shadow = shadow(field.visibleAnnotations);
                if (shadow == null) {
                    continue;
                }
                boolean found = false;
                for (String alias : aliases(shadow, field.name)) {
                    found |= node.fields.stream()
                                    .anyMatch(candidate ->
                                            candidate.name.equals(alias) && candidate.desc.equals(field.desc))
                            || supplied(members, alias + ":" + field.desc, name);
                }
                if (!found) {
                    missing.add(new Missing(name, target.replace('/', '.'), field.name + ":" + field.desc, "shadow"));
                }
            }
            for (MethodNode method : mixin.methods) {
                AnnotationNode shadow = shadow(method.visibleAnnotations);
                if (shadow == null) {
                    continue;
                }
                String prefix = Annotations.getValue(shadow, "prefix", Shadow.class);
                String methodName =
                        method.name.startsWith(prefix) ? method.name.substring(prefix.length()) : method.name;
                boolean found = false;
                for (String alias : aliases(shadow, methodName)) {
                    found |= node.methods.stream()
                                    .anyMatch(candidate ->
                                            candidate.name.equals(alias) && candidate.desc.equals(method.desc))
                            || supplied(members, alias + method.desc, name);
                }
                if (!found) {
                    missing.add(new Missing(name, target.replace('/', '.'), methodName + method.desc, "shadow"));
                }
            }
        }
    }

    private static List<String> aliases(AnnotationNode shadow, String name) {
        List<String> names = new ArrayList<>();
        names.add(name);
        List<String> aliases = Annotations.getValue(shadow, "aliases");
        if (aliases != null) {
            names.addAll(aliases);
        }
        return names;
    }

    private static boolean supplied(Map<String, Set<String>> members, String member, String mixin) {
        Set<String> mixins = members.get(member);
        return mixins != null && mixins.stream().anyMatch(other -> !other.equals(mixin));
    }

    private static void references(
            AbstractInsnNode insn,
            List<String> types,
            Map<String, String> found,
            List<ClassNode> users,
            Map<String, ClassNode> classes,
            Set<String> names,
            Map<String, Map<String, Set<String>>> added,
            Server server) {
        List<Handle> handles = new ArrayList<>();
        if (insn instanceof MethodInsnNode call) {
            int tag = call.getOpcode() == Opcodes.INVOKESTATIC ? Opcodes.H_INVOKESTATIC : Opcodes.H_INVOKEVIRTUAL;
            handles.add(new Handle(tag, call.owner, call.name, call.desc, call.itf));
        } else if (insn instanceof FieldInsnNode access) {
            int tag = switch (access.getOpcode()) {
                case Opcodes.GETSTATIC -> Opcodes.H_GETSTATIC;
                case Opcodes.PUTSTATIC -> Opcodes.H_PUTSTATIC;
                case Opcodes.PUTFIELD -> Opcodes.H_PUTFIELD;
                default -> Opcodes.H_GETFIELD;
            };
            handles.add(new Handle(tag, access.owner, access.name, access.desc, false));
        } else if (insn instanceof InvokeDynamicInsnNode dynamic) {
            for (Object argument : dynamic.bsmArgs) {
                if (argument instanceof Handle handle) {
                    handles.add(handle);
                } else if (argument instanceof Type type) {
                    addType(type, types);
                }
            }
        } else if (insn instanceof TypeInsnNode type) {
            addType(Type.getObjectType(type.desc), types);
        } else if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Type type) {
            addType(type, types);
        } else if (insn instanceof MultiANewArrayInsnNode array) {
            addType(Type.getType(array.desc), types);
        }
        for (Handle handle : handles) {
            String owner = handle.getOwner();
            if (owner.startsWith("[")) {
                addType(Type.getType(owner), types);
                continue;
            }
            if (names.contains(owner) || !owned(server, names, owner)) {
                continue;
            }
            if (!server.present(owner)) {
                found.put(owner, MISSING);
                continue;
            }
            boolean field = handle.getTag() >= Opcodes.H_GETFIELD && handle.getTag() <= Opcodes.H_PUTSTATIC;
            String member = field ? handle.getName() + ":" + handle.getDesc() : handle.getName() + handle.getDesc();
            if (added.getOrDefault(owner, Map.of()).containsKey(member)) {
                continue;
            }
            Member resolved = resolve(server, owner, handle.getName(), handle.getDesc(), field, new HashSet<>());
            if (resolved == null) {
                found.put(owner + " " + member, MISSING);
            } else if (resolved.owner() != null
                    && !added.getOrDefault(resolved.owner().name, Map.of()).containsKey(member)
                    && !users.stream()
                            .allMatch(user -> visible(user, server.node(owner))
                                    && accessible(server, classes, user, resolved, handle.getTag()))) {
                found.put(owner + " " + member, CHANGED);
            }
        }
    }

    private static void addType(Type type, List<String> types) {
        while (type.getSort() == Type.ARRAY) {
            type = type.getElementType();
        }
        if (type.getSort() == Type.OBJECT) {
            types.add(type.getInternalName());
        }
    }

    private static boolean visible(ClassNode user, ClassNode type) {
        return (type.access & Opcodes.ACC_PUBLIC) != 0 || samePackage(user, type);
    }

    private static boolean accessible(
            Server server, Map<String, ClassNode> classes, ClassNode user, Member member, int tag) {
        boolean isStatic = tag == Opcodes.H_GETSTATIC || tag == Opcodes.H_PUTSTATIC || tag == Opcodes.H_INVOKESTATIC;
        if (isStatic != ((member.access() & Opcodes.ACC_STATIC) != 0)) {
            return false;
        }
        ClassNode owner = member.owner();
        if (user.name.equals(owner.name)) {
            return true;
        }
        boolean write = tag == Opcodes.H_PUTFIELD || tag == Opcodes.H_PUTSTATIC;
        if (write && (member.access() & Opcodes.ACC_FINAL) != 0) {
            return false;
        }
        if ((member.access() & Opcodes.ACC_PUBLIC) != 0) {
            return true;
        }
        if ((member.access() & Opcodes.ACC_PRIVATE) != 0) {
            return host(user).equals(host(owner));
        }
        return samePackage(user, owner)
                || ((member.access() & Opcodes.ACC_PROTECTED) != 0 && inherits(server, classes, user, owner.name));
    }

    private static boolean samePackage(ClassNode first, ClassNode second) {
        int slash = first.name.lastIndexOf('/');
        return slash == second.name.lastIndexOf('/') && first.name.regionMatches(0, second.name, 0, slash + 1);
    }

    private static String host(ClassNode type) {
        return type.nestHostClass == null ? type.name : type.nestHostClass;
    }

    private static boolean inherits(Server server, Map<String, ClassNode> classes, ClassNode type, String name) {
        ClassNode current = type;
        while (current != null && !current.name.equals(name)) {
            if (current.superName == null) {
                return false;
            }
            current = type(server, classes, current.superName);
        }
        return true;
    }

    private static Member resolve(
            Server server, String owner, String name, String desc, boolean field, Set<String> seen) {
        if (!seen.add(owner)) {
            return null;
        }
        ClassNode node = server.node(owner);
        if (node == null) {
            return new Member(null, 0);
        }
        if (field) {
            for (FieldNode candidate : node.fields) {
                if (candidate.name.equals(name) && candidate.desc.equals(desc)) {
                    return new Member(node, candidate.access);
                }
            }
        } else {
            for (MethodNode candidate : node.methods) {
                if (candidate.name.equals(name) && candidate.desc.equals(desc)) {
                    return new Member(node, candidate.access);
                }
            }
        }
        List<String> parents = new ArrayList<>(node.interfaces);
        if (node.superName != null) {
            parents.add(field ? parents.size() : 0, node.superName);
        }
        for (String parent : parents) {
            Member member = resolve(server, parent, name, desc, field, seen);
            if (member != null) {
                return member;
            }
        }
        return null;
    }
}
