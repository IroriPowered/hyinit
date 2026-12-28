/*
 * Copyright 2016 FabricMC
 * Copyright 2026 IroriPowered
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cc.irori.hyinit;

import cc.irori.hyinit.mixin.CrashBlame;
import cc.irori.hyinit.mixin.HyinitClassLoader;
import cc.irori.hyinit.mixin.HyinitMixinBootstrap;
import cc.irori.hyinit.mixin.HyinitMixinService;
import cc.irori.hyinit.mixin.MixinCompatibility;
import cc.irori.hyinit.mixin.MixinConditions;
import cc.irori.hyinit.mixin.MixinConflictCheck;
import cc.irori.hyinit.mixin.MixinErrorRecorder;
import cc.irori.hyinit.mixin.MixinOriginExtension;
import cc.irori.hyinit.mixin.OptionalPatchCheck;
import cc.irori.hyinit.shared.DiagnosticsStore;
import cc.irori.hyinit.shared.SourceMetadata;
import cc.irori.hyinit.util.LoaderUtil;
import cc.irori.hyinit.util.UrlUtil;
import com.google.gson.JsonParser;
import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import com.llamalad7.mixinextras.service.MixinExtrasVersion;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.jar.JarFile;
import java.util.logging.LogManager;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.FabricUtil;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigSource;
import org.spongepowered.asm.mixin.throwables.MixinError;
import org.spongepowered.asm.mixin.transformer.Config;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.mixin.transformer.throwables.InvalidMixinException;

public final class Main {

    private static final HyinitLogger LOGGER = HyinitLogger.get();

    private static final String HYTALE_MAIN = "com.hypixel.hytale.Main";
    private static final String HYTALE_SERVER = "com.hypixel.hytale.server.core.HytaleServer";
    private static final String FAIL_ON_CLASS_CONFLICTS = "hyinit.failOnClassConflicts";

    static void main(String[] args) throws Throwable {
        if (Main.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toString()
                .contains("!/")) {
            relaunchWithEscapedUrl(args);
            return;
        }
        if (List.of(args).contains("--version")) {
            System.out.println("Hyinit " + version());
            System.out.println("Hytale " + locatedHytaleVersion(args));
            return;
        }
        try {
            LauncherOptions.validate(args);
            String fingerprints = LauncherOptions.value(args, LauncherOptions.WRITE_FINGERPRINTS);
            if (fingerprints != null) {
                Path modJar = Path.of(fingerprints);
                List<Fingerprints.Server> servers = new ArrayList<>();
                for (String server : LauncherOptions.values(args, LauncherOptions.FINGERPRINT_SERVER)) {
                    servers.add(Fingerprints.server(server));
                }
                if (servers.isEmpty()) {
                    servers.add(
                            Fingerprints.server(ServerJarLocator.locate(args).toString()));
                }
                int count = Fingerprints.write(modJar, servers);
                System.out.println("Wrote " + count + " target fingerprint(s) for Hytale "
                        + String.join(
                                ", ",
                                servers.stream()
                                        .map(Fingerprints.Server::version)
                                        .toList()) + " to "
                        + Fingerprints.ENTRY + " in " + modJar.getFileName());
                return;
            }
            launch(args, ServerJarLocator.locate(args), false);
        } catch (ConfigCollector.StartupValidationException e) {
            stop(e);
        }
    }

    private static void relaunchWithEscapedUrl(String[] args) throws Throwable {
        ClassLoader systemLoader = Main.class.getClassLoader();
        ClassLoader parent = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if (name.equals(HyinitLogManager.class.getName())) {
                    return systemLoader.loadClass(name);
                }
                throw new ClassNotFoundException(name);
            }
        };
        URLClassLoader loader =
                new URLClassLoader("Hyinit", new URL[] {UrlUtil.asUrl(UrlUtil.LOADER_CODE_SOURCE)}, parent);
        Thread.currentThread().setContextClassLoader(loader);
        Method main = loader.loadClass(Main.class.getName()).getDeclaredMethod("main", String[].class);
        main.setAccessible(true);
        MethodHandles.lookup().unreflect(main).invokeExact(args);
    }

    private static void stop(ConfigCollector.StartupValidationException e) {
        if (e.getCause() != null) {
            LOGGER.error(e.getMessage(), e.getCause());
        } else {
            e.problems().forEach(LOGGER::error);
            if (e.problems().size() > 1) {
                LOGGER.error("Hyinit found " + e.problems().size() + " problems. Fix all of them to start the server.");
            }
        }
        System.exit(1);
    }

    public static void launchFromEarlyPlugin(String[] args, Path serverJar) throws Exception {
        Thread.currentThread().setContextClassLoader(Main.class.getClassLoader());
        ForkJoinPool.commonPool();
        try {
            LauncherOptions.validate(args);
            launch(args, serverJar, true);
        } catch (ConfigCollector.StartupValidationException e) {
            stop(e);
        }
    }

    private static String version() throws IOException {
        try (Reader reader =
                new InputStreamReader(Main.class.getResourceAsStream("/manifest.json"), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader)
                    .getAsJsonObject()
                    .get("Version")
                    .getAsString();
        }
    }

    static String recordLaunch(boolean fromEarlyPlugin) throws IOException {
        String version = version();
        System.setProperty("hyinit.version", version);
        LoaderDiagnostics.WRITER.setLaunch(
                version,
                fromEarlyPlugin ? "earlyPlugin" : "launcher",
                MixinBootstrap.VERSION,
                MixinExtrasVersion.LATEST.toString(),
                MixinCompatibility.format(MixinCompatibility.LATEST));
        return version;
    }

    private static void launch(String[] args, Path serverJar, boolean fromEarlyPlugin) throws Exception {
        long launchStart = System.nanoTime();
        String version = recordLaunch(fromEarlyPlugin);
        boolean checking = LauncherOptions.flag(args, LauncherOptions.CHECK_MIXINS);
        boolean checkingMods = LauncherOptions.flag(args, LauncherOptions.CHECK_MODS);
        String hytaleVersion = hytaleVersion(serverJar);
        LoaderDiagnostics.WRITER.setHytaleVersion(hytaleVersion);
        LOGGER.info("Hyinit " + version + " on Hytale " + (hytaleVersion == null ? "unknown" : hytaleVersion) + " ("
                + serverJar + ")");
        if (!fromEarlyPlugin) {
            addToSystemClassPath(serverJar);
        }

        Path selfJar = Paths.get(Main.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI())
                .toRealPath();

        HyinitClassLoader classLoader = new HyinitClassLoader();
        classLoader.addCodeSource(serverJar, new SourceMetadata(false));

        LaunchPlan plan = LaunchPlan.resolve(args, serverJar, selfJar, version, hytaleVersion);
        ConfigCollector.Result result = plan.result();
        LoaderDiagnostics.WRITER.setSkippedJars(result.excludedJars());
        List<Path> earlyJars = plan.earlyJars();
        Map<Path, String> earlyLabels = plan.earlyLabels();
        for (Path jar : earlyJars) {
            classLoader.addCodeSource(
                    jar,
                    new SourceMetadata(
                            true,
                            result.jarsWithMainClass().contains(jar),
                            result.sharedPackages().getOrDefault(jar, Set.of()),
                            result.mixinsSkipped().contains(jar)));
        }
        plan.recordStartup();
        ClassConflicts.Report conflicts = ClassConflicts.find(List.of(serverJar, selfJar), earlyJars);
        conflicts.errors().forEach(LOGGER::warn);
        conflicts
                .errors()
                .forEach(error -> LoaderDiagnostics.WRITER.addProblem(DiagnosticsStore.WARN, error, null, null));
        if (Boolean.getBoolean(FAIL_ON_CLASS_CONFLICTS)
                && !conflicts.conflicts().isEmpty()) {
            conflicts.conflicts().forEach(LOGGER::error);
            throw new ConfigCollector.StartupValidationException(
                    conflicts.conflicts().size()
                            + " conflicting early plugin JAR pair(s) found and -D" + FAIL_ON_CLASS_CONFLICTS
                            + "=true is set. See the errors above.");
        }
        conflicts.conflicts().forEach(LOGGER::warn);
        conflicts
                .conflicts()
                .forEach(conflict -> LoaderDiagnostics.WRITER.addProblem(DiagnosticsStore.WARN, conflict, null, null));

        List<Path> earlyPluginDirs = new ArrayList<>(plan.earlyPluginDirs());
        earlyPluginDirs.remove(plan.defaultEarlyPluginDir());
        final String[] serverArgs = ServerJarLocator.buildServerArgs(args, earlyPluginDirs);

        HyinitMixinService.setGameClassLoader(classLoader);
        HyinitMixinService.setConfigResources(result.contents());

        Set<String> configs = result.origins().keySet();
        LOGGER.info("Found " + configs.size() + " Mixin config(s):");
        for (String cfg : configs) {
            LOGGER.info("  - " + cfg + " (" + result.origins().get(cfg).getFileName() + ")");
        }

        System.setProperty("java.util.logging.manager", HyinitLogManager.class.getName());
        LogManager logManager = LogManager.getLogManager();
        if (logManager.getClass() != HyinitLogManager.class) {
            LOGGER.warn("java.util.logging was set up before Hyinit started, with " + logManager.getClass() + " from "
                    + logManager.getClass().getClassLoader() + ". Hytale's log handling may not work.");
        }

        System.setProperty("mixin.bootstrapService", HyinitMixinBootstrap.class.getName());
        System.setProperty("mixin.service", HyinitMixinService.class.getName());
        if (checking && System.getProperty("mixin.debug.countInjections") == null) {
            System.setProperty("mixin.debug.countInjections", "true");
        }
        if (checking) {
            LoaderDiagnostics.WRITER.collectPrepareFailures();
        }

        MixinBootstrap.init();
        MixinExtrasBootstrap.init();

        classLoader.initializeTransformer();

        String report = LauncherOptions.value(args, LauncherOptions.REPORT);
        LaunchChecks.Findings findings = new LaunchChecks.Findings(new ArrayList<>(), new ArrayList<>());
        if (checking || !checkingMods) {
            LaunchChecks.changedTargets(
                    new LaunchChecks.CheckRun(
                            serverJar, hytaleVersion, report, checking, checkingMods ? earlyLabels.keySet() : Set.of()),
                    result,
                    MixinConditions.guard(new MixinConditions.Context(
                            serverJar.getFileName().toString(), hytaleVersion, plan.pluginVersions())),
                    earlyJars,
                    findings);
        }
        MixinConditions.Context context =
                new MixinConditions.Context(serverJar.getFileName().toString(), hytaleVersion, plan.pluginVersions());
        LaunchChecks.ModFindings modFindings = null;
        if (checkingMods) {
            modFindings = LaunchChecks.checkMods(
                    new LaunchChecks.CheckRun(serverJar, hytaleVersion, report, true, Set.of()),
                    MixinConditions.guard(context),
                    plan.modJars(),
                    earlyLabels,
                    plan.cwd(),
                    selfJar);
            if (!checking) {
                System.exit(LaunchChecks.checkModsOnly(modFindings, args) ? 0 : 1);
            }
        }
        for (String config : configs) {
            Path origin = result.origins().get(config);
            try {
                addConfiguration(
                        config,
                        origin,
                        result.mixinCompatibility().getOrDefault(origin, MixinCompatibility.UNDECLARED));
            } catch (RuntimeException | MixinError e) {
                String message = "Mixin cannot read config " + config + " in " + origin.getFileName() + ": "
                        + rootMessage(e) + ". Update or remove " + origin.getFileName() + ".";
                throw new ConfigCollector.StartupValidationException(message, e);
            }
        }

        addConfiguration("_hyinit.mixins.json", selfJar, MixinCompatibility.LATEST);
        addConfiguration("_hyinit.optional.mixins.json", selfJar, MixinCompatibility.LATEST);

        List<Config> registered = List.copyOf(Mixins.getConfigs());
        HyinitClassLoader.setMixinConfigs(registered);
        installDiagnostics(classLoader, registered);
        MixinConditions.prepare(classLoader, registered, context);

        finishMixinBootstrapping();
        MixinConditions.stopOnLateErrors();

        if (checking) {
            System.exit(
                    LaunchChecks.checkMixins(classLoader, registered, findings, modFindings, result, earlyJars, args)
                            ? 0
                            : 1);
        }

        CrashBlame.install();

        Thread current = Thread.currentThread();
        current.setContextClassLoader(classLoader);
        Throwable failure;
        try {
            Class<?> mainClass = classLoader.loadClass(HYTALE_MAIN);
            MethodHandle mainHandle = MethodHandles.lookup()
                    .findStatic(mainClass, "main", MethodType.methodType(void.class, String[].class))
                    .asFixedArity();
            LoaderDiagnostics.WRITER.setBootstrapMillis((System.nanoTime() - launchStart) / 1_000_000);
            mainHandle.invoke((Object) serverArgs);
            return;
        } catch (Throwable t) {
            failure = t;
        }
        if (isServerRunning(classLoader)) {
            current.getUncaughtExceptionHandler().uncaughtException(current, failure);
            return;
        }
        String message = invalidMixinMessage(failure);
        if (message != null) {
            throw new ConfigCollector.StartupValidationException(message);
        }
        try {
            current.getUncaughtExceptionHandler().uncaughtException(current, failure);
        } finally {
            HyinitLogManager.finishLogging();
            System.exit(1);
        }
    }

    private static boolean isServerRunning(HyinitClassLoader classLoader) {
        if (!classLoader.isClassLoaded(HYTALE_SERVER)) {
            return false;
        }
        try {
            Class<?> serverClass = classLoader.loadClass(HYTALE_SERVER);
            Object server = serverClass.getMethod("get").invoke(null);
            return server != null
                    && ((boolean) serverClass.getMethod("isBooted").invoke(server)
                            || (boolean) serverClass.getMethod("isShuttingDown").invoke(server));
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    private static void addToSystemClassPath(Path serverJar) throws IOException {
        String serverMain = LoaderUtil.getClassFileName(HYTALE_MAIN);
        URL visible = ClassLoader.getSystemResource(serverMain);
        if (visible != null) {
            Path source = jarOf(visible);
            if (source == null || !Files.isSameFile(source, serverJar)) {
                LOGGER.info("The system class path already holds another copy of the server (" + visible
                        + "), so early plugins that read server classes through the system class loader see that copy"
                        + " instead of " + serverJar.getFileName() + ".");
            }
            return;
        }
        if (!SystemClassPath.append(ClassLoader.getSystemClassLoader(), serverJar)
                || ClassLoader.getSystemResource(serverMain) == null) {
            LOGGER.info("Cannot add " + serverJar.getFileName()
                    + " to the system class path, so early plugins that read server classes through the system class"
                    + " loader will not find them. This needs java -jar with the Hyinit JAR, the default system class"
                    + " loader and a server JAR path the Java runtime can put on its class path.");
        }
    }

    private static Path jarOf(URL resource) {
        try {
            String location = resource.getPath();
            return Paths.get(new URI(location.substring(0, location.lastIndexOf("!/"))));
        } catch (URISyntaxException | RuntimeException e) {
            return null;
        }
    }

    static String locatedHytaleVersion(String[] args) {
        try (JarFile jar = new JarFile(ServerJarLocator.locate(args).toFile(), false)) {
            var manifest = jar.getManifest();
            String version =
                    manifest == null ? null : manifest.getMainAttributes().getValue("Implementation-Version");
            return version == null ? "unknown" : version;
        } catch (IOException | RuntimeException e) {
            return "unknown";
        }
    }

    static String hytaleVersion(Path serverJar) {
        try (JarFile jar = new JarFile(serverJar.toFile(), false)) {
            var manifest = jar.getManifest();
            return manifest == null ? null : manifest.getMainAttributes().getValue("Implementation-Version");
        } catch (IOException e) {
            String message = "Cannot read the manifest of " + serverJar + " to find the Hytale version";
            HyinitLogger.warnProblem(message, DiagnosticsStore.fileName(serverJar), e);
            return null;
        }
    }

    static String invalidMixinMessage(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidMixinException invalid) {
                String jar = invalid.getMixin() == null
                        ? null
                        : FabricUtil.getModId(invalid.getMixin().getConfig(), null);
                return invalid.getMessage() + (jar == null ? "." : ". Update or remove " + jar + ".");
            }
        }
        return null;
    }

    private static String rootMessage(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return String.valueOf(root);
    }

    static void installDiagnostics(HyinitClassLoader classLoader, List<Config> registered) {
        Extensions extensions = (Extensions) HyinitMixinService.getTransformer().getExtensions();
        extensions.add(new MixinOriginExtension(registered));
        extensions.add(new OptionalPatchCheck());
        extensions.add(new MixinConflictCheck());
        Mixins.registerErrorHandlerClass(MixinErrorRecorder.class.getName());
    }

    static void addConfiguration(String config, Path origin, int compatibility) {
        String name = origin != null ? origin.getFileName().toString() : "Hyinit";
        Mixins.addConfiguration(config, new MixinConfigSource(name));
        for (Config registered : Mixins.getConfigs()) {
            if (!registered.getName().equals(config)) {
                continue;
            }
            IMixinConfig mixinConfig = registered.getConfig();
            if (!mixinConfig.hasDecoration(FabricUtil.KEY_MOD_ID)) {
                mixinConfig.decorate(FabricUtil.KEY_MOD_ID, name);
            }
            if (!mixinConfig.hasDecoration(FabricUtil.KEY_COMPATIBILITY)) {
                mixinConfig.decorate(FabricUtil.KEY_COMPATIBILITY, compatibility);
            }
        }
    }

    private record MixinConfigSource(String name) implements IMixinConfigSource {

        @Override
        public String getId() {
            return name;
        }

        @Override
        public String getDescription() {
            return name;
        }
    }

    static void finishMixinBootstrapping() {
        HyinitMixinService.gotoPhase(MixinEnvironment.Phase.INIT);
        HyinitMixinService.gotoPhase(MixinEnvironment.Phase.DEFAULT);
    }
}
