package cc.irori.hyinit;

import cc.irori.hyinit.mixin.HyinitClassLoader;
import cc.irori.hyinit.mixin.MixinConditions;
import cc.irori.hyinit.mixin.MixinConflictCheck;
import cc.irori.hyinit.shared.DiagnosticsStore;
import cc.irori.hyinit.shared.HyinitDiagnostics;
import cc.irori.hyinit.util.JsonUtil;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.spongepowered.asm.mixin.transformer.Config;
import org.spongepowered.asm.service.MixinService;

final class LaunchChecks {

    private static final HyinitLogger LOGGER = HyinitLogger.get();
    private static final String HYTALE_MAIN = "com.hypixel.hytale.Main";

    private LaunchChecks() {}

    record Findings(List<String> warnings, List<Map<String, String>> details) {}

    record CheckRun(
            Path serverJar, String hytaleVersion, String report, boolean checking, Set<Path> codeCheckedByMods) {}

    static void changedTargets(
            CheckRun run,
            ConfigCollector.Result result,
            MixinConditions.Guard guard,
            List<Path> earlyJars,
            Findings findings) {
        Path serverJar = run.serverJar();
        String hytaleVersion = run.hytaleVersion();
        boolean checking = run.checking();
        List<Path> jars = new ArrayList<>();
        for (Path jar : earlyJars) {
            boolean loaded =
                    result.manifests().containsKey(jar) && !result.skippedJars().containsKey(jar);
            if (checking || (loaded && result.changedTargets().contains(jar))) {
                jars.add(jar);
            }
        }
        List<Map<String, String>> snapshot = new ArrayList<>();
        Map<Path, Map<String, String>> checks = new LinkedHashMap<>();
        if (jars.isEmpty()) {
            LoaderDiagnostics.WRITER.setChangedTargets(snapshot, List.of());
            return;
        }
        try (CallCheck.Server server = new CallCheck.Server(serverJar)) {
            for (Path jar : jars) {
                boolean optedIn = result.changedTargets().contains(jar);
                String source = DiagnosticsStore.fileName(jar);
                Fingerprints.Check check = null;
                List<CallCheck.Missing> scanned = null;
                Throwable compareFailure = null;
                Throwable scanFailure = null;
                try {
                    check = Fingerprints.check(serverJar, hytaleVersion, guard, jar);
                } catch (IOException | RuntimeException | StackOverflowError | LinkageError e) {
                    compareFailure = e;
                }
                CallCheck.Analysis analysis = null;
                try {
                    analysis = CallCheck.analyze(server, jar, guard, true);
                    scanned = analysis.mixins();
                } catch (IOException | RuntimeException | StackOverflowError | LinkageError e) {
                    scanFailure = e;
                }
                JarCheck checked = jarCheck(run, jar, optedIn, check, scanned, compareFailure, scanFailure);
                List<Warning> warnings = new ArrayList<>(checked.problems());
                checked.messages().forEach(message -> warnings.add(new Warning(message, null)));
                warnings.forEach(warning -> HyinitLogger.warnProblem(warning.message(), source, warning.cause()));
                List<String> problems =
                        checked.problems().stream().map(Warning::message).toList();
                findings.warnings().addAll(problems);
                checks.put(
                        jar,
                        fingerprintCheck(
                                jar,
                                result.pluginIds().get(jar),
                                checked.status(),
                                checked.baseline(),
                                checked.usedMembers(),
                                problems.isEmpty() ? null : String.join(" ", problems)));
                checked.changes().forEach(change -> {
                    Map<String, String> entry = change.toMap();
                    entry.put("pluginId", result.pluginIds().get(jar));
                    snapshot.add(entry);
                    findings.details().add(entry);
                });
                findings.warnings().addAll(checked.messages());
                if (checking && !run.codeCheckedByMods().contains(jar)) {
                    String code = pluginCode(run, analysis, scanFailure, jar);
                    if (code != null) {
                        findings.warnings().add(code);
                    }
                }
            }
        } catch (IOException e) {
            String message = "Cannot read " + serverJar.getFileName() + " to compare the fingerprints";
            HyinitLogger.warnProblem(message, DiagnosticsStore.fileName(serverJar), e);
            findings.warnings().add(message);
            for (Path jar : jars) {
                checks.putIfAbsent(
                        jar,
                        fingerprintCheck(jar, result.pluginIds().get(jar), Fingerprints.FAILED, null, false, message));
            }
        }
        LoaderDiagnostics.WRITER.setChangedTargets(snapshot, List.copyOf(checks.values()));
    }

