package cc.irori.hyinit;

import static cc.irori.hyinit.util.JsonUtil.readStringOrStringArray;

import cc.irori.hyinit.mixin.MixinCompatibility;
import cc.irori.hyinit.util.JarUtil;
import cc.irori.hyinit.util.JsonUtil;
import cc.irori.hyinit.util.VersionRange;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.lang.model.SourceVersion;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

public final class ConfigCollector {

    private static final String JAVA_PLUGIN = "com/hypixel/hytale/server/core/plugin/JavaPlugin";
    private static final String CORE_CONSTANTS = "com/hypixel/hytale/server/core/Constants";
    private static final String PLUGIN_MANIFEST = "com/hypixel/hytale/common/plugin/PluginManifest";
    private static final String PLUGIN_MANIFEST_DESC = "L" + PLUGIN_MANIFEST + ";";
    static final String HYINIT_ID = "IroriPowered:Hyinit";
    private static final String HYXIN_ID = "Build-9:Hyxin";
    static final String HYINIT_VERSION_KEY = "HyinitVersion";
    public static final String NEXT_MINOR_STOPS = " The next minor version of Hyinit stops startup on this.";
    private static final String IGNITE_ID = "vectrix.space:Ignite";

    private ConfigCollector() {}

    public static Result collectMixinConfigs(
            ServerConfig config, List<Path> earlyPluginDirs, Path selfJar, String hyinitVersion) {
        return collectMixinConfigs(config, earlyPluginDirs, selfJar, null, hyinitVersion);
    }

    public static Result collectMixinConfigs(
            ServerConfig config, List<Path> earlyPluginDirs, Path selfJar, Path serverJar, String hyinitVersion) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(earlyPluginDirs, "earlyPluginDirs");
        VersionRange.Version running = VersionRange.Version.parse(hyinitVersion);

        Map<String, Boolean> enabledOverrides = config.enabledOverrides();
        List<Problem> warnings = new ArrayList<>();
        Map<String, Path> origins = new LinkedHashMap<>();
        Map<String, byte[]> contents = new HashMap<>();
        Map<String, List<String>> namesByFile = new HashMap<>();
        Map<String, List<Path>> listedElsewhere = new LinkedHashMap<>();
        Set<Path> jarsWithMainClass = new LinkedHashSet<>();
        Map<Path, Set<String>> sharedPackages = new LinkedHashMap<>();
        Map<Path, Integer> mixinCompatibility = new HashMap<>();
        Set<Path> excludedJars = new HashSet<>();
        Set<Path> mixinsSkipped = new HashSet<>();
        Map<Path, String> skippedJars = new HashMap<>();
        Map<Path, String> pluginIds = new HashMap<>();
        Set<Path> changedTargets = new LinkedHashSet<>();
        Map<Path, String> versions = new HashMap<>();
        Map<Path, JsonObject> manifests = new HashMap<>();
        Map<Path, Path> discovered = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();

