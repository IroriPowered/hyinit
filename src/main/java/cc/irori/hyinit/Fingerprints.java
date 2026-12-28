package cc.irori.hyinit;

import cc.irori.hyinit.mixin.MixinConditions;
import cc.irori.hyinit.mixin.MixinTargets;
import cc.irori.hyinit.util.JarUtil;
import cc.irori.hyinit.util.JsonUtil;
import cc.irori.hyinit.util.VersionRange;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.util.Textifier;
import org.objectweb.asm.util.TraceMethodVisitor;

public final class Fingerprints {

    static final String ENTRY = "META-INF/hyinit/fingerprints.json";
    static final int FORMAT = 1;
    static final String DEV_VERSION = "0.0.0-dev";
    static final String COMPARED = "compared";
    static final String NOT_SHIPPED = "notShipped";
    static final String FAILED = "failed";

    private static final Set<String> EMPTY_LISTS =
            Set.of("java/util/List.of()Ljava/util/List;", "java/util/Collections.emptyList()Ljava/util/List;");

    private Fingerprints() {}

    record Change(
            String jar, String mixin, String className, String member, String kind, String status, String baseline) {

        Map<String, String> toMap() {
            Map<String, String> map = new LinkedHashMap<>();
            map.put("jar", jar);
            map.put("mixin", mixin);
            map.put("class", className);
            map.put("member", member);
            map.put("kind", kind);
            map.put("status", status);
            map.put("baseline", baseline);
            return map;
        }
    }

    record Server(String version, Path jar) {}

    static String unknownMessage(Path jar) {
        return jar.getFileName() + " has fingerprints in an unknown format. Build it again with --write-fingerprints.";
    }

    static String newerMessage(Path jar) {
        return jar.getFileName() + " has fingerprints from a newer Hyinit. Update Hyinit.";
    }

    private static double format(JsonObject recorded) {
        JsonElement format = recorded.get("format");
        return format == null
                        || !format.isJsonPrimitive()
                        || !format.getAsJsonPrimitive().isNumber()
                ? 0
                : format.getAsDouble();
    }

    private static JsonObject servers(JsonObject recorded) {
        return format(recorded) == FORMAT ? JsonUtil.getObject(recorded, "servers") : null;
    }

    record Check(String status, String baseline, List<Change> changes, String problem) {}

