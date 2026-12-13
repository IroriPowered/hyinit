package cc.irori.hyinit.mixin;

import cc.irori.hyinit.ConfigCollector;
import cc.irori.hyinit.HyinitLogger;
import cc.irori.hyinit.LoaderDiagnostics;
import cc.irori.hyinit.api.IfHytale;
import cc.irori.hyinit.api.IfPlugin;
import cc.irori.hyinit.api.UnlessPlugin;
import cc.irori.hyinit.util.JarUtil;
import cc.irori.hyinit.util.VersionRange;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.transformer.Config;

public final class MixinConditions {

    private static final String IF_HYTALE = Type.getDescriptor(IfHytale.class);
    private static final String IF_PLUGIN = Type.getDescriptor(IfPlugin.class);
    private static final String UNLESS_PLUGIN = Type.getDescriptor(UnlessPlugin.class);
    private static final String IF_PLUGINS = Type.getDescriptor(IfPlugin.List.class);
    private static final String UNLESS_PLUGINS = Type.getDescriptor(UnlessPlugin.List.class);

    private static final String IF_MIXIN = "Lcc/irori/hyinit/api/IfMixin;";
    private static final String MIXIN = Type.getDescriptor(Mixin.class);

    private static final Map<String, Decision> decisions = new ConcurrentHashMap<>();
    private static final List<Map<String, Object>> recorded = new ArrayList<>();
    private static final Decision KEEP = new Decision(false, Set.of(), Set.of());
    private static final Decision SKIP = new Decision(true, Set.of(), Set.of());

    private static volatile Evaluator evaluator;
    private static volatile List<IMixinConfig> configs = List.of();
    private static final Map<String, String> knownMixins = new ConcurrentHashMap<>();
    private static final List<String> lateErrors = new ArrayList<>();
    private static final Set<String> pluginRefused = ConcurrentHashMap.newKeySet();
    private static volatile List<Listed> unasked = List.of();

    private record Listed(String mixin, IMixinConfig config, String source, Set<String> targets) {}

    private MixinConditions() {}

    public record Context(String serverJar, String hytaleVersion, Map<String, String> plugins) {}

    record Decision(boolean skipClass, Set<String> skippedMethods, Set<String> skippedFields) {}

    enum Kind {
        CONDITION("condition");

        private final String key;

        Kind(String key) {
            this.key = key;
        }
    }

    record Failure(Kind kind, String condition) {}

    record Skip(String mixin, String member, boolean field, String source, Kind kind, String condition) {}

    public static void prepare(HyinitClassLoader loader, List<Config> registered, Context context) {
        Evaluator prepared = new Evaluator(context);
        List<IMixinConfig> listed = new ArrayList<>();
        List<Skip> skips = new ArrayList<>();
        Map<String, Map<String, Integer>> versionRanges = new LinkedHashMap<>();
        Set<String> unrangedSources = new HashSet<>();
        List<String> errors = new ArrayList<>();
        List<Listed> applying = new ArrayList<>();
        Map<String, String> listedMixins = new HashMap<>();
        for (Config entry : registered) {
            IMixinConfig config = entry.getConfig();
            listed.add(config);
            List<String> classes = MixinOriginExtension.mixinClasses(config);
            if (classes == null) {
                continue;
            }
            String source = MixinOriginExtension.sourceName(config);
            String pkg = config.getMixinPackage();
            for (String name : classes) {
                String mixin = pkg.endsWith(".") ? name : pkg + "." + name.substring(pkg.length());
                listedMixins.put(mixin, String.valueOf(source));
                byte[] bytes = loader.getPreMixinClassBytes(mixin);
                if (bytes == null) {
                    continue;
                }
                ClassNode node;
                try {
                    node = JarUtil.classNode(bytes);
                } catch (RuntimeException e) {
                    errors.add("Cannot read Mixin class " + mixin + " of " + source + " from config " + entry.getName()
                            + ": " + e + ". Update or remove " + source + ".");
                    continue;
                }
                String removed = removedAnnotation(node, mixin, source);
                if (removed != null) {
                    errors.add(removed);
                    continue;
                }
                try {
                    Failure failed = classFailure(prepared, node, mixin, source);
                    boolean ranged = false;
                    for (AnnotationNode annotation :
                            MixinTargets.annotations(node.invisibleAnnotations, node.visibleAnnotations)) {
                        if (IF_HYTALE.equals(annotation.desc) && Evaluator.value(annotation) instanceof String text) {
                            versionRanges
                                    .computeIfAbsent(source, key -> new LinkedHashMap<>())
                                    .merge(text, 1, Integer::sum);
                            ranged = true;
                        }
                    }
                    if (!ranged) {
                        unrangedSources.add(source);
                    }
                    if (failed != null) {
                        decisions.put(mixin, skipClass(mixin, source, failed, skips));
                    } else {
                        decisions.put(mixin, members(prepared, node, mixin, source, skips));
                        applying.add(new Listed(mixin, config, source, MixinTargets.mixinTargets(node)));
                    }
                } catch (ConfigCollector.StartupValidationException e) {
                    errors.addAll(e.problems());
                }
            }
        }
        knownMixins.putAll(listedMixins);
        if (!errors.isEmpty()) {
            throw new ConfigCollector.StartupValidationException(errors);
        }
        configs = List.copyOf(listed);
        unasked = List.copyOf(applying);
        evaluator = prepared;
        LoaderDiagnostics.WRITER.setAppliedMixins(MixinConditions::applied);
        report(skips);
        warnNoVersionMatches(versionRanges, unrangedSources, prepared.version, context.hytaleVersion());
    }

