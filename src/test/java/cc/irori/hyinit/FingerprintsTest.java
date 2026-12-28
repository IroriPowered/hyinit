package cc.irori.hyinit;

import static cc.irori.hyinit.TestJars.bytes;
import static cc.irori.hyinit.TestJars.jar;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.irori.hyinit.mixin.MixinConditions;
import cc.irori.hyinit.util.VersionRange;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.IntStream;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

class FingerprintsTest {

    @TempDir
    Path root;

    private static byte[] mixin(String name) {
        ClassNode node = new ClassNode();
        node.version = Opcodes.V21;
        node.access = Opcodes.ACC_PUBLIC;
        node.name = name;
        node.superName = "java/lang/Object";
        node.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false)
                .visitArray("targets")
                .visit(null, "example.Target");
        return bytes(node);
    }

    private Path plugin(String name, String fingerprints) throws IOException {
        Path dir = Files.createDirectories(root.resolve("earlyplugins"));
        return jar(
                dir.resolve(name),
                Map.of(
                        "manifest.json",
                        ("{\"Group\":\"Example\",\"Name\":\"" + name.replace(".jar", "")
                                        + "\",\"Version\":\"1.0.0\",\"Mixins\":[\"test.mixins.json\"],"
                                        + "\"HyinitChangedTargets\":\"compare\"}")
                                .getBytes(StandardCharsets.UTF_8),
                        "test.mixins.json",
                        "{\"package\":\"example\",\"mixins\":[\"MixinTarget\",\"MixinOther\"]}"
                                .getBytes(StandardCharsets.UTF_8),
                        "example/MixinTarget.class",
                        mixin("example/MixinTarget"),
                        "example/MixinOther.class",
                        mixin("example/MixinOther"),
                        Fingerprints.ENTRY,
                        fingerprints.getBytes(StandardCharsets.UTF_8)));
    }

    private static ClassNode owner(String lambda, boolean annotated, int constant) {
        ClassNode node = new ClassNode();
        node.version = Opcodes.V21;
        node.access = Opcodes.ACC_PUBLIC;
        node.name = "example/Target";
        node.superName = "java/lang/Object";
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()I", null, null);
        if (annotated) {
            method.visitAnnotation("Ljava/lang/Deprecated;", true);
            method.visitAnnotation("Ljavax/annotation/Nonnull;", false);
        }
        method.instructions.add(new InvokeDynamicInsnNode(
                "get",
                "()Ljava/util/function/Supplier;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "java/lang/invoke/LambdaMetafactory",
                        "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;"
                                + "Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
                        false),
                Type.getType("()Ljava/lang/Object;"),
                new Handle(Opcodes.H_INVOKESTATIC, "example/Target", lambda, "()Ljava/lang/Object;", false),
                Type.getType("()Ljava/lang/Object;")));
        method.instructions.add(new InsnNode(Opcodes.POP));
        method.instructions.add(new LdcInsnNode(constant));
        method.instructions.add(new InsnNode(Opcodes.IRETURN));
        method.maxStack = 1;
        node.methods.add(method);
        node.fields.add(new FieldNode(Opcodes.ACC_PRIVATE, "count", "I", null, null));
        return node;
    }

    @Test
    void hashIgnoresAnnotationsAndLambdaNumbersButNotTheBody() {
        String plain = Fingerprints.hash(owner("lambda$run$0", false, 7), "run()I");
        assertEquals(plain, Fingerprints.hash(owner("lambda$run$3", true, 7), "run()I"));
        assertNotEquals(plain, Fingerprints.hash(owner("lambda$run$0", false, 8), "run()I"));
        assertEquals("-", Fingerprints.hash(owner("lambda$run$0", false, 7), "other()I"));
        assertEquals("-", Fingerprints.hash(null, "run()I"));
    }

    @Test
    void fieldHashFollowsTypeAndModifiers() {
        ClassNode node = owner("lambda$run$0", false, 7);
        String field = Fingerprints.fieldHash(node, "count:I");
        assertEquals(field, Fingerprints.fieldHash(owner("lambda$run$5", true, 9), "count:I"));
        node.fields.getFirst().access = Opcodes.ACC_PUBLIC;
        assertNotEquals(field, Fingerprints.fieldHash(node, "count:I"));
        assertEquals("-", Fingerprints.fieldHash(node, "count:J"));
    }

    @Test
    void removedMembersAreMissingAndEditedOnesChanged() throws IOException {
        Path server =
                jar(root.resolve("server.jar"), Map.of("example/Target.class", bytes(owner("lambda$run$0", false, 7))));
        String run = Fingerprints.hash(owner("lambda$run$0", false, 7), "run()I");
        Path plugin = plugin(
                "checked.jar",
                "{\"format\":1,\"servers\":{\"0.8.0\":{\"mixins\":{\"example.MixinTarget\":"
                        + "[\"example.Target.count:I\",\"example.Target.gone()V\",\"example.Target.run()I\"]},"
                        + "\"methods\":{\"example.Target\":{\"run()I\":\"" + run + "\",\"gone()V\":\"0\"}},"
                        + "\"fields\":{\"example.Target\":{\"count:I\":\"0\"}}}}}");

        assertEquals(
                List.of(
                        new Fingerprints.Change(
                                "checked.jar",
                                "example.MixinOther",
                                "example.Target",
                                null,
                                "method",
                                "unverified",
                                "0.8.0"),
                        new Fingerprints.Change(
                                "checked.jar",
                                "example.MixinTarget",
                                "example.Target",
                                "count:I",
                                "field",
                                "changed",
                                "0.8.0"),
                        new Fingerprints.Change(
                                "checked.jar",
                                "example.MixinTarget",
                                "example.Target",
                                "gone()V",
                                "method",
                                "missing",
                                "0.8.0")),
                Fingerprints.check(server, "0.8.1", (invisible, visible) -> true, plugin)
                        .changes());
    }

    @Test
    void aRemovedOverloadIsChangedWhileTheSelectorStillMatchesAnother() throws IOException {
        ClassNode target = new ClassNode();
        target.version = Opcodes.V21;
        target.access = Opcodes.ACC_PUBLIC;
        target.name = "example/Target";
        target.superName = "java/lang/Object";
        MethodNode install = new MethodNode(Opcodes.ACC_PUBLIC, "install", "(I)V", null, null);
        install.instructions.add(new InsnNode(Opcodes.RETURN));
        install.maxLocals = 2;
        target.methods.add(install);
        Path server = jar(root.resolve("overload-server.jar"), Map.of("example/Target.class", bytes(target)));

        ClassNode mixin = new ClassNode();
        mixin.version = Opcodes.V21;
        mixin.access = Opcodes.ACC_PUBLIC;
        mixin.name = "example/MixinTarget";
        mixin.superName = "java/lang/Object";
        mixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false)
                .visitArray("targets")
                .visit(null, "example.Target");
        MethodNode handler = new MethodNode(Opcodes.ACC_PRIVATE, "onInstall", "()V", null, null);
        handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true)
                .visitArray("method")
                .visit(null, "install");
        mixin.methods.add(handler);
        MethodNode removed = new MethodNode(Opcodes.ACC_PRIVATE, "onRemoved", "()V", null, null);
        removed.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true)
                .visitArray("method")
                .visit(null, "removed");
        mixin.methods.add(removed);
        Path dir = Files.createDirectories(root.resolve("overload"));
        Path plugin = jar(
                dir.resolve("overload.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Mixins\":[\"test.mixins.json\"]}".getBytes(StandardCharsets.UTF_8),
                        "test.mixins.json",
                        "{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}".getBytes(StandardCharsets.UTF_8),
                        "example/MixinTarget.class",
                        bytes(mixin),
                        Fingerprints.ENTRY,
                        ("{\"format\":1,\"servers\":{\"0.8.0\":{\"mixins\":{\"example.MixinTarget\":"
                                        + "[\"example.Target.install()V\",\"example.Target.removed()V\"]},"
                                        + "\"methods\":{\"example.Target\":{\"install()V\":\"0\",\"removed()V\":\"0\"}},"
                                        + "\"fields\":{}}}}")
                                .getBytes(StandardCharsets.UTF_8)));

        assertEquals(
                List.of(
                        new Fingerprints.Change(
                                "overload.jar",
                                "example.MixinTarget",
                                "example.Target",
                                "install()V",
                                "method",
                                "changed",
                                "0.8.0"),
                        new Fingerprints.Change(
                                "overload.jar",
                                "example.MixinTarget",
                                "example.Target",
                                "removed()V",
                                "method",
                                "missing",
                                "0.8.0"),
                        new Fingerprints.Change(
                                "overload.jar",
                                "example.MixinTarget",
                                "example.Target",
                                "install(I)V",
                                "method",
                                "unverified",
                                "0.8.0")),
                Fingerprints.check(server, "0.8.1", (invisible, visible) -> true, plugin)
                        .changes());
    }

    private static ClassNode target(MethodNode... methods) {
        ClassNode target = new ClassNode();
        target.version = Opcodes.V21;
        target.access = Opcodes.ACC_PUBLIC;
        target.name = "example/Target";
        target.superName = "java/lang/Object";
        target.methods.addAll(List.of(methods));
        return target;
    }

    private static MethodNode body(String name, String desc, int constant) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, name, desc, null, null);
        method.instructions.add(new LdcInsnNode(constant));
        method.instructions.add(new InsnNode(Opcodes.POP));
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.maxStack = 1;
        method.maxLocals = 4;
        return method;
    }

    private static ClassNode emptyMixin(String name) {
        ClassNode mixin = new ClassNode();
        mixin.version = Opcodes.V21;
        mixin.access = Opcodes.ACC_PUBLIC;
        mixin.name = name;
        mixin.superName = "java/lang/Object";
        mixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false)
                .visitArray("targets")
                .visit(null, "example.Target");
        return mixin;
    }

    private static AnnotationVisitor inject(ClassNode mixin, String name) {
        MethodNode handler = new MethodNode(Opcodes.ACC_PRIVATE, name, "()V", null, null);
        handler.instructions.add(new InsnNode(Opcodes.RETURN));
        handler.maxLocals = 1;
        mixin.methods.add(handler);
        return handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
    }

    private static Map<String, byte[]> mixinJar(String config, ClassNode... classes) {
        Map<String, byte[]> entries = new TreeMap<>();
        entries.put("manifest.json", "{\"Mixins\":[\"test.mixins.json\"]}".getBytes(StandardCharsets.UTF_8));
        entries.put("test.mixins.json", config.getBytes(StandardCharsets.UTF_8));
        for (ClassNode node : classes) {
            entries.put(node.name + ".class", bytes(node));
        }
        return entries;
    }

    private static List<String> found(Path server, String version, Path mod) throws IOException {
        return Fingerprints.check(server, version, MixinConditions.hytale(VersionRange.Version.parse(version)), mod)
                .changes()
                .stream()
                .map(change -> change.mixin() + " " + change.member() + " " + change.kind() + " " + change.status())
                .toList();
    }

    private Path server(String name, ClassNode... classes) throws IOException {
        Map<String, byte[]> entries = new TreeMap<>();
        for (ClassNode node : classes) {
            entries.put(node.name + ".class", bytes(node));
        }
        return jar(root.resolve(name), entries);
    }

    @Test
    void targetsThatTheBaselineDoesNotListAreUnverified() throws IOException {
        Path older = server("older.jar", target(body("install", "()V", 1), body("later", "()V", 1)));
        Path newer = server(
                "newer.jar", target(body("install", "(I)V", 2), body("install", "()V", 1), body("later", "()V", 1)));
        ClassNode mixin = emptyMixin("example/MixinTarget");
        inject(mixin, "onInstall").visitArray("method").visit(null, "install");
        inject(mixin, "onLater").visitArray("method").visit(null, "later");
        mixin.methods
                .getLast()
                .visitAnnotation("Lcc/irori/hyinit/api/IfHytale;", false)
                .visit("value", ">=0.9.0");
        Path mod = jar(
                root.resolve("unlisted.jar"),
                mixinJar("{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}", mixin));
        Fingerprints.write(mod, List.of(new Fingerprints.Server("0.8.0", older)));

        assertEquals(List.of(), found(older, "0.8.0", mod));
        assertEquals(List.of("example.MixinTarget install(I)V method unverified"), found(newer, "0.8.1", mod));
        assertEquals(
                List.of(
                        "example.MixinTarget install(I)V method unverified",
                        "example.MixinTarget later()V method unverified"),
                found(newer, "0.9.0", mod));
        assertEquals(
                List.of("1 Mixin(s) of unlisted.jar have targets without fingerprints for Hytale 0.8.0."
                        + " Check that they still behave."),
                Fingerprints.messages(
                        mod,
                        Fingerprints.check(newer, "0.9.0", (invisible, visible) -> true, mod)
                                .changes(),
                        "0.8.0",
                        "0.9.0",
                        null));
    }

    private Path oldFingerprints(String name, String recorded, ClassNode mixin) throws IOException {
        Map<String, byte[]> entries = mixinJar("{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}", mixin);
        entries.put(
                Fingerprints.ENTRY,
                ("{\"format\":1,\"servers\":{\"0.8.0\":{\"mixins\":{\"example.MixinTarget\":[" + recorded
                                + "]},\"methods\":{\"example.Target\":{\"run()V\":\""
                                + Fingerprints.hash(target(body("run", "()V", 1)), "run()V") + "\"}},\"fields\":{}}}}")
                        .getBytes(StandardCharsets.UTF_8));
        return jar(root.resolve(name), entries);
    }

    @Test
    void anExactBaselineDoesNotReportTargetsThatOlderHyinitDidNotRecord() throws IOException {
        ClassNode mixin = emptyMixin("example/MixinTarget");
        inject(mixin, "onRun").visitArray("method").visit(null, "run");
        Path server = server("exact.jar", target(body("run", "()V", 1)));
        Path newer = server("exact-newer.jar", target(body("run", "()V", 1)));
        Path mod = oldFingerprints("exact-mod.jar", "", mixin);
        assertEquals(List.of(), found(server, "0.8.0", mod));
        assertEquals(List.of("example.MixinTarget run()V method unverified"), found(newer, "0.8.1", mod));
        Path edited = server("exact-edited.jar", target(body("run", "()V", 2)));
        Path recorded = oldFingerprints("exact-recorded.jar", "\"example.Target.run()V\"", mixin);
        assertEquals(List.of("example.MixinTarget run()V method changed"), found(edited, "0.8.0", recorded));
    }

    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String DESC = "Lorg/spongepowered/asm/mixin/injection/Desc;";

    @Test
    void descTargetsAreFingerprinted() throws IOException {
        ClassNode mixin = emptyMixin("example/MixinTarget");
        var targets = inject(mixin, "onRun").visitArray("target");
        var implicit = targets.visitAnnotation(null, DESC);
        implicit.visit("value", "run");
        implicit.visitArray("args").visit(null, Type.INT_TYPE);
        var other = targets.visitAnnotation(null, DESC);
        other.visit("owner", Type.getObjectType("example/Other"));
        other.visit("value", "run");
        Path older = server("desc-older.jar", target(body("run", "()V", 1), body("run", "(I)V", 1)));
        Path newer = server("desc-newer.jar", target(body("run", "()V", 2), body("run", "(I)V", 2)));
        Path mod = jar(
                root.resolve("desc.jar"), mixinJar("{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}", mixin));
        Path old = oldFingerprints("desc-old.jar", "", mixin);
        Fingerprints.write(mod, List.of(new Fingerprints.Server("0.8.0", older)));

        assertEquals(List.of(), found(older, "0.8.0", mod));
        assertEquals(List.of("example.MixinTarget run(I)V method changed"), found(newer, "0.8.1", mod));
        assertEquals(List.of(), found(older, "0.8.0", old));
        assertEquals(List.of("example.MixinTarget run(I)V method unverified"), found(newer, "0.8.1", old));
    }

    @Test
    void overwritesWithoutTheAnnotationAreFingerprinted() throws IOException {
        ClassNode mixin = emptyMixin("example/MixinTarget");
        mixin.methods.add(body("run", "()V", 5));
        mixin.methods.add(body("helper", "()V", 5));
        mixin.methods.add(body("unique", "()V", 5));
        mixin.methods.getLast().visitAnnotation("Lorg/spongepowered/asm/mixin/Unique;", true);
        mixin.methods.add(body("shadow", "()V", 5));
        mixin.methods.getLast().visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true);
        mixin.methods.add(body("kept", "()V", 5));
        mixin.methods.getLast().visitAnnotation("Lorg/spongepowered/asm/mixin/Intrinsic;", false);
        mixin.methods.add(body("displaced", "()V", 5));
        mixin.methods
                .getLast()
                .visitAnnotation("Lorg/spongepowered/asm/mixin/Intrinsic;", false)
                .visit("displace", true);
        mixin.methods.add(body("lambda$run$0", "()V", 5));
        mixin.methods.getLast().access |= Opcodes.ACC_SYNTHETIC;
        inject(mixin, "handler").visitArray("method").visit(null, "injected");
        List<String> names =
                List.of("run", "unique", "shadow", "kept", "displaced", "lambda$run$0", "handler", "injected");
        ClassNode before =
                target(names.stream().map(name -> body(name, "()V", 1)).toArray(MethodNode[]::new));
        ClassNode after =
                target(names.stream().map(name -> body(name, "()V", 2)).toArray(MethodNode[]::new));
        Path older = server("overwrite-older.jar", before);
        Path newer = server("overwrite-newer.jar", after);
        Path mod = jar(
                root.resolve("overwrite.jar"),
                mixinJar("{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}", mixin));
        Fingerprints.write(mod, List.of(new Fingerprints.Server("0.8.0", older)));

        assertEquals(List.of(), found(older, "0.8.0", mod));
        assertEquals(
                List.of(
                        "example.MixinTarget displaced()V method changed",
                        "example.MixinTarget injected()V method changed",
                        "example.MixinTarget run()V method changed"),
                found(newer, "0.8.1", mod));
    }

    @Test
    void slicePointsAreFingerprinted() throws IOException {
        ClassNode mixin = emptyMixin("example/MixinTarget");
        var inject = inject(mixin, "onRun");
        inject.visitArray("method").visit(null, "run");
        var slice = inject.visitArray("slice").visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/Slice;");
        var from = slice.visitAnnotation("from", AT);
        from.visit("value", "INVOKE");
        from.visit("target", "Lcom/hypixel/hytale/Callee;start()V");
        var to = slice.visitAnnotation("to", AT);
        to.visit("value", "INVOKE");
        to.visit("target", "Lcom/hypixel/hytale/Callee;hashCode()I");
        ClassNode before = target(body("start", "()V", 1));
        before.name = "com/hypixel/hytale/Callee";
        ClassNode after = target(body("start", "()V", 2));
        after.name = before.name;
        ClassNode without = target();
        without.name = before.name;
        ClassNode run = target(body("run", "()V", 1));
        Path older = server("slice-older.jar", run, before);
        Path newer = server("slice-newer.jar", run, after);
        Path mod = jar(
                root.resolve("slice.jar"), mixinJar("{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}", mixin));
        Path old = oldFingerprints("slice-old.jar", "\"example.Target.run()V\"", mixin);
        Fingerprints.write(mod, List.of(new Fingerprints.Server("0.8.0", older)));

        assertEquals(List.of(), found(older, "0.8.0", mod));
        assertEquals(List.of("example.MixinTarget start()V at changed"), found(newer, "0.8.1", mod));
        assertEquals(List.of(), found(older, "0.8.0", old));
        assertEquals(List.of("example.MixinTarget start()V at unverified"), found(newer, "0.8.1", old));
        assertEquals(
                List.of("example.MixinTarget start()V at unverified"),
                found(server("slice-member-gone.jar", run, without), "0.8.1", old));
        assertEquals(
                List.of("example.MixinTarget hashCode()I at unverified", "example.MixinTarget start()V at unverified"),
                found(server("slice-class-gone.jar", run), "0.8.1", old));

        Path early = jar(
                root.resolve("slice-early.jar"),
                mixinJar("{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}", mixin));
        Path withoutStart = server("slice-early-server.jar", run, without);
        Fingerprints.write(early, List.of(new Fingerprints.Server("0.8.0", withoutStart)));
        assertEquals(List.of(), found(withoutStart, "0.8.0", early));
        assertEquals(List.of("example.MixinTarget start()V at changed"), found(newer, "0.8.1", early));
    }

    private static ClassNode configPlugin(String name, int... instructions) {
        return configPlugin(
                name, IntStream.of(instructions).mapToObj(InsnNode::new).toArray(AbstractInsnNode[]::new));
    }

    private static ClassNode configPlugin(String name, AbstractInsnNode... instructions) {
        ClassNode plugin = new ClassNode();
        plugin.version = Opcodes.V21;
        plugin.access = Opcodes.ACC_PUBLIC;
        plugin.name = name;
        plugin.superName = "java/lang/Object";
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "getMixins", "()Ljava/util/List;", null, null);
        for (AbstractInsnNode instruction : instructions) {
            method.instructions.add(instruction);
        }
        method.maxStack = 3;
        method.maxLocals = 1;
        plugin.methods.add(method);
        return plugin;
    }

    @Test
    void mixinsThatOnlyTheConfigPluginAddsAreUnverifiedUntilRecorded() throws IOException {
        ClassNode late = emptyMixin("example/mixin/sub/MixinLate");
        inject(late, "onRun").visitArray("method").visit(null, "run");
        ClassNode client = emptyMixin("example/mixin/MixinClient");
        ClassNode outside = emptyMixin("example/other/MixinOutside");
        ClassNode helper = target();
        helper.name = "example/mixin/Helper";
        ClassNode adds =
                configPlugin("example/Adds", Opcodes.ICONST_0, Opcodes.POP, Opcodes.ACONST_NULL, Opcodes.ARETURN);
        ClassNode nothing = configPlugin("example/Nothing", Opcodes.ACONST_NULL, Opcodes.ARETURN);
        Path older = server("late-older.jar", target(body("run", "()V", 1)));
        Path newer = server("late-newer.jar", target(body("run", "()V", 2)));
        String config = "{\"package\":\"example.mixin\",\"plugin\":\"example.%s\",\"client\":[\"MixinClient\"]}";
        byte[] fingerprints = ("{\"format\":1,\"servers\":{\"0.8.0\":{\"mixins\":{},\"methods\":{},\"fields\":{}}}}")
                .getBytes(StandardCharsets.UTF_8);

        Map<String, byte[]> entries = mixinJar(config.formatted("Adds"), late, client, outside, helper, adds, nothing);
        entries.put(Fingerprints.ENTRY, fingerprints);
        Path mod = jar(root.resolve("late.jar"), entries);
        assertEquals(List.of("example.mixin.sub.MixinLate null method unverified"), found(newer, "0.8.1", mod));
        assertEquals(List.of(), found(older, "0.8.0", mod));
        Fingerprints.write(mod, List.of(new Fingerprints.Server("0.8.0", older)));
        assertEquals(List.of(), found(older, "0.8.0", mod));
        assertEquals(List.of("example.mixin.sub.MixinLate run()V method changed"), found(newer, "0.8.1", mod));

        entries = mixinJar(config.formatted("Nothing"), late, client, outside, helper, adds, nothing);
        entries.put(Fingerprints.ENTRY, fingerprints);
        assertEquals(List.of(), found(newer, "0.8.1", jar(root.resolve("unused.jar"), entries)));
    }

    private static MethodInsnNode list(String owner, String name, String desc) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, owner, name, desc, owner.equals("java/util/List"));
    }

    private static AbstractInsnNode[] newList(AbstractInsnNode... rest) {
        List<AbstractInsnNode> code = new ArrayList<>(List.of(
                new TypeInsnNode(Opcodes.NEW, "java/util/ArrayList"),
                new InsnNode(Opcodes.DUP),
                new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false)));
        code.addAll(List.of(rest));
        code.add(new InsnNode(Opcodes.ARETURN));
        return code.toArray(AbstractInsnNode[]::new);
    }

    @Test
    void aConfigPluginThatReturnsAnEmptyListAddsNoMixins() throws IOException {
        ClassNode unused = emptyMixin("example/mixin/MixinUnused");
        inject(unused, "onRun").visitArray("method").visit(null, "run");
        Path newer = server("empty-newer.jar", target(body("run", "()V", 2)));
        InsnNode end = new InsnNode(Opcodes.ARETURN);
        Map<String, AbstractInsnNode[]> plugins = new TreeMap<>(Map.of(
                "adds-element",
                new AbstractInsnNode[] {
                    new LdcInsnNode("MixinUnused"),
                    list("java/util/List", "of", "(Ljava/lang/Object;)Ljava/util/List;"),
                    end.clone(Map.of())
                },
                "adds-helper",
                new AbstractInsnNode[] {list("example/Helper", "of", "()Ljava/util/List;"), end.clone(Map.of())},
                "adds-later",
                newList(
                        new InsnNode(Opcodes.DUP),
                        new LdcInsnNode("MixinUnused"),
                        new MethodInsnNode(
                                Opcodes.INVOKEVIRTUAL, "java/util/ArrayList", "add", "(Ljava/lang/Object;)Z", false),
                        new InsnNode(Opcodes.POP)),
                "empty-collections",
                new AbstractInsnNode[] {
                    list("java/util/Collections", "emptyList", "()Ljava/util/List;"), end.clone(Map.of())
                },
                "empty-new",
                newList(),
                "empty-of",
                new AbstractInsnNode[] {list("java/util/List", "of", "()Ljava/util/List;"), end.clone(Map.of())}));
        List<String> adding = new ArrayList<>();
        for (Map.Entry<String, AbstractInsnNode[]> plugin : plugins.entrySet()) {
            Map<String, byte[]> entries = mixinJar(
                    "{\"package\":\"example.mixin\",\"plugin\":\"example.Plugin\"}",
                    unused,
                    configPlugin("example/Plugin", plugin.getValue()));
            entries.put(
                    Fingerprints.ENTRY,
                    "{\"format\":1,\"servers\":{\"0.8.0\":{\"mixins\":{},\"methods\":{},\"fields\":{}}}}"
                            .getBytes(StandardCharsets.UTF_8));
            if (!found(newer, "0.8.1", jar(root.resolve(plugin.getKey() + ".jar"), entries))
                    .isEmpty()) {
                adding.add(plugin.getKey());
            }
        }
        assertEquals(List.of("adds-element", "adds-helper", "adds-later"), adding);
    }

    @Test
    void baselineIsTheRunningVersionOrTheNearestOlderOne() {
        Set<String> versions = Set.of("0.7.7", "0.8.0-pre.5", "0.8.0-pre.6");
        assertEquals("0.8.0-pre.6", Fingerprints.baseline(versions, "0.8.0-pre.6"));
        assertEquals("0.8.0-pre.6", Fingerprints.baseline(versions, "0.8.0"));
        assertEquals("0.8.0-pre.5", Fingerprints.baseline(versions, "0.8.0-pre.5.1"));
        assertEquals("0.7.7", Fingerprints.baseline(versions, "0.8.0-pre.1"));
        assertNull(Fingerprints.baseline(versions, "0.7.6"));
    }

    @Test
    void writingTwiceGivesTheSameBytes() throws Exception {
        Path server = jar(root.resolve("same-server.jar"), Map.of("example/Target.class", bytes(owner("x", false, 7))));
        Path input = root.resolve("same-input.jar");
        try (OutputStream out = Files.newOutputStream(input);
                JarOutputStream jar = new JarOutputStream(out)) {
            Map<String, byte[]> entries = new LinkedHashMap<>();
            entries.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n".getBytes(StandardCharsets.UTF_8));
            entries.put("manifest.json", "{\"Mixins\":[\"at.mixins.json\"]}".getBytes(StandardCharsets.UTF_8));
            entries.put(
                    "at.mixins.json",
                    "{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}".getBytes(StandardCharsets.UTF_8));
            entries.put("example/MixinTarget.class", mixin("example/MixinTarget"));
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                JarEntry jarEntry = new JarEntry(entry.getKey());
                jarEntry.setTime(LocalDateTime.of(1980, 2, 1, 0, 0)
                        .atZone(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli());
                jar.putNextEntry(jarEntry);
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        List<byte[]> written = new ArrayList<>();
        for (String name : List.of("first.jar", "second.jar")) {
            Path copy = Files.copy(input, root.resolve(name));
            Fingerprints.write(copy, List.of(new Fingerprints.Server("0.8.0", server)));
            written.add(Files.readAllBytes(copy));
            try (ZipFile result = new ZipFile(copy.toFile())) {
                assertEquals(
                        result.getEntry("META-INF/MANIFEST.MF").getTime(),
                        result.getEntry(Fingerprints.ENTRY).getTime());
            }
        }
        assertArrayEquals(written.get(0), written.get(1));
    }

    @Test
    void atTargetsAreRecordedAtTheirDeclaringClass() throws IOException {
        ClassNode child = new ClassNode();
        child.version = Opcodes.V21;
        child.access = Opcodes.ACC_PUBLIC;
        child.name = "example/Child";
        child.superName = "example/Target";
        Path server = jar(
                root.resolve("at-server.jar"),
                Map.of(
                        "example/Target.class", bytes(owner("lambda$run$0", false, 7)),
                        "example/Child.class", bytes(child)));
        ClassNode mixin = new ClassNode();
        mixin.version = Opcodes.V21;
        mixin.access = Opcodes.ACC_PUBLIC;
        mixin.name = "example/MixinTarget";
        mixin.superName = "java/lang/Object";
        mixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false)
                .visitArray("targets")
                .visit(null, "example.Target");
        MethodNode handler = new MethodNode(Opcodes.ACC_PRIVATE, "handler", "()V", null, null);
        var inject = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        inject.visitArray("method").visit(null, "run");
        var at = inject.visitArray("at").visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", "Lexample/Child;run()I");
        handler.instructions.add(new InsnNode(Opcodes.RETURN));
        mixin.methods.add(handler);
        Path mod = jar(
                root.resolve("at.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Mixins\":[\"at.mixins.json\"]}".getBytes(StandardCharsets.UTF_8),
                        "at.mixins.json",
                        "{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}".getBytes(StandardCharsets.UTF_8),
                        "example/MixinTarget.class",
                        bytes(mixin)));

        Fingerprints.write(mod, List.of(new Fingerprints.Server("0.8.0", server)));

        try (var written = new java.util.jar.JarFile(mod.toFile())) {
            String json = new String(
                    written.getInputStream(written.getEntry(Fingerprints.ENTRY)).readAllBytes(),
                    StandardCharsets.UTF_8);
            assertTrue(
                    json.contains("\"at\": {\n        \"example.MixinTarget\": [\n          \"example.Target.run()I\""),
                    json);
        }
    }

    @Test
    void atTargetsOfEveryMixinThatResolvesAreRecorded() throws IOException {
        Path server = jar(
                root.resolve("all-server.jar"), Map.of("example/Target.class", bytes(owner("lambda$run$0", false, 7))));
        Map<String, byte[]> entries = new TreeMap<>();
        entries.put(
                "at.mixins.json",
                "{\"package\":\"example\",\"mixins\":[\"MixinTarget\",\"MixinJdk\"]}".getBytes(StandardCharsets.UTF_8));
        entries.put("example/MixinTarget.class", bytes(atMixin("example/MixinTarget", "Lexample/Target;run()I")));
        entries.put("example/MixinJdk.class", bytes(atMixin("example/MixinJdk", "Ljava/lang/String;length()I")));
        entries.put("manifest.json", "{\"Mixins\":[\"at.mixins.json\"]}".getBytes(StandardCharsets.UTF_8));
        Path mod = jar(root.resolve("all.jar"), entries);

        Fingerprints.write(mod, List.of(new Fingerprints.Server("0.8.0", server)));

        try (var written = new java.util.jar.JarFile(mod.toFile())) {
            String json = new String(
                    written.getInputStream(written.getEntry(Fingerprints.ENTRY)).readAllBytes(),
                    StandardCharsets.UTF_8);
            assertTrue(
                    json.contains("\"at\": {\n        \"example.MixinTarget\": [\n          \"example.Target.run()I\""),
                    json);
            assertFalse(json.contains("\"example.MixinJdk\": []"), json);
        }
    }

    @Test
    void writingFailsOnAMissingMixinConfigOrClass() throws IOException {
        Path server =
                jar(root.resolve("strict-server.jar"), Map.of("example/Target.class", bytes(owner("run", false, 1))));
        Path noConfig = jar(
                root.resolve("no-config.jar"),
                Map.of("manifest.json", "{\"Mixins\":[\"typo.mixins.json\"]}".getBytes(StandardCharsets.UTF_8)));
        var config = assertThrows(
                ConfigCollector.StartupValidationException.class,
                () -> Fingerprints.write(noConfig, List.of(new Fingerprints.Server("0.8.0", server))));
        assertEquals(
                "no-config.jar lists Mixin config typo.mixins.json, which is not in the JAR.", config.getMessage());

        Path noClass = jar(
                root.resolve("no-class.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Hyxin\":{\"Configs\":[\"/test.mixins.json\"]}}".getBytes(StandardCharsets.UTF_8),
                        "test.mixins.json",
                        "{\"package\":\"example\",\"mixins\":[\"MixinTarget\",\"MixinGone\"]}"
                                .getBytes(StandardCharsets.UTF_8),
                        "example/MixinTarget.class",
                        mixin("example/MixinTarget")));
        var missing = assertThrows(
                ConfigCollector.StartupValidationException.class,
                () -> Fingerprints.write(noClass, List.of(new Fingerprints.Server("0.8.0", server))));
        assertEquals(
                "no-class.jar has no Mixin class example.MixinGone, which test.mixins.json lists.",
                missing.getMessage());
        try (ZipFile written = new ZipFile(noClass.toFile())) {
            assertNull(written.getEntry(Fingerprints.ENTRY));
        }
    }

    @Test
    void writingStopsOnAMixinThatStillUsesIfMixin() throws IOException {
        Path server =
                jar(root.resolve("removed-server.jar"), Map.of("example/Target.class", bytes(owner("run", false, 1))));
        ClassNode mixin = atMixin("example/MixinTarget", "Lexample/Target;run()I");
        mixin.visitAnnotation("Lcc/irori/hyinit/api/IfMixin;", false)
                .visitArray("value")
                .visit(null, "example.Other");
        Path mod = jar(
                root.resolve("removed.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Mixins\":[\"at.mixins.json\"]}".getBytes(StandardCharsets.UTF_8),
                        "at.mixins.json",
                        "{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}".getBytes(StandardCharsets.UTF_8),
                        "example/MixinTarget.class",
                        bytes(mixin)));
        var stop = assertThrows(
                ConfigCollector.StartupValidationException.class,
                () -> Fingerprints.write(mod, List.of(new Fingerprints.Server("0.8.0", server))));
        assertEquals(
                List.of("Mixin class example.MixinTarget of removed.jar uses @IfMixin, which Hyinit 0.6.0 removed."
                        + " Decide in IMixinConfigPlugin.shouldApplyMixin with HyinitDiagnostics.mixinApplied instead."
                        + " Update or remove removed.jar."),
                stop.problems());
        try (ZipFile written = new ZipFile(mod.toFile())) {
            assertNull(written.getEntry(Fingerprints.ENTRY));
        }
    }

    private static ClassNode atMixin(String name, String target) {
        ClassNode mixin = new ClassNode();
        mixin.version = Opcodes.V21;
        mixin.access = Opcodes.ACC_PUBLIC;
        mixin.name = name;
        mixin.superName = "java/lang/Object";
        mixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false)
                .visitArray("targets")
                .visit(null, "example.Target");
        MethodNode handler = new MethodNode(Opcodes.ACC_PRIVATE, "handler", "()V", null, null);
        var inject = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        inject.visitArray("method").visit(null, "run");
        var at = inject.visitArray("at").visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", target);
        handler.instructions.add(new InsnNode(Opcodes.RETURN));
        mixin.methods.add(handler);
        return mixin;
    }

    @Test
    void otherFormatsAndAnUnknownHytaleVersionFailTheComparisonWithoutChanges() throws IOException {
        Path server = root.resolve("absent-server.jar");
        Map<String, String> files = Map.of(
                "text.jar", "{\"format\":1,\"servers\":\"0.8.0\"}",
                "newer.jar", "{\"format\":2,\"servers\":{}}",
                "older.jar", "{\"format\":1,\"servers\":{\"0.9.0\":{}}}");
        Map<String, String> problems = new TreeMap<>();
        for (Map.Entry<String, String> file : files.entrySet()) {
            Fingerprints.Check check = Fingerprints.check(
                    server, "0.8.0", (invisible, visible) -> true, plugin(file.getKey(), file.getValue()));
            assertEquals(Fingerprints.FAILED, check.status(), file.getKey());
            assertNull(check.baseline(), file.getKey());
            assertEquals(List.of(), check.changes(), file.getKey());
            problems.put(file.getKey(), check.problem());
        }
        Path any = root.resolve("earlyplugins");
        assertEquals(
                new TreeMap<>(Map.of(
                        "text.jar", Fingerprints.unknownMessage(any.resolve("text.jar")),
                        "newer.jar", Fingerprints.newerMessage(any.resolve("newer.jar")),
                        "older.jar", Fingerprints.noBaselineMessage(any.resolve("older.jar"), "0.8.0"))),
                problems);
        assertThrows(
                JsonParseException.class,
                () -> Fingerprints.check(server, "0.8.0", (invisible, visible) -> true, plugin("broken.jar", "{not")));

        Path unversioned = plugin("unknown.jar", "{\"format\":1,\"servers\":{\"0.8.0\":{}}}");
        Fingerprints.Check unknown = Fingerprints.check(server, null, (invisible, visible) -> true, unversioned);
        assertEquals(Fingerprints.FAILED, unknown.status());
        assertEquals(Fingerprints.noBaselineMessage(unversioned, null), unknown.problem());
        assertFalse(unknown.problem().contains("null"), unknown.problem());
    }

    @Test
    void hyxinManifestsListTheirMixins() throws IOException {
        Path jar = jar(
                root.resolve("hyxin.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Hyxin\":{\"Configs\":[\"/test.mixins.json\",\"elsewhere.mixins.json\"]}}"
                                .getBytes(StandardCharsets.UTF_8),
                        "test.mixins.json",
                        "{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}".getBytes(StandardCharsets.UTF_8),
                        "example/MixinTarget.class",
                        mixin("example/MixinTarget")));
        try (java.util.jar.JarFile mod = new java.util.jar.JarFile(jar.toFile())) {
            assertEquals(
                    Set.of("example.MixinTarget"), Fingerprints.mixins(mod, jar).keySet());
        }
    }

    @Test
    void aConfigWithoutPackageIsSkippedAtStartupAndFailsTheWrite() throws IOException {
        Path jar = jar(
                root.resolve("no-package.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Mixins\":[\"bare.mixins.json\",\"test.mixins.json\"]}".getBytes(StandardCharsets.UTF_8),
                        "bare.mixins.json",
                        "{\"mixins\":[\"MixinTarget\"]}".getBytes(StandardCharsets.UTF_8),
                        "test.mixins.json",
                        "{\"package\":\"example\",\"mixins\":[\"MixinTarget\"]}".getBytes(StandardCharsets.UTF_8),
                        "example/MixinTarget.class",
                        mixin("example/MixinTarget")));
        try (java.util.jar.JarFile mod = new java.util.jar.JarFile(jar.toFile())) {
            assertEquals(
                    Set.of("example.MixinTarget"), Fingerprints.mixins(mod, jar).keySet());
        }
        Path server =
                jar(root.resolve("package-server.jar"), Map.of("example/Target.class", bytes(owner("run", false, 1))));
        var failure = assertThrows(
                ConfigCollector.StartupValidationException.class,
                () -> Fingerprints.write(jar, List.of(new Fingerprints.Server("0.8.0", server))));
        assertEquals("no-package.jar has Mixin config bare.mixins.json without a package.", failure.getMessage());
    }

    @Test
    void aConfigPackageWithATrailingDotIsRead() throws IOException {
        Path jar = jar(
                root.resolve("dot-package.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Mixins\":[\"test.mixins.json\"]}".getBytes(StandardCharsets.UTF_8),
                        "test.mixins.json",
                        "{\"package\":\"example.\",\"mixins\":[\"MixinTarget\"]}".getBytes(StandardCharsets.UTF_8),
                        "example/MixinTarget.class",
                        mixin("example/MixinTarget")));
        Path server =
                jar(root.resolve("dot-server.jar"), Map.of("example/Target.class", bytes(owner("run", false, 1))));
        Fingerprints.write(jar, List.of(new Fingerprints.Server("0.8.0", server)));
        try (java.util.jar.JarFile mod = new java.util.jar.JarFile(jar.toFile())) {
            assertEquals(
                    Set.of("example.MixinTarget"), Fingerprints.mixins(mod, jar).keySet());
        }
    }

    @Test
    void aJarWithoutFingerprintsIsNotShipped() throws IOException {
        Path jar = jar(root.resolve("plain.jar"), Map.of("manifest.json", "{}".getBytes(StandardCharsets.UTF_8)));
        Fingerprints.Check check =
                Fingerprints.check(root.resolve("absent-server.jar"), "0.8.0", (invisible, visible) -> true, jar);
        assertEquals(Fingerprints.NOT_SHIPPED, check.status());
        assertNull(check.problem());
    }

    @Test
    void everyManifestValueComparesAndAnyValueButCompareWarns() throws IOException {
        Path dir = Files.createDirectories(root.resolve("modes")).toRealPath();
        for (String mode : List.of("compare", "warn", "skip")) {
            jar(
                    dir.resolve(mode + ".jar"),
                    Map.of(
                            "manifest.json",
                            ("{\"Group\":\"Example\",\"Name\":\"" + mode + "\",\"HyinitChangedTargets\":\"" + mode
                                            + "\"}")
                                    .getBytes(StandardCharsets.UTF_8)));
        }
        ConfigCollector.Result result = ConfigCollector.collectMixinConfigs(
                ConfigCollector.serverConfig(root), List.of(dir), root.resolve("Hyinit.jar"), "0.6.0");
        assertEquals(
                Set.of(dir.resolve("compare.jar"), dir.resolve("warn.jar"), dir.resolve("skip.jar")),
                result.changedTargets());
        assertEquals(
                Set.of(
                        "warn.jar sets HyinitChangedTargets to \"warn\", which this Hyinit does not know."
                                + " It is treated as \"compare\", the only valid value.",
                        "skip.jar sets HyinitChangedTargets to \"skip\", which this Hyinit does not know."
                                + " It is treated as \"compare\", the only valid value."),
                Set.copyOf(result.warnings().stream()
                        .map(ConfigCollector.Problem::message)
                        .toList()));
    }
}
