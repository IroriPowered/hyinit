package cc.irori.hyinit.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.irori.hyinit.ConfigCollector;
import cc.irori.hyinit.shared.HyinitDiagnostics;
import cc.irori.hyinit.util.VersionRange;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

class MixinConditionsTest {

    private static final String IF_HYTALE = "Lcc/irori/hyinit/api/IfHytale;";
    private static final String IF_PLUGIN = "Lcc/irori/hyinit/api/IfPlugin;";
    private static final String UNLESS_PLUGIN = "Lcc/irori/hyinit/api/UnlessPlugin;";

    private static AnnotationNode ifHytale(String range) {
        AnnotationNode node = new AnnotationNode(IF_HYTALE);
        node.visit("value", range);
        return node;
    }

    private static AnnotationNode ifPlugin(String id) {
        AnnotationNode node = new AnnotationNode(IF_PLUGIN);
        node.visit("value", id);
        return node;
    }

    private static AnnotationNode plugin(String annotation, String id, String version) {
        AnnotationNode node = new AnnotationNode(annotation);
        node.visit("value", id);
        node.visit("version", version);
        return node;
    }

    private static ClassNode mixin(AnnotationNode... annotations) {
        ClassNode node = new ClassNode();
        node.name = "example/Mixin";
        node.superName = "java/lang/Object";
        node.invisibleAnnotations = List.of(annotations);
        return node;
    }

    private static MixinConditions.Guard on(String version) {
        return MixinConditions.hytale(VersionRange.Version.parse(version));
    }

    private static MixinConditions.Context context(String hytaleVersion) {
        return new MixinConditions.Context("HytaleServer.jar", hytaleVersion, Map.of("Ex:Lib", "1.4.0"));
    }

    private static int problems() {
        return ((List<?>) HyinitDiagnostics.snapshot().get("problems")).size();
    }

    @Test
    void applyingKeepsOnlyMembersWhoseConditionsPass() {
        ClassNode node = mixin();
        MethodNode old = new MethodNode(Opcodes.ACC_PRIVATE, "old", "()V", null, null);
        old.invisibleAnnotations = List.of(ifHytale("<0.8.0"));
        MethodNode plain = new MethodNode(Opcodes.ACC_PRIVATE, "plain", "()V", null, null);
        MethodNode visible = new MethodNode(Opcodes.ACC_PRIVATE, "visible", "()V", null, null);
        visible.visibleAnnotations = List.of(ifHytale("<0.8.0"));
        node.methods.addAll(List.of(old, plain, visible));
        FieldNode current = new FieldNode(Opcodes.ACC_PRIVATE, "current", "I", null, null);
        current.invisibleAnnotations = List.of(ifHytale(">=0.8.0"));
        FieldNode legacy = new FieldNode(Opcodes.ACC_PRIVATE, "legacy", "I", null, null);
        legacy.invisibleAnnotations = List.of(ifHytale("<0.8.0"));
        node.fields.addAll(List.of(current, legacy));

        ClassNode copy = MixinConditions.applying(node, on("0.8.0"));

        assertEquals(
                List.of("plain"),
                copy.methods.stream().map(method -> method.name).toList());
        assertEquals(
                List.of("current"),
                copy.fields.stream().map(field -> field.name).toList());
        assertEquals(3, node.methods.size());
        assertEquals(2, node.fields.size());
        assertEquals(node.name, copy.name);
    }

    @Test
    void theWriterGuardFollowsHytaleRangesAndIgnoresPlugins() {
        MixinConditions.Guard guard = on("0.8.0-pre.6");
        assertTrue(guard.passes(null, null));
        assertFalse(guard.passes(List.of(ifHytale(">=0.7.7")), null));
        assertTrue(guard.passes(List.of(ifHytale(">=0.7.7 || >=0.8.0-pre.1")), null));
        assertFalse(guard.passes(null, List.of(ifHytale("<0.8.0-pre.1"))));
        assertFalse(guard.passes(List.of(ifHytale(">=0.8.0-pre.1"), ifHytale("<0.8.0-pre.6")), null));
        assertFalse(guard.passes(List.of(ifHytale("not a range")), null));
        assertTrue(guard.passes(List.of(ifHytale("")), null));
        assertTrue(guard.passes(List.of(ifPlugin("Ex:Gone")), null));
        assertFalse(MixinConditions.hytale(null).passes(List.of(ifHytale("*")), null));
    }

