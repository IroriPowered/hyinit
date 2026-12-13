package cc.irori.hyinit.mixin;

import cc.irori.hyinit.LoaderDiagnostics;
import cc.irori.hyinit.shared.DiagnosticsStore;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class MixinErrorRecorder implements IMixinErrorHandler {

    @Override
    public ErrorAction onPrepareError(IMixinConfig config, Throwable th, IMixinInfo mixin, ErrorAction action) {
        if (action == ErrorAction.WARN) {
            LoaderDiagnostics.WRITER.addProblem(
                    DiagnosticsStore.WARN,
                    "Mixin " + mixin.getClassName() + " from " + config.getName()
                            + " could not be prepared and was skipped",
                    MixinOriginExtension.sourceName(config),
                    th);
            LoaderDiagnostics.WRITER.addSkippedMixin(
                    MixinOriginExtension.sourceName(config), config.getName(), mixin.getClassName(), null);
        } else if (action == ErrorAction.ERROR) {
            if (LoaderDiagnostics.WRITER.addPrepareFailure(
                    MixinOriginExtension.sourceName(config), config.getName(), mixin.getClassName(), th)) {
                return ErrorAction.WARN;
            }
            LoaderDiagnostics.WRITER.markRethrown(th);
        }
        return action;
    }

    @Override
    public ErrorAction onApplyError(String targetClassName, Throwable th, IMixinInfo mixin, ErrorAction action) {
        if (action == ErrorAction.WARN) {
            IMixinConfig config = mixin.getConfig();
            LoaderDiagnostics.WRITER.addProblem(
                    DiagnosticsStore.WARN,
                    "Mixin " + mixin.getClassName() + " from " + config.getName() + " could not be applied to "
                            + targetClassName + " and was skipped",
                    MixinOriginExtension.sourceName(config),
                    th);
            LoaderDiagnostics.WRITER.addSkippedMixin(
                    MixinOriginExtension.sourceName(config), config.getName(), mixin.getClassName(), targetClassName);
        } else if (action == ErrorAction.ERROR) {
            LoaderDiagnostics.WRITER.markRethrown(th);
        }
        return action;
    }
}