    static String baseline(Set<String> versions, String running) {
        if (running == null) {
            return null;
        }
        if (versions.contains(running)) {
            return running;
        }
        VersionRange.Version current;
        try {
            current = VersionRange.Version.parse(running);
        } catch (IllegalArgumentException e) {
            return null;
        }
        String best = null;
        VersionRange.Version bestVersion = null;
        for (String version : versions) {
            VersionRange.Version parsed;
            try {
                parsed = VersionRange.Version.parse(version);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (parsed.compareTo(current) < 0 && (bestVersion == null || parsed.compareTo(bestVersion) > 0)) {
                best = version;
                bestVersion = parsed;
            }
        }
        return best;
    }

    static String noBaselineMessage(Path jar, String running) {
        return running == null
                ? jar.getFileName()
                        + " has fingerprints, but the Hytale version is unknown. Its Mixins are not compared."
                : jar.getFileName() + " has no fingerprints for Hytale " + running
                        + " or older. Its Mixins are not compared.";
    }

    static String notShippedMessage(Path jar) {
        return jar.getFileName()
                + " sets HyinitChangedTargets but has no fingerprints. Build it with --write-fingerprints.";
    }

    static Check check(Path serverJar, String hytaleVersion, MixinConditions.Guard guard, Path jar) throws IOException {
        JsonObject servers;
        Map<String, ClassNode> mixins;
        Set<String> added = new HashSet<>();
        try (JarFile mod = new JarFile(jar.toFile(), false)) {
            if (mod.getEntry(ENTRY) == null) {
                return new Check(NOT_SHIPPED, null, List.of(), null);
            }
            JsonObject recorded = json(mod, ENTRY);
            if (format(recorded) > FORMAT) {
                return new Check(FAILED, null, List.of(), newerMessage(jar));
            }
            servers = servers(recorded);
            if (servers == null) {
                return new Check(FAILED, null, List.of(), unknownMessage(jar));
            }
            mixins = mixins(mod, jar, false, added);
        }
        String chosen = baseline(servers.keySet(), hytaleVersion);
        if (chosen == null) {
            return new Check(FAILED, null, List.of(), noBaselineMessage(jar, hytaleVersion));
        }
        JsonObject baseline = servers.getAsJsonObject(chosen);
        JsonObject recordedMixins = JsonUtil.getObject(baseline, "mixins");
        JsonObject recordedAt = JsonUtil.getObject(baseline, "at");
        List<Change> changes = new ArrayList<>();
        String name = jar.getFileName().toString();
        boolean exact = chosen.equals(hytaleVersion);
        Map<Key, String> current = new HashMap<>();
        Map<String, ClassNode> classes = new HashMap<>();
        Set<String> applicable = MixinConditions.applicable(mixins, guard);
        try (JarFile server = new JarFile(serverJar.toFile(), false)) {
            for (String mixin : applicable) {
                JsonElement keys = recordedMixins == null ? null : recordedMixins.get(mixin);
                if (keys == null || !keys.isJsonArray()) {
                    if (exact && added.contains(mixin)) {
                        continue;
                    }
                    Set<String> targets = MixinTargets.mixinTargets(mixins.get(mixin));
                    changes.add(new Change(
                            name,
                            mixin,
                            targets.isEmpty() ? null : targets.iterator().next().replace('/', '.'),
                            null,
                            "method",
                            "unverified",
                            chosen));
                    continue;
                }
                List<String> all = new ArrayList<>();
                keys.getAsJsonArray().forEach(element -> all.add(element.getAsString()));
                int plain = all.size();
                JsonElement at = recordedAt == null ? null : recordedAt.get(mixin);
                if (at != null && at.isJsonArray()) {
                    at.getAsJsonArray().forEach(element -> all.add(element.getAsString()));
                }
                ClassNode node = MixinConditions.applying(mixins.get(mixin), guard);
                for (int i = 0; i < all.size(); i++) {
                    Key key = Key.parse(all.get(i));
                    JsonObject recorded = JsonUtil.getObject(baseline, key.field() ? "fields" : "methods");
                    JsonObject hashes = recorded == null ? null : JsonUtil.getObject(recorded, key.owner());
                    JsonElement expected = hashes == null ? null : hashes.get(key.member());
                    String hash = current.computeIfAbsent(key, k -> hash(server, classes, k));
                    if (expected == null || !expected.getAsString().equals(hash)) {
                        boolean gone = "-".equals(hash)
                                && (i >= plain || key.field() || !rebinds(node, classes.get(key.owner()), key));
                        changes.add(new Change(
                                name,
                                mixin,
                                key.owner(),
                                key.member(),
                                i >= plain ? "at" : key.field() ? "field" : "method",
                                gone ? "missing" : "changed",
                                chosen));
                    }
                }
                if (exact) {
                    continue;
                }
                Members members = members(server, classes, node);
                all.subList(0, plain).forEach(key -> members.touched().remove(Key.parse(key)));
                all.subList(plain, all.size()).forEach(key -> members.at().remove(Key.parse(key)));
                for (Key key : members.touched()) {
                    changes.add(unrecorded(name, mixin, key, key.field() ? "field" : "method", chosen));
                }
                for (Key key : members.at()) {
                    changes.add(unrecorded(name, mixin, key, "at", chosen));
                }
            }
            return new Check(COMPARED, chosen, changes, null);
        }
    }

    private static Change unrecorded(String jar, String mixin, Key key, String kind, String baseline) {
        return new Change(jar, mixin, key.owner(), key.member(), kind, "unverified", baseline);
    }

    private static boolean rebinds(ClassNode mixin, ClassNode target, Key key) {
        if (target == null) {
            return false;
        }
        String method = key.member().substring(0, key.member().indexOf('('));
        return MixinTargets.touches(mixin, target.name, target.methods).stream()
                .anyMatch(touch -> touch.target().name.equals(method));
    }

    private record Key(String owner, String member) implements Comparable<Key> {

        static Key parse(String key) {
            int end = key.indexOf('(') >= 0 ? key.indexOf('(') : key.indexOf(':');
            int split = key.lastIndexOf('.', end);
            return new Key(key.substring(0, split), key.substring(split + 1));
        }

        boolean field() {
            return !member.contains("(");
        }

        @Override
        public int compareTo(Key other) {
            return toString().compareTo(other.toString());
        }

        @Override
        public String toString() {
            return owner + "." + member;
        }
    }

    private record Members(Set<Key> touched, Set<Key> at) {}

    private static Members members(JarFile server, Map<String, ClassNode> classes, ClassNode mixin) {
        Set<Key> touched = new TreeSet<>();
        for (String target : MixinTargets.mixinTargets(mixin)) {
            ClassNode node = serverClass(server, classes, target);
            if (node == null) {
                continue;
            }
            String owner = node.name.replace('/', '.');
            for (MixinTargets.Touch touch : MixinTargets.touches(mixin, node.name, node.methods)) {
                touched.add(new Key(owner, touch.target().name + touch.target().desc));
            }
            for (String member : MixinTargets.accessed(mixin, node.name)) {
                touched.add(new Key(owner, member));
            }
        }
        Set<Key> at = new TreeSet<>();
        for (MixinTargets.Reference reference : MixinTargets.atTargets(mixin)) {
            String member =
                    reference.field() ? reference.name() + ":" + reference.desc() : reference.name() + reference.desc();
            String owner = reference.owner();
            if (serverClass(server, classes, owner) != null) {
                ClassNode declaring = declaring(server, classes, owner, member, new HashSet<>());
                owner = declaring == null ? owner : declaring.name;
                if (serverClass(server, classes, owner) == null) {
                    continue;
                }
            } else if (!owner.startsWith(CallCheck.HYTALE)) {
                continue;
            }
            at.add(new Key(owner.replace('/', '.'), member));
        }
        return new Members(touched, at);
    }

    private static ClassNode serverClass(JarFile server, Map<String, ClassNode> classes, String name) {
        return classes.computeIfAbsent(name.replace('/', '.'), key -> classNode(server, key));
    }

    private static ClassNode platformClass(String name) {
        try (InputStream in = ClassLoader.getPlatformClassLoader().getResourceAsStream(name + ".class")) {
            return in == null ? null : JarUtil.classNode(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String hash(JarFile server, Map<String, ClassNode> classes, Key key) {
        ClassNode owner = serverClass(server, classes, key.owner());
        return key.field() ? fieldHash(owner, key.member()) : hash(owner, key.member());
    }

    static List<String> messages(Path jar, List<Change> changes, String baseline, String running, String report) {
        List<String> messages = new ArrayList<>();
        List<Change> changed = changes.stream()
                .filter(change -> !change.kind().equals("call")
                        && !change.kind().equals("shadow")
                        && !change.status().equals("unverified"))
                .toList();
        List<String> calls = members(changes, "call", CallCheck.MISSING);
        List<String> inaccessible = members(changes, "call", CallCheck.CHANGED);
        List<String> shadows = members(changes, "shadow", CallCheck.MISSING);
        long unverified = changes.stream()
                .filter(change -> change.status().equals("unverified"))
                .map(Change::mixin)
                .distinct()
                .count();
        String see = report == null ? "" : " See " + report + ".";
        if (!changed.isEmpty()) {
            messages.add("Hytale changed " + describe(changed) + " that " + jar.getFileName()
                    + " was built against, compared with its fingerprints for Hytale " + baseline
                    + ". Check that its Mixins still behave." + see);
        }
        if (unverified > 0) {
            messages.add(
                    unverified + " Mixin(s) of " + jar.getFileName() + " have targets without fingerprints for Hytale "
                            + baseline + ". Check that they still behave." + see);
        }
        if (!calls.isEmpty()) {
            messages.add("Mixins of " + jar.getFileName() + " use " + calls.size() + " member(s) that Hytale "
                    + running + " does not have: " + String.join(", ", calls)
                    + ". They fail when that code runs." + see);
        }
        if (!inaccessible.isEmpty()) {
            messages.add("Mixins of " + jar.getFileName() + " use " + inaccessible.size() + " member(s) that Hytale "
                    + running + " does not let them access: " + String.join(", ", inaccessible)
                    + ". They fail when that code runs." + see);
        }
        if (!shadows.isEmpty()) {
            messages.add("Mixins of " + jar.getFileName() + " shadow " + shadows.size() + " member(s) that Hytale "
                    + running + " does not have: " + String.join(", ", shadows)
                    + ". Mixin cannot apply them." + see);
        }
        return messages;
    }

    static String codeMessage(String jar, List<CallCheck.Missing> found, String running, String report) {
        List<CallCheck.Missing> uses = found.stream()
                .filter(missing ->
                        missing.kind().equals("use") && missing.status().equals(CallCheck.MISSING))
                .toList();
        List<CallCheck.Missing> inaccessible = found.stream()
                .filter(missing ->
                        missing.kind().equals("use") && missing.status().equals(CallCheck.CHANGED))
                .toList();
        List<CallCheck.Missing> unimplemented = found.stream()
                .filter(missing -> missing.kind().equals("implement"))
                .toList();
        List<CallCheck.Missing> all = Stream.of(uses, inaccessible, unimplemented)
                .flatMap(List::stream)
                .toList();
        if (all.isEmpty()) {
            return null;
        }
        CallCheck.Missing first = all.getFirst();
        List<String> parts = new ArrayList<>();
        if (!uses.isEmpty()) {
            parts.add("uses " + distinct(uses) + " member(s) that Hytale " + running + " does not have");
        }
        if (!inaccessible.isEmpty()) {
            parts.add(
                    "uses " + distinct(inaccessible) + " member(s) that Hytale " + running + " does not let it access");
        }
        if (!unimplemented.isEmpty()) {
            parts.add("does not implement " + distinct(unimplemented) + " method(s) that Hytale " + running
                    + " requires");
        }
        return jar + " " + String.join(" and ", parts) + ". The first is "
                + (first.member() == null ? first.owner() : first.owner() + "." + first.member())
                + (first.kind().equals("use") ? ", used by " : ", missing in ") + first.user() + ". It fails when "
                + first.user() + " is used." + (report == null ? "" : " See " + report + ".");
    }

    private static long distinct(List<CallCheck.Missing> found) {
        return found.stream()
                .map(missing -> missing.owner() + "." + missing.member())
                .distinct()
                .count();
    }

    private static List<String> members(List<Change> changes, String kind, String status) {
        return changes.stream()
                .filter(change -> change.kind().equals(kind) && change.status().equals(status))
                .map(change ->
                        change.member() == null ? change.className() : change.className() + "." + change.member())
                .distinct()
                .toList();
    }

    static String describe(List<Change> changes) {
        long fields = changes.stream()
                .filter(change -> change.member() != null && !change.member().contains("("))
                .map(change -> change.className() + "." + change.member())
                .distinct()
                .count();
        long methods = changes.stream()
                .filter(change -> change.member() == null || change.member().contains("("))
                .map(change -> change.className() + "." + change.member())
                .distinct()
                .count();
        if (fields == 0) {
            return methods + " method(s)";
        }
        return methods == 0 ? fields + " field(s)" : methods + " method(s) and " + fields + " field(s)";
    }

    static Server server(String spec) {
        String version = null;
        String path = spec;
        int split = spec.indexOf('=');
        if (split > 0) {
            try {
                VersionRange.Version.parse(spec.substring(0, split));
                version = spec.substring(0, split).trim();
                path = spec.substring(split + 1);
            } catch (IllegalArgumentException e) {
                version = null;
            }
        }
        Path jar = Path.of(path);
        if (!Files.isRegularFile(jar)) {
            throw new ConfigCollector.StartupValidationException("Server JAR not found: " + jar);
        }
        if (version == null) {
            version = Main.hytaleVersion(jar);
        }
        boolean valid = version != null && !version.equals(DEV_VERSION);
        if (valid) {
            try {
                VersionRange.Version.parse(version);
            } catch (IllegalArgumentException e) {
                valid = false;
            }
        }
        if (!valid) {
            throw new ConfigCollector.StartupValidationException(jar
                    + (version == null ? " has no Hytale version" : " reports Hytale " + version)
                    + ", not a Maven version. Name it with --fingerprint-server=<version>=" + jar + ".");
        }
        return new Server(version, jar);
    }

    static int write(Path modJar, List<Server> servers) throws IOException {
        Map<String, Object> baselines = new TreeMap<>(
                Comparator.comparing(VersionRange.Version::parse).thenComparing(Comparator.naturalOrder()));
        Map<String, Path> seen = new HashMap<>();
        int count = 0;
        try (JarFile mod = new JarFile(modJar.toFile(), false)) {
            Map<String, ClassNode> mixins = mixins(mod, modJar, true, new HashSet<>());
            List<String> removed = new ArrayList<>();
            mixins.forEach((name, node) -> {
                String problem = MixinConditions.removedAnnotation(
                        node, name, modJar.getFileName().toString());
                if (problem != null) {
                    removed.add(problem);
                }
            });
            if (!removed.isEmpty()) {
                throw new ConfigCollector.StartupValidationException(removed);
            }
            for (Server entry : servers) {
                Path other = seen.putIfAbsent(entry.version(), entry.jar());
                if (other != null) {
                    throw new ConfigCollector.StartupValidationException("Two server JARs give Hytale "
                            + entry.version() + ": " + other + " and " + entry.jar() + ".");
                }
                Map<String, List<String>> targets = new TreeMap<>();
                Map<String, List<String>> atTargets = new TreeMap<>();
                Map<String, ClassNode> classes = new HashMap<>();
                Map<String, Map<String, String>> methods = new TreeMap<>();
                Map<String, Map<String, String>> fields = new TreeMap<>();
                try (JarFile server = new JarFile(entry.jar().toFile(), false)) {
                    MixinConditions.Guard guard = MixinConditions.hytale(VersionRange.Version.parse(entry.version()));
                    Set<String> applicable = MixinConditions.applicable(mixins, guard);
                    for (String name : applicable) {
                        ClassNode node = MixinConditions.applying(mixins.get(name), guard);
                        Members members = members(server, classes, node);
                        targets.put(name, keys(members.touched()));
                        if (!members.at().isEmpty()) {
                            atTargets.put(name, keys(members.at()));
                        }
                        for (Set<Key> keys : List.of(members.touched(), members.at())) {
                            for (Key key : keys) {
                                (key.field() ? fields : methods)
                                        .computeIfAbsent(key.owner(), k -> new TreeMap<>())
                                        .computeIfAbsent(key.member(), k -> hash(server, classes, key));
                            }
                        }
                    }
                }
                Map<String, Object> baseline = new LinkedHashMap<>();
                baseline.put("mixins", targets);
                if (!atTargets.isEmpty()) {
                    baseline.put("at", atTargets);
                }
                baseline.put("methods", methods);
                baseline.put("fields", fields);
                baselines.put(entry.version(), baseline);
                count += methods.values().stream().mapToInt(Map::size).sum()
                        + fields.values().stream().mapToInt(Map::size).sum();
            }
        }
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("format", FORMAT);
        file.put("servers", baselines);
        Path target = modJar.toAbsolutePath();
        Path temp =
                Files.createTempFile(target.getParent(), target.getFileName().toString(), ".tmp");
        try {
            byte[] json = (JsonUtil.toPrettyJson(file, false) + "\n").getBytes(StandardCharsets.UTF_8);
            try (ZipFile source = new ZipFile(target.toFile());
                    ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temp))) {
                long time = entryTime(source);
                boolean written = false;
                for (ZipEntry entry : Collections.list(source.entries())) {
                    if (entry.getName().equals(ENTRY)) {
                        written = true;
                        writeEntry(out, time, json);
                        continue;
                    }
                    ZipEntry copy = new ZipEntry(entry);
                    copy.setCompressedSize(-1);
                    out.putNextEntry(copy);
                    try (InputStream in = source.getInputStream(entry)) {
                        in.transferTo(out);
                    }
                    out.closeEntry();
                }
                if (!written) {
                    writeEntry(out, time, json);
                }
            }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
        return count;
    }

    private static List<String> keys(Set<Key> keys) {
        return keys.stream().map(Key::toString).toList();
    }

    private static long entryTime(ZipFile jar) {
        ZipEntry manifest = jar.getEntry("META-INF/MANIFEST.MF");
        if (manifest != null) {
            return manifest.getTime();
        }
        long earliest = Long.MAX_VALUE;
        for (ZipEntry entry : Collections.list(jar.entries())) {
            if (entry.getTime() != -1 && entry.getTime() < earliest) {
                earliest = entry.getTime();
            }
        }
        return earliest == Long.MAX_VALUE ? 0 : earliest;
    }

    private static void writeEntry(ZipOutputStream out, long time, byte[] json) throws IOException {
        ZipEntry entry = new ZipEntry(ENTRY);
        entry.setTime(time);
        out.putNextEntry(entry);
        out.write(json);
        out.closeEntry();
    }

    private static ClassNode declaring(
            JarFile server, Map<String, ClassNode> classes, String owner, String member, Set<String> seen) {
        if (!seen.add(owner)) {
            return null;
        }
        ClassNode node = serverClass(server, classes, owner);
        if (node == null) {
            node = platformClass(owner);
        }
        if (node == null || declares(node, member)) {
            return node;
        }
        List<String> parents = new ArrayList<>(node.interfaces);
        if (node.superName != null) {
            parents.addFirst(node.superName);
        }
        for (String parent : parents) {
            ClassNode found = declaring(server, classes, parent, member, seen);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean declares(ClassNode node, String member) {
        return member.contains("(")
                ? node.methods.stream().anyMatch(method -> member.equals(method.name + method.desc))
                : node.fields.stream().anyMatch(field -> member.equals(field.name + ":" + field.desc));
    }

    static Map<String, ClassNode> mixins(JarFile mod, Path modJar) throws IOException {
        return mixins(mod, modJar, false, new HashSet<>());
    }

    private static Map<String, ClassNode> mixins(JarFile mod, Path modJar, boolean strict, Set<String> added)
            throws IOException {
        Map<String, ClassNode> mixins = new TreeMap<>();
        Set<String> clientOnly = new HashSet<>();
        Set<String> open = new LinkedHashSet<>();
        JsonElement manifest = JarUtil.json(mod, "manifest.json");
        if (manifest == null || !manifest.isJsonObject()) {
            return mixins;
        }
        for (String config : ConfigCollector.extractMixinConfigs(manifest.getAsJsonObject())) {
            String path = ConfigCollector.normalizeConfigPath(config);
            if (path.isEmpty() || mod.getEntry(path) == null) {
                if (strict) {
                    throw new ConfigCollector.StartupValidationException(
                            modJar.getFileName() + " lists Mixin config " + config + ", which is not in the JAR.");
                }
                continue;
            }
            JsonObject root = json(mod, path);
            JsonElement mixinPackage = root.get("package");
            if (mixinPackage == null || !mixinPackage.isJsonPrimitive()) {
                if (strict) {
                    throw new ConfigCollector.StartupValidationException(
                            modJar.getFileName() + " has Mixin config " + path + " without a package.");
                }
                continue;
            }
            String name = mixinPackage.getAsString();
            String prefix = name.endsWith(".") ? name : name + ".";
            for (String key : List.of("mixins", "server")) {
                for (String mixin : JsonUtil.readStringOrStringArray(root.get(key))) {
                    ClassNode node = JarUtil.classNode(mod, prefix + mixin);
                    if (node != null) {
                        mixins.put(prefix + mixin, node);
                    } else if (strict) {
                        throw new ConfigCollector.StartupValidationException(modJar.getFileName()
                                + " has no Mixin class " + prefix + mixin + ", which " + path + " lists.");
                    }
                }
            }
            for (String mixin : JsonUtil.readStringOrStringArray(root.get("client"))) {
                clientOnly.add(prefix + mixin);
            }
            if (root.get("plugin") instanceof JsonPrimitive plugin && addsMixins(mod, plugin.getAsString())) {
                open.add(prefix.replace('.', '/'));
            }
        }
        for (String folder : open) {
            for (ZipEntry entry : Collections.list(mod.entries())) {
                String path = entry.getName();
                if (!path.startsWith(folder) || !path.endsWith(".class")) {
                    continue;
                }
                String mixin =
                        path.substring(0, path.length() - ".class".length()).replace('/', '.');
                if (!clientOnly.contains(mixin) && !mixins.containsKey(mixin)) {
                    ClassNode node = JarUtil.classNode(mod, mixin);
                    if (!MixinTargets.mixinTargets(node).isEmpty()) {
                        mixins.put(mixin, node);
                        added.add(mixin);
                    }
                }
            }
        }
        return mixins;
    }

    private static boolean addsMixins(JarFile mod, String plugin) throws IOException {
        ClassNode node = JarUtil.classNode(mod, plugin);
        if (node == null) {
            return true;
        }
        for (MethodNode method : node.methods) {
            if (method.name.equals("getMixins") && method.desc.equals("()Ljava/util/List;")) {
                return !returnsNothing(method);
            }
        }
        return true;
    }

    private static boolean returnsNothing(MethodNode method) {
        List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn.getOpcode() >= 0) {
                code.add(insn);
            }
        }
        if (code.isEmpty() || code.removeLast().getOpcode() != Opcodes.ARETURN) {
            return false;
        }
        if (code.size() == 1) {
            return code.getFirst().getOpcode() == Opcodes.ACONST_NULL
                    || (code.getFirst() instanceof MethodInsnNode call
                            && call.getOpcode() == Opcodes.INVOKESTATIC
                            && EMPTY_LISTS.contains(call.owner + "." + call.name + call.desc));
        }
        return code.size() == 3
                && code.get(0) instanceof TypeInsnNode created
                && created.getOpcode() == Opcodes.NEW
                && created.desc.equals("java/util/ArrayList")
                && code.get(1).getOpcode() == Opcodes.DUP
                && code.get(2) instanceof MethodInsnNode constructor
                && constructor.name.equals("<init>")
                && constructor.desc.equals("()V");
    }

    private static ClassNode classNode(JarFile jar, String name) {
        try {
            return JarUtil.classNode(jar, name);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JsonObject json(JarFile jar, String name) throws IOException {
        JsonElement json = JarUtil.json(jar, name);
        if (json == null) {
            throw new IOException(name + " is missing from " + jar.getName());
        }
        return json.getAsJsonObject();
    }

    static String hash(ClassNode owner, String method) {
        if (owner == null) {
            return "-";
        }
        for (MethodNode candidate : owner.methods) {
            if (method.equals(candidate.name + candidate.desc)) {
                candidate.visibleAnnotations = null;
                candidate.invisibleAnnotations = null;
                candidate.visibleParameterAnnotations = null;
                candidate.invisibleParameterAnnotations = null;
                candidate.visibleTypeAnnotations = null;
                candidate.invisibleTypeAnnotations = null;
                candidate.visibleLocalVariableAnnotations = null;
                candidate.invisibleLocalVariableAnnotations = null;
                candidate.annotationDefault = null;
                candidate.attrs = null;
                Textifier text = new Textifier();
                candidate.accept(new TraceMethodVisitor(text));
                StringWriter out = new StringWriter();
                text.print(new PrintWriter(out));
                String body = candidate.access + " " + out.toString().replaceAll("(lambda\\$\\w+\\$)\\d+", "$1N");
                return digest(body);
            }
        }
        return "-";
    }

    static String fieldHash(ClassNode owner, String field) {
        if (owner == null) {
            return "-";
        }
        for (FieldNode candidate : owner.fields) {
            if (field.equals(candidate.name + ":" + candidate.desc)) {
                return digest(owner.name + " " + candidate.name + " " + candidate.desc + " " + candidate.access);
            }
        }
        return "-";
    }

    private static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