    @Test
    void hytaleRangesFollowHytalesPreReleaseRule() {
        MixinConditions.Evaluator evaluator = new MixinConditions.Evaluator(context("0.9.0-pre.1.1"));
        for (String range : List.of("0.8.x", ">=0.8.0 <0.9.0", "<0.9.0", ">=0.8.0")) {
            assertEquals("@IfHytale " + range, evaluator.failing(List.of(ifHytale(range)), null, "m.A", "a.jar"));
        }
        assertNull(evaluator.failing(List.of(ifHytale(">=0.8.0 || >=0.9.0-0")), null, "m.A", "a.jar"));
    }

    @Test
    void aJarWhoseClassRangesAllMissTheVersionWarnsOnce() {
        int before = problems();
        Map<String, Map<String, Integer>> ranges = new LinkedHashMap<>();
        ranges.put("both.jar", Map.of("<0.8.0", 2, ">=0.9.0", 3));
        ranges.put("one.jar", Map.of("<0.8.0", 1, ">=0.8.0-pre.1", 1));
        MixinConditions.warnNoVersionMatches(ranges, Set.of(), VersionRange.Version.parse("0.8.1"), "0.8.1");
        assertEquals(before + 1, problems());
        Map<?, ?> problem = (Map<?, ?>) ((List<?>) HyinitDiagnostics.snapshot().get("problems")).getLast();
        assertEquals("both.jar", problem.get("source"));
        String message = (String) problem.get("message");
        assertTrue(
                message.startsWith("No @IfHytale range on the Mixin classes of both.jar matches Hytale 0.8.1"),
                message);
        assertTrue(message.contains("\"<0.8.0\" (2)") && message.contains("\">=0.9.0\" (3)"), message);
        MixinConditions.warnNoVersionMatches(ranges, Set.of(), null, "dev build");
        assertEquals(before + 1, problems());
    }

    @Test
    void aJarWithAnUnrangedMixinClassDoesNotWarnWhenItsRangesMiss() {
        int before = problems();
        Map<String, Map<String, Integer>> ranges = new LinkedHashMap<>();
        ranges.put("fixes.jar", Map.of("<0.9.0-0", 6));
        MixinConditions.warnNoVersionMatches(
                ranges, Set.of("fixes.jar"), VersionRange.Version.parse("0.9.0-pre.1"), "0.9.0-pre.1");
        assertEquals(before, problems());
    }

    @Test
    void theStartupGuardEvaluatesPluginsAndStaysQuiet() {
        int before = problems();
        MixinConditions.Guard guard = MixinConditions.guard(context("0.8.0"));
        assertTrue(guard.passes(List.of(ifHytale(">=0.8.0"), ifPlugin("Ex:Lib")), null));
        assertFalse(guard.passes(List.of(ifHytale(">=0.8.0"), ifPlugin("Ex:Gone")), null));
        assertFalse(guard.passes(List.of(ifHytale(">=0.8.0"), ifHytale("<0.8.0")), null));
        assertFalse(guard.passes(List.of(ifHytale("not a range")), null));
        MixinConditions.Guard unknown = MixinConditions.guard(context(null));
        assertFalse(unknown.passes(List.of(ifHytale("*")), null));
        assertTrue(unknown.passes(List.of(ifPlugin("Ex:Lib")), null));
        assertEquals(before, problems());
    }

    @Test
    void anInvalidRangeWarnsOnceAndKeepsTheReleasedDecision() {
        MixinConditions.Evaluator evaluator = new MixinConditions.Evaluator(context("0.8.0"));
        Map<AnnotationNode, String> invalid = new LinkedHashMap<>();
        invalid.put(ifHytale("not a range"), "The @IfHytale range \"not a range\" on");
        invalid.put(plugin(IF_PLUGIN, "Ex:Lib", "1.4.1"), "The @IfPlugin range \"1.4.1\" for Ex:Lib on");
        invalid.put(plugin(UNLESS_PLUGIN, "Ex:Lib", "1.4.1"), "The @UnlessPlugin range \"1.4.1\" for Ex:Lib on");
        invalid.forEach((annotation, start) -> {
            boolean kept = start.startsWith("The @UnlessPlugin");
            for (String where : List.of("m.A", "m.A.handler")) {
                int before = problems();
                String failed = evaluator.failing(List.of(annotation), null, where, "a.jar");
                assertEquals(kept, failed == null, start + " " + where);
                evaluator.failing(List.of(annotation), null, where, "a.jar");
                assertEquals(before + 1, problems(), start + " " + where);
                assertEquals(
                        start + " " + where + " of a.jar is not a valid version range, so " + where + " is "
                                + (kept ? "kept" : "skipped") + ". Update a.jar." + ConfigCollector.NEXT_MINOR_STOPS,
                        lastProblem());
            }
        });
        assertNull(evaluator.failing(List.of(ifPlugin("Ex:Lib")), null, "m.A", "a.jar"));
        assertNull(evaluator.failing(List.of(ifHytale("")), null, "m.A", "a.jar"));
    }