    private static boolean applied(String mixin) {
        Decision decision = decisions.get(mixin);
        return knownMixins.containsKey(mixin)
                && !pluginRefused.contains(mixin)
                && (decision == null || !decision.skipClass());
    }

    static void recordPluginRefusals() {
        if (unasked.isEmpty()) {
            return;
        }
        List<Listed> listed;
        synchronized (MixinConditions.class) {
            listed = unasked;
            unasked = List.of();
        }
        for (Listed entry : listed) {
            try {
                IMixinConfigPlugin plugin = entry.config().getPlugin();
                if (plugin == null || entry.targets().isEmpty()) {
                    continue;
                }
                boolean applies = false;
                for (String target : entry.targets()) {
                    applies |= plugin.shouldApplyMixin(target.replace('/', '.'), entry.mixin());
                }
                if (!applies) {
                    pluginRefused.add(entry.mixin());
                }
            } catch (RuntimeException | LinkageError e) {
                HyinitLogger.get()
                        .warn("Cannot ask the config plugin of " + entry.source() + " about " + entry.mixin(), e);
            }
        }
    }

    public static void apply(String name, ClassNode node) {
        String mixin = name.replace('/', '.');
        Decision known = decisions.get(mixin);
        Decision decision = known != null ? known : late(mixin, node);
        if (decision == null) {
            return;
        }
        if (decision.skipClass()) {
            for (AnnotationNode annotation :
                    MixinTargets.annotations(node.invisibleAnnotations, node.visibleAnnotations)) {
                if (MIXIN.equals(annotation.desc) && annotation.values != null) {
                    List<Object> kept = new ArrayList<>();
                    for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                        Object key = annotation.values.get(i);
                        if (!"value".equals(key) && !"targets".equals(key)) {
                            kept.add(key);
                            kept.add(annotation.values.get(i + 1));
                        }
                    }
                    annotation.values = kept;
                }
            }
            return;
        }
        node.methods.removeIf(method -> decision.skippedMethods().contains(method.name + method.desc));
        node.fields.removeIf(field -> decision.skippedFields().contains(field.name + ":" + field.desc));
    }

    public static void stopOnLateErrors() {
        synchronized (MixinConditions.class) {
            if (!lateErrors.isEmpty()) {
                List<String> problems = List.copyOf(lateErrors);
                lateErrors.clear();
                throw new ConfigCollector.StartupValidationException(problems);
            }
        }
    }

    private static Decision late(String mixin, ClassNode node) {
        Evaluator current = evaluator;
        if (current == null
                || MixinTargets.annotations(node.invisibleAnnotations, node.visibleAnnotations).stream()
                        .noneMatch(annotation -> MIXIN.equals(annotation.desc))) {
            return null;
        }
        IMixinConfig owner = null;
        int ownerLength = -1;
        for (IMixinConfig config : configs) {
            String pkg = config.getMixinPackage();
            String prefix = pkg.endsWith(".") ? pkg : pkg + ".";
            if (!pkg.isEmpty() && mixin.startsWith(prefix) && prefix.length() > ownerLength) {
                owner = config;
                ownerLength = prefix.length();
            }
        }
        if (owner == null) {
            return null;
        }
        List<Skip> skips = new ArrayList<>();
        Decision decision;
        synchronized (MixinConditions.class) {
            Decision known = decisions.get(mixin);
            if (known != null) {
                return known;
            }
            String source = MixinOriginExtension.sourceName(owner);
            String removed = removedAnnotation(node, mixin, source);
            if (removed != null) {
                lateErrors.add(removed);
                decisions.put(mixin, SKIP);
                return SKIP;
            }
            knownMixins.put(mixin, String.valueOf(source));
            decision = decide(current, node, mixin, source, skips);
            decisions.put(mixin, decision);
        }
        report(skips);
        return decision;
    }

    private static Decision decide(Evaluator evaluator, ClassNode node, String mixin, String source, List<Skip> skips) {
        Failure failed = classFailure(evaluator, node, mixin, source);
        if (failed != null) {
            return skipClass(mixin, source, failed, skips);
        }
        return members(evaluator, node, mixin, source, skips);
    }

    private static List<AnnotationNode> allAnnotations(ClassNode node) {
        List<AnnotationNode> annotations =
                new ArrayList<>(MixinTargets.annotations(node.invisibleAnnotations, node.visibleAnnotations));
        node.methods.forEach(method ->
                annotations.addAll(MixinTargets.annotations(method.invisibleAnnotations, method.visibleAnnotations)));
        node.fields.forEach(field ->
                annotations.addAll(MixinTargets.annotations(field.invisibleAnnotations, field.visibleAnnotations)));
        return annotations;
    }

    public static String removedAnnotation(ClassNode node, String mixin, String source) {
        for (AnnotationNode annotation : allAnnotations(node)) {
            if (IF_MIXIN.equals(annotation.desc)) {
                return "Mixin class " + mixin + " of " + source + " uses @IfMixin, which Hyinit 0.6.0 removed."
                        + " Decide in IMixinConfigPlugin.shouldApplyMixin with HyinitDiagnostics.mixinApplied"
                        + " instead. Update or remove " + source + ".";
            }
        }
        return null;
    }

    private static Failure classFailure(Evaluator evaluator, ClassNode node, String mixin, String source) {
        return condition(evaluator.failing(node.invisibleAnnotations, node.visibleAnnotations, mixin, source));
    }

    public interface Guard {
        boolean passes(List<AnnotationNode> invisible, List<AnnotationNode> visible);
    }

    public static boolean hytaleMatches(String range, VersionRange.Version version) {
        if (version == null || range == null) {
            return false;
        }
        try {
            return VersionRange.parse(range).matches(version);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static Guard hytale(VersionRange.Version version) {
        return (invisible, visible) -> {
            for (AnnotationNode annotation : MixinTargets.annotations(invisible, visible)) {
                if (IF_HYTALE.equals(annotation.desc)
                        && !hytaleMatches(Evaluator.value(annotation) instanceof String text ? text : "", version)) {
                    return false;
                }
            }
            return true;
        };
    }

    public static Guard guard(Context context) {
        Evaluator quiet = new Evaluator(context, true);
        return (invisible, visible) -> quiet.failing(invisible, visible, "", "") == null;
    }

    public static Set<String> applicable(Map<String, ClassNode> mixins, Guard guard) {
        Set<String> applicable = new LinkedHashSet<>();
        mixins.forEach((name, node) -> {
            if (guard.passes(node.invisibleAnnotations, node.visibleAnnotations)) {
                applicable.add(name);
            }
        });
        return applicable;
    }

    public static ClassNode applying(ClassNode node, Guard guard) {
        ClassNode copy = new ClassNode();
        copy.name = node.name;
        copy.superName = node.superName;
        copy.interfaces = node.interfaces;
        copy.invisibleAnnotations = node.invisibleAnnotations;
        copy.visibleAnnotations = node.visibleAnnotations;
        for (MethodNode method : node.methods) {
            if (guard.passes(method.invisibleAnnotations, method.visibleAnnotations)) {
                copy.methods.add(method);
            }
        }
        for (FieldNode field : node.fields) {
            if (guard.passes(field.invisibleAnnotations, field.visibleAnnotations)) {
                copy.fields.add(field);
            }
        }
        return copy;
    }

    private static Failure condition(String failed) {
        return failed == null ? null : new Failure(Kind.CONDITION, failed);
    }

    private static Decision skipClass(String mixin, String source, Failure failed, List<Skip> skips) {
        skips.add(new Skip(mixin, null, false, source, failed.kind(), failed.condition()));
        return SKIP;
    }

    private static Decision members(
            Evaluator evaluator, ClassNode node, String mixin, String source, List<Skip> skips) {
        Set<String> methods = new HashSet<>();
        for (MethodNode method : node.methods) {
            String where = mixin + "." + method.name;
            String failedMethod =
                    evaluator.failing(method.invisibleAnnotations, method.visibleAnnotations, where, source);
            if (failedMethod != null) {
                methods.add(method.name + method.desc);
                skips.add(new Skip(mixin, method.name, false, source, Kind.CONDITION, failedMethod));
            }
        }
        Set<String> fields = new HashSet<>();
        for (FieldNode field : node.fields) {
            String where = mixin + "." + field.name;
            String failedField = evaluator.failing(field.invisibleAnnotations, field.visibleAnnotations, where, source);
            if (failedField != null) {
                fields.add(field.name + ":" + field.desc);
                skips.add(new Skip(mixin, field.name, true, source, Kind.CONDITION, failedField));
            }
        }
        if (methods.isEmpty() && fields.isEmpty()) {
            return KEEP;
        }
        return new Decision(false, Set.copyOf(methods), Set.copyOf(fields));
    }

    static void warnNoVersionMatches(
            Map<String, Map<String, Integer>> rangesBySource,
            Set<String> unrangedSources,
            VersionRange.Version version,
            String hytaleVersion) {
        if (version == null) {
            return;
        }
        rangesBySource.forEach((source, ranges) -> {
            if (unrangedSources.contains(source)) {
                return;
            }
            for (String range : ranges.keySet()) {
                if (hytaleMatches(range, version)) {
                    return;
                }
            }
            List<String> counted = new ArrayList<>();
            ranges.forEach((range, count) -> counted.add("\"" + range + "\" (" + count + ")"));
            String message = "No @IfHytale range on the Mixin classes of " + source + " matches Hytale "
                    + hytaleVersion + ", so every Mixin class of it with @IfHytale is skipped: "
                    + String.join(", ", counted) + ". Check for an update of " + source + " made for Hytale "
                    + hytaleVersion + ".";
            HyinitLogger.warnProblem(message, source, null);
        });
    }

    private static void report(List<Skip> skips) {
        Map<String, List<Skip>> bySource = new LinkedHashMap<>();
        skips.forEach(skip -> bySource.computeIfAbsent(skip.source(), key -> new ArrayList<>())
                .add(skip));
        String version = evaluator == null ? null : evaluator.context.hytaleVersion();
        bySource.forEach((source, list) -> HyinitLogger.get().info(summary(source, list, version)));
        synchronized (recorded) {
            skips.forEach(skip -> recorded.add(toMap(skip)));
            LoaderDiagnostics.WRITER.setConditionSkips(recorded);
        }
    }

    static String summary(String source, List<Skip> skips, String hytaleVersion) {
        long mixins = skips.stream().filter(skip -> skip.member() == null).count();
        long fields = skips.stream().filter(Skip::field).count();
        long handlers = skips.size() - mixins - fields;
        StringBuilder text = new StringBuilder("Conditions skipped ");
        List<String> parts = new ArrayList<>();
        for (String part : List.of(count(mixins, "Mixin"), count(handlers, "handler"), count(fields, "field"))) {
            if (!part.isEmpty()) {
                parts.add(part);
            }
        }
        text.append(String.join(", ", parts.subList(0, parts.size() - 1)));
        text.append(parts.size() > 1 ? " and " : "").append(parts.getLast());
        text.append(" of ").append(source).append(" on ");
        text.append(hytaleVersion == null ? "an unknown Hytale version" : "Hytale " + hytaleVersion);
        return text.toString();
    }

    private static String count(long count, String noun) {
        if (count == 0) {
            return "";
        }
        return count + " " + noun + (count == 1 ? "" : "s");
    }

    private static Map<String, Object> toMap(Skip skip) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("mixin", skip.mixin());
        map.put("method", skip.field() ? null : skip.member());
        map.put("field", skip.field() ? skip.member() : null);
        map.put("source", skip.source());
        map.put("kind", skip.kind().key);
        map.put("condition", skip.condition());
        return map;
    }

    static final class Evaluator {

        private final Context context;
        private final VersionRange.Version version;
        private boolean warnedUnknown;
        private final boolean quiet;
        private final Set<String> warnedVersions = ConcurrentHashMap.newKeySet();
        private final Set<String> warnedInvalid = ConcurrentHashMap.newKeySet();

        Evaluator(Context context) {
            this(context, false);
        }

        Evaluator(Context context, boolean quiet) {
            this.context = context;
            this.version = parseVersion(context.hytaleVersion());
            this.quiet = quiet;
        }

        private static VersionRange.Version parseVersion(String text) {
            if (text == null) {
                return null;
            }
            try {
                return VersionRange.Version.parse(text);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        String failing(List<AnnotationNode> invisible, List<AnnotationNode> visible, String where, String source) {
            for (AnnotationNode annotation : MixinTargets.annotations(invisible, visible)) {
                String failed = null;
                if (IF_HYTALE.equals(annotation.desc)) {
                    failed = ifHytale(annotation, where, source);
                } else if (IF_PLUGIN.equals(annotation.desc)) {
                    failed = plugin(annotation, true, where, source);
                } else if (UNLESS_PLUGIN.equals(annotation.desc)) {
                    failed = plugin(annotation, false, where, source);
                } else if (IF_PLUGINS.equals(annotation.desc) || UNLESS_PLUGINS.equals(annotation.desc)) {
                    boolean required = IF_PLUGINS.equals(annotation.desc);
                    if (value(annotation) instanceof List<?> list) {
                        for (Object entry : list) {
                            if (entry instanceof AnnotationNode repeated) {
                                failed = plugin(repeated, required, where, source);
                                if (failed != null) {
                                    break;
                                }
                            }
                        }
                    }
                }
                if (failed != null) {
                    return failed;
                }
            }
            return null;
        }

        private String ifHytale(AnnotationNode annotation, String where, String source) {
            Object value = value(annotation);
            String text = value instanceof String string ? string : "";
            String condition = "@IfHytale " + text;
            VersionRange range;
            try {
                range = VersionRange.parse(text);
            } catch (IllegalArgumentException e) {
                if (!quiet) {
                    warnInvalid("@IfHytale", true, "range \"" + text + "\"", "a valid version range", where, source, e);
                }
                return condition;
            }
            if (version == null) {
                if (!quiet && !warnedUnknown) {
                    warnedUnknown = true;
                    String message = "The Hytale version of " + context.serverJar() + " is unknown"
                            + (context.hytaleVersion() == null
                                    ? ". Its manifest has no Implementation-Version"
                                    : ". Its Implementation-Version " + context.hytaleVersion() + " is not a version")
                            + ", so every Mixin and handler with @IfHytale is skipped.";
                    HyinitLogger.warnProblem(message, context.serverJar(), null);
                }
                return condition;
            }
            return range.matches(version) ? null : condition;
        }

        private String plugin(AnnotationNode annotation, boolean required, String where, String source) {
            String kind = required ? "@IfPlugin" : "@UnlessPlugin";
            String id = value(annotation) instanceof String string ? string : "";
            String text = value(annotation, "version") instanceof String string ? string : "*";
            String condition = kind + " " + id + (text.trim().equals("*") ? "" : " " + text);
            if (!isPluginId(id)) {
                if (!quiet) {
                    warnInvalid(kind, required, "plugin ID \"" + id + "\"", "a Group:Name ID", where, source, null);
                }
                return required ? condition : null;
            }
            VersionRange range;
            try {
                range = VersionRange.parse(text);
            } catch (IllegalArgumentException e) {
                if (!quiet) {
                    warnInvalid(
                            kind,
                            required,
                            "range \"" + text + "\" for " + id,
                            "a valid version range",
                            where,
                            source,
                            e);
                }
                return required ? condition : null;
            }
            boolean matches = pluginMatches(id, text, range, source, kind);
            return matches == required ? null : condition;
        }

        private static boolean isPluginId(String id) {
            return id.split(":", 0).length == 2;
        }

        private void warnInvalid(
                String annotation,
                boolean skips,
                String what,
                String valid,
                String where,
                String source,
                IllegalArgumentException cause) {
            if (warnedInvalid.add(annotation + " " + what + " " + where + " " + source)) {
                HyinitLogger.warnProblem(
                        "The " + annotation + " " + what + " on " + where + " of " + source + " is not " + valid
                                + ", so " + where + " is " + (skips ? "skipped" : "kept") + ". Update " + source + "."
                                + ConfigCollector.NEXT_MINOR_STOPS,
                        source,
                        cause);
            }
        }

        private boolean pluginMatches(String id, String text, VersionRange range, String source, String kind) {
            if (!context.plugins().containsKey(id)) {
                return false;
            }
            String trimmed = text.trim();
            if (trimmed.isEmpty() || trimmed.equals("*")) {
                return true;
            }
            VersionRange.Version version = parseVersion(context.plugins().get(id));
            if (version == null) {
                if (!quiet && warnedVersions.add(id + " " + source)) {
                    HyinitLogger.warnProblem(
                            source + " asks for " + id + " " + text + " in " + kind + ", but " + id
                                    + " has no readable version. The condition counts as not matching.",
                            source,
                            null);
                }
                return false;
            }
            return range.matches(version);
        }

        static Object value(AnnotationNode annotation) {
            return value(annotation, "value");
        }

        private static Object value(AnnotationNode annotation, String name) {
            if (annotation.values != null) {
                for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                    if (name.equals(annotation.values.get(i))) {
                        return annotation.values.get(i + 1);
                    }
                }
            }
            return null;
        }
    }
}
