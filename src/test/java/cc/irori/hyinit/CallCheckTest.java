package cc.irori.hyinit;

import static cc.irori.hyinit.TestJars.bytes;
import static cc.irori.hyinit.TestJars.jar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.irori.hyinit.mixin.MixinConditions;
import cc.irori.hyinit.util.VersionRange;
import java.io.IOException;
import java.lang.invoke.LambdaMetafactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;

class CallCheckTest {

    private static final String IF_HYTALE = "Lcc/irori/hyinit/api/IfHytale;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";

    @TempDir
    Path root;

    private Path server;
    private Path mod;

    private static ClassNode type(String name, String superName, String... interfaces) {
        ClassNode node = new ClassNode();
        node.version = Opcodes.V21;
        node.access = Opcodes.ACC_PUBLIC;
        node.name = name;
        node.superName = superName;
        node.interfaces.addAll(List.of(interfaces));
        return node;
    }

    private static ClassNode mixin(String name, String target) {
        ClassNode node = type(name, "java/lang/Object");
        node.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false)
                .visitArray("targets")
                .visit(null, target);
        return node;
    }

    private static MethodNode method(ClassNode owner, String name, AbstractInsnNode... instructions) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, "()V", null, null);
        for (AbstractInsnNode instruction : instructions) {
            method.instructions.add(instruction);
        }
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.maxStack = 8;
        method.maxLocals = 8;
        owner.methods.add(method);
        return method;
    }

    private static MethodInsnNode call(String owner, String name, String desc) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, owner, name, desc, false);
    }

    private static Map<String, byte[]> classes(ClassNode... nodes) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (ClassNode node : nodes) {
            entries.put(node.name + ".class", bytes(node));
        }
        return entries;
    }

    private static MixinConditions.Guard on(String version) {
        return MixinConditions.hytale(VersionRange.Version.parse(version));
    }

    private Set<CallCheck.Missing> scan(String version) throws IOException {
        try (CallCheck.Server jar = new CallCheck.Server(server)) {
            List<CallCheck.Missing> found = CallCheck.scan(jar, mod, on(version));
            Set<CallCheck.Missing> unique = new HashSet<>(found);
            assertEquals(found.size(), unique.size(), found.toString());
            return unique;
        }
    }

    @BeforeEach
    void buildJars() throws IOException {
        ClassNode target = type("example/Target", "java/lang/Object", "example/Api");
        method(target, "run");
        target.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "count", "I", null, null));
        ClassNode api = type("example/Api", "java/lang/Object");
        api.access |= Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT;
        api.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "api", "()V", null, null));
        ClassNode child = type("example/Child", "example/Target");
        ClassNode extension = type("example/Extension", "other/Base");
        server = jar(root.resolve("server.jar"), classes(target, api, child, extension));

        ClassNode applied = mixin("mod/MixinTarget", "example.Target");
        method(applied, "unique");
        method(
                applied,
                "handler",
                call("example/Target", "gone", "()V"),
                call("example/Child", "run", "()V"),
                call("example/Child", "run", "()I"),
                call("example/Child", "count", "()V"),
                new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "example/Child", "api", "()V", false),
                new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "example/Child", "hashCode", "()I", false),
                call("example/Target", "unique", "()V"),
                call("example/Extension", "inherited", "()V"),
                call("[Lexample/Target;", "clone", "()Ljava/lang/Object;"),
                call("other/Lib", "gone", "()V"),
                call("java/lang/String", "gone", "()V"),
                call("mod/Plain", "gone", "()V"),
                new FieldInsnNode(Opcodes.GETFIELD, "example/Child", "count", "I"),
                new FieldInsnNode(Opcodes.GETSTATIC, "example/Child", "run", "I"),
                new FieldInsnNode(Opcodes.GETSTATIC, "example/Target", "count", "J"),
                new TypeInsnNode(Opcodes.NEW, "example/Removed"));

        ClassNode skipped = mixin("mod/MixinSkipped", "example.Target");
        skipped.visitAnnotation(IF_HYTALE, false).visit("value", "<0.8.0");
        method(skipped, "legacy", call("example/Target", "skippedGone", "()V"));

        ClassNode refs = mixin("mod/MixinRefs", "example.Target");
        refs.superName = "example/GoneBase";
        refs.fields.add(new FieldNode(Opcodes.ACC_PRIVATE, "list", "[[Lexample/GoneField;", null, null));
        LabelNode start = new LabelNode();
        LabelNode end = new LabelNode();
        MethodNode run = method(
                refs,
                "run",
                start,
                new FieldInsnNode(Opcodes.GETSTATIC, "example/Target", "flag", "Z"),
                call("example/Target", "legacy", "()V"),
                new LdcInsnNode(Type.getObjectType("example/GoneConstant")),
                new InvokeDynamicInsnNode(
                        "get",
                        "()Ljava/lang/Runnable;",
                        new Handle(
                                Opcodes.H_INVOKESTATIC,
                                "java/lang/invoke/LambdaMetafactory",
                                "metafactory",
                                "()V",
                                false),
                        new Handle(Opcodes.H_INVOKESTATIC, "example/Target", "lambdaGone", "()V", false),
                        Type.getObjectType("example/GoneArgument")),
                end);
        run.tryCatchBlocks.add(new TryCatchBlockNode(start, end, end, "example/GoneException"));
        method(refs, "old", call("example/Target", "oldGone", "()V"))
                .visitAnnotation(IF_HYTALE, false)
                .visit("value", "<0.8.0");

        ClassNode plain = type("mod/Plain", "example/GoneBase");
        method(plain, "run", call("example/Target", "plainGone", "()V"));

        ClassNode oldOnly = type("mod/OldOnly", "java/lang/Object");
        oldOnly.visitAnnotation(IF_HYTALE, false).visit("value", "<0.8.0");
        method(oldOnly, "run", call("example/Target", "classGone", "()V"));

        Map<String, byte[]> entries = classes(applied, skipped, refs, plain, oldOnly);
        entries.put("manifest.json", "{\"Mixins\":[\"mod.mixins.json\"]}".getBytes(StandardCharsets.UTF_8));
        entries.put(
                "mod.mixins.json",
                "{\"package\":\"mod\",\"mixins\":[\"MixinTarget\",\"MixinSkipped\",\"MixinRefs\"]}"
                        .getBytes(StandardCharsets.UTF_8));
        entries.put("META-INF/versions/25/example/Ignored.class", bytes(type("example/Ignored", "example/GoneMeta")));
        mod = jar(root.resolve("mod.jar"), entries);
    }

    @Test
    void reportsEveryKindOfMissingReferenceOnce() throws IOException {
        assertEquals(
                Set.of(
                        new CallCheck.Missing("mod.MixinTarget", "example.Target", "gone()V", "call"),
                        new CallCheck.Missing("mod.MixinTarget", "example.Child", "run()I", "call"),
                        new CallCheck.Missing("mod.MixinTarget", "example.Child", "count()V", "call"),
                        new CallCheck.Missing("mod.MixinTarget", "example.Child", "run:I", "call"),
                        new CallCheck.Missing("mod.MixinTarget", "example.Target", "count:J", "call"),
                        new CallCheck.Missing("mod.MixinTarget", "example.Removed", null, "call"),
                        new CallCheck.Missing("mod.MixinRefs", "example.Target", "flag:Z", "call"),
                        new CallCheck.Missing("mod.MixinRefs", "example.Target", "legacy()V", "call"),
                        new CallCheck.Missing("mod.MixinRefs", "example.Target", "lambdaGone()V", "call"),
                        new CallCheck.Missing("mod.MixinRefs", "example.GoneBase", null, "call"),
                        new CallCheck.Missing("mod.MixinRefs", "example.GoneField", null, "call"),
                        new CallCheck.Missing("mod.MixinRefs", "example.GoneConstant", null, "call"),
                        new CallCheck.Missing("mod.MixinRefs", "example.GoneArgument", null, "call"),
                        new CallCheck.Missing("mod.MixinRefs", "example.GoneException", null, "call")),
                scan("0.8.0"));
    }

    @Test
    void conditionsDecideWhatIsScannedAndWhichMixinMembersExist() throws IOException {
        Set<CallCheck.Missing> newer = scan("0.8.0");
        Set<CallCheck.Missing> older = scan("0.7.7");

        Set<CallCheck.Missing> onlyOlder = new HashSet<>(older);
        onlyOlder.removeAll(newer);
        assertEquals(
                Set.of(
                        new CallCheck.Missing("mod.MixinSkipped", "example.Target", "skippedGone()V", "call"),
                        new CallCheck.Missing("mod.MixinRefs", "example.Target", "oldGone()V", "call")),
                onlyOlder);

        Set<CallCheck.Missing> onlyNewer = new HashSet<>(newer);
        onlyNewer.removeAll(older);
        assertEquals(Set.of(new CallCheck.Missing("mod.MixinRefs", "example.Target", "legacy()V", "call")), onlyNewer);
    }

    private static AnnotationVisitor shadowField(ClassNode owner, String name, String desc) {
        FieldNode field = new FieldNode(Opcodes.ACC_PRIVATE, name, desc, null, null);
        owner.fields.add(field);
        return field.visitAnnotation(SHADOW, true);
    }

    private static AnnotationVisitor shadowMethod(ClassNode owner, String name) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, "()V", null, null);
        owner.methods.add(method);
        return method.visitAnnotation(SHADOW, true);
    }

    @Test
    void shadowsMustExistInTheTargetOrComeFromAnotherMixin() throws IOException {
        ClassNode target = type("example/Shadowed", "example/ShadowBase");
        target.fields.add(new FieldNode(Opcodes.ACC_PRIVATE, "count", "I", null, null));
        target.fields.add(new FieldNode(Opcodes.ACC_PRIVATE, "renamed", "J", null, null));
        method(target, "run");
        method(target, "prefixed");
        ClassNode base = type("example/ShadowBase", "java/lang/Object");
        base.fields.add(new FieldNode(Opcodes.ACC_PROTECTED, "inherited", "I", null, null));
        method(base, "inheritedRun");
        server = jar(root.resolve("shadow-server.jar"), classes(target, base));

        ClassNode shadows = mixin("mod/MixinShadows", "example.Shadowed");
        shadowField(shadows, "count", "I");
        shadowField(shadows, "count", "J");
        shadowField(shadows, "gone", "I");
        shadowField(shadows, "inherited", "I");
        shadowField(shadows, "old", "J").visitArray("aliases").visit(null, "renamed");
        shadowField(shadows, "supplied", "Z");
        shadowField(shadows, "both", "Z");
        shadowField(shadows, "legacy", "Z").visitEnd();
        shadows.fields.getLast().visitAnnotation(IF_HYTALE, false).visit("value", "<0.8.0");
        shadowMethod(shadows, "run");
        shadowMethod(shadows, "vanished");
        shadowMethod(shadows, "inheritedRun");
        shadowMethod(shadows, "shadow$prefixed");
        shadowMethod(shadows, "shadow$prefixGone");
        shadowMethod(shadows, "own$prefixed").visit("prefix", "own$");
        shadowMethod(shadows, "suppliedRun");
        ClassNode supplier = mixin("mod/MixinSupplier", "example.Shadowed");
        supplier.fields.add(new FieldNode(Opcodes.ACC_PRIVATE, "supplied", "Z", null, null));
        shadowField(supplier, "both", "Z");
        method(supplier, "suppliedRun");
        ClassNode absent = mixin("mod/MixinAbsentTarget", "example.NotInServer");
        shadowField(absent, "gone", "I");

        Map<String, byte[]> entries = classes(shadows, supplier, absent);
        entries.put("manifest.json", "{\"Mixins\":[\"mod.mixins.json\"]}".getBytes(StandardCharsets.UTF_8));
        entries.put(
                "mod.mixins.json",
                "{\"package\":\"mod\",\"mixins\":[\"MixinShadows\",\"MixinSupplier\",\"MixinAbsentTarget\"]}"
                        .getBytes(StandardCharsets.UTF_8));
        mod = jar(root.resolve("shadow-mod.jar"), entries);

        Set<CallCheck.Missing> expected = Set.of(
                new CallCheck.Missing("mod.MixinShadows", "example.Shadowed", "count:J", "shadow"),
                new CallCheck.Missing("mod.MixinShadows", "example.Shadowed", "gone:I", "shadow"),
                new CallCheck.Missing("mod.MixinShadows", "example.Shadowed", "inherited:I", "shadow"),
                new CallCheck.Missing("mod.MixinShadows", "example.Shadowed", "both:Z", "shadow"),
                new CallCheck.Missing("mod.MixinShadows", "example.Shadowed", "vanished()V", "shadow"),
                new CallCheck.Missing("mod.MixinShadows", "example.Shadowed", "inheritedRun()V", "shadow"),
                new CallCheck.Missing("mod.MixinShadows", "example.Shadowed", "prefixGone()V", "shadow"),
                new CallCheck.Missing("mod.MixinSupplier", "example.Shadowed", "both:Z", "shadow"));
        assertEquals(expected, scan("0.8.0"));
        Set<CallCheck.Missing> older = new HashSet<>(expected);
        older.add(new CallCheck.Missing("mod.MixinShadows", "example.Shadowed", "legacy:Z", "shadow"));
        assertEquals(older, scan("0.7.7"));
    }

    private Set<CallCheck.Missing> scanPlugin(String version) throws IOException {
        try (CallCheck.Server jar = new CallCheck.Server(server)) {
            List<CallCheck.Missing> found = CallCheck.scanPlugin(jar, mod, on(version));
            Set<CallCheck.Missing> unique = new HashSet<>(found);
            assertEquals(found.size(), unique.size(), found.toString());
            return unique;
        }
    }

    @Test
    void pluginCodeIsCheckedWithoutTheListedMixinsAndWithItsConditions() throws IOException {
        Set<CallCheck.Missing> newer = Set.of(
                new CallCheck.Missing("mod.Plain", "example.GoneBase", null, "use"),
                new CallCheck.Missing("mod.Plain", "example.Target", "plainGone()V", "use"));
        assertEquals(newer, scanPlugin("0.8.0"));
        Set<CallCheck.Missing> older = new HashSet<>(newer);
        older.add(new CallCheck.Missing("mod.OldOnly", "example.Target", "classGone()V", "use"));
        assertEquals(older, scanPlugin("0.7.7"));
    }

    @Test
    void pluginCodeMayUseMembersThatItsOwnActiveMixinsAdd() throws IOException {
        ClassNode target = type("example/Target", "java/lang/Object");
        server = jar(root.resolve("added-server.jar"), classes(target));
        ClassNode adds = mixin("mod/MixinAdds", "example.Target");
        method(adds, "added");
        ClassNode skipped = mixin("mod/MixinAddsOld", "example.Target");
        skipped.visitAnnotation(IF_HYTALE, false).visit("value", "<0.8.0");
        method(skipped, "addedOld");
        ClassNode user = type("mod/User", "java/lang/Object");
        method(user, "run", call("example/Target", "added", "()V"), call("example/Target", "addedOld", "()V"));
        Map<String, byte[]> entries = classes(adds, skipped, user);
        entries.put("manifest.json", "{\"Mixins\":[\"mod.mixins.json\"]}".getBytes(StandardCharsets.UTF_8));
        entries.put(
                "mod.mixins.json",
                "{\"package\":\"mod\",\"mixins\":[\"MixinAdds\",\"MixinAddsOld\"]}".getBytes(StandardCharsets.UTF_8));
        mod = jar(root.resolve("added-mod.jar"), entries);
        assertEquals(
                Set.of(new CallCheck.Missing("mod.User", "example.Target", "addedOld()V", "use")), scanPlugin("0.8.0"));
        try (CallCheck.Server jar = new CallCheck.Server(server)) {
            assertEquals(
                    Set.of(
                            new CallCheck.Missing("mod.User", "example.Target", "added()V", "use"),
                            new CallCheck.Missing("mod.User", "example.Target", "addedOld()V", "use")),
                    Set.copyOf(CallCheck.analyze(jar, mod, on("0.8.0"), false).plugin()));
        }
    }

    @Test
    void classesOfARemovedHytalePackageAreMissingUnlessTheJarShipsThePackage() throws IOException {
        server = jar(root.resolve("package-server.jar"), classes(type("com/hypixel/hytale/Main", "java/lang/Object")));
        String gone = "com/hypixel/hytale/builtin/gone/";
        String shipped = "com/hypixel/hytale/shipped/";
        ClassNode user = type("mod/User", gone + "Base");
        method(
                user,
                "run",
                call(gone + "Asset", "load", "()V"),
                call(shipped + "Own", "load", "()V"),
                call(shipped + "Other", "load", "()V"),
                call("other/lib/Gone", "load", "()V"));
        ClassNode mixin = mixin("mod/MixinMain", "com.hypixel.hytale.Main");
        method(mixin, "handler", call(gone + "Asset", "load", "()V"));
        Map<String, byte[]> entries = classes(user, mixin, type(shipped + "Own", "java/lang/Object"));
        entries.put("manifest.json", "{\"Mixins\":[\"mod.mixins.json\"]}".getBytes(StandardCharsets.UTF_8));
        entries.put(
                "mod.mixins.json", "{\"package\":\"mod\",\"mixins\":[\"MixinMain\"]}".getBytes(StandardCharsets.UTF_8));
        mod = jar(root.resolve("package-mod.jar"), entries);

        assertEquals(
                Set.of(
                        new CallCheck.Missing("mod.User", "com.hypixel.hytale.builtin.gone.Base", null, "use"),
                        new CallCheck.Missing("mod.User", "com.hypixel.hytale.builtin.gone.Asset", null, "use")),
                scanPlugin("0.8.0"));
        assertEquals(
                Set.of(new CallCheck.Missing("mod.MixinMain", "com.hypixel.hytale.builtin.gone.Asset", null, "call")),
                scan("0.8.0"));
    }

    private static void member(ClassNode owner, int access, String name) {
        MethodNode method = new MethodNode(access | Opcodes.ACC_STATIC, name, "()V", null, null);
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.maxLocals = 1;
        owner.methods.add(method);
    }

    @Test
    void membersTheUserMayNoLongerAccessAreReportedAsChanged() throws IOException {
        ClassNode target = type("example/Target", "java/lang/Object");
        target.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "inputs", "I", null, null));
        target.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "constant", "I", null, null));
        target.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "flipped", "I", null, null));
        member(target, Opcodes.ACC_PRIVATE, "hidden");
        member(target, 0, "packaged");
        member(target, Opcodes.ACC_PROTECTED, "guarded");
        member(target, Opcodes.ACC_PRIVATE, "opened");
        member(target, Opcodes.ACC_PUBLIC, "open");
        ClassNode closed = type("example/Closed", "java/lang/Object");
        closed.access = 0;
        member(closed, Opcodes.ACC_PUBLIC, "open");
        server = jar(root.resolve("access-server.jar"), classes(target, closed));

        AbstractInsnNode[] uses = {
            new FieldInsnNode(Opcodes.GETFIELD, "example/Target", "inputs", "I"),
            new FieldInsnNode(Opcodes.GETFIELD, "example/Target", "constant", "I"),
            call("example/Target", "hidden", "()V"),
            call("example/Target", "packaged", "()V"),
            call("example/Target", "guarded", "()V"),
            call("example/Target", "opened", "()V"),
            call("example/Target", "open", "()V"),
            call("example/Closed", "open", "()V")
        };
        ClassNode plain = type("mod/Plain", "java/lang/Object");
        MethodNode run = method(plain, "run");
        ClassNode child = type("mod/Child", "example/Target");
        MethodNode childRun = method(child, "run");
        ClassNode own = mixin("mod/MixinTarget", "example.Target");
        MethodNode handler = method(own, "handler");
        member(own, Opcodes.ACC_PUBLIC, "opened");
        for (AbstractInsnNode use : uses) {
            run.instructions.insert(use.clone(Map.of()));
            childRun.instructions.insert(use.clone(Map.of()));
            handler.instructions.insert(use.clone(Map.of()));
        }
        run.instructions.insert(new FieldInsnNode(Opcodes.PUTFIELD, "example/Target", "constant", "I"));
        run.instructions.insert(new FieldInsnNode(Opcodes.GETFIELD, "example/Target", "flipped", "I"));
        run.instructions.insert(new FieldInsnNode(Opcodes.GETSTATIC, "example/Target", "flipped", "I"));
        ClassNode other = mixin("mod/MixinOther", "java.lang.Object");
        method(other, "handler", call("example/Target", "hidden", "()V"));
        Map<String, byte[]> entries = classes(plain, child, own, other);
        entries.put("manifest.json", "{\"Mixins\":[\"mod.mixins.json\"]}".getBytes(StandardCharsets.UTF_8));
        entries.put(
                "mod.mixins.json",
                "{\"package\":\"mod\",\"mixins\":[\"MixinTarget\",\"MixinOther\"]}".getBytes(StandardCharsets.UTF_8));
        mod = jar(root.resolve("access-mod.jar"), entries);

        assertEquals(
                Set.of(
                        new CallCheck.Missing("mod.Plain", "example.Target", "inputs:I", "use", "changed"),
                        new CallCheck.Missing("mod.Plain", "example.Target", "constant:I", "use", "changed"),
                        new CallCheck.Missing("mod.Plain", "example.Target", "flipped:I", "use", "changed"),
                        new CallCheck.Missing("mod.Plain", "example.Target", "hidden()V", "use", "changed"),
                        new CallCheck.Missing("mod.Plain", "example.Target", "packaged()V", "use", "changed"),
                        new CallCheck.Missing("mod.Plain", "example.Target", "guarded()V", "use", "changed"),
                        new CallCheck.Missing("mod.Plain", "example.Closed", "open()V", "use", "changed"),
                        new CallCheck.Missing("mod.Child", "example.Target", "inputs:I", "use", "changed"),
                        new CallCheck.Missing("mod.Child", "example.Target", "hidden()V", "use", "changed"),
                        new CallCheck.Missing("mod.Child", "example.Target", "packaged()V", "use", "changed"),
                        new CallCheck.Missing("mod.Child", "example.Closed", "open()V", "use", "changed")),
                scanPlugin("0.8.0"));
        assertEquals(
                Set.of(new CallCheck.Missing("mod.MixinOther", "example.Target", "hidden()V", "call", "changed")),
                scan("0.8.0"));
        assertEquals(
                "mod.jar uses 1 member(s) that Hytale 0.8.0 does not let it access. The first is"
                        + " example.Target.inputs:I, used by mod.Plain. It fails when mod.Plain is used.",
                Fingerprints.codeMessage(
                        "mod.jar",
                        List.of(new CallCheck.Missing("mod.Plain", "example.Target", "inputs:I", "use", "changed")),
                        "0.8.0",
                        null));
    }

    private static ClassNode iface(String name, String... interfaces) {
        ClassNode node = type(name, "java/lang/Object", interfaces);
        node.access |= Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT;
        return node;
    }

    private static void declare(ClassNode owner, int access, String name, String desc) {
        owner.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | access, name, desc, null, null));
    }

    private static final Handle METAFACTORY = new Handle(
            Opcodes.H_INVOKESTATIC,
            "java/lang/invoke/LambdaMetafactory",
            "metafactory",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                    + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;"
                    + "Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
            false);

    private static InvokeDynamicInsnNode lambda(String name, String made, String desc) {
        return new InvokeDynamicInsnNode(
                name,
                "()L" + made + ";",
                METAFACTORY,
                Type.getMethodType(desc),
                new Handle(Opcodes.H_INVOKESTATIC, "mod/Lambdas", "body", desc, false),
                Type.getMethodType(desc));
    }

    private static InvokeDynamicInsnNode alternative(String made, String desc, String marker, String bridge) {
        InvokeDynamicInsnNode plain = lambda("size", made, desc);
        List<Object> arguments = new ArrayList<>(List.of(plain.bsmArgs));
        arguments.add(LambdaMetafactory.FLAG_MARKERS | (bridge == null ? 0 : LambdaMetafactory.FLAG_BRIDGES));
        arguments.add(1);
        arguments.add(Type.getObjectType(marker));
        if (bridge != null) {
            arguments.add(1);
            arguments.add(Type.getMethodType(bridge));
        }
        return new InvokeDynamicInsnNode(
                plain.name,
                plain.desc,
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "java/lang/invoke/LambdaMetafactory",
                        "altMetafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "[Ljava/lang/Object;)Ljava/lang/invoke/CallSite;",
                        false),
                arguments.toArray());
    }

    @Test
    void reportsHytaleAbstractMethodsThatPluginClassesAndLambdasDoNotImplement() throws IOException {
        ClassNode gen = iface("example/Gen");
        declare(gen, Opcodes.ACC_ABSTRACT, "generate", "(I)V");
        declare(gen, 0, "helper", "()V");
        ClassNode withDefault = iface("example/WithDefault", "example/Gen");
        declare(withDefault, 0, "generate", "(I)V");
        ClassNode reabstract = iface("example/Reabstract", "example/WithDefault");
        declare(reabstract, Opcodes.ACC_ABSTRACT, "generate", "(I)V");
        ClassNode sized = iface("example/Sized");
        declare(sized, Opcodes.ACC_ABSTRACT, "size", "()I");
        ClassNode base = type("example/Base", "java/lang/Object", "example/Gen");
        base.access |= Opcodes.ACC_ABSTRACT;
        declare(base, Opcodes.ACC_ABSTRACT, "base", "()V");
        ClassNode marked = iface("example/Marked");
        declare(marked, Opcodes.ACC_ABSTRACT, "mark", "()V");
        ClassNode empty = iface("example/Empty");
        ClassNode serverBundled = type("example/Bundled", "java/lang/Object", "example/Gen");
        declare(serverBundled, 0, "generate", "(I)V");
        server = jar(
                root.resolve("hierarchy-server.jar"),
                classes(gen, withDefault, reabstract, sized, base, marked, empty, serverBundled));

        ClassNode renamed = type("mod/Renamed", "java/lang/Object", "example/Gen");
        declare(renamed, 0, "generate", "(J)V");
        ClassNode good = type("mod/Good", "java/lang/Object", "example/Gen");
        declare(good, 0, "generate", "(I)V");
        ClassNode partial = type("mod/Partial", "java/lang/Object", "example/Gen");
        partial.access |= Opcodes.ACC_ABSTRACT;
        ClassNode completed = type("mod/Completed", "mod/Partial");
        declare(completed, 0, "generate", "(I)V");
        ClassNode incomplete = type("mod/Incomplete", "mod/Partial");
        ClassNode statics = type("mod/Statics", "java/lang/Object", "example/Gen");
        declare(statics, Opcodes.ACC_STATIC, "generate", "(I)V");
        ClassNode viaDefault = type("mod/ViaDefault", "java/lang/Object", "example/WithDefault");
        ClassNode viaReabstract = type("mod/ViaReabstract", "java/lang/Object", "example/Reabstract");
        ClassNode fromJdk = type("mod/FromJdk", "java/util/ArrayList", "example/Sized");
        ClassNode unresolved = type("mod/Unresolved", "other/Lib", "example/Gen");
        ClassNode subclass = type("mod/Subclass", "example/Base");
        declare(subclass, 0, "generate", "(I)V");
        ClassNode bundled = type("example/Bundled", "java/lang/Object", "example/Gen");
        ClassNode older = type("mod/Older", "java/lang/Object", "example/Gen");
        older.visitAnnotation(IF_HYTALE, false).visit("value", "<0.8.0");
        ClassNode lambdas = type("mod/Lambdas", "java/lang/Object");
        method(lambdas, "good", lambda("generate", "example/Gen", "(I)V"));
        method(lambdas, "stale", lambda("generate", "example/Gen", "(J)V"));
        method(lambdas, "bridged", alternative("example/Sized", "()J", "example/Empty", "()I"));
        method(lambdas, "marked", alternative("example/Sized", "()I", "example/Marked", null));
        ClassNode mixinGen = mixin("mod/MixinGen", "example.Bundled");
        mixinGen.interfaces.add("example/Gen");
        Map<String, byte[]> entries = classes(
                renamed,
                good,
                partial,
                completed,
                incomplete,
                statics,
                viaDefault,
                viaReabstract,
                fromJdk,
                unresolved,
                subclass,
                older,
                lambdas,
                bundled,
                mixinGen);
        entries.put("manifest.json", "{\"Mixins\":[\"mod.mixins.json\"]}".getBytes(StandardCharsets.UTF_8));
        entries.put(
                "mod.mixins.json", "{\"package\":\"mod\",\"mixins\":[\"MixinGen\"]}".getBytes(StandardCharsets.UTF_8));
        mod = jar(root.resolve("hierarchy-mod.jar"), entries);

        Set<CallCheck.Missing> expected = Set.of(
                new CallCheck.Missing("mod.Renamed", "example.Gen", "generate(I)V", "implement"),
                new CallCheck.Missing("mod.Renamed", "mod.Renamed", "generate(J)V", "override"),
                new CallCheck.Missing("mod.Incomplete", "example.Gen", "generate(I)V", "implement"),
                new CallCheck.Missing("mod.Statics", "example.Gen", "generate(I)V", "implement"),
                new CallCheck.Missing("mod.ViaReabstract", "example.Reabstract", "generate(I)V", "implement"),
                new CallCheck.Missing("mod.Subclass", "example.Base", "base()V", "implement"),
                new CallCheck.Missing("mod.Lambdas", "example.Gen", "generate(I)V", "implement"),
                new CallCheck.Missing("mod.Lambdas", "example.Marked", "mark()V", "implement"));
        assertEquals(expected, scanPlugin("0.8.0"));
        Set<CallCheck.Missing> older077 = new HashSet<>(expected);
        older077.add(new CallCheck.Missing("mod.Older", "example.Gen", "generate(I)V", "implement"));
        assertEquals(older077, scanPlugin("0.7.7"));
        assertEquals(Set.of(), scan("0.8.0"));
    }

    @Test
    void aServerOwnsOnlyThePackagesOfItsClasses() throws IOException {
        Path jar = jar(
                root.resolve("packages.jar"),
                classes(type("example/Target", "java/lang/Object"), type("Root", "java/lang/Object")));
        try (CallCheck.Server packages = new CallCheck.Server(jar)) {
            assertTrue(packages.owns("example/Gone"));
            assertTrue(packages.owns("AlsoRoot"));
            assertFalse(packages.owns("example/sub/Gone"));
            assertFalse(packages.owns("exampleother/Gone"));
            assertFalse(packages.owns("java/lang/String"));
        }
    }
}
