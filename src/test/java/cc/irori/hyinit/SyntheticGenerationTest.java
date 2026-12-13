package cc.irori.hyinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.irori.hyinit.mixin.HyinitClassLoader;
import cc.irori.hyinit.mixin.HyinitMixinBootstrap;
import cc.irori.hyinit.mixin.HyinitMixinService;
import cc.irori.hyinit.shared.HyinitDiagnostics;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.mixin.transformer.ext.IClassGenerator;

class SyntheticGenerationTest {

    private static final String FAILING = "org.spongepowered.asm.synthetic.Failing";

    @Test
    @SuppressWarnings("unchecked")
    void failedGenerationIsAReportedTransformationFailure() throws Exception {
        System.setProperty("mixin.bootstrapService", HyinitMixinBootstrap.class.getName());
        System.setProperty("mixin.service", HyinitMixinService.class.getName());
        HyinitClassLoader loader = new HyinitClassLoader();
        HyinitMixinService.setGameClassLoader(loader);
        MixinBootstrap.init();
        loader.initializeTransformer();
        Main.finishMixinBootstrapping();
        ((Extensions) HyinitMixinService.getTransformer().getExtensions()).add(new IClassGenerator() {
            @Override
            public String getName() {
                return "failing";
            }

            @Override
            public boolean generate(String name, ClassNode classNode) {
                if (name.equals(FAILING)) {
                    throw new IllegalStateException("generation failed");
                }
                return false;
            }
        });

        assertThrows(HyinitClassLoader.TransformationException.class, () -> Class.forName(FAILING, true, loader));
        assertThrows(ClassNotFoundException.class, () -> Class.forName("absent.Missing", true, loader));
        assertNull(loader.getClassByteArray(FAILING, true));
        List<Map<String, Object>> problems =
                (List<Map<String, Object>>) HyinitDiagnostics.snapshot().get("problems");
        assertEquals(1, problems.size(), problems.toString());
        assertEquals("error", problems.get(0).get("level"));
        assertEquals(
                "Mixin transformation of " + FAILING + " failed",
                problems.get(0).get("message"));
        assertEquals(0L, HyinitDiagnostics.snapshot().get("classesTransformed"));
    }
}