    private static String pluginCode(CheckRun run, CallCheck.Analysis analysis, Throwable failure, Path jar) {
        String source = DiagnosticsStore.fileName(jar);
        String message = analysis != null
                ? Fingerprints.codeMessage(
                        jar.getFileName().toString(), analysis.plugin(), run.hytaleVersion(), run.report())
                : "Cannot check the plugin code of " + jar.getFileName() + " against "
                        + run.serverJar().getFileName();
        if (message != null) {
            HyinitLogger.warnProblem(message, source, failure);
        }
        return message;
    }

    record ModFindings(
            String hytaleVersion, List<String> jars, List<String> warnings, List<Map<String, String>> found) {

        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("jars", List.copyOf(jars));
            map.put("warnings", List.copyOf(warnings));
            map.put("findings", List.copyOf(found));
            return map;
        }

        String summary() {
            return "Checked " + jars.size() + " plugin JAR(s) against Hytale " + hytaleVersion + ": " + warnings.size()
                    + " warning(s).";
        }
    }

    static ModFindings checkMods(
            CheckRun run,
            MixinConditions.Guard guard,
            Map<Path, JsonObject> modJars,
            Map<Path, String> earlyLabels,
            Path cwd,
            Path selfJar) {
        Map<Path, String> jars = new LinkedHashMap<>(earlyLabels);
        List<Path> early = List.copyOf(earlyLabels.keySet());
        List<String> warnings = new ArrayList<>();
        modJars.forEach((jar, manifest) -> {
            String label = LaunchPlan.label(cwd, jar);
            if (ConfigCollector.HYINIT_ID.equals(ConfigCollector.pluginId(manifest))) {
                return;
            }
            try {
                Path real = jar.toRealPath();
                if (!real.equals(selfJar) && !jars.containsKey(real) && !copyOf(real, early)) {
                    jars.put(real, label);
                }
            } catch (IOException e) {
                String message = "Cannot check " + label + ". It cannot be read.";
                HyinitLogger.warnProblem(message, DiagnosticsStore.fileName(jar), e);
                warnings.add(message);
            }
        });
        List<Map<String, String>> found = new ArrayList<>();
        try (CallCheck.Server server = new CallCheck.Server(run.serverJar())) {
            jars.forEach((jar, label) -> {
                String source = DiagnosticsStore.fileName(jar);
                List<CallCheck.Missing> scanned;
                try {
                    scanned = CallCheck.analyze(server, jar, guard, early.contains(jar))
                            .plugin();
                } catch (IOException | RuntimeException | StackOverflowError | LinkageError e) {
                    String message = "Cannot check " + label + ". It cannot be read.";
                    HyinitLogger.warnProblem(message, source, e);
                    warnings.add(message);
                    return;
                }
                for (CallCheck.Missing missing : scanned) {
                    Map<String, String> entry = new LinkedHashMap<>();
                    entry.put("jar", label);
                    entry.put("user", missing.user());
                    entry.put("class", missing.owner());
                    entry.put("member", missing.member());
                    entry.put("kind", missing.kind());
                    entry.put("status", missing.status());
                    found.add(entry);
                }
                String message = Fingerprints.codeMessage(label, scanned, run.hytaleVersion(), run.report());
                if (message != null) {
                    HyinitLogger.warnProblem(message, source, null);
                    warnings.add(message);
                }
            });
        } catch (IOException e) {
            String message = "Cannot read " + run.serverJar().getFileName() + " to check the plugin JARs";
            HyinitLogger.warnProblem(message, DiagnosticsStore.fileName(run.serverJar()), e);
            warnings.add(message);
        }
        return new ModFindings(run.hytaleVersion(), List.copyOf(jars.values()), warnings, found);
    }

    private static boolean copyOf(Path jar, List<Path> others) {
        try {
            long size = Files.size(jar);
            for (Path other : others) {
                if (Files.size(other) == size && Files.mismatch(other, jar) == -1) {
                    return true;
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    static boolean checkModsOnly(ModFindings mods, String[] args) throws IOException {
        boolean strict = LauncherOptions.flag(args, LauncherOptions.STRICT);
        String report = LauncherOptions.value(args, LauncherOptions.REPORT);
        String error = strict && !mods.warnings().isEmpty()
                ? mods.warnings().size() + " warning(s) count as failures with --strict: "
                        + mods.warnings().getFirst()
                : null;
        if (report != null) {
            Map<String, Object> check = new LinkedHashMap<>();
            check.put("strict", strict);
            check.put("warnings", mods.warnings());
            check.put("mods", mods.toMap());
            check.put("result", error == null ? "passed" : "failed");
            writeReport(Path.of(report), check);
        }
        LOGGER.info(mods.summary());
        if (error != null) {
            LOGGER.error(error);
            return false;
        }
        return true;
    }

    private record Warning(String message, Throwable cause) {}

    private record JarCheck(
            String status,
            String baseline,
            boolean usedMembers,
            List<Fingerprints.Change> changes,
            List<Warning> problems,
            List<String> messages) {}

    private static JarCheck jarCheck(
            CheckRun run,
            Path jar,
            boolean optedIn,
            Fingerprints.Check check,
            List<CallCheck.Missing> scanned,
            Throwable compareFailure,
            Throwable scanFailure) {
        boolean checking = run.checking();
        Path serverJar = run.serverJar();
        String hytaleVersion = run.hytaleVersion();
        String report = run.report();
        String status = Fingerprints.FAILED;
        String baseline = null;
        List<Fingerprints.Change> changes = new ArrayList<>();
        List<Warning> problems = new ArrayList<>();
        if (check != null) {
            status = check.status();
            String problem = check.problem();
            if (problem == null && optedIn && status.equals(Fingerprints.NOT_SHIPPED)) {
                problem = Fingerprints.notShippedMessage(jar);
            }
            if (problem != null) {
                problems.add(new Warning(problem, null));
            }
            baseline = check.baseline();
            changes.addAll(check.changes());
        } else {
            problems.add(new Warning(
                    "Cannot compare the fingerprints in " + jar.getFileName() + " with " + serverJar.getFileName(),
                    compareFailure));
        }
        if (scanned != null) {
            for (CallCheck.Missing missing : scanned) {
                changes.add(new Fingerprints.Change(
                        jar.getFileName().toString(),
                        missing.user(),
                        missing.owner(),
                        missing.member(),
                        missing.kind(),
                        missing.status(),
                        null));
            }
        } else {
            problems.add(new Warning(
                    "Cannot check the members that " + jar.getFileName() + " uses against " + serverJar.getFileName(),
                    scanFailure));
        }
        List<String> messages = checking && !changes.isEmpty()
                ? Fingerprints.messages(jar, changes, baseline, hytaleVersion, report)
                : List.of();
        return new JarCheck(status, baseline, scanned != null, List.copyOf(changes), problems, messages);
    }

    private static Map<String, String> fingerprintCheck(
            Path jar, String pluginId, String status, String baseline, boolean usedMembers, String detail) {
        Map<String, String> check = new LinkedHashMap<>();
        check.put("jar", DiagnosticsStore.fileName(jar));
        check.put("pluginId", pluginId);
        check.put("status", status);
        check.put("baseline", baseline);
        check.put("usedMembers", usedMembers ? "checked" : "failed");
        check.put("detail", detail);
        return check;
    }

    static boolean checkMixins(
            HyinitClassLoader classLoader,
            List<Config> configs,
            Findings findings,
            ModFindings mods,
            ConfigCollector.Result result,
            List<Path> earlyJars,
            String[] args)
            throws IOException {
        Thread.currentThread().setContextClassLoader(classLoader);
        boolean strict = LauncherOptions.flag(args, LauncherOptions.STRICT);
        String report = LauncherOptions.value(args, LauncherOptions.REPORT);
        Set<String> targets = new TreeSet<>();
        Set<String> failed = new TreeSet<>();
        Set<String> notFound = new TreeSet<>();
        targets.add(HYTALE_MAIN);
        Throwable mainFailure = load(classLoader, HYTALE_MAIN, notFound);
        if (mainFailure != null) {
            failed.add(HYTALE_MAIN);
        }
        List<String> warnings = new ArrayList<>();
        List<Map<String, String>> notPrepared = List.of();
        List<Map<String, String>> notApplied = List.of();
        String error;
        boolean loaded = false;
        if (MixinService.getService().getReEntranceLock().getDepth() > 0) {
            String message = Main.invalidMixinMessage(mainFailure);
            error = message != null ? message : "Mixin could not prepare the Mixin configs. See the errors above.";
        } else {
            for (Config config : configs) {
                targets.addAll(config.getConfig().getTargets());
            }
            for (String target : targets) {
                if (!target.equals(HYTALE_MAIN) && load(classLoader, target, notFound) != null) {
                    failed.add(target);
                }
            }
            loaded = true;
            warnings.addAll(MixinConflictCheck.warnings());
            warnings.addAll(findings.warnings());
            if (mods != null) {
                warnings.addAll(mods.warnings());
            }
            notPrepared = DiagnosticsStore.prepareFailures();
            notApplied = DiagnosticsStore.skippedMixins();
            List<String> errors = new ArrayList<>();
            if (!failed.isEmpty()) {
                errors.add(failed.size() + " of " + targets.size() + " Mixin target classes failed: "
                        + String.join(", ", failed));
            }
            if (!notApplied.isEmpty()) {
                Set<String> skippedMixins = new TreeSet<>();
                notApplied.forEach(skipped -> skippedMixins.add(skipped.get("mixin")));
                errors.add(
                        skippedMixins.size() + " Mixin(s) of optional configs could not be applied and were skipped: "
                                + String.join(", ", skippedMixins) + ". The warnings above show why.");
            }
            Set<String> broken = new TreeSet<>();
            for (Map<String, String> failure : notPrepared) {
                broken.add(failure.get("jar"));
                errors.add(failure.get("message") + ". Update or remove " + failure.get("jar") + ".");
            }
            if (broken.size() > 1) {
                errors.add("The Mixin configs of " + broken.size() + " JARs could not be prepared: "
                        + String.join(", ", broken) + ". Update or remove them.");
            }
            if (!errors.isEmpty()) {
                error = errors.removeLast();
                errors.forEach(LOGGER::error);
            } else if (strict && !warnings.isEmpty()) {
                error = warnings.size() + " warning(s) count as failures with --strict: " + warnings.getFirst();
            } else {
                error = null;
            }
        }
        List<Map<String, Object>> jars =
                jarSummaries(configs, result, earlyJars, loaded, failed, notFound, notPrepared, notApplied);
        if (report != null) {
            Map<String, Object> check = new LinkedHashMap<>();
            check.put("targets", targets.size());
            check.put("loaded", targets.size() - failed.size() - notFound.size());
            check.put("failed", List.copyOf(failed));
            check.put("notFound", List.copyOf(notFound));
            check.put("notPrepared", notPrepared);
            check.put("notApplied", notApplied);
            check.put("strict", strict);
            check.put("warnings", warnings);
            check.put("fingerprints", findings.details());
            check.put("jars", jars);
            if (mods != null) {
                check.put("mods", mods.toMap());
            }
            check.put("result", error == null ? "passed" : "failed");
            writeReport(Path.of(report), check);
        }
        jars.forEach(jar -> LOGGER.info(jarSummary(jar)));
        if (mods != null) {
            LOGGER.info(mods.summary());
        }
        if (error != null) {
            LOGGER.error(error);
            return false;
        }
        LOGGER.info("All " + targets.size() + " Mixin target classes loaded.");
        return true;
    }

    private static List<Map<String, Object>> jarSummaries(
            List<Config> configs,
            ConfigCollector.Result result,
            List<Path> earlyJars,
            boolean loaded,
            Set<String> failed,
            Set<String> notFound,
            List<Map<String, String>> notPrepared,
            List<Map<String, String>> notApplied) {
        Map<String, Set<String>> targetsByJar = new HashMap<>();
        for (Config config : configs) {
            Path origin = result.origins().get(config.getName());
            if (origin != null) {
                targetsByJar
                        .computeIfAbsent(DiagnosticsStore.fileName(origin), key -> new TreeSet<>())
                        .addAll(config.getConfig().getTargets());
            }
        }
        Map<String, Object> snapshot = HyinitDiagnostics.snapshot();
        Map<String, Map<String, Integer>> skipsByJar = new HashMap<>();
        for (Object entry : (List<?>) snapshot.get("conditionSkips")) {
            Map<?, ?> skip = (Map<?, ?>) entry;
            if (skip.get("method") == null && skip.get("field") == null) {
                skipsByJar
                        .computeIfAbsent((String) skip.get("source"), key -> new HashMap<>())
                        .merge((String) skip.get("kind"), 1, Integer::sum);
            }
        }
        Map<String, String> fingerprintsByJar = new HashMap<>();
        for (Object entry : (List<?>) snapshot.get("fingerprintChecks")) {
            Map<?, ?> check = (Map<?, ?>) entry;
            fingerprintsByJar.put((String) check.get("jar"), (String) check.get("status"));
        }
        Set<String> broken = new HashSet<>();
        notPrepared.forEach(failure -> broken.add(failure.get("jar")));
        Map<String, Set<String>> notAppliedByJar = new HashMap<>();
        notApplied.forEach(skipped -> notAppliedByJar
                .computeIfAbsent(skipped.get("jar"), key -> new TreeSet<>())
                .add(skipped.get("mixin")));
        Set<String> withConfigs = new HashSet<>();
        result.origins().values().forEach(jar -> withConfigs.add(DiagnosticsStore.fileName(jar)));
        Map<Path, String> seen = new TreeMap<>();
        earlyJars.forEach(jar -> seen.put(jar, null));
        seen.putAll(result.skippedJars());
        List<Map<String, Object>> summaries = new ArrayList<>();
        seen.forEach((path, skipped) -> {
            String jar = DiagnosticsStore.fileName(path);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("jar", jar);
            summary.put("pluginId", result.pluginIds().get(path));
            String state;
            if (skipped != null) {
                state = skipped;
            } else if (broken.contains(jar)) {
                state = "notPrepared";
            } else if (!withConfigs.contains(jar)) {
                state = "noMixins";
            } else {
                state = loaded ? "checked" : "notChecked";
            }
            summary.put("state", state);
            if (state.equals("checked") || state.equals("notChecked")) {
                Set<String> targets = targetsByJar.getOrDefault(jar, Set.of());
                Map<String, Integer> skips = skipsByJar.getOrDefault(jar, Map.of());
                summary.put("targets", targets.size());
                summary.put(
                        "loaded",
                        loaded
                                ? targets.stream()
                                        .filter(target -> !failed.contains(target) && !notFound.contains(target))
                                        .count()
                                : null);
                summary.put("skippedByConditions", skips.getOrDefault("condition", 0));
                summary.put(
                        "notApplied",
                        notAppliedByJar.getOrDefault(jar, Set.of()).size());
            }
            summary.put("fingerprints", fingerprintsByJar.get(jar));
            summaries.add(summary);
        });
        return summaries;
    }

    private static String jarSummary(Map<String, Object> summary) {
        String state = (String) summary.get("state");
        String text = switch (state) {
            case "hyxin" -> "skipped, Hyinit loads Hyxin mods itself";
            case "ignite" -> "skipped, Ignite cannot run together with Hyinit";
            case "hyinit" -> "skipped, it is another Hyinit JAR";
            case "copy" -> "skipped, it is an identical copy";
            case "unreadable" -> "not readable, see the warning above";
            case "disabled" -> "disabled, its Mixins are not loaded";
            case "refused" -> "skipped, Hytale does not load its plugin";
            case "notPrepared" -> "not prepared, see its error";
            case "noMixins" -> "no Mixins";
            default -> {
                List<String> parts = new ArrayList<>();
                Object loaded = summary.get("loaded");
                long targets = ((Number) summary.get("targets")).longValue();
                parts.add(
                        loaded == null
                                ? targets + " targets not checked"
                                : loaded + " of " + targets + " targets loaded");
                addCount(parts, summary.get("skippedByConditions"), "skipped by conditions");
                addCount(parts, summary.get("notApplied"), "not applied, see the warnings above");
                yield String.join(", ", parts);
            }
        };
        String fingerprints = (String) summary.get("fingerprints");
        if (Fingerprints.COMPARED.equals(fingerprints)) {
            text += ", fingerprints compared";
        } else if (Fingerprints.FAILED.equals(fingerprints) && !state.equals("noMixins")) {
            text += ", fingerprint check failed";
        }
        return summary.get("jar") + ": " + text;
    }

    private static void addCount(List<String> parts, Object count, String text) {
        if (((Number) count).intValue() > 0) {
            parts.add(count + " Mixin" + (((Number) count).intValue() == 1 ? " " : "s ") + text);
        }
    }

    private static void writeReport(Path report, Map<String, Object> check) throws IOException {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("reportVersion", 2);
        json.putAll(HyinitDiagnostics.snapshot());
        json.put("methodMap", HyinitDiagnostics.methodMap());
        json.put("check", check);
        Path target = report.toAbsolutePath();
        Path temp = target.resolveSibling(
                target.getFileName() + "." + ProcessHandle.current().pid() + ".tmp");
        try {
            Files.writeString(temp, JsonUtil.toPrettyJson(json, true) + "\n");
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
        LOGGER.info("Wrote the check report to " + report);
    }

    private static Throwable load(ClassLoader classLoader, String name, Set<String> notFound) {
        try {
            Class.forName(name, false, classLoader);
            return null;
        } catch (ClassNotFoundException e) {
            if (e.getCause() instanceof LinkageError) {
                LOGGER.error("Loading " + name + " failed", e);
                return e;
            }
            LOGGER.warn("Mixin target " + name + " was not found.");
            notFound.add(name);
            return null;
        } catch (LinkageError e) {
            LOGGER.error("Loading " + name + " failed", e);
            return e;
        } catch (HyinitClassLoader.TransformationException e) {
            return e;
        } catch (RuntimeException e) {
            LOGGER.error("Loading " + name + " failed", e);
            return e;
        }
    }
}
