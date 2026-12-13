package cc.irori.hyinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.irori.hyinit.mixin.HyinitClassLoader;
import cc.irori.hyinit.mixin.HyinitMixinBootstrap;
import cc.irori.hyinit.mixin.HyinitMixinService;
import cc.irori.hyinit.mixin.MixinCompatibility;
import cc.irori.hyinit.mixin.MixinConditions;
import cc.irori.hyinit.shared.HyinitDiagnostics;
import cc.irori.hyinit.shared.SourceMetadata;
import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.transformer.Config;

class MixinConditionsApplyTest {

    private static final String MAIN = "condtest.mixin.main.";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

    private static Class<?> target;

    record Skip(String mixin, String method, String field, String source, String kind, String condition) {}

    @BeforeAll
    static void applyMixins() throws Exception {
        System.setProperty("mixin.bootstrapService", HyinitMixinBootstrap.class.getName());
        System.setProperty("mixin.service", HyinitMixinService.class.getName());
        Path classes = Path.of(MixinConditionsApplyTest.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        HyinitClassLoader loader = new HyinitClassLoader();
        loader.addCodeSource(classes, new SourceMetadata(true));
        HyinitMixinService.setGameClassLoader(loader);
        Path dir = Path.of("/srv/hytale/earlyplugins").toAbsolutePath();
        Path mainJar = dir.resolve("main.jar");
        Map<String, Path> configJars = Map.of("condtest-main.mixins.json", mainJar);
        Map<String, byte[]> contents = new HashMap<>();
        for (String config : configJars.keySet()) {
            try (InputStream in = MixinConditionsApplyTest.class.getResourceAsStream("/" + config)) {
                contents.put(config, in.readAllBytes());
            }
        }
        HyinitMixinService.setConfigResources(contents);

        MixinBootstrap.init();
        MixinExtrasBootstrap.init();
        loader.initializeTransformer();
        configJars.forEach((config, jar) -> Main.addConfiguration(config, jar, MixinCompatibility.LATEST));
        List<Config> registered = List.copyOf(Mixins.getConfigs());
        HyinitClassLoader.setMixinConfigs(registered);
        Main.installDiagnostics(loader, registered);
        MixinConditions.prepare(
                loader,
                registered,
                new MixinConditions.Context("HytaleServer.jar", "0.8.0", Map.of("Ex:Lib", "1.4.0")));
        Main.finishMixinBootstrapping();
        target = Class.forName("condtest.Target", true, loader);
    }

    @SuppressWarnings("unchecked")
    private static Set<Skip> skips() {
        Set<Skip> skips = new HashSet<>();
        for (Map<String, Object> skip :
                (List<Map<String, Object>>) HyinitDiagnostics.snapshot().get("conditionSkips")) {
            skips.add(new Skip(
                    (String) skip.get("mixin"),
                    (String) skip.get("method"),
                    (String) skip.get("field"),
                    (String) skip.get("source"),
                    (String) skip.get("kind"),
                    (String) skip.get("condition")));
        }
        return skips;
    }

    private static ClassNode late(String name, boolean mixin, String condition, String range) {
        ClassNode node = new ClassNode();
        node.version = Opcodes.V21;
        node.access = Opcodes.ACC_PUBLIC;
        node.name = name;
        node.superName = "java/lang/Object";
        if (mixin) {
            node.visitAnnotation(MIXIN, false).visitArray("targets").visit(null, "condtest.Target");
        }
        if (condition != null) {
            node.visitAnnotation(condition, false).visit("value", range);
        }
        return node;
    }

    private static boolean keepsTargets(ClassNode node) {
        for (AnnotationNode annotation : node.invisibleAnnotations) {
            if (MIXIN.equals(annotation.desc)) {
                return annotation.values != null && annotation.values.contains("targets");
            }
        }
        return false;
    }

    @Test
    void onlyHandlersWhoseConditionsPassRun() throws Exception {
        String trace = (String)
                target.getMethod("trace").invoke(target.getConstructor().newInstance());
        assertEquals(
                Set.of("kept", "newMember", "libMember", "halfOff"),
                Set.of(trace.trim().split(" ")),
                trace);
        Set<String> fields =
                Arrays.stream(target.getDeclaredFields()).map(Field::getName).collect(Collectors.toSet());
        assertTrue(fields.stream().anyMatch(name -> name.contains("keptField")), fields.toString());
        assertFalse(fields.stream().anyMatch(name -> name.contains("goneField")), fields.toString());
    }

    @Test
    void everySkipIsRecordedWithItsKindAndCondition() {
        Set<Skip> expected = Set.of(
                new Skip(MAIN + "MixinOld", null, null, "main.jar", "condition", "@IfHytale <0.8.0"),
                new Skip(MAIN + "MixinMutualB", null, null, "main.jar", "condition", "@IfPlugin Ex:Gone"),
                new Skip(MAIN + "MixinMembers", "cond$oldMember", null, "main.jar", "condition", "@IfHytale <0.8.0"),
                new Skip(
                        MAIN + "MixinMembers",
                        "cond$unlessMember",
                        null,
                        "main.jar",
                        "condition",
                        "@UnlessPlugin Ex:Lib"),
                new Skip(MAIN + "MixinMembers", null, "cond$goneField", "main.jar", "condition", "@IfPlugin Ex:Gone"));
        Set<Skip> listed = skips().stream()
                .filter(skip -> !skip.mixin().contains("MixinLate"))
                .collect(Collectors.toSet());
        assertEquals(expected, listed);
    }

    @Test
    void mixinAppliedFollowsWholeClassSkipsAndConfigPluginRefusalsOfEveryTarget() {
        for (String applied : List.of("MixinKept", "MixinMembers", "MixinHalfOff")) {
            assertTrue(HyinitDiagnostics.mixinApplied(MAIN + applied), applied);
        }
        assertTrue(HyinitDiagnostics.mixinApplied("condtest/mixin/main/MixinKept"));
        for (String skipped : List.of("MixinOld", "MixinMutualB")) {
            assertFalse(HyinitDiagnostics.mixinApplied(MAIN + skipped), skipped);
        }
        assertFalse(HyinitDiagnostics.mixinApplied(MAIN + "MixinSwitchedOff"));
        assertFalse(HyinitDiagnostics.mixinApplied("condtest.mixin.Nowhere"));
        assertFalse(HyinitDiagnostics.mixinApplied("condtest.Target"));
    }

    @Test
    void aLateMixinWithIfMixinIsSkippedAndStopsStartupNamingItsClass() {
        ClassNode onMember = late("condtest/mixin/main/MixinLateDependentMember", true, null, null);
        MethodNode method = new MethodNode(Opcodes.ACC_PRIVATE, "handler", "()V", null, null);
        method.visitAnnotation("Lcc/irori/hyinit/api/IfMixin;", false)
                .visitArray("value")
                .visit(null, MAIN + "MixinKept");
        onMember.methods.add(method);
        MixinConditions.apply(onMember.name, onMember);
        assertFalse(keepsTargets(onMember));
        assertFalse(HyinitDiagnostics.mixinApplied(MAIN + "MixinLateDependentMember"));
        ConfigCollector.StartupValidationException stop =
                assertThrows(ConfigCollector.StartupValidationException.class, MixinConditions::stopOnLateErrors);
        assertEquals(
                List.of("Mixin class " + MAIN + "MixinLateDependentMember of main.jar uses @IfMixin, which Hyinit 0.6.0"
                        + " removed. Decide in IMixinConfigPlugin.shouldApplyMixin with HyinitDiagnostics.mixinApplied"
                        + " instead. Update or remove main.jar."),
                stop.problems());
    }

    @Test
    void pluginConditionsOnALateMixinSkipItOrItsMembersAndAreRecorded() {
        ClassNode gone =
                late("condtest/mixin/main/MixinLatePluginGone", true, "Lcc/irori/hyinit/api/IfPlugin;", "Ex:Gone");
        MixinConditions.apply(gone.name, gone);
        assertFalse(keepsTargets(gone));
        assertFalse(HyinitDiagnostics.mixinApplied(MAIN + "MixinLatePluginGone"));

        ClassNode lib = late("condtest/mixin/main/MixinLatePluginLib", true, null, null);
        lib.visitAnnotation("Lcc/irori/hyinit/api/IfPlugin;", false).visit("value", "Ex:Lib");
        FieldNode field = new FieldNode(Opcodes.ACC_PRIVATE, "count", "I", null, null);
        var unless = field.visitAnnotation("Lcc/irori/hyinit/api/UnlessPlugin$List;", false)
                .visitArray("value");
        var entry = unless.visitAnnotation(null, "Lcc/irori/hyinit/api/UnlessPlugin;");
        entry.visit("value", "Ex:Lib");
        entry.visit("version", ">=1.0.0");
        lib.fields.add(field);
        MixinConditions.apply(lib.name, lib);
        assertTrue(keepsTargets(lib));
        assertTrue(lib.fields.isEmpty());

        assertTrue(skips().containsAll(Set.of(
                new Skip(MAIN + "MixinLatePluginGone", null, null, "main.jar", "condition", "@IfPlugin Ex:Gone"),
                new Skip(
                        MAIN + "MixinLatePluginLib",
                        null,
                        "count",
                        "main.jar",
                        "condition",
                        "@UnlessPlugin Ex:Lib >=1.0.0"))));

        ClassNode invalid = late("condtest/mixin/main/MixinLatePluginInvalid", true, null, null);
        var annotation = invalid.visitAnnotation("Lcc/irori/hyinit/api/IfPlugin;", false);
        annotation.visit("value", "Ex:Lib");
        annotation.visit("version", "not a range");
        MixinConditions.apply(invalid.name, invalid);
        assertFalse(keepsTargets(invalid));
        assertTrue(skips().contains(new Skip(
                MAIN + "MixinLatePluginInvalid", null, null, "main.jar", "condition", "@IfPlugin Ex:Lib not a range")));
    }

    @Test
    void aMixinAddedLaterIsDecidedByTheConfigThatOwnsItsPackage() {
        ClassNode skipped = late("condtest/mixin/main/MixinLateOld", true, "Lcc/irori/hyinit/api/IfHytale;", "<0.8.0");
        MixinConditions.apply(skipped.name, skipped);
        assertFalse(keepsTargets(skipped));
        assertFalse(HyinitDiagnostics.mixinApplied(MAIN + "MixinLateOld"));

        ClassNode kept = late("condtest/mixin/main/MixinLateKept", true, null, null);
        MethodNode removed = new MethodNode(Opcodes.ACC_PRIVATE, "removed", "()V", null, null);
        removed.visitAnnotation("Lcc/irori/hyinit/api/IfHytale;", false).visit("value", "<0.8.0");
        kept.methods.add(removed);
        kept.methods.add(new MethodNode(Opcodes.ACC_PRIVATE, "stays", "()V", null, null));
        MixinConditions.apply(kept.name, kept);
        assertTrue(keepsTargets(kept));
        assertEquals(
                List.of("stays"),
                kept.methods.stream().map(method -> method.name).toList());
        assertTrue(HyinitDiagnostics.mixinApplied(MAIN + "MixinLateKept"));

        Set<Skip> lateSkips = skips().stream()
                .filter(skip ->
                        skip.mixin().contains("MixinLate") && skip.condition().startsWith("@IfHytale"))
                .collect(Collectors.toSet());
        assertEquals(
                Set.of(
                        new Skip(MAIN + "MixinLateOld", null, null, "main.jar", "condition", "@IfHytale <0.8.0"),
                        new Skip(MAIN + "MixinLateKept", "removed", null, "main.jar", "condition", "@IfHytale <0.8.0")),
                lateSkips);
    }

    @Test
    void classesOutsideAMixinConfigAreLeftAlone() {
        ClassNode elsewhere = late("other/pkg/MixinLateElsewhere", true, "Lcc/irori/hyinit/api/IfHytale;", "<0.8.0");
        MixinConditions.apply(elsewhere.name, elsewhere);
        assertTrue(keepsTargets(elsewhere));

        ClassNode helper =
                late("condtest/mixin/main/MixinLateHelper", false, "Lcc/irori/hyinit/api/IfHytale;", "<0.8.0");
        MethodNode method = new MethodNode(Opcodes.ACC_PRIVATE, "stays", "()V", null, null);
        method.visitAnnotation("Lcc/irori/hyinit/api/IfHytale;", false).visit("value", "<0.8.0");
        helper.methods.add(method);
        MixinConditions.apply(helper.name, helper);
        assertEquals(1, helper.methods.size());

        assertFalse(skips().stream()
                .anyMatch(skip ->
                        skip.mixin().contains("Elsewhere") || skip.mixin().contains("Helper")));
    }
}
