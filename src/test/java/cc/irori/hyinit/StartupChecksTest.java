package cc.irori.hyinit;

import static cc.irori.hyinit.TestJars.textJar;
import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.irori.hyinit.mixin.MixinConditions;
import cc.irori.hyinit.shared.HyinitDiagnostics;
import cc.irori.hyinit.util.VersionRange;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

class StartupChecksTest {

    @TempDir
    Path root;

    @Test
    @SuppressWarnings("unchecked")
    void aNormalStartChecksOnlyJarsThatSetHyinitChangedTargets() throws IOException {
        Path earlyDir = Files.createDirectories(root.resolve("earlyplugins")).toRealPath();
        Path server = textJar(root.resolve("server.jar"), Map.of("example/Data.txt", "x"));
        Path asked = mod(earlyDir, "Asked", ",\"HyinitChangedTargets\":\"compare\"");
        Path unasked = mod(earlyDir, "Unasked", "");
        ConfigCollector.Result result = ConfigCollector.collectMixinConfigs(
                ConfigCollector.serverConfig(earlyDir.getParent()),
                List.of(earlyDir),
                earlyDir.getParent().resolve("Hyinit.jar"),
                "0.6.0");
        MixinConditions.Guard guard = MixinConditions.hytale(VersionRange.Version.parse("0.8.0"));

        LaunchChecks.Findings normal = new LaunchChecks.Findings(new ArrayList<>(), new ArrayList<>());
        LaunchChecks.changedTargets(
                new LaunchChecks.CheckRun(server, "0.8.0", null, false, Set.of()),
                result,
                guard,
                List.of(asked, unasked),
                normal);
        assertEquals(List.of("checks-asked.jar"), checkedJars());
        assertEquals(
                List.of("checks-asked.jar sets HyinitChangedTargets but has no fingerprints."
                        + " Build it with --write-fingerprints."),
                normal.warnings());
        List<Map<String, Object>> problems =
                (List<Map<String, Object>>) HyinitDiagnostics.snapshot().get("problems");
        assertEquals(
                List.of(),
                problems.stream()
                        .filter(problem -> "checks-unasked.jar".equals(problem.get("source")))
                        .toList());

        LaunchChecks.Findings checking = new LaunchChecks.Findings(new ArrayList<>(), new ArrayList<>());
        LaunchChecks.changedTargets(
                new LaunchChecks.CheckRun(server, "0.8.0", null, true, Set.of()),
                result,
                guard,
                List.of(asked, unasked),
                checking);
        assertEquals(List.of("checks-asked.jar", "checks-unasked.jar"), checkedJars());
    }

