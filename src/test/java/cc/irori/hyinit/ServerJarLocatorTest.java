package cc.irori.hyinit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerJarLocatorTest {

    @TempDir
    Path dir;

    @Test
    void anExplicitServerJarIsUsedAsGiven() throws Exception {
        Path jar = Files.createFile(dir.resolve("any-name.jar"));

        assertEquals(jar, ServerJarLocator.locate(new String[] {"--server-jar", jar.toString()}));
        assertEquals(jar, ServerJarLocator.locate(new String[] {"--server-jar=" + jar}));
    }

    @Test
    void anExplicitServerJarThatDoesNotExistStopsStartup() {
        Path jar = dir.resolve("missing.jar");

        assertEquals(
                "Server JAR not found: " + jar,
                assertThrows(
                                ConfigCollector.StartupValidationException.class,
                                () -> ServerJarLocator.locate(new String[] {"--server-jar", jar.toString()}))
                        .getMessage());
    }

    @Test
    void serverArgsDropHyinitOptionsAndAddEarlyPluginDirs() {
        String[] args = {"--server-jar", "Server.jar", "--check-mixins", "--bind", "0.0.0.0:5520"};

        assertEquals(
                List.of("--bind", "0.0.0.0:5520", "--early-plugins=" + dir.resolve("one") + "," + dir.resolve("two")),
                List.of(ServerJarLocator.buildServerArgs(args, List.of(dir.resolve("one"), dir.resolve("two")))));
    }

    @Test
    void serverArgsWithoutEarlyPluginDirsPassThrough() {
        String[] args = {"--server-jar=Server.jar", "--bind", "0.0.0.0:5520"};

        assertArrayEquals(new String[] {"--bind", "0.0.0.0:5520"}, ServerJarLocator.buildServerArgs(args, List.of()));
    }
}
