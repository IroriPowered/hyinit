package cc.irori.hyinit;

import cc.irori.hyinit.mixin.MixinCompatibility;
import cc.irori.hyinit.shared.DiagnosticsStore;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

record LaunchPlan(
        Path cwd,
        Path serverJar,
        Path selfJar,
        String hytaleVersion,
        List<Path> earlyPluginDirs,
        Path defaultEarlyPluginDir,
        ConfigCollector.Result result,
        Map<String, String> pluginVersions,
        Map<Path, JsonObject> modJars,
        List<Path> earlyJars,
        Map<Path, String> earlyLabels,
        List<Path> knownPaths) {

    private static final HyinitLogger LOGGER = HyinitLogger.get();

    static LaunchPlan resolve(String[] args, Path serverJar, Path selfJar, String version, String hytaleVersion)
            throws IOException {
        Path cwd = Paths.get("").toAbsolutePath().normalize();
        Set<Path> earlyPluginDirsSet = new LinkedHashSet<>();
        Path defaultEarlyPluginDir = addEarlyPluginDirectory(earlyPluginDirsSet, cwd.resolve("earlyplugins"));
        Path selfDir = ServerJarLocator.getSelfDirectory();
        if (selfDir != null) {
            addEarlyPluginDirectory(earlyPluginDirsSet, selfDir.resolve("earlyplugins"));
        }
        for (String dir : LauncherOptions.list(args, LauncherOptions.EARLY_PLUGINS)) {
            addEarlyPluginDirectory(earlyPluginDirsSet, Paths.get(dir));
        }
        List<Path> earlyPluginDirs = new ArrayList<>(earlyPluginDirsSet);

        ConfigCollector.ServerConfig serverConfig = ConfigCollector.serverConfig(cwd);
        ConfigCollector.Result collected =
                ConfigCollector.collectMixinConfigs(serverConfig, earlyPluginDirs, selfJar, serverJar, version);
        collected.warnings().forEach(warning -> {
            if (warning.cause() == null) {
                LOGGER.warn(warning.message());
            } else {
                LOGGER.warn(warning.message(), warning.cause());
            }
        });
        Map<Path, JsonObject> modJars = new LinkedHashMap<>();
        Plugins plugins = plugins(collected, cwd, serverConfig, serverJar, hytaleVersion, version, args, modJars);
        ConfigCollector.Result result = collected.withRefused(plugins.refused());

        List<Path> earlyJars = new ArrayList<>();
        Map<Path, String> earlyLabels = new LinkedHashMap<>();
        List<Path> knownPaths = new ArrayList<>(List.of(cwd, serverJar, selfJar));
        knownPaths.addAll(earlyPluginDirs);
        result.discovered().forEach((jar, path) -> {
            knownPaths.add(path);
            if (!result.excludedJars().contains(jar)) {
                earlyJars.add(jar);
                if (!result.skippedJars().containsKey(jar)) {
                    earlyLabels.put(jar, label(cwd, path));
                }
            }
        });
        return new LaunchPlan(
                cwd,
                serverJar,
                selfJar,
                hytaleVersion,
                List.copyOf(earlyPluginDirs),
                defaultEarlyPluginDir,
                result,
                plugins.versions(),
                Collections.unmodifiableMap(modJars),
                List.copyOf(earlyJars),
                Collections.unmodifiableMap(earlyLabels),
                List.copyOf(knownPaths));
    }

    private static Path addEarlyPluginDirectory(Set<Path> directories, Path directory) throws IOException {
        if (Files.isDirectory(directory)) {
            Path canonicalDirectory = directory.toRealPath();
            directories.add(canonicalDirectory);
            return canonicalDirectory;
        }
        return null;
    }

    static String label(Path cwd, Path jar) {
        Path absolute = jar.toAbsolutePath().normalize();
        Path shown = relative(cwd, absolute);
        if (shown.startsWith("..") || shown.isAbsolute()) {
            try {
                Path parent = absolute.getParent();
                Path real = parent == null ? absolute : parent.toRealPath().resolve(absolute.getFileName());
                shown = relative(cwd.toRealPath(), real);
            } catch (IOException e) {
                return shown.toString().replace('\\', '/');
            }
        }
        return shown.toString().replace('\\', '/');
    }

    private static Path relative(Path base, Path path) {
        try {
            return base.relativize(path);
        } catch (IllegalArgumentException e) {
            return path;
        }
    }

    private record Plugins(Map<String, String> versions, Set<Path> refused) {}

    private static Plugins plugins(
            ConfigCollector.Result result,
            Path cwd,
            ConfigCollector.ServerConfig serverConfig,
            Path serverJar,
            String hytaleVersion,
            String hyinitVersion,
            String[] args,
            Map<Path, JsonObject> modJars)
            throws IOException {
        List<ConfigCollector.Problem> warnings = new ArrayList<>();
        modJars.putAll(ConfigCollector.enabledModPlugins(cwd, serverConfig, args, warnings));
        Map<String, String> core = new HashMap<>();
        try {
            core.putAll(ConfigCollector.enabledCorePlugins(
                    serverConfig, serverJar, hytaleVersion == null ? "0.0.0-dev" : hytaleVersion, warnings));
        } catch (IOException e) {
            String message = "Cannot list the plugins inside " + serverJar
                    + ". @IfPlugin, @UnlessPlugin and Dependencies only see early plugins and the mods folder";
            HyinitLogger.warnProblem(message, DiagnosticsStore.fileName(serverJar), e);
        }
        for (ConfigCollector.Problem warning : warnings) {
            HyinitLogger.warnProblem(warning.message(), DiagnosticsStore.fileName(warning.jar()), warning.cause());
        }
        Map<Path, JsonObject> loadedByHytale = new HashMap<>(modJars);
        Map<Path, String> ids = new HashMap<>();
        modJars.forEach((jar, manifest) -> ids.put(jar, ConfigCollector.pluginId(manifest)));
        result.manifests().forEach((jar, manifest) -> {
            if (result.jarsWithMainClass().contains(jar)) {
                loadedByHytale.putIfAbsent(jar, manifest);
                ids.putIfAbsent(jar, result.pluginIds().get(jar));
            }
        });
        Map<Path, JsonObject> earlyOnly = new HashMap<>(result.manifests());
        earlyOnly.keySet().removeAll(result.jarsWithMainClass());
        Requirements.earlyOnlyServerVersions(earlyOnly, hytaleVersion)
                .forEach(warning ->
                        HyinitLogger.warnProblem(warning.message(), DiagnosticsStore.fileName(warning.jar()), null));
        Map<Path, String> refused = Requirements.refused(
                loadedByHytale, ids, loadedByHytale.keySet(), core, Requirements.groupRequired(serverJar));
        refused.forEach((jar, message) -> {
            if (result.manifests().containsKey(jar)) {
                HyinitLogger.warnProblem(message, DiagnosticsStore.fileName(jar), null);
            }
        });
        Map<String, String> plugins =
                versions(hyinitVersion, loadedByHytale, ids, earlyOnly, result.pluginIds(), core, refused.keySet());
        Set<Path> refusedEarly = new HashSet<>(refused.keySet());
        refusedEarly.retainAll(result.manifests().keySet());
        modJars.keySet().removeAll(refused.keySet());
        return new Plugins(plugins, Set.copyOf(refusedEarly));
    }

    static Map<String, String> versions(
            String hyinitVersion,
            Map<Path, JsonObject> loadedByHytale,
            Map<Path, String> nativeIds,
            Map<Path, JsonObject> earlyOnly,
            Map<Path, String> earlyIds,
            Map<String, String> core,
            Set<Path> refused) {
        Map<String, String> plugins = new HashMap<>();
        plugins.put(ConfigCollector.HYINIT_ID, hyinitVersion);
        new TreeMap<>(loadedByHytale).forEach((jar, manifest) -> {
            if (!refused.contains(jar)) {
                Requirements.ids(nativeIds.get(jar), manifest).forEach(plugins::putIfAbsent);
            }
        });
        core.forEach(plugins::putIfAbsent);
        new TreeMap<>(earlyOnly).forEach((jar, manifest) -> {
            if (!refused.contains(jar)) {
                Requirements.ids(earlyIds.get(jar), manifest).forEach(plugins::putIfAbsent);
            }
        });
        return Collections.unmodifiableMap(plugins);
    }

    void recordStartup() {
        recordStartup(result, earlyJars, knownPaths);
    }

    static void recordStartup(ConfigCollector.Result result, List<Path> earlyJars, List<Path> knownPaths) {
        List<Path> known = new ArrayList<>(knownPaths);
        known.addAll(earlyJars);
        known.addAll(result.excludedJars());
        known.addAll(result.pluginIds().keySet());
        for (ConfigCollector.Problem problem : result.warnings()) {
            known.add(problem.jar());
        }
        String home = System.getProperty("user.home");
        if (home != null && !home.isEmpty()) {
            known.add(Paths.get(home));
        }
        LoaderDiagnostics.WRITER.addKnownPaths(known);
        for (ConfigCollector.Problem problem : result.warnings()) {
            LoaderDiagnostics.WRITER.addProblem(
                    DiagnosticsStore.WARN,
                    problem.message(),
                    DiagnosticsStore.fileName(problem.jar()),
                    problem.cause());
        }
        Map<Path, List<String>> configsByJar = new HashMap<>();
        result.origins()
                .forEach((config, jar) -> configsByJar
                        .computeIfAbsent(jar, key -> new ArrayList<>())
                        .add(config));
        List<Map<String, Object>> sources = new ArrayList<>();
        for (Path jar : earlyJars) {
            Map<String, Object> source = new LinkedHashMap<>();
            Integer compatibility = result.mixinCompatibility().get(jar);
            source.put("file", DiagnosticsStore.fileName(jar));
            source.put("pluginId", result.pluginIds().get(jar));
            source.put("version", result.versions().get(jar));
            source.put("hasMain", result.jarsWithMainClass().contains(jar));
            source.put("mixinsSkipped", result.mixinsSkipped().contains(jar));
            source.put("mixinCompatibility", compatibility == null ? null : MixinCompatibility.format(compatibility));
            source.put("sha256", sha256(jar));
            source.put("configs", configsByJar.getOrDefault(jar, List.of()));
            sources.add(source);
        }
        LoaderDiagnostics.WRITER.setSources(sources);
    }

    private static String sha256(Path jar) {
        try (InputStream in = Files.newInputStream(jar)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            String message = "Failed to compute the SHA-256 of " + jar;
            HyinitLogger.warnProblem(message, DiagnosticsStore.fileName(jar), e);
            return null;
        }
    }
}
