package cc.irori.hyinit.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class HyinitDiagnosticsContractTest {

    private static final Set<String> METHODS = Set.of(
            "int apiVersion()",
            "java.util.Map snapshot()",
            "java.lang.String hytaleVersion()",
            "boolean hytaleVersionMatches(java.lang.String)",
            "boolean mixinApplied(java.lang.String)",
            "java.lang.String comparedBaseline(java.lang.String)",
            "java.util.Map changedMixins(java.lang.String)",
            "java.util.List mixinsFor(java.lang.String,java.lang.String)",
            "java.util.List mixinsFor(java.lang.String,java.lang.String,java.lang.String)",
            "java.util.Map methodMap()");

    private static final List<String> SNAPSHOT_KEYS = List.of(
            "apiVersion",
            "hyinitVersion",
            "launchMode",
            "mixinVersion",
            "mixinExtrasVersion",
            "fabricMixinVersion",
            "hytaleVersion",
            "sources",
            "configs",
            "conditionSkips",
            "changedTargets",
            "fingerprintChecks",
            "problems",
            "problemsOmitted",
            "classesTransformed",
            "transformNanos",
            "mixinTargetClasses",
            "bootstrapMillis");

    @Test
    void publicMethodsAreExactlyTheContract() {
        Set<String> methods = Arrays.stream(HyinitDiagnostics.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(HyinitDiagnosticsContractTest::signature)
                .collect(Collectors.toSet());
        assertEquals(METHODS, methods);
        assertEquals(3, HyinitDiagnostics.apiVersion());
    }

    @Test
    void snapshotKeysAreExactlyTheContract() {
        assertEquals(SNAPSHOT_KEYS, List.copyOf(HyinitDiagnostics.snapshot().keySet()));
    }

    @Test
    void changedMixinsIsNullWhenItFailsAndTheFailureIsAProblem() {
        Object broken = new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("broken value");
            }
        };
        Map<String, Object> check = new LinkedHashMap<>();
        check.put("jar", "a.jar");
        check.put("pluginId", "Ex:A");
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("jar", "a.jar");
        change.put("mixin", "a.MixinOne");
        change.put("pluginId", "Ex:A");
        change.put("member", broken);
        DiagnosticsStore.setChangedTargets(List.of(change), List.of(check));

        assertNull(HyinitDiagnostics.changedMixins("Ex:A"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> problems =
                (List<Map<String, Object>>) HyinitDiagnostics.snapshot().get("problems");
        assertTrue(
                problems.stream()
                        .anyMatch(problem -> DiagnosticsStore.ERROR.equals(problem.get("level"))
                                && "Could not list the changed Mixins of Ex:A".equals(problem.get("message"))),
                problems.toString());
        assertEquals(Map.of(), HyinitDiagnostics.changedMixins("Ex:None"));
    }

    private static String signature(Method method) {
        return method.getReturnType().getName() + " " + method.getName() + "("
                + Arrays.stream(method.getParameterTypes()).map(Class::getName).collect(Collectors.joining(","))
                + ")";
    }
}