    @Test
    void aMissingMemberAMixinCallsIsReportedWithItsPluginId() throws IOException {
        Path earlyDir = Files.createDirectories(root.resolve("skipcall").resolve("earlyplugins"))
                .toRealPath();
        ClassNode target = new ClassNode();
        target.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "example/Target", null, "java/lang/Object", null);
        Path server = TestJars.jar(
                root.resolve("skipcall-server.jar"), Map.of("example/Target.class", TestJars.bytes(target)));
        ClassNode mixin = new ClassNode();
        mixin.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "example/calls/MixinCalls", null, "java/lang/Object", null);
        mixin.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false)
                .visitArray("targets")
                .visit(null, "example.Target");
        MethodNode handler = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "handler", "()V", null, null);
        handler.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "example/Target", "gone", "()V", false));
        handler.instructions.add(new InsnNode(Opcodes.RETURN));
        mixin.methods.add(handler);
        Path jar = TestJars.jar(
                earlyDir.resolve("checks-calls.jar"),
                Map.of(
                        "manifest.json",
                        ("{\"Group\":\"Example\",\"Name\":\"Calls\",\"Version\":\"1.0.0\","
                                        + "\"Mixins\":[\"calls.mixins.json\"],\"HyinitChangedTargets\":\"compare\"}")
                                .getBytes(StandardCharsets.UTF_8),
                        "calls.mixins.json",
                        "{\"package\":\"example.calls\",\"mixins\":[\"MixinCalls\"]}".getBytes(StandardCharsets.UTF_8),
                        Fingerprints.ENTRY,
                        ("{\"format\":1,\"servers\":{\"0.8.0\":{\"mixins\":{\"example.calls.MixinCalls\":[]},"
                                        + "\"methods\":{},\"fields\":{}}}}")
                                .getBytes(StandardCharsets.UTF_8),
                        "example/calls/MixinCalls.class",
                        TestJars.bytes(mixin)));
        ConfigCollector.Result result = ConfigCollector.collectMixinConfigs(
                ConfigCollector.serverConfig(earlyDir.getParent()),
                List.of(earlyDir),
                earlyDir.getParent().resolve("Hyinit.jar"),
                "0.6.0");
        MixinConditions.Guard guard = MixinConditions.hytale(VersionRange.Version.parse("0.8.0"));

        LaunchChecks.Findings findings = new LaunchChecks.Findings(new ArrayList<>(), new ArrayList<>());
        LaunchChecks.changedTargets(
                new LaunchChecks.CheckRun(server, "0.8.0", null, false, Set.of()),
                result,
                guard,
                List.of(jar),
                findings);
        assertEquals(
                List.of(Map.of(
                        "pluginId", "Example:Calls",
                        "mixin", "example.calls.MixinCalls",
                        "member", "gone()V",
                        "status", "missing")),
                findings.details().stream()
                        .map(detail -> Map.of(
                                "pluginId", detail.get("pluginId"),
                                "mixin", detail.get("mixin"),
                                "member", detail.get("member"),
                                "status", detail.get("status")))
                        .toList());
    }

    @Test
    void checkMixinsAlsoChecksThePluginCodeOfEarlyPluginJars() throws IOException {
        Path earlyDir = Files.createDirectories(root.resolve("code").resolve("earlyplugins"))
                .toRealPath();
        ClassNode target = new ClassNode();
        target.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "example/Target", null, "java/lang/Object", null);
        Path server =
                TestJars.jar(root.resolve("code-server.jar"), Map.of("example/Target.class", TestJars.bytes(target)));
        ClassNode plugin = new ClassNode();
        plugin.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "example/code/Plugin", null, "java/lang/Object", null);
        MethodNode run = new MethodNode(Opcodes.ACC_PUBLIC, "run", "()V", null, null);
        run.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "example/Target", "gone", "()V", false));
        run.instructions.add(new InsnNode(Opcodes.RETURN));
        plugin.methods.add(run);
        Path jar = TestJars.jar(
                earlyDir.resolve("checks-code.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Group\":\"Example\",\"Name\":\"Code\",\"Version\":\"1.0.0\"}"
                                .getBytes(StandardCharsets.UTF_8),
                        "example/code/Plugin.class",
                        TestJars.bytes(plugin)));
        ConfigCollector.Result result = ConfigCollector.collectMixinConfigs(
                ConfigCollector.serverConfig(earlyDir.getParent()),
                List.of(earlyDir),
                earlyDir.getParent().resolve("Hyinit.jar"),
                "0.6.0");
        MixinConditions.Guard guard = MixinConditions.hytale(VersionRange.Version.parse("0.8.0"));

        LaunchChecks.Findings checking = new LaunchChecks.Findings(new ArrayList<>(), new ArrayList<>());
        LaunchChecks.changedTargets(
                new LaunchChecks.CheckRun(server, "0.8.0", null, true, Set.of()),
                result,
                guard,
                List.of(jar),
                checking);
        assertEquals(
                List.of("checks-code.jar uses 1 member(s) that Hytale 0.8.0 does not have. The first is"
                        + " example.Target.gone()V, used by example.code.Plugin. It fails when example.code.Plugin"
                        + " is used."),
                checking.warnings());

        LaunchChecks.Findings withCheckMods = new LaunchChecks.Findings(new ArrayList<>(), new ArrayList<>());
        LaunchChecks.changedTargets(
                new LaunchChecks.CheckRun(server, "0.8.0", null, true, Set.of(jar)),
                result,
                guard,
                List.of(jar),
                withCheckMods);
        assertEquals(List.of(), withCheckMods.warnings());
    }

    @SuppressWarnings("unchecked")
    private static List<Object> checkedJars() {
        List<Map<String, Object>> checks =
                (List<Map<String, Object>>) HyinitDiagnostics.snapshot().get("fingerprintChecks");
        return checks.stream().map(check -> check.get("jar")).toList();
    }

    private static Path mod(Path earlyDir, String name, String extra) throws IOException {
        return mod(earlyDir, name, extra, null);
    }

    private static Path mod(Path earlyDir, String name, String extra, String fingerprints) throws IOException {
        String config = name.toLowerCase() + ".mixins.json";
        Map<String, String> entries = new HashMap<>();
        entries.put(
                "manifest.json",
                "{\"Group\":\"Example\",\"Name\":\"" + name + "\",\"Version\":\"1.0.0\",\"Mixins\":[\"" + config + "\"]"
                        + extra + "}");
        entries.put(config, "{\"package\":\"example." + name.toLowerCase() + "\",\"mixins\":[]}");
        if (fingerprints != null) {
            entries.put(Fingerprints.ENTRY, fingerprints);
        }
        return textJar(earlyDir.resolve("checks-" + name.toLowerCase() + ".jar"), entries);
    }
}
