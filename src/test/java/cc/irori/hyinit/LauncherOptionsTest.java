package cc.irori.hyinit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cc.irori.hyinit.shared.HyinitDiagnostics;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LauncherOptionsTest {

    private static final List<String> VALUE_OPTIONS =
            List.of("--server-jar", "--early-plugins", "--report", "--write-fingerprints", "--fingerprint-server");

    private static String stop(String... args) {
        return assertThrows(ConfigCollector.StartupValidationException.class, () -> LauncherOptions.validate(args))
                .getMessage();
    }

    @Test
    void serverJarWithACapitalJIsAnAliasThatDoesNotReachHytale(@TempDir Path dir) throws IOException {
        Path first = Files.createFile(dir.resolve("first.jar"));
        Path second = Files.createFile(dir.resolve("second.jar"));
        String[] alias = {"--serverJar", first.toString(), "--bind", "0.0.0.0:5520"};
        String[] both = {"--serverJar", first.toString(), "--server-jar", second.toString(), "--bind", "0.0.0.0:5520"};

        assertEquals(first, ServerJarLocator.locate(alias));
        assertEquals(second, ServerJarLocator.locate(both));
        assertEquals(List.of("--bind", "0.0.0.0:5520"), LauncherOptions.hytaleArgs(both));
    }

    @Test
    void anOptionWithoutItsValueStops() {
        for (String option : VALUE_OPTIONS) {
            String expected = option + " needs a value.";
            assertEquals(expected, stop("--check-mixins", option));
            assertEquals(expected, stop(option, "--check-mixins"));
            assertEquals(expected, stop(option, ""));
            assertEquals(expected, stop("--check-mixins", option + "="));
        }
    }

    @Test
    void anOptionWithoutTheOptionItBelongsToStops() {
        assertEquals(
                "--fingerprint-server only works together with --write-fingerprints.",
                stop("--fingerprint-server", "Server.jar"));
        assertEquals(
                "--fingerprint-server only works together with --write-fingerprints.",
                stop("--fingerprint-server=0.7.7=Server.jar", "--check-mixins"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void strictOrReportWithoutACheckWarnsAndStartsAsIn050() {
        for (String[] args : List.of(new String[] {"--strict"}, new String[] {"--report", "report.json"}, new String[] {
            "--report=report.json"
        })) {
            assertDoesNotThrow(() -> LauncherOptions.validate(args));
            List<Map<String, Object>> problems =
                    (List<Map<String, Object>>) HyinitDiagnostics.snapshot().get("problems");
            String option = args[0].startsWith("--report") ? "--report" : "--strict";
            assertEquals(
                    option + " only works together with --check-mixins or --check-mods, so it is ignored."
                            + ConfigCollector.NEXT_MINOR_STOPS,
                    problems.getLast().get("message"));
        }
    }

    @Test
    void bothFormsAndHytaleArgumentsAreAccepted() {
        assertDoesNotThrow(() -> LauncherOptions.validate(new String[0]));
        assertDoesNotThrow(() -> LauncherOptions.validate(new String[] {
            "--server-jar", "Server.jar", "--early-plugins=a,b", "--check-mixins", "--strict", "--report", "report.json"
        }));
        assertDoesNotThrow(() -> LauncherOptions.validate(
                new String[] {"--check-mods", "--strict", "--report=report.json", "--mods", "extra"}));
        assertDoesNotThrow(() -> LauncherOptions.validate(new String[] {
            "--write-fingerprints=mod.jar", "--fingerprint-server", "0.7.7=Server.jar", "--fingerprint-server=Other.jar"
        }));
        assertDoesNotThrow(() ->
                LauncherOptions.validate(new String[] {"--accept-early-plugins", "--mods", "--bind", "0.0.0.0:5520"}));
    }

    @Test
    void repeatedValueOptionsCollectEveryValue() {
        String[] args = {"--fingerprint-server", "a.jar", "--fingerprint-server=b.jar", "-v", "x"};

        assertEquals(List.of("a.jar", "b.jar"), LauncherOptions.values(args, LauncherOptions.FINGERPRINT_SERVER));
    }

    @Test
    void listOptionsSplitOnCommasAndSkipBlankParts() {
        String[] args = {"--early-plugins", "one, two,,three", "--early-plugins=four"};

        assertEquals(List.of("one", "two", "three", "four"), LauncherOptions.list(args, LauncherOptions.EARLY_PLUGINS));
    }

    @Test
    void aFlagMatchedOnlyAsAWholeWord() {
        String[] args = {"--check-mixins-everything"};

        assertEquals(false, LauncherOptions.flag(args, LauncherOptions.CHECK_MIXINS));
        assertEquals(List.of("--check-mixins-everything"), LauncherOptions.hytaleArgs(args));
    }

    @Test
    void hytaleArgsDropsEveryHyinitOptionAndItsValue() {
        String[] args = {
            "--server-jar",
            "Server.jar",
            "--early-plugins=x",
            "--check-mixins",
            "--strict",
            "--report",
            "report.json",
            "--bind",
            "0.0.0.0:5520"
        };

        assertEquals(List.of("--bind", "0.0.0.0:5520"), LauncherOptions.hytaleArgs(args));
    }
}
