package cc.irori.hyinit;

import cc.irori.hyinit.util.JarUtil;
import cc.irori.hyinit.util.VersionRange;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import org.objectweb.asm.tree.ClassNode;

final class Requirements {

    private static final Pattern LEGACY_DATED_VERSION = Pattern.compile("^\\d{4}\\.\\d{2}\\.\\d{2}-.+");
    private static final String PLUGIN_MANIFEST = "com.hypixel.hytale.common.plugin.PluginManifest";

    private Requirements() {}

    static boolean groupRequired(Path serverJar) {
        try (JarFile jar = new JarFile(serverJar.toFile(), false)) {
            ClassNode manifest = JarUtil.classNode(jar, PLUGIN_MANIFEST);
            return manifest != null && manifest.methods.stream().anyMatch(m -> m.name.equals("validateTopLevel"));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    static Map<Path, String> refused(
            Map<Path, JsonObject> manifests,
            Map<Path, String> pluginIds,
            Set<Path> readByHytale,
            Map<String, String> others,
            boolean groupRequired) {
        Map<Path, JsonObject> sorted = new TreeMap<>();
        manifests.forEach((jar, manifest) -> {
            if (readByHytale.contains(jar)) {
                sorted.put(jar, manifest);
            }
        });
        Map<Path, String> refused = new LinkedHashMap<>();
        sorted.forEach((jar, manifest) -> {
            String invalid = invalidEntry(manifest, groupRequired);
            if (invalid != null) {
                refused.put(
                        jar,
                        "Skipping the Mixins of " + jar.getFileName() + ". Its " + invalid
                                + ", so Hytale cannot load it. Ask the author to fix the manifest.");
            }
        });
        boolean changed = true;
        while (changed) {
            changed = false;
            Map<String, String> visible = new HashMap<>();
            sorted.forEach((jar, manifest) -> {
                if (!refused.containsKey(jar)) {
                    ids(pluginIds.get(jar), manifest).forEach(visible::putIfAbsent);
                }
            });
            others.forEach(visible::putIfAbsent);
            for (Map.Entry<Path, JsonObject> entry : sorted.entrySet()) {
                Path jar = entry.getKey();
                if (refused.containsKey(jar)) {
                    continue;
                }
                String unmet = unmetDependency(jar, entry.getValue(), visible);
                if (unmet != null) {
                    refused.put(jar, unmet);
                    changed = true;
                }
            }
        }
        return refused;
    }

    static List<ConfigCollector.Problem> earlyOnlyServerVersions(
            Map<Path, JsonObject> earlyOnly, String hytaleVersion) {
        List<ConfigCollector.Problem> warnings = new ArrayList<>();
        if (hytaleVersion == null) {
            return warnings;
        }
        new TreeMap<>(earlyOnly).forEach((jar, manifest) -> {
            String text = text(manifest.get("ServerVersion"));
            VersionRange range = text == null ? null : range(text);
            if (range != null
                    && !ConfigCollector.pluginId(manifest).startsWith("Hytale:")
                    && !matches(range, hytaleVersion)) {
                warnings.add(new ConfigCollector.Problem(
                        jar.getFileName() + " targets Hytale " + text + ", not " + hytaleVersion
                                + ". Its Mixins still apply. Check for an update of " + jar.getFileName() + ".",
                        jar,
                        null));
            }
        });
        return warnings;
    }

    static Map<String, String> ids(String pluginId, JsonObject manifest) {
        Map<String, String> ids = new LinkedHashMap<>();
        if (pluginId != null) {
            String version = ConfigCollector.stringField(manifest, "Version");
            ids.put(pluginId, version.isEmpty() ? null : version);
        }
        ConfigCollector.subPlugins(manifest).forEach(ids::putIfAbsent);
        return ids;
    }

    private static String invalidEntry(JsonObject manifest, boolean groupRequired) {
        if (text(manifest.get("Name")) == null) {
            return "manifest.json has no Name";
        }
        if (groupRequired && text(manifest.get("Group")) == null) {
            return "manifest.json has no Group";
        }
        JsonElement version = manifest.get("Version");
        if (version != null && !version.isJsonNull()) {
            String text = text(version);
            if (text == null || !validVersion(text)) {
                return "Version " + version + " is not a valid version";
            }
        }
        JsonElement serverVersion = manifest.get("ServerVersion");
        if (serverVersion != null && !serverVersion.isJsonNull()) {
            String text = text(serverVersion);
            if (text == null || !LEGACY_DATED_VERSION.matcher(text).matches() && range(text) == null) {
                return "ServerVersion " + serverVersion + " is not a valid version range";
            }
        }
        for (String key : List.of("Dependencies", "OptionalDependencies", "LoadBefore")) {
            JsonElement entries = manifest.get(key);
            if (entries == null || entries.isJsonNull()) {
                continue;
            }
            if (!entries.isJsonObject()) {
                return key + " " + entries + " is not a map of plugin IDs to version ranges";
            }
            for (Map.Entry<String, JsonElement> entry :
                    entries.getAsJsonObject().entrySet()) {
                String text = text(entry.getValue());
                if (entry.getKey().split(":", 0).length != 2 || text == null || range(text) == null) {
                    return key + " entry " + entry.getKey() + " " + entry.getValue() + " is not a valid version range";
                }
            }
        }
        return null;
    }

    private static boolean validVersion(String text) {
        try {
            VersionRange.Version.parse(text);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String unmetDependency(Path jar, JsonObject manifest, Map<String, String> visible) {
        for (Map.Entry<String, JsonElement> dependency : dependencies(manifest).entrySet()) {
            String id = dependency.getKey();
            String text = text(dependency.getValue());
            String prefix = "Skipping the Mixins of " + jar.getFileName() + ". It requires " + id + " " + text;
            if (!visible.containsKey(id)) {
                return prefix + ", which is not installed or not enabled, so Hytale does not load it. Install or"
                        + " enable " + id + ".";
            }
            String version = visible.get(id);
            if (!matches(range(text), version)) {
                String found = version == null ? "no version" : version;
                return prefix + ", but " + id + " has " + found + ", so Hytale does not load it. Update " + id + " or "
                        + jar.getFileName() + ".";
            }
        }
        return null;
    }

    private static Map<String, JsonElement> dependencies(JsonObject manifest) {
        JsonElement dependencies = manifest.get("Dependencies");
        return dependencies != null && dependencies.isJsonObject()
                ? new TreeMap<>(dependencies.getAsJsonObject().asMap())
                : Map.of();
    }

    private static String text(JsonElement value) {
        return value != null
                        && value.isJsonPrimitive()
                        && value.getAsJsonPrimitive().isString()
                ? value.getAsString()
                : null;
    }

    private static VersionRange range(String text) {
        try {
            return VersionRange.parse(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean matches(VersionRange range, String version) {
        if (version == null) {
            return false;
        }
        try {
            return range.matches(VersionRange.Version.parse(version));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