    @Test
    void pluginIdsFollowHytaleAndOthersWarnAndKeepTheReleasedDecision() {
        MixinConditions.Evaluator evaluator = new MixinConditions.Evaluator(context("0.8.0"));
        for (String id : List.of(":Lib", "Ex:Lib ", " Ex:Lib")) {
            int before = problems();
            assertEquals(
                    "@IfPlugin " + id, evaluator.failing(List.of(plugin(IF_PLUGIN, id, "*")), null, "m.A", "a.jar"));
            assertNull(evaluator.failing(List.of(plugin(UNLESS_PLUGIN, id, "*")), null, "m.A", "a.jar"));
            assertEquals(before, problems(), id);
        }
        for (String annotation : List.of(IF_PLUGIN, UNLESS_PLUGIN)) {
            boolean required = annotation.equals(IF_PLUGIN);
            String kind = required ? "@IfPlugin" : "@UnlessPlugin";
            for (String id : List.of("", "ExLib", "Ex:Lib:1", "Ex:")) {
                int before = problems();
                String failed = evaluator.failing(List.of(plugin(annotation, id, "*")), null, "m.A", "a.jar");
                assertEquals(required, failed != null, kind + " \"" + id + "\"");
                assertEquals(before + 1, problems(), kind + " \"" + id + "\"");
                assertEquals(
                        "The " + kind + " plugin ID \"" + id + "\" on m.A of a.jar is not a Group:Name ID, so m.A is "
                                + (required ? "skipped" : "kept") + ". Update a.jar."
                                + ConfigCollector.NEXT_MINOR_STOPS,
                        lastProblem());
            }
        }
        MixinConditions.Evaluator quiet = new MixinConditions.Evaluator(context("0.8.0"), true);
        int before = problems();
        assertEquals("@IfPlugin ExLib", quiet.failing(List.of(ifPlugin("ExLib")), null, "m.A", "a.jar"));
        assertEquals(before, problems());
    }

    private static String lastProblem() {
        List<?> problems = (List<?>) HyinitDiagnostics.snapshot().get("problems");
        return String.valueOf(((Map<?, ?>) problems.getLast()).get("message"));
    }

    @Test
    void anUnknownHytaleVersionFailsEveryRangeAndWarnsOnce() {
        for (String version : new String[] {null, "dev build"}) {
            MixinConditions.Evaluator evaluator = new MixinConditions.Evaluator(context(version));
            int before = problems();
            assertEquals("@IfHytale *", evaluator.failing(List.of(ifHytale("*")), null, "m.A", "a.jar"));
            assertEquals("@IfHytale >=0.1.0", evaluator.failing(List.of(ifHytale(">=0.1.0")), null, "m.B", "a.jar"));
            assertNull(evaluator.failing(List.of(ifPlugin("Ex:Lib")), null, "m.C", "a.jar"));
            assertEquals(before + 1, problems(), String.valueOf(version));
        }
    }

    @Test
    void theSummaryCountsMixinsHandlersAndFieldsWithoutNamingThem() {
        MixinConditions.Skip whole =
                new MixinConditions.Skip("m.A", null, false, "a.jar", MixinConditions.Kind.CONDITION, "@IfHytale x");
        MixinConditions.Skip first = new MixinConditions.Skip(
                "m.B", "one", false, "a.jar", MixinConditions.Kind.CONDITION, "@IfHytale <0.8.0");
        MixinConditions.Skip second = new MixinConditions.Skip(
                "m.B", "two", false, "a.jar", MixinConditions.Kind.CONDITION, "@IfHytale <0.8.0");
        MixinConditions.Skip field = new MixinConditions.Skip(
                "m.B", "count", true, "a.jar", MixinConditions.Kind.CONDITION, "@IfHytale <0.8.0");

        assertEquals(
                "Conditions skipped 1 Mixin, 2 handlers and 1 field of a.jar on Hytale 0.8.0",
                MixinConditions.summary("a.jar", List.of(whole, first, second, field), "0.8.0"));
        assertEquals(
                "Conditions skipped 1 handler of a.jar on an unknown Hytale version",
                MixinConditions.summary("a.jar", List.of(first), null));
    }
}
