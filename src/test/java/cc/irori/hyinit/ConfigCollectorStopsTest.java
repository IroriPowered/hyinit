package cc.irori.hyinit;

import static cc.irori.hyinit.TestJars.textJar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigCollectorStopsTest {

    private static final String CONFIG = "{\"package\":\"example.mixin\",\"mixins\":[]}";

    @TempDir
    Path root;

    @Test
    void aPluginCannotListAConfigNameReservedForHyinit() throws IOException {
        for (String name : List.of("_hyinit.mixins.json", "/_hyinit.other.mixins.json")) {
            Path earlyDir = earlyDir(name.replace('/', '_'));
            textJar(earlyDir.resolve("taker.jar"), Map.of("manifest.json", manifest("\"" + name + "\""), name, CONFIG));
            String message = stop(earlyDir);
            assertTrue(message.contains("taker.jar"), message);
            assertTrue(message.contains("reserved for Hyinit"), message);
        }
    }

    @Test
    void aJarWhoseManifestCannotBeReadKeepsItsClassesAndTransformers() throws IOException {
        Path earlyDir = earlyDir("manifest");
        Path jar = textJar(earlyDir.resolve("bad.jar"), Map.of("manifest.json", "{not json"));
        ConfigCollector.Result result = collect(earlyDir);
        Path real = jar.toRealPath();
        assertEquals(1, result.warnings().size(), result.warnings().toString());
        assertTrue(
                result.warnings().getFirst().message().startsWith("Ignoring the manifest.json of " + real + "."),
                result.warnings().getFirst().message());
        assertEquals(Map.of(real, "unreadable"), result.skippedJars());
        assertFalse(result.excludedJars().contains(real));
        assertEquals(Map.of(), result.origins());
    }

    @Test
    void aListedConfigThatCannotBeReadStopsStartup() throws IOException {
        Path earlyDir = earlyDir("config");
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("manifest.json", manifest("\"damaged.mixins.json\""));
        entries.put("damaged.mixins.json", CONFIG);
        Path jar = textJar(earlyDir.resolve("damaged.jar"), entries);
        byte[] bytes = Files.readAllBytes(jar);
        byte[] name = "damaged.mixins.json".getBytes(StandardCharsets.UTF_8);
        int header = new String(bytes, StandardCharsets.ISO_8859_1).indexOf("damaged.mixins.json") - 30;
        int data = header + 30 + name.length + (bytes[header + 28] & 0xff) + ((bytes[header + 29] & 0xff) << 8);
        Arrays.fill(bytes, data, data + 4, (byte) 0xff);
        Files.write(jar, bytes);
        String message = stop(earlyDir);
        assertTrue(message.startsWith("Cannot read the early plugin "), message);
        assertTrue(message.contains("damaged.jar: ") && message.contains("ZipException"), message);
    }

    @Test
    void aFileThatIsNotAJarIsSkippedWithAWarning() throws IOException {
        Path earlyDir = earlyDir("zip");
        Path broken = earlyDir.resolve("broken.jar");
        Files.writeString(broken, "not a zip");
        assertSkippedAsUnreadable(collect(earlyDir), broken.toRealPath());
    }

    @Test
    void aHiddenEarlyJarIsAPluginAsForHytale() throws IOException {
        Path earlyDir = earlyDir("hidden");
        Path hidden = textJar(
                earlyDir.resolve(".provider.jar"),
                Map.of("manifest.json", manifest("\"shared.mixins.json\""), "shared.mixins.json", CONFIG));
        ConfigCollector.Result result = collect(earlyDir);
        assertEquals(Map.of("shared.mixins.json", hidden.toRealPath()), result.origins());
        assertEquals(List.of(), result.warnings());
        assertTrue(ConfigCollector.isEarlyPluginFile(hidden));
    }

    @Test
    void aHiddenJarInTheModsFolderIsAPluginAsForHytale() throws IOException {
        Path cwd = Files.createDirectories(root.resolve("hidden-mods"));
        Path mods = Files.createDirectories(cwd.resolve("mods"));
        Path hidden = textJar(
                mods.resolve(".provider.jar"),
                Map.of("manifest.json", "{\"Group\":\"Example\",\"Name\":\"Provider\",\"Version\":\"1.0.0\"}"));
        Map<Path, JsonObject> found = ConfigCollector.enabledModPlugins(
                cwd, ConfigCollector.serverConfig(cwd), new String[0], new ArrayList<>());
        assertEquals(List.of(hidden), List.copyOf(found.keySet()));
    }

    private static void assertSkippedAsUnreadable(ConfigCollector.Result result, Path jar) {
        assertEquals(1, result.warnings().size(), result.warnings().toString());
        ConfigCollector.Problem warning = result.warnings().getFirst();
        assertTrue(warning.message().startsWith("Skipping " + jar + ". It cannot be read: "), warning.message());
        assertTrue(warning.cause() != null, warning.message());
        assertEquals(Map.of(jar, "unreadable"), result.skippedJars());
        assertTrue(result.excludedJars().contains(jar));
    }

    @Test
    void aJarWithoutManifestIsStillAPlainLibrary() throws IOException {
        Path earlyDir = earlyDir("plain");
        Path plain = textJar(earlyDir.resolve("plain.jar"), Map.of("example/Plain.class", "x"));
        ConfigCollector.Result result = collect(earlyDir);
        assertEquals(Map.of(), result.origins());
        assertEquals(Map.of(), result.skippedJars());
        assertEquals(Map.of(), result.pluginIds());
        assertEquals(List.of(), result.warnings());
        assertTrue(!result.excludedJars().contains(plain));
    }

    @Test
    void aConfigListedByOneJarAndSuppliedByALibraryWarnsAndUsesThatCopy() throws IOException {
        Path earlyDir = earlyDir("elsewhere");
        textJar(earlyDir.resolve("a.jar"), Map.of("manifest.json", manifest("\"shared.mixins.json\"")));
        textJar(
                earlyDir.resolve("b.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Group\":\"Example\",\"Name\":\"Holder\",\"Version\":\"1.0.0\"}",
                        "shared.mixins.json",
                        CONFIG));
        ConfigCollector.Result result = collect(earlyDir);
        assertEquals(Map.of("shared.mixins.json", earlyDir.resolve("a.jar").toRealPath()), result.origins());
        assertEquals(CONFIG, new String(result.contents().get("shared.mixins.json"), StandardCharsets.UTF_8));
        assertEquals(
                List.of("Mixin config shared.mixins.json is listed by a.jar but is not in that JAR. Using the copy in"
                        + " b.jar." + ConfigCollector.NEXT_MINOR_STOPS),
                result.warnings().stream().map(ConfigCollector.Problem::message).toList());
    }

    @Test
    void aConfigListedByOneJarAndSuppliedByTheServerWarnsAndUsesThatCopy() throws IOException {
        Path earlyDir = earlyDir("server-supplied");
        textJar(earlyDir.resolve("a.jar"), Map.of("manifest.json", manifest("\"shared.mixins.json\"")));
        Path server = textJar(earlyDir.getParent().resolve("server.jar"), Map.of("shared.mixins.json", CONFIG));
        ConfigCollector.Result result = ConfigCollector.collectMixinConfigs(
                ConfigCollector.serverConfig(earlyDir.getParent()),
                List.of(earlyDir),
                earlyDir.getParent().resolve("Hyinit.jar"),
                server,
                "0.6.0");
        assertEquals(CONFIG, new String(result.contents().get("shared.mixins.json"), StandardCharsets.UTF_8));
        assertEquals(
                List.of("Mixin config shared.mixins.json is listed by a.jar but is not in that JAR. Using the copy in"
                        + " server.jar." + ConfigCollector.NEXT_MINOR_STOPS),
                result.warnings().stream().map(ConfigCollector.Problem::message).toList());
        String message = stop(earlyDir);
        assertTrue(message.contains("a.jar lists Mixin config shared.mixins.json, which is not in that JAR"), message);
    }

    @Test
    void aConfigListedByTwoJarsButStoredInOneWarnsAndUsesThatCopy() throws IOException {
        for (boolean holderFirst : new boolean[] {true, false}) {
            Path earlyDir = earlyDir("listed-twice-" + holderFirst);
            Path holder = textJar(
                    earlyDir.resolve((holderFirst ? "a" : "b") + "-holder.jar"),
                    Map.of(
                            "manifest.json",
                            "{\"Group\":\"Example\",\"Name\":\"Holder\",\"Version\":\"1.0.0\","
                                    + "\"Mixins\":[\"shared.mixins.json\"]}",
                            "shared.mixins.json",
                            CONFIG));
            Path taker = textJar(
                    earlyDir.resolve((holderFirst ? "b" : "a") + "-taker.jar"),
                    Map.of("manifest.json", manifest("\"shared.mixins.json\"")));
            ConfigCollector.Result result = collect(earlyDir);
            assertEquals(Map.of("shared.mixins.json", holder.toRealPath()), result.origins());
            assertEquals(
                    List.of("Mixin config shared.mixins.json is listed by " + taker.getFileName()
                            + " but is not in that JAR. Using the copy in " + holder.getFileName() + "."
                            + ConfigCollector.NEXT_MINOR_STOPS),
                    result.warnings().stream()
                            .map(ConfigCollector.Problem::message)
                            .toList());
        }
    }

    @Test
    void aConfigNameUsedByTwoJarsWarnsAndAppliesOnceOrUnderAnAlias() throws IOException {
        String other = "{\"package\":\"other.mixin\",\"mixins\":[]}";
        for (String second : List.of(CONFIG, other)) {
            Path earlyDir = twoJarsWithSharedConfig("twice" + second.length(), second);
            ConfigCollector.Result result = collect(earlyDir);
            Path b = earlyDir.resolve("b.jar").toRealPath();
            assertEquals(1, result.warnings().size(), result.warnings().toString());
            String warning = result.warnings().getFirst().message();
            assertTrue(warning.endsWith(ConfigCollector.NEXT_MINOR_STOPS), warning);
            if (second.equals(CONFIG)) {
                assertTrue(warning.contains("is identical to the one in a.jar. It is applied once."), warning);
                assertEquals(Set.of("shared.mixins.json"), result.origins().keySet());
            } else {
                assertTrue(warning.contains("It is applied as b.jar!/shared.mixins.json."), warning);
                assertEquals(b, result.origins().get("b.jar!/shared.mixins.json"));
                assertEquals(
                        other, new String(result.contents().get("b.jar!/shared.mixins.json"), StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    void aConfigNameUsedByTwoJarsWithOverlappingPackagesStopsStartup() throws IOException {
        Path earlyDir = twoJarsWithSharedConfig("overlap", "{\"package\":\"example.mixin.sub\",\"mixins\":[]}");
        assertEquals(
                "Mixin config shared.mixins.json in "
                        + earlyDir.resolve("b.jar").toRealPath()
                        + " has the same name as the one in "
                        + earlyDir.resolve("a.jar").toRealPath()
                        + " and an overlapping mixin package. Give each config a unique name.",
                stop(earlyDir));
    }

    private Path twoJarsWithSharedConfig(String name, String second) throws IOException {
        Path earlyDir = earlyDir(name);
        textJar(
                earlyDir.resolve("a.jar"),
                Map.of("manifest.json", manifest("\"shared.mixins.json\""), "shared.mixins.json", CONFIG));
        textJar(
                earlyDir.resolve("b.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Group\":\"Example\",\"Name\":\"Other\",\"Version\":\"1.0.0\","
                                + "\"Mixins\":[\"shared.mixins.json\"]}",
                        "shared.mixins.json",
                        second));
        return earlyDir;
    }

    @Test
    void aHyxinOrIgniteJarIsSkippedWithAWarning() throws IOException {
        for (String id : List.of("Build-9:Hyxin", "vectrix.space:Ignite")) {
            String[] parts = id.split(":");
            Path earlyDir = earlyDir(parts[1]);
            Path jar = textJar(
                            earlyDir.resolve("loader.jar"),
                            Map.of(
                                    "manifest.json",
                                    "{\"Group\":\"" + parts[0] + "\",\"Name\":\"" + parts[1]
                                            + "\",\"Version\":\"1.0.0\"}"))
                    .toRealPath();
            ConfigCollector.Result result = collect(earlyDir);
            assertEquals(Map.of(jar, parts[1].toLowerCase(Locale.ROOT)), result.skippedJars());
            assertTrue(result.excludedJars().contains(jar));
            assertEquals(1, result.warnings().size(), result.warnings().toString());
            assertTrue(
                    result.warnings().getFirst().message().startsWith("Skipping " + jar + ". "),
                    result.warnings().toString());
        }
    }

    @Test
    void anInvalidSharedPackagesValueWarnsAndIsIgnored() throws IOException {
        ConfigCollector.Result result = warnOn("shared", "\"HyinitSharedPackages\":[\"example.shared\",\"other.*\"]");
        String message = result.warnings().getFirst().message();
        assertTrue(message.startsWith("Ignoring HyinitSharedPackages in invalid.jar: "), message);
        assertTrue(message.contains("other.*") && message.contains("Java package names"), message);
        assertTrue(message.endsWith(ConfigCollector.NEXT_MINOR_STOPS), message);
        assertTrue(result.sharedPackages().isEmpty(), result.sharedPackages().toString());
    }

    @Test
    void anUnknownChangedTargetsValueWarnsAndIsCompared() throws IOException {
        Path earlyDir = earlyDir("changed");
        Path jar = textJar(
                earlyDir.resolve("newer.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Group\":\"Example\",\"Name\":\"Newer\",\"Version\":\"1.0.0\","
                                + "\"HyinitChangedTargets\":\"off\"}"));
        ConfigCollector.Result result = collect(earlyDir);
        assertEquals(Set.of(jar.toRealPath()), result.changedTargets());
        assertEquals(1, result.warnings().size(), result.warnings().toString());
        assertTrue(
                result.warnings().getFirst().message().startsWith("newer.jar sets HyinitChangedTargets to \"off\""),
                result.warnings().toString());
    }

    @Test
    void anInvalidMixinCompatibilityValueWarnsAndUsesTheDefault() throws IOException {
        for (String value : List.of("\"newest\"", "17")) {
            ConfigCollector.Result result = warnOn("compat" + value.length(), "\"HyinitMixinCompatibility\":" + value);
            String message = result.warnings().getFirst().message();
            assertTrue(message.startsWith("Ignoring HyinitMixinCompatibility in invalid.jar: "), message);
            assertTrue(message.contains("0.17.5") && message.endsWith(ConfigCollector.NEXT_MINOR_STOPS), message);
            assertEquals(Map.of(), result.mixinCompatibility());
        }
    }

    @Test
    void aSecondJarWithTheSamePluginIdStopsStartup() throws IOException {
        Path earlyDir = earlyDir("dupe");
        String manifest = "{\"Group\":\"Example\",\"Name\":\"Dupe\",\"Version\":\"1.0.0\"}";
        Path first = textJar(earlyDir.resolve("a.jar"), Map.of("manifest.json", manifest, "a.txt", "a"));
        textJar(earlyDir.resolve("b.jar"), Map.of("manifest.json", manifest, "b.txt", "b"));
        String message = stop(earlyDir);
        assertEquals(
                "Duplicate early plugin ID Example:Dupe in " + first.toRealPath() + " and "
                        + earlyDir.resolve("b.jar").toRealPath() + ". Remove one of the JARs.",
                message);
    }

    @Test
    void anIdenticalCopyIsSkippedWithAWarning() throws IOException {
        Path earlyDir = earlyDir("copy");
        String manifest = "{\"Group\":\"Example\",\"Name\":\"Copy\",\"Version\":\"1.0.0\"}";
        Path first = textJar(earlyDir.resolve("a.jar"), Map.of("manifest.json", manifest));
        Files.copy(first, earlyDir.resolve("b.jar"));
        ConfigCollector.Result result = collect(earlyDir);
        assertEquals(Map.of(earlyDir.resolve("b.jar").toRealPath(), "copy"), result.skippedJars());
        assertEquals(1, result.warnings().size(), result.warnings().toString());
        assertTrue(
                result.warnings().get(0).message().contains("identical copy"),
                result.warnings().toString());
    }

    @Test
    void anotherHyinitJarIsSkippedWithAWarning() throws IOException {
        Path earlyDir = earlyDir("hyinit");
        textJar(
                earlyDir.resolve("other.jar"),
                Map.of("manifest.json", "{\"Group\":\"IroriPowered\",\"Name\":\"Hyinit\",\"Version\":\"9.9.9\"}"));
        ConfigCollector.Result result = collect(earlyDir);
        assertEquals(Map.of(earlyDir.resolve("other.jar").toRealPath(), "hyinit"), result.skippedJars());
        assertTrue(
                result.warnings().get(0).message().contains("another Hyinit JAR"),
                result.warnings().toString());
    }

    @Test
    void aDisabledPluginKeepsItsClassesButNotItsMixins() throws IOException {
        Path earlyDir = earlyDir("disabled");
        Path jar = textJar(
                earlyDir.resolve("off.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Group\":\"Example\",\"Name\":\"Off\",\"Version\":\"1.0.0\","
                                + "\"DisabledByDefault\":true,\"Mixins\":[\"off.mixins.json\"]}",
                        "off.mixins.json",
                        CONFIG));
        ConfigCollector.Result result = collect(earlyDir);
        assertEquals(Map.of(jar.toRealPath(), "disabled"), result.skippedJars());
        assertEquals(Set.of(jar.toRealPath()), result.mixinsSkipped());
        assertEquals(Map.of(), result.origins());
        assertTrue(!result.excludedJars().contains(jar.toRealPath()));
    }

    @Test
    void aJarThatNeedsANewerHyinitStopsStartupWithOneLine() throws IOException {
        String message = stopOn("newer", "\"HyinitVersion\":\">=0.7.0\"");
        assertEquals(
                "invalid.jar needs Hyinit >=0.7.0, but this is Hyinit 0.6.0. Update Hyinit or remove invalid.jar.",
                message);
    }

    @Test
    void aMetHyinitVersionRangeStarts() throws IOException {
        for (String range : List.of(">=0.6.0", "^0.6.0", ">=0.6.0-pre.1 <0.7.0", "*")) {
            Path earlyDir = earlyDir("met" + Math.abs(range.hashCode()));
            textJar(
                    earlyDir.resolve("ok.jar"),
                    Map.of(
                            "manifest.json",
                            "{\"Group\":\"Example\",\"Name\":\"Ok\",\"HyinitVersion\":\"" + range + "\"}"));
            assertEquals(Map.of(), collect(earlyDir).skippedJars(), range);
        }
    }

    @Test
    void aHyinitPreReleaseIsOlderThanItsRelease() throws IOException {
        Path earlyDir = earlyDir("pre");
        textJar(
                earlyDir.resolve("needs.jar"),
                Map.of("manifest.json", "{\"Group\":\"Example\",\"Name\":\"Needs\",\"HyinitVersion\":\">=0.6.0\"}"));
        ConfigCollector.StartupValidationException stop = assertThrows(
                ConfigCollector.StartupValidationException.class,
                () -> ConfigCollector.collectMixinConfigs(
                        ConfigCollector.serverConfig(earlyDir.getParent()),
                        List.of(earlyDir),
                        earlyDir.getParent().resolve("Hyinit.jar"),
                        "0.6.0-pre.2"));
        assertTrue(stop.getMessage().contains("this is Hyinit 0.6.0-pre.2"), stop.getMessage());
    }

    @Test
    void anInvalidHyinitVersionStopsStartup() throws IOException {
        String message = stopOn("badrange", "\"HyinitVersion\":\"soon\"");
        assertTrue(message.contains("invalid.jar has an invalid HyinitVersion \"soon\""), message);
    }

    @Test
    void aDisabledPluginDoesNotNeedItsHyinitVersion() throws IOException {
        Path earlyDir = earlyDir("disabled-version");
        Path jar = textJar(
                earlyDir.resolve("off.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Group\":\"Example\",\"Name\":\"Off\",\"DisabledByDefault\":true,"
                                + "\"HyinitVersion\":\">=9.0.0\"}"));
        assertEquals(Map.of(jar.toRealPath(), "disabled"), collect(earlyDir).skippedJars());
    }

    @Test
    void everyBrokenJarIsReportedInOnePass() throws IOException {
        Path earlyDir = earlyDir("many");
        textJar(
                earlyDir.resolve("a-newer.jar"),
                Map.of("manifest.json", "{\"Group\":\"Example\",\"Name\":\"A\",\"HyinitVersion\":\">=0.7.0\"}"));
        textJar(
                earlyDir.resolve("b-fine.jar"),
                Map.of("manifest.json", manifest("\"b.mixins.json\""), "b.mixins.json", CONFIG));
        textJar(
                earlyDir.resolve("d-missing.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Group\":\"Example\",\"Name\":\"D\","
                                + "\"Mixins\":[\"_hyinit.d.mixins.json\",\"gone.mixins.json\"]}"));
        ConfigCollector.StartupValidationException stop =
                assertThrows(ConfigCollector.StartupValidationException.class, () -> collect(earlyDir));
        List<String> problems = stop.problems();
        assertEquals(3, problems.size(), problems.toString());
        assertTrue(problems.get(0).startsWith("a-newer.jar needs Hyinit >=0.7.0"), problems.toString());
        assertTrue(problems.get(1).contains("lists Mixin config _hyinit.d.mixins.json"), problems.toString());
        assertTrue(
                problems.get(2).contains("lists Mixin config gone.mixins.json, which is not in that JAR"),
                problems.toString());
        assertEquals(String.join(System.lineSeparator(), problems), stop.getMessage());
    }

    private ConfigCollector.Result warnOn(String name, String field) throws IOException {
        ConfigCollector.Result result = collect(invalidJar(name, field));
        assertEquals(1, result.warnings().size(), result.warnings().toString());
        return result;
    }

    private String stopOn(String name, String field) throws IOException {
        return stop(invalidJar(name, field));
    }

    private Path invalidJar(String name, String field) throws IOException {
        Path earlyDir = earlyDir(name);
        textJar(
                earlyDir.resolve("invalid.jar"),
                Map.of(
                        "manifest.json",
                        "{\"Group\":\"Example\",\"Name\":\"Invalid\",\"Version\":\"1.0.0\"," + field + "}"));
        return earlyDir;
    }

    private Path earlyDir(String name) throws IOException {
        return Files.createDirectories(root.resolve(name).resolve("earlyplugins"))
                .toRealPath();
    }

    private static String manifest(String configs) {
        return "{\"Group\":\"Example\",\"Name\":\"Taker\",\"Version\":\"1.0.0\",\"Mixins\":[" + configs + "]}";
    }

    private static ConfigCollector.Result collect(Path earlyDir) {
        return ConfigCollector.collectMixinConfigs(
                ConfigCollector.serverConfig(earlyDir.getParent()),
                List.of(earlyDir),
                earlyDir.getParent().resolve("Hyinit.jar"),
                "0.6.0");
    }

    private static String stop(Path earlyDir) {
        return assertThrows(ConfigCollector.StartupValidationException.class, () -> collect(earlyDir))
                .getMessage();
    }
}
