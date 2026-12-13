package cc.irori.hyinit.shared;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

public final class DiagnosticsWriter {

    private static final AtomicBoolean CLAIMED = new AtomicBoolean();

    private DiagnosticsWriter() {}

    public static DiagnosticsWriter claim() {
        if (!CLAIMED.compareAndSet(false, true)) {
            throw new IllegalStateException("The Hyinit diagnostics writer was already claimed");
        }
        return new DiagnosticsWriter();
    }

    public void setLaunch(
            String hyinitVersion,
            String launchMode,
            String mixinVersion,
            String mixinExtrasVersion,
            String fabricMixinVersion) {
        DiagnosticsStore.setLaunch(hyinitVersion, launchMode, mixinVersion, mixinExtrasVersion, fabricMixinVersion);
    }

    public void addKnownPaths(Collection<Path> paths) {
        DiagnosticsStore.addKnownPaths(paths);
    }

    public void setHytaleVersion(String version) {
        DiagnosticsStore.setHytaleVersion(version);
    }

    public void setAppliedMixins(Predicate<String> applied) {
        DiagnosticsStore.setAppliedMixins(applied);
    }

    public void setConditionSkips(List<Map<String, Object>> list) {
        DiagnosticsStore.setConditionSkips(list);
    }

    public void setChangedTargets(List<? extends Map<String, ?>> changes, List<? extends Map<String, ?>> checks) {
        DiagnosticsStore.setChangedTargets(changes, checks);
    }

    public void setSources(List<Map<String, Object>> list) {
        DiagnosticsStore.setSources(list);
    }

    public void setConfigs(List<Map<String, Object>> list) {
        DiagnosticsStore.setConfigs(list);
    }

    public void setBootstrapMillis(long millis) {
        DiagnosticsStore.setBootstrapMillis(millis);
    }

    public void addTransformation(long nanos) {
        DiagnosticsStore.addTransformation(nanos);
    }

    public void addProblem(String level, String message, String source, Throwable cause) {
        DiagnosticsStore.addProblem(level, message, source, cause);
    }

    public void addLoggedProblem(String level, String message, String source, Throwable cause) {
        DiagnosticsStore.addLoggedProblem(level, message, source, cause);
    }

    public void collectPrepareFailures() {
        DiagnosticsStore.collectPrepareFailures();
    }

    public boolean addPrepareFailure(String jar, String config, String mixin, Throwable cause) {
        return DiagnosticsStore.addPrepareFailure(jar, config, mixin, cause);
    }

    public void addSkippedMixin(String jar, String config, String mixin, String target) {
        DiagnosticsStore.addSkippedMixin(jar, config, mixin, target);
    }

    public void markRethrown(Throwable cause) {
        DiagnosticsStore.markRethrown(cause);
    }

    public DiagnosticsStore.MethodOrigin origin(String mixin, String config, String source, String kind) {
        return DiagnosticsStore.origin(mixin, config, source, kind);
    }

    public void recordMethods(String className, Map<String, List<DiagnosticsStore.MethodRecord>> methods) {
        DiagnosticsStore.recordMethods(className, methods);
    }

    public Map<String, List<DiagnosticsStore.MethodRecord>> methodsOf(String className) {
        return DiagnosticsStore.methodsOf(className);
    }

    public void putSource(Path path, SourceMetadata metadata) {
        SourceMetaStore.put(path, metadata);
    }

    public void setSkippedJars(Set<Path> jars) {
        SourceMetaStore.setSkippedJars(jars);
    }
}