        for (Path dir : earlyPluginDirs) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            List<Path> listed;
            try {
                listed = listJars(dir, ConfigCollector::isEarlyPluginFile);
            } catch (IOException e) {
                errors.add("Cannot read the early-plugin directory " + dir + ": " + e);
                continue;
            }
            for (Path jar : listed) {
                try {
                    discovered.putIfAbsent(jar.toRealPath(), jar);
                } catch (IOException e) {
                    warnings.add(new Problem(unreadable(jar, e), jar, e));
                }
            }
        }

        Set<Path> jars = new TreeSet<>(discovered.keySet());
        Map<String, Path> jarsById = new HashMap<>();
        for (Path jar : jars) {
            JarFile jf;
            JsonObject root;
            try {
                jf = new JarFile(jar.toFile(), false);
            } catch (IOException | RuntimeException e) {
                skipUnreadable(jar, e, warnings, excludedJars, skippedJars);
                continue;
            }
            try (jf) {
                try {
                    root = readManifest(jf);
                } catch (IOException | RuntimeException e) {
                    warnings.add(new Problem(
                            "Ignoring the manifest.json of " + jar + ". It cannot be read: "
                                    + String.valueOf(e).replaceAll("\\s*\\R\\s*", " ")
                                    + ". Its classes and class transformers still load, without Mixins or a plugin."
                                    + " Replace or remove " + jar.getFileName() + ".",
                            jar,
                            e));
                    skippedJars.put(jar, "unreadable");
                    continue;
                }
                if (root == null) continue;

                String id = pluginId(root);
                if (!id.equals(":")) {
                    pluginIds.put(jar, id);
                }
                String version = stringField(root, "Version");
                if (!version.isEmpty()) {
                    versions.put(jar, version);
                }
                if (id.equals(HYXIN_ID)) {
                    excludedJars.add(jar);
                    skippedJars.put(jar, "hyxin");
                    warnings.add(new Problem(
                            "Skipping " + jar
                                    + ". Hyinit loads Hyxin mods itself, so Hyxin is not needed and can be removed.",
                            jar,
                            null));
                    continue;
                }
                if (id.equals(IGNITE_ID)) {
                    excludedJars.add(jar);
                    skippedJars.put(jar, "ignite");
                    warnings.add(new Problem(
                            "Skipping " + jar + ". Ignite cannot run together with Hyinit. Hyinit loads the Mixins that"
                                    + " a mod lists under Mixins or Hyxin.Configs, so remove Ignite.",
                            jar,
                            null));
                    continue;
                }
                if (jar.equals(selfJar) || id.equals(HYINIT_ID)) {
                    excludedJars.add(jar);
                    if (!jar.equals(selfJar)) {
                        skippedJars.put(jar, "hyinit");
                        warnings.add(new Problem(
                                "Skipping " + jar + ". It is another Hyinit JAR. Hyinit runs from " + selfJar + ".",
                                jar,
                                null));
                    }
                    continue;
                }
                if (!id.equals(":")) {
                    Path owner = jarsById.putIfAbsent(id, jar);
                    if (owner != null) {
                        if (Files.mismatch(owner, jar) == -1) {
                            excludedJars.add(jar);
                            skippedJars.put(jar, "copy");
                            warnings.add(new Problem(
                                    "Skipping " + jar + ". It is an identical copy of " + owner + ".", jar, null));
                            continue;
                        }
                        errors.add("Duplicate early plugin ID " + id + " in " + owner + " and " + jar
                                + ". Remove one of the JARs.");
                        continue;
                    }
                }

                if (hasPluginMain(jf, root)) {
                    jarsWithMainClass.add(jar);
                }

                try {
                    sharedPackages.put(jar, extractSharedPackages(root));
                } catch (IllegalArgumentException e) {
                    warnings.add(new Problem(
                            "Ignoring HyinitSharedPackages in " + jar.getFileName() + ": " + e.getMessage()
                                    + ". Valid is an array of Java package names such as [\"com.example.shared\"]."
                                    + NEXT_MINOR_STOPS,
                            jar,
                            null));
                }

                Boolean enabled = enabledOverrides.get(id);
                if (enabled != null ? !enabled : Boolean.TRUE.equals(booleanField(root, "DisabledByDefault"))) {
                    warnings.add(new Problem("Skipping mixins for disabled plugin " + id, jar, null));
                    skippedJars.put(jar, "disabled");
                    if (!extractMixinConfigs(root).isEmpty()) {
                        mixinsSkipped.add(jar);
                    }
                    continue;
                }
                manifests.put(jar, root);
                JsonElement neededValue = root.get(HYINIT_VERSION_KEY);
                if (neededValue != null) {
                    String needed = neededValue.isJsonPrimitive() ? neededValue.getAsString() : neededValue.toString();
                    VersionRange range = null;
                    try {
                        range = VersionRange.parse(needed);
                    } catch (IllegalArgumentException e) {
                        errors.add(jar + " has an invalid " + HYINIT_VERSION_KEY + " \"" + needed + "\": "
                                + e.getMessage() + ". Valid is a version range such as \">=0.6.0\".");
                    }
                    if (range != null && !range.matchesInOrder(running)) {
                        errors.add(jar.getFileName() + " needs Hyinit " + needed.trim() + ", but this is Hyinit "
                                + hyinitVersion + ". Update Hyinit or remove " + jar.getFileName() + ".");
                        continue;
                    }
                }
                JsonElement changedValue = root.get("HyinitChangedTargets");
                if (changedValue != null) {
                    String mode = changedValue.isJsonPrimitive() ? changedValue.getAsString() : changedValue.toString();
                    if (!"compare".equals(mode)) {
                        warnings.add(new Problem(
                                jar.getFileName() + " sets HyinitChangedTargets to \"" + mode
                                        + "\", which this Hyinit does not know. It is treated as \"compare\","
                                        + " the only valid value.",
                                jar,
                                null));
                    }
                    changedTargets.add(jar);
                }

                try {
                    Integer compatibility = extractMixinCompatibility(root);
                    if (compatibility != null) {
                        if (compatibility > MixinCompatibility.LATEST) {
                            errors.add(newerCompatibility(jar, compatibility).getMessage());
                        } else {
                            mixinCompatibility.put(jar, compatibility);
                        }
                    }
                } catch (IllegalArgumentException e) {
                    warnings.add(new Problem(
                            "Ignoring " + MixinCompatibility.MANIFEST_KEY + " in " + jar.getFileName() + ": "
                                    + e.getMessage() + ". Valid is a string of the form 0.x.y up to "
                                    + MixinCompatibility.format(MixinCompatibility.LATEST) + "." + NEXT_MINOR_STOPS,
                            jar,
                            null));
                }

                List<String> found = extractMixinConfigs(root);
                String igniteOnly = found.isEmpty() ? igniteOnlyWarning(root, jar) : null;
                if (igniteOnly != null) {
                    warnings.add(new Problem(igniteOnly, jar, null));
                }

                for (String cfg : found) {
                    if (cfg == null) continue;
                    String normalized = normalizeConfigPath(cfg);
                    if (normalized.isEmpty()) continue;
                    if (normalized.startsWith("_hyinit.")) {
                        errors.add(jar + " lists Mixin config " + normalized
                                + ". Config names that start with _hyinit. are reserved for Hyinit. Update or remove "
                                + jar.getFileName() + ".");
                        continue;
                    }

                    List<String> sameFile = namesByFile.computeIfAbsent(normalized, k -> new ArrayList<>());
                    if (sameFile.stream().anyMatch(n -> jar.equals(origins.get(n)))) continue;
                    byte[] content = JarUtil.bytes(jf, normalized);
                    if (content == null) {
                        listedElsewhere
                                .computeIfAbsent(normalized, k -> new ArrayList<>())
                                .add(jar);
                        continue;
                    }
                    String missingMixin = findMissingRequiredMixin(jf, content);
                    if (missingMixin != null) {
                        errors.add("Mixin config " + normalized + " in " + jar
                                + " requires " + missingMixin + ", which is not in that JAR. Update or remove "
                                + jar.getFileName() + ".");
                        continue;
                    }
                    if (sameFile.isEmpty()) {
                        origins.put(normalized, jar);
                        contents.put(normalized, content);
                        sameFile.add(normalized);
                        continue;
                    }

                    Path first = origins.get(normalized);
                    String prefix = "Mixin config " + normalized + " in " + jar.getFileName();
                    String blocker = findBlockingConfig(content, sameFile, contents);
                    if (blocker == null) {
                        String alias = jar.getFileName() + "!/" + normalized;
                        for (int i = 2; origins.containsKey(alias); i++) {
                            alias = jar.getFileName() + "!/" + normalized + "#" + i;
                        }
                        origins.put(alias, jar);
                        contents.put(alias, content);
                        sameFile.add(alias);
                        warnings.add(new Problem(
                                prefix + " has the same name as the one in " + first.getFileName()
                                        + ". It is applied as " + alias
                                        + ". Give each config a unique name, since parent configs are still looked up by"
                                        + " name." + NEXT_MINOR_STOPS,
                                jar,
                                null));
                    } else if (Arrays.equals(content, contents.get(blocker))) {
                        warnings.add(new Problem(
                                prefix + " is identical to the one in "
                                        + origins.get(blocker).getFileName() + ". It is applied once."
                                        + NEXT_MINOR_STOPS,
                                jar,
                                null));
                    } else {
                        errors.add("Mixin config " + normalized + " in " + jar
                                + " has the same name as the one in " + origins.get(blocker)
                                + " and an overlapping mixin package. Give each config a unique name.");
                    }
                }
            } catch (Exception e) {
                errors.add(cannotRead(jar, e));
            }
        }
        listedElsewhere.forEach((listed, listers) -> {
            List<String> holders = namesByFile.get(listed);
            Path supplier = null;
            if (holders.isEmpty()) {
                List<Path> lookup = new ArrayList<>();
                if (serverJar != null) lookup.add(serverJar);
                jars.stream().filter(jar -> !excludedJars.contains(jar)).forEach(lookup::add);
                lookup.add(selfJar);
                for (Path candidate : lookup) {
                    byte[] content = supplied(candidate, listed);
                    if (content != null) {
                        supplier = candidate;
                        origins.put(listed, listers.getFirst());
                        contents.put(listed, content);
                        break;
                    }
                }
            }
            for (Path lister : listers) {
                if (holders.isEmpty() && supplier == null) {
                    errors.add(lister + " lists Mixin config " + listed
                            + ", which is not in that JAR. Update or remove " + lister.getFileName() + ".");
                } else {
                    warnings.add(new Problem(
                            "Mixin config " + listed + " is listed by " + lister.getFileName()
                                    + " but is not in that JAR. Using the copy in "
                                    + (supplier != null ? supplier : origins.get(holders.getFirst())).getFileName()
                                    + "." + NEXT_MINOR_STOPS,
                            lister,
                            null));
                }
            }
        });
        if (!errors.isEmpty()) {
            throw new StartupValidationException(errors);
        }

        return new Result(
                Collections.unmodifiableMap(origins),
                Collections.unmodifiableMap(contents),
                Collections.unmodifiableSet(jarsWithMainClass),
                Map.copyOf(sharedPackages),
                Map.copyOf(mixinCompatibility),
                Set.copyOf(excludedJars),
                Set.copyOf(mixinsSkipped),
                Map.copyOf(skippedJars),
                Map.copyOf(pluginIds),
                Collections.unmodifiableSet(changedTargets),
                Map.copyOf(versions),
                Map.copyOf(manifests),
                List.copyOf(warnings),
                Collections.unmodifiableMap(discovered));
    }

    private static byte[] supplied(Path source, String config) {
        try {
            if (Files.isDirectory(source)) {
                Path file = source.resolve(config);
                return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
            }
            if (!Files.isRegularFile(source)) {
                return null;
            }
            try (JarFile jf = new JarFile(source.toFile(), false)) {
                return JarUtil.bytes(jf, config);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String cannotRead(Path jar, Exception e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return "Cannot read the early plugin " + jar + ": "
                + String.valueOf(root).replaceAll("\\s*\\R\\s*", " ") + ". Replace or remove " + jar.getFileName()
                + ".";
    }

    private static String unreadable(Path jar, Exception e) {
        return "Skipping " + jar + ". It cannot be read: " + String.valueOf(e).replaceAll("\\s*\\R\\s*", " ")
                + ". Replace or remove " + jar.getFileName() + ".";
    }

    private static void skipUnreadable(
            Path jar, Exception e, List<Problem> warnings, Set<Path> excludedJars, Map<Path, String> skippedJars) {
        warnings.add(new Problem(unreadable(jar, e), jar, e));
        excludedJars.add(jar);
        skippedJars.put(jar, "unreadable");
    }

    public static Map<String, String> enabledCorePlugins(
            ServerConfig config, Path serverJar, String coreVersion, List<Problem> warnings) throws IOException {
        Map<String, Boolean> enabledOverrides = config.enabledOverrides();
        Map<String, String> ids = new HashMap<>();
        try (JarFile jf = new JarFile(serverJar.toFile(), false)) {
            List<String> unresolved = new ArrayList<>();
            List<String> names = corePluginNames(jf, unresolved);
            if (!unresolved.isEmpty()) {
                warnings.add(new Problem(
                        "Hyinit could not read the core plugin IDs of " + serverJar.getFileName() + ": "
                                + String.join(", ", unresolved)
                                + ". @IfPlugin and @UnlessPlugin on Hytale:<Name> IDs may not match.",
                        serverJar,
                        null));
            }
            for (String name : names) {
                String id = "Hytale:" + name;
                if (enabledOverrides.getOrDefault(id, true)) {
                    ids.put(id, coreVersion);
                }
            }
            JsonElement root = JarUtil.json(jf, "manifests.json");
            if (root == null) return Collections.unmodifiableMap(ids);
            if (!root.isJsonArray()) throw new IOException("manifests.json is not a JSON array");
            for (JsonElement element : root.getAsJsonArray()) {
                if (!element.isJsonObject()) continue;
                JsonObject manifest = element.getAsJsonObject();
                String id = pluginId(manifest);
                Boolean enabled = enabledOverrides.get(id);
                if (enabled != null ? enabled : !Boolean.TRUE.equals(booleanField(manifest, "DisabledByDefault"))) {
                    String version = stringField(manifest, "Version");
                    ids.put(id, version.isEmpty() ? null : version);
                    subPlugins(manifest).forEach(ids::putIfAbsent);
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("Failed to read manifests.json in " + serverJar, e);
        }
        return Collections.unmodifiableMap(ids);
    }

    public static Map<Path, JsonObject> enabledModPlugins(
            Path workingDir, ServerConfig config, String[] args, List<Problem> warnings) {
        if (LauncherOptions.flag(args, "--bootstrap")) return Map.of();
        Map<String, Boolean> enabledOverrides = config.enabledOverrides();
        Boolean defaultModsEnabled = booleanField(config.root(), "DefaultModsEnabled");
        if (defaultModsEnabled == null) {
            JsonElement version = config.root().get("Version");
            boolean legacy = version == null
                    || version.isJsonPrimitive() && version.getAsJsonPrimitive().isNumber() && version.getAsInt() < 4;
            defaultModsEnabled = config.present() && legacy || !LauncherOptions.flag(args, "--singleplayer");
        }
        List<Path> dirs = new ArrayList<>();
        dirs.add(workingDir.resolve("mods"));
        for (String dir : LauncherOptions.list(args, "--mods")) {
            dirs.add(workingDir.resolve(dir));
        }
        Map<Path, JsonObject> manifests = new LinkedHashMap<>();
        for (Path dir : dirs) {
            if (!Files.isDirectory(dir)) continue;
            List<Path> listed;
            try {
                listed = listJars(dir, ConfigCollector::isModFile);
            } catch (IOException e) {
                warnings.add(new Problem("Failed to list " + dir, null, e));
                continue;
            }
            for (Path jar : listed) {
                JsonObject manifest;
                try (JarFile jf = new JarFile(jar.toFile(), false)) {
                    manifest = readManifest(jf);
                    if (manifest == null) continue;
                    if (stringField(manifest, "Name").isEmpty()) {
                        throw new IOException("Name in manifest.json is not valid");
                    }
                } catch (IOException | RuntimeException e) {
                    warnings.add(new Problem(
                            "Ignoring " + jar.getFileName()
                                    + " for @IfPlugin and @UnlessPlugin. Its manifest.json cannot be read.",
                            jar,
                            e));
                    continue;
                }
                Boolean enabled = enabledOverrides.get(pluginId(manifest));
                if (enabled != null
                        ? enabled
                        : !Boolean.TRUE.equals(booleanField(manifest, "DisabledByDefault")) && defaultModsEnabled) {
                    manifests.put(jar, manifest);
                }
            }
        }
        return Collections.unmodifiableMap(manifests);
    }

    static Map<String, String> subPlugins(JsonObject manifest) {
        Map<String, String> ids = new LinkedHashMap<>();
        addSubPlugins(manifest, stringField(manifest, "Group"), stringField(manifest, "Version"), ids);
        return ids;
    }

    private static void addSubPlugins(JsonObject parent, String group, String version, Map<String, String> ids) {
        JsonElement subPlugins = parent.get("SubPlugins");
        if (subPlugins == null || !subPlugins.isJsonArray()) return;
        for (JsonElement element : subPlugins.getAsJsonArray()) {
            if (!element.isJsonObject()) continue;
            JsonObject sub = element.getAsJsonObject();
            String name = stringField(sub, "Name");
            if (name.isEmpty()) continue;
            String subGroup = stringField(sub, "Group").isEmpty() ? group : stringField(sub, "Group");
            String subVersion = stringField(sub, "Version").isEmpty() ? version : stringField(sub, "Version");
            ids.put(subGroup + ":" + name, subVersion.isEmpty() ? null : subVersion);
            addSubPlugins(sub, subGroup, subVersion, ids);
        }
    }

    private static List<String> corePluginNames(JarFile jar, List<String> unresolved) throws IOException {
        String constantsName = CORE_CONSTANTS.replace('/', '.');
        ClassNode constants = JarUtil.classNode(jar, CORE_CONSTANTS);
        if (constants == null) {
            unresolved.add(constantsName + " is missing");
            return List.of();
        }
        List<String> names = new ArrayList<>();
        boolean referenced = false;
        for (MethodNode method : constants.methods) {
            if (!method.name.equals("<clinit>")) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode field
                        && insn.getOpcode() == Opcodes.GETSTATIC
                        && field.name.equals("MANIFEST")
                        && field.desc.equals(PLUGIN_MANIFEST_DESC)) {
                    referenced = true;
                    String name = corePluginName(jar, field.owner);
                    String owner = field.owner.replace('/', '.');
                    if (name == null && !unresolved.contains(owner)) unresolved.add(owner);
                    if (name != null && !names.contains(name)) names.add(name);
                }
            }
        }
        if (!referenced) unresolved.add(constantsName + " lists no MANIFEST");
        return names;
    }

    private static String corePluginName(JarFile jar, String owner) throws IOException {
        ClassNode node = JarUtil.classNode(jar, owner);
        if (node == null) return null;
        for (MethodNode method : node.methods) {
            if (!method.name.equals("<clinit>")) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof LdcInsnNode ldc
                        && ldc.cst instanceof Type type
                        && ldc.getNext() instanceof MethodInsnNode call
                        && call.name.equals("corePlugin")
                        && call.owner.equals(PLUGIN_MANIFEST)) {
                    String name = type.getInternalName();
                    return name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('$')) + 1);
                }
            }
        }
        return null;
    }

    public static ServerConfig serverConfig(Path workingDir) {
        Path configPath = workingDir.resolve("config.json");
        JsonObject root = readServerConfig(configPath);
        return new ServerConfig(Files.isRegularFile(configPath), root, readEnabledOverrides(root));
    }

    private static Map<String, Boolean> readEnabledOverrides(JsonObject root) {
        Map<String, JsonElement> plugins = new HashMap<>();
        JsonObject mods = JsonUtil.getObject(root, "Mods");
        if (mods != null) plugins.putAll(mods.asMap());
        JsonElement version = root.get("Version");
        if (version == null
                || (version.isJsonPrimitive() && version.getAsJsonPrimitive().isNumber() && version.getAsInt() <= 2)) {
            JsonObject legacy = JsonUtil.getObject(root, "Plugins");
            if (legacy != null) legacy.asMap().forEach(plugins::putIfAbsent);
        }
        Map<String, Boolean> overrides = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : plugins.entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            Boolean enabled = booleanField(entry.getValue().getAsJsonObject(), "Enabled");
            if (enabled != null) overrides.put(entry.getKey(), enabled);
        }
        return overrides;
    }

    private static Boolean booleanField(JsonObject root, String key) {
        JsonElement value = root.get(key);
        return value != null
                        && value.isJsonPrimitive()
                        && value.getAsJsonPrimitive().isBoolean()
                ? value.getAsBoolean()
                : null;
    }

    private static JsonObject readServerConfig(Path configPath) {
        if (!Files.isRegularFile(configPath)) return new JsonObject();
        try {
            return readJsonObject(configPath);
        } catch (IOException | RuntimeException e) {
            try {
                return readJsonObject(configPath.resolveSibling(configPath.getFileName() + ".bak"));
            } catch (IOException | RuntimeException backupFailure) {
                e.addSuppressed(backupFailure);
            }
            throw new IllegalStateException("Failed to read " + configPath, e);
        }
    }

    private static JsonObject readJsonObject(Path path) throws IOException {
        try (JsonReader reader = new JsonReader(Files.newBufferedReader(path, StandardCharsets.UTF_8))) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static List<Path> listJars(Path dir, Predicate<Path> filter) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(filter).sorted().collect(Collectors.toList());
        }
    }

    static boolean isEarlyPluginFile(Path file) {
        return isModFile(file);
    }

    private static boolean isModFile(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar") && Files.isRegularFile(file);
    }

    private static JsonObject readManifest(JarFile jar) throws IOException {
        JsonElement el = JarUtil.json(jar, "manifest.json");
        if (el != null && !el.isJsonObject()) {
            throw new IOException("manifest.json is not a JSON object");
        }
        return el == null ? null : el.getAsJsonObject();
    }

    private static String findMissingRequiredMixin(JarFile jar, byte[] config) {
        try {
            JsonElement parsed = JsonParser.parseString(new String(config, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) return null;
            JsonObject root = parsed.getAsJsonObject();
            String mixinPackage = stringField(root, "package");
            if (mixinPackage.isEmpty() || !Boolean.TRUE.equals(booleanField(root, "required"))) return null;
            String prefix = mixinPackage.endsWith(".") ? mixinPackage : mixinPackage + ".";
            for (String key : List.of("mixins", "server")) {
                for (String name : readStringOrStringArray(root.get(key))) {
                    String className = prefix + name;
                    if (jar.getJarEntry(className.replace('.', '/') + ".class") == null) return className;
                }
            }
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String findBlockingConfig(byte[] content, List<String> sameFile, Map<String, byte[]> contents) {
        for (String other : sameFile) {
            if (!hasDistinctPackages(content, contents.get(other))) {
                return other;
            }
        }
        return null;
    }

    private static boolean hasDistinctPackages(byte[] first, byte[] second) {
        String a = readMixinPackage(first);
        String b = readMixinPackage(second);
        return a != null && b != null && !a.equals(b) && !a.startsWith(b + ".") && !b.startsWith(a + ".");
    }

    private static String readMixinPackage(byte[] config) {
        try {
            JsonElement root = JsonParser.parseString(new String(config, StandardCharsets.UTF_8));
            JsonElement value = root.isJsonObject() ? root.getAsJsonObject().get("package") : null;
            return value != null
                            && value.isJsonPrimitive()
                            && !value.getAsString().isEmpty()
                    ? value.getAsString()
                    : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String pluginId(JsonObject root) {
        return stringField(root, "Group") + ":" + stringField(root, "Name");
    }

    static String stringField(JsonObject root, String key) {
        JsonElement value = root.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static boolean hasPluginMain(JarFile jar, JsonObject root) throws IOException {
        String name = stringField(root, "Main").replace('.', '/');
        if (name.isEmpty()) return false;
        Set<String> seen = new HashSet<>();
        try {
            while (seen.add(name)) {
                byte[] bytes = JarUtil.bytes(jar, name + ".class");
                if (bytes == null) return true;
                name = new ClassReader(bytes).getSuperName();
                if (name == null || name.equals("java/lang/Object")) return false;
                if (name.equals(JAVA_PLUGIN)) return true;
            }
            return true;
        } catch (RuntimeException e) {
            return true;
        }
    }

    static Set<String> extractSharedPackages(JsonObject root) {
        JsonElement value = root.get("HyinitSharedPackages");
        if (value == null) return Set.of();
        if (!value.isJsonArray()) throw new IllegalArgumentException("expected an array of Java package names");
        Set<String> packages = new LinkedHashSet<>();
        for (JsonElement entry : value.getAsJsonArray()) {
            if (!entry.isJsonPrimitive()
                    || !entry.getAsJsonPrimitive().isString()
                    || !SourceVersion.isName(entry.getAsString())) {
                throw new IllegalArgumentException("invalid Java package name: " + entry);
            }
            packages.add(entry.getAsString());
        }
        return Set.copyOf(packages);
    }

    private static StartupValidationException newerCompatibility(Path jar, int compatibility) {
        return new StartupValidationException(jar + " declares " + MixinCompatibility.MANIFEST_KEY + " "
                + MixinCompatibility.format(compatibility) + ", but this Hyinit supports Fabric Mixin "
                + MixinCompatibility.format(MixinCompatibility.LATEST) + ". Update Hyinit.");
    }

    private static Integer extractMixinCompatibility(JsonObject root) {
        JsonElement value = root.get(MixinCompatibility.MANIFEST_KEY);
        if (value == null) return null;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("expected a version string such as \""
                    + MixinCompatibility.format(MixinCompatibility.LATEST) + "\"");
        }
        return MixinCompatibility.parse(value.getAsString());
    }

    static List<String> extractMixinConfigs(JsonObject root) {
        if (root.has("Mixins")) {
            return readStringOrStringArray(root.get("Mixins"));
        }

        // Hyxin compatibility
        JsonObject hyxin = JsonUtil.getObject(root, "Hyxin");
        if (hyxin != null && hyxin.has("Configs")) {
            return readStringOrStringArray(hyxin.get("Configs"));
        }

        return List.of();
    }

    static String igniteOnlyWarning(JsonObject root, Path jar) {
        JsonObject ignite = JsonUtil.getObject(root, "Ignite");
        if (ignite == null || readStringOrStringArray(ignite.get("Mixins")).isEmpty()) {
            return null;
        }
        String wideners = readStringOrStringArray(ignite.get("Wideners")).isEmpty()
                ? ""
                : " Hyinit does not support its access wideners either.";
        return "The Mixins of " + jar.getFileName() + " are not applied. It lists them only under Ignite.Mixins, and"
                + " Hyinit reads Mixins or Hyxin.Configs. The author can add \"Mixins\": [...] next to Ignite to support"
                + " both loaders." + wideners;
    }

    static String normalizeConfigPath(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        while (s.startsWith("/")) s = s.substring(1);
        return s;
    }

    public static final class StartupValidationException extends IllegalStateException {
        private final List<String> problems;

        public StartupValidationException(String message) {
            this(message, null);
        }

        public StartupValidationException(String message, Throwable cause) {
            super(message, cause);
            problems = List.of(message);
        }

        public StartupValidationException(List<String> problems) {
            super(String.join(System.lineSeparator(), problems));
            this.problems = List.copyOf(problems);
        }

        public List<String> problems() {
            return problems;
        }
    }

    public record Result(
            Map<String, Path> origins,
            Map<String, byte[]> contents,
            Set<Path> jarsWithMainClass,
            Map<Path, Set<String>> sharedPackages,
            Map<Path, Integer> mixinCompatibility,
            Set<Path> excludedJars,
            Set<Path> mixinsSkipped,
            Map<Path, String> skippedJars,
            Map<Path, String> pluginIds,
            Set<Path> changedTargets,
            Map<Path, String> versions,
            Map<Path, JsonObject> manifests,
            List<Problem> warnings,
            Map<Path, Path> discovered) {

        Result withRefused(Set<Path> refused) {
            if (refused.isEmpty()) {
                return this;
            }
            Map<String, Path> keptOrigins = new LinkedHashMap<>();
            Map<String, byte[]> keptContents = new HashMap<>();
            Set<Path> skipped = new HashSet<>(mixinsSkipped);
            origins.forEach((config, jar) -> {
                if (refused.contains(jar)) {
                    skipped.add(jar);
                } else {
                    keptOrigins.put(config, jar);
                    keptContents.put(config, contents.get(config));
                }
            });
            Map<Path, String> states = new HashMap<>(skippedJars);
            Set<Path> compared = new LinkedHashSet<>(changedTargets);
            Map<Path, JsonObject> loaded = new HashMap<>(manifests);
            for (Path jar : refused) {
                states.put(jar, "refused");
                compared.remove(jar);
                loaded.remove(jar);
            }
            return new Result(
                    Collections.unmodifiableMap(keptOrigins),
                    Collections.unmodifiableMap(keptContents),
                    jarsWithMainClass,
                    sharedPackages,
                    mixinCompatibility,
                    excludedJars,
                    Set.copyOf(skipped),
                    Map.copyOf(states),
                    pluginIds,
                    Collections.unmodifiableSet(compared),
                    versions,
                    Map.copyOf(loaded),
                    warnings,
                    discovered);
        }
    }

    public record Problem(String message, Path jar, Throwable cause) {}

    public record ServerConfig(boolean present, JsonObject root, Map<String, Boolean> enabledOverrides) {}
}
