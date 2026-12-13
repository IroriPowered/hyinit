package cc.irori.hyinit.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DiagnosticsStoreTest {

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> problems(Map<String, Object> snapshot) {
        return (List<Map<String, Object>>) snapshot.get("problems");
    }

    private static StackTraceElement[] frames(String type, int count, StackTraceElement... shared) {
        StackTraceElement[] frames = new StackTraceElement[count + shared.length];
        for (int i = 0; i < count; i++) {
            frames[i] = new StackTraceElement(type, "m" + i, "Frames.java", i);
        }
        System.arraycopy(shared, 0, frames, count, shared.length);
        return frames;
    }

    @Test
    void stackTraceFoldsSharedFramesCapsFramesAndStripsPaths() {
        StackTraceElement[] shared = frames("b.Base", 3);
        RuntimeException cause = new RuntimeException("missing /srv/hytale/earlyplugins/a.jar");
        cause.setStackTrace(frames("b.Cause", 2, shared));
        IllegalStateException top = new IllegalStateException("outer", cause);
        top.setStackTrace(frames("a.Top", 70, shared));
        DiagnosticsStore.addProblem(DiagnosticsStore.ERROR, "traced", "a.jar", top);

        StringBuilder expected = new StringBuilder("java.lang.IllegalStateException: outer\n");
        for (int i = 0; i < DiagnosticsStore.MAX_TRACE_FRAMES; i++) {
            expected.append("\tat a.Top.m" + i + "(Frames.java:" + i + ")\n");
        }
        expected.append("\t... 9 frames not kept\n");
        expected.append("Caused by: java.lang.RuntimeException: missing a.jar\n");
        expected.append("\tat b.Cause.m0(Frames.java:0)\n\tat b.Cause.m1(Frames.java:1)\n\t... 3 more\n");
        Map<String, Object> problem = problems(HyinitDiagnostics.snapshot()).stream()
                .filter(p -> "traced".equals(p.get("message")))
                .findFirst()
                .orElseThrow();
        assertEquals(expected.toString(), problem.get("stackTrace"));
    }

    @Test
    void loggedProblemsSkipCausesThatAreAlreadyRecordedOrRethrown() {
        IllegalStateException recorded = new IllegalStateException("recorded");
        DiagnosticsStore.addProblem(DiagnosticsStore.WARN, "handler", "a.jar", recorded);
        DiagnosticsStore.addLoggedProblem(
                DiagnosticsStore.WARN, "logged recorded", "a.jar", new RuntimeException(recorded));
        IllegalStateException rethrown = new IllegalStateException("rethrown");
        DiagnosticsStore.markRethrown(rethrown);
        DiagnosticsStore.addLoggedProblem(DiagnosticsStore.ERROR, "logged rethrown", "b.jar", rethrown);
        DiagnosticsStore.addLoggedProblem(DiagnosticsStore.WARN, "logged downgraded", "b.jar", rethrown);
        DiagnosticsStore.addLoggedProblem(DiagnosticsStore.ERROR, "logged new", "c.jar", new IllegalStateException());
        List<Object> messages = problems(HyinitDiagnostics.snapshot()).stream()
                .map(problem -> problem.get("message"))
                .toList();
        assertTrue(messages.contains("handler"), messages.toString());
        assertFalse(messages.contains("logged recorded"), messages.toString());
        assertFalse(messages.contains("logged rethrown"), messages.toString());
        assertTrue(messages.contains("logged downgraded"), messages.toString());
        assertTrue(messages.contains("logged new"), messages.toString());
    }

    @Test
    @Order(Integer.MAX_VALUE - 1)
    void onlyTheFirstProblemsWithAnExceptionKeepTheirStackTrace() {
        for (int i = 0; i < DiagnosticsStore.MAX_TRACED_PROBLEMS + 5; i++) {
            DiagnosticsStore.addProblem(DiagnosticsStore.WARN, "failure " + i, null, new IllegalStateException("x"));
        }
        DiagnosticsStore.addProblem(DiagnosticsStore.WARN, "no exception", null, null);
        List<Map<String, Object>> problems = problems(HyinitDiagnostics.snapshot());
        long traced = problems.stream().filter(p -> p.get("stackTrace") != null).count();
        assertEquals(DiagnosticsStore.MAX_TRACED_PROBLEMS, traced);
        Map<String, Object> last = problems.get(problems.size() - 2);
        assertEquals("failure " + (DiagnosticsStore.MAX_TRACED_PROBLEMS + 4), last.get("message"));
        assertNull(last.get("stackTrace"));
        assertNotNull(last.get("detail"));
        Map<String, Object> plain = problems.get(problems.size() - 1);
        assertTrue(plain.containsKey("stackTrace"));
        assertNull(plain.get("stackTrace"));
    }

    @Test
    void hytaleVersionMatchesFollowsIfHytaleAndAppliedMixinsFollowConditions() {
        DiagnosticsStore.setHytaleVersion("0.8.0-pre.6");
        DiagnosticsStore.setAppliedMixins(name -> name.equals("example.MixinApplied"));
        assertEquals("0.8.0-pre.6", HyinitDiagnostics.hytaleVersion());
        assertTrue(HyinitDiagnostics.hytaleVersionMatches(">=0.8.0-pre.1"));
        assertFalse(HyinitDiagnostics.hytaleVersionMatches(">=0.7.0"));
        assertFalse(HyinitDiagnostics.hytaleVersionMatches("not a range"));
        assertTrue(HyinitDiagnostics.hytaleVersionMatches(""));
        assertTrue(HyinitDiagnostics.mixinApplied("example/MixinApplied"));
        assertFalse(HyinitDiagnostics.mixinApplied("example.MixinSkipped"));
        assertFalse(HyinitDiagnostics.mixinApplied(null));
    }

    @Test
    void comparedBaselineAndChangedMixinsFollowTheChecksOfOnePlugin() {
        Map<String, Object> checked = check("a.jar", "Ex:A", "compared", "0.7.7", "checked");
        Map<String, Object> other = check("b.jar", "Ex:B", "compared", "0.7.7", "checked");
        DiagnosticsStore.setChangedTargets(
                List.of(
                        change("a.jar", "a.MixinOne", "x.Y", "run()V", "method", "changed", "0.7.7"),
                        change("a.jar", "a.MixinOne", "x.Y", "gone()V", "call", "missing", null),
                        change("a.jar", "a.MixinTwo", "x.Z", null, "method", "unverified", "0.7.7"),
                        change("b.jar", "b.MixinOther", "x.Y", "run()V", "method", "changed", "0.7.7")),
                List.of(checked, other));
        assertEquals("0.7.7", HyinitDiagnostics.comparedBaseline("Ex:A"));
        Map<String, List<Map<String, String>>> changed = HyinitDiagnostics.changedMixins("Ex:A");
        assertEquals(Set.of("a.MixinOne", "a.MixinTwo"), changed.keySet());
        assertEquals(
                List.of(
                        change("a.jar", "a.MixinOne", "x.Y", "run()V", "method", "changed", "0.7.7"),
                        change("a.jar", "a.MixinOne", "x.Y", "gone()V", "call", "missing", null)),
                changed.get("a.MixinOne"));
        assertEquals(
                List.of(change("a.jar", "a.MixinTwo", "x.Z", null, "method", "unverified", "0.7.7")),
                changed.get("a.MixinTwo"));
        assertNull(HyinitDiagnostics.comparedBaseline("Ex:None"));
        assertEquals(Map.of(), HyinitDiagnostics.changedMixins("Ex:None"));
        assertNull(HyinitDiagnostics.comparedBaseline(null));
        assertEquals(Map.of(), HyinitDiagnostics.changedMixins(null));

        for (Map<String, Object> failed : List.of(
                check("a.jar", "Ex:A", "failed", null, "checked"),
                check("a.jar", "Ex:A", "notShipped", null, "checked"),
                check("a.jar", "Ex:A", "compared", "0.7.7", "failed"))) {
            DiagnosticsStore.setChangedTargets(List.of(), List.of(failed));
            assertNull(HyinitDiagnostics.comparedBaseline("Ex:A"), failed.toString());
        }
        DiagnosticsStore.setChangedTargets(
                List.of(), List.of(checked, check("c.jar", "Ex:A", "failed", null, "checked")));
        assertNull(HyinitDiagnostics.comparedBaseline("Ex:A"));
        DiagnosticsStore.setChangedTargets(
                List.of(), List.of(checked, check("c.jar", "Ex:A", "compared", "0.7.6", "checked")));
        assertNull(HyinitDiagnostics.comparedBaseline("Ex:A"));
        DiagnosticsStore.setChangedTargets(List.of(), List.of());
    }

    @Test
    void changedMixinsKeepTwoPluginsWithTheSameJarNameApart() {
        Map<String, Object> changed =
                change("plugin.jar", "b.MixinOther", "x.Y", "run()V", "method", "changed", "0.7.7");
        changed.put("pluginId", "Ex:B");
        DiagnosticsStore.setChangedTargets(
                List.of(changed),
                List.of(
                        check("plugin.jar", "Ex:A", "compared", "0.7.7", "checked"),
                        check("plugin.jar", "Ex:B", "compared", "0.7.7", "checked")));
        assertEquals(Map.of(), HyinitDiagnostics.changedMixins("Ex:A"));
        assertEquals(
                Set.of("b.MixinOther"), HyinitDiagnostics.changedMixins("Ex:B").keySet());
        DiagnosticsStore.setChangedTargets(List.of(), List.of());
    }

    private static Map<String, Object> check(
            String jar, String pluginId, String status, String baseline, String usedMembers) {
        Map<String, Object> check = new LinkedHashMap<>();
        check.put("jar", jar);
        check.put("pluginId", pluginId);
        check.put("status", status);
        check.put("baseline", baseline);
        check.put("fingerprints", "precise");
        check.put("usedMembers", usedMembers);
        check.put("detail", null);
        return check;
    }

    private static Map<String, Object> change(
            String jar, String mixin, String className, String member, String kind, String status, String baseline) {
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("jar", jar);
        change.put("mixin", mixin);
        change.put("class", className);
        change.put("member", member);
        change.put("kind", kind);
        change.put("status", status);
        change.put("baseline", baseline);
        change.put("pluginId", "Ex:" + jar.substring(0, 1).toUpperCase());
        return change;
    }

    @Test
    void snapshotIsACopyThatLaterRecordingDoesNotChange() {
        Map<String, Object> before = HyinitDiagnostics.snapshot();
        int count = problems(before).size();
        DiagnosticsStore.addProblem(DiagnosticsStore.WARN, "later", null, null);
        assertEquals(count, problems(before).size());
        assertEquals(count + 1, problems(HyinitDiagnostics.snapshot()).size());
    }

    @Test
    void recordedSourcesAreDetachedFromTheCallersLists() {
        List<String> configs = new ArrayList<>(List.of("a.mixins.json"));
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("file", "a.jar");
        source.put("pluginId", null);
        source.put("configs", configs);
        DiagnosticsStore.setSources(List.of(source));
        configs.add("b.mixins.json");
        source.put("file", "b.jar");
        @SuppressWarnings("unchecked")
        Map<String, Object> recorded =
                ((List<Map<String, Object>>) HyinitDiagnostics.snapshot().get("sources")).get(0);
        assertEquals("a.jar", recorded.get("file"));
        assertEquals(List.of("a.mixins.json"), recorded.get("configs"));
        assertEquals(true, recorded.containsKey("pluginId"));
    }

    @Test
    @Order(Integer.MAX_VALUE)
    void problemsAreCappedAndTheRestCounted() {
        long omittedBefore = (Long) HyinitDiagnostics.snapshot().get("problemsOmitted");
        int room = DiagnosticsStore.MAX_PROBLEMS
                - problems(HyinitDiagnostics.snapshot()).size();
        for (int i = 0; i < room + 5; i++) {
            DiagnosticsStore.addProblem(DiagnosticsStore.WARN, "problem " + i, null, null);
        }
        Map<String, Object> snapshot = HyinitDiagnostics.snapshot();
        assertEquals(DiagnosticsStore.MAX_PROBLEMS, problems(snapshot).size());
        assertEquals(omittedBefore + 5, snapshot.get("problemsOmitted"));
    }

    @Test
    void overloadsAreSeparateByDescriptorAndJoinedByName() {
        DiagnosticsStore.MethodOrigin first =
                DiagnosticsStore.origin("a.MixinInt", "a.mixins.json", "a.jar", DiagnosticsStore.CHANGED);
        DiagnosticsStore.MethodOrigin second =
                DiagnosticsStore.origin("a.MixinText", "a.mixins.json", "a.jar", DiagnosticsStore.MERGED);
        DiagnosticsStore.recordMethods(
                "a.Target",
                Map.of(
                        "run",
                        List.of(
                                new DiagnosticsStore.MethodRecord("(I)V", 10, 14, List.of(first)),
                                new DiagnosticsStore.MethodRecord("(Ljava/lang/String;)V", 0, 0, List.of(second)))));

        Map<String, String> withLines = new LinkedHashMap<>();
        withLines.put("mixin", "a.MixinInt");
        withLines.put("config", "a.mixins.json");
        withLines.put("source", "a.jar");
        withLines.put("kind", "changed");
        withLines.put("descriptor", "(I)V");
        withLines.put("firstLine", "10");
        withLines.put("lastLine", "14");
        Map<String, String> withoutLines = new LinkedHashMap<>(withLines);
        withoutLines.put("mixin", "a.MixinText");
        withoutLines.put("kind", "merged");
        withoutLines.put("descriptor", "(Ljava/lang/String;)V");
        withoutLines.put("firstLine", null);
        withoutLines.put("lastLine", null);

        assertEquals(List.of(withLines), HyinitDiagnostics.mixinsFor("a.Target", "run", "(I)V"));
        assertEquals(List.of(withoutLines), HyinitDiagnostics.mixinsFor("a/Target", "run", "(Ljava/lang/String;)V"));
        assertEquals(List.of(), HyinitDiagnostics.mixinsFor("a.Target", "run", "()V"));
        assertEquals(List.of(withLines, withoutLines), HyinitDiagnostics.mixinsFor("a.Target", "run"));
        assertEquals(List.of(withLines, withoutLines), HyinitDiagnostics.mixinsFor("a.Target", "run", null));
        assertEquals(
                Map.of("run", List.of(withLines, withoutLines)),
                HyinitDiagnostics.methodMap().get("a.Target"));
    }
}
