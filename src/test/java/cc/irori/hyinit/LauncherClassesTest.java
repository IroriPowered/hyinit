package cc.irori.hyinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.irori.hyinit.mixin.HyinitClassLoader;
import cc.irori.hyinit.shared.SourceMetadata;
import java.net.URL;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

class LauncherClassesTest {

    private static final Path LAUNCHER_CLASSES = Path.of(HyinitLogger.class
            .getProtectionDomain()
            .getCodeSource()
            .getLocation()
            .getPath());

    @TempDir
    Path dir;

    @Test
    void hyinitClassesExistOnceEvenWhenACodeSourceBundlesThem() throws Exception {
        HyinitClassLoader loader = new HyinitClassLoader();
        loader.addCodeSource(LAUNCHER_CLASSES, new SourceMetadata(true));

        assertSame(HyinitLogger.class, Class.forName(HyinitLogger.class.getName(), false, loader));
        assertSame(Main.class, Class.forName(Main.class.getName(), false, loader));
        assertSame(
                cc.irori.hyinit.shared.HyinitDiagnostics.class,
                Class.forName("cc.irori.hyinit.shared.HyinitDiagnostics", false, loader));
    }

    @Test
    void mixinAndAsmClassesExistOnceEvenWhenACodeSourceBundlesThem() throws Exception {
        HyinitClassLoader loader = new HyinitClassLoader();
        loader.addCodeSource(LAUNCHER_CLASSES, new SourceMetadata(true));

        assertSame(
                org.spongepowered.asm.mixin.MixinEnvironment.class,
                Class.forName("org.spongepowered.asm.mixin.MixinEnvironment", false, loader));
        assertSame(org.objectweb.asm.ClassReader.class, Class.forName("org.objectweb.asm.ClassReader", false, loader));
        assertSame(
                com.llamalad7.mixinextras.MixinExtrasBootstrap.class,
                Class.forName("com.llamalad7.mixinextras.MixinExtrasBootstrap", false, loader));
    }

    @Test
    void gameSideClassesAreNotServedFromTheLauncher() {
        HyinitClassLoader loader = new HyinitClassLoader();

        assertThrows(
                ClassNotFoundException.class, () -> Class.forName("cc.irori.hyinit.dummy.DummyPlugin", false, loader));
        assertThrows(
                ClassNotFoundException.class,
                () -> Class.forName("cc.irori.hyinit.early.EarlyLaunchTransformer", false, loader));
    }

    @Test
    void gameSideClassesAreNotServedFromACodeSourceEither() throws Exception {
        HyinitClassLoader loader = new HyinitClassLoader();
        loader.addCodeSource(LAUNCHER_CLASSES, new SourceMetadata(true));

        assertThrows(
                ClassNotFoundException.class, () -> Class.forName("cc.irori.hyinit.dummy.DummyPlugin", false, loader));
    }

    @Test
    void javaClassesComeFromThePlatformLoader() throws Exception {
        HyinitClassLoader loader = new HyinitClassLoader();

        assertSame(Object.class, Class.forName("java.lang.Object", false, loader));
    }

    @Test
    void generatedMixinClassesAreDefinedLocally() throws Exception {
        ClassNode node = new ClassNode();
        node.visit(
                Opcodes.V21,
                Opcodes.ACC_PUBLIC,
                "org/spongepowered/asm/synthetic/Synthetic",
                null,
                "java/lang/Object",
                null);
        Path jar = TestJars.jar(
                dir.resolve("synthetic.jar"),
                Map.of("org/spongepowered/asm/synthetic/Synthetic.class", TestJars.bytes(node)));

        HyinitClassLoader loader = new HyinitClassLoader();
        loader.addCodeSource(jar, new SourceMetadata(true));

        assertSame(
                loader,
                Class.forName("org.spongepowered.asm.synthetic.Synthetic", false, loader)
                        .getClassLoader());
    }

    @Test
    void aClassInACodeSourceIsDefinedLocally() throws Exception {
        ClassNode node = new ClassNode();
        node.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "example/Early", null, "java/lang/Object", null);
        Path jar = TestJars.jar(dir.resolve("early.jar"), Map.of("example/Early.class", TestJars.bytes(node)));

        HyinitClassLoader loader = new HyinitClassLoader();
        loader.addCodeSource(jar, new SourceMetadata(true));

        assertSame(loader, Class.forName("example.Early", false, loader).getClassLoader());
    }

    @Test
    void aNameNowhereToBeFoundFails() {
        HyinitClassLoader loader = new HyinitClassLoader();

        assertThrows(ClassNotFoundException.class, () -> Class.forName("absent.Missing", false, loader));
    }

    @Test
    void resourcesListedByTheLoaderLeaveOutHyinitsOwnJar() throws Exception {
        HyinitClassLoader loader = new HyinitClassLoader();
        String ownClass = "cc/irori/hyinit/HyinitLogger.class";

        assertEquals(0, Collections.list(loader.getResources(ownClass)).size());
    }

    @Test
    void resourcesListedByTheLoaderLeaveOutItsCodeSources() throws Exception {
        Path jar = TestJars.textJar(dir.resolve("bundled.jar"), Map.of("marker.txt", "x"));
        HyinitClassLoader loader = new HyinitClassLoader();
        loader.addCodeSource(jar, new SourceMetadata(true));

        List<URL> fromLoader = Collections.list(loader.getResources("marker.txt"));

        assertEquals(1, fromLoader.size());
        assertTrue(fromLoader.get(0).toString().contains("bundled.jar"), fromLoader.toString());
    }
}
