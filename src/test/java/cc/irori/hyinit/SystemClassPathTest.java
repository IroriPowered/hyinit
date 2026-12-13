package cc.irori.hyinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.irori.hyinit.mixin.HyinitClassLoader;
import cc.irori.hyinit.shared.SourceMetadata;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

class SystemClassPathTest {

    private static final String MARKER = "local/hyinit/systemclasspath/marker.txt";

    @TempDir(cleanup = CleanupMode.NEVER)
    Path directory;

    @Test
    void appendsToTheSystemClassLoaderAndHyinitListsTheJarOnce() throws Exception {
        Path jar = TestJars.textJar(directory.resolve("server.jar"), Map.of(MARKER, "marker"));
        HyinitClassLoader hyinit = new HyinitClassLoader();
        hyinit.addCodeSource(jar, new SourceMetadata(false));
        assertNull(ClassLoader.getSystemResource(MARKER));

        assertTrue(SystemClassPath.append(ClassLoader.getSystemClassLoader(), jar));

        assertNotNull(ClassLoader.getSystemResource(MARKER));
        assertEquals(1, Collections.list(hyinit.getResources(MARKER)).size());
    }

    @Test
    void customSystemClassLoaderFailsSoftly() {
        Path jar = directory.resolve("server.jar");
        assertFalse(SystemClassPath.append(new ClassLoader(null) {}, jar));
        assertFalse(SystemClassPath.append(new Throwing(new IllegalStateException()), jar));
    }

    @Test
    void virtualMachineErrorsPropagate() {
        OutOfMemoryError error = new OutOfMemoryError();
        assertEquals(
                error,
                assertThrows(
                        OutOfMemoryError.class,
                        () -> SystemClassPath.append(new Throwing(error), directory.resolve("server.jar"))));
    }

    private static final class Throwing extends ClassLoader {

        private final Throwable failure;

        Throwing(Throwable failure) {
            super(null);
            this.failure = failure;
        }

        @SuppressWarnings("unused")
        void appendToClassPathForInstrumentation(String path) throws Throwable {
            throw failure;
        }
    }
}
