package cc.irori.hyinit.mixin;

import cc.irori.hyinit.HyinitLogger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicBoolean;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.ext.IExtension;
import org.spongepowered.asm.mixin.transformer.ext.ITargetClassContext;

public final class OptionalPatchCheck implements IExtension {

    record Patch(String target, String owner, String handler, String message, boolean startsPool, boolean error) {

        Patch(String target, String handler, String message) {
            this(target, target, handler, message, false, false);
        }
    }

    private static final String HANDLER = "com/hypixel/hytale/logger/backend/HytaleUncaughtExceptionHandler";
    private static final String POOL_MESSAGE = "Hyinit could not patch HytaleUncaughtExceptionHandler: the common pool"
            + " starts earlier, so ForkJoinPool.common settings that early plugins make later are ignored";

    private static final AtomicBoolean poolStarted = new AtomicBoolean();

    static final List<Patch> PATCHES = List.of(
            new Patch(
                    "com/hypixel/hytale/server/core/HytaleServer",
                    "com/hypixel/hytale/server/core/HytaleServer",
                    "hyinit$treatAsModded",
                    "Hyinit could not patch HytaleServer: Hytale's crash reporting stays on, so crashes of this"
                            + " modded server are sent to Hypixel. Update Hyinit, or set SentryDsn in config.json"
                            + " to send them to your own Sentry project",
                    false,
                    true),
            new Patch(
                    "com/hypixel/hytale/LateMain",
                    "hyinit$enableLoggerDelegate",
                    "Hyinit could not patch LateMain: java.util.logging loggers do not use the Hytale log backend"),
            new Patch(
                    "com/hypixel/hytale/LateMain",
                    "hyinit$replayStartupLines",
                    "Hyinit could not patch LateMain: startup lines are not copied to the server log"),
            new Patch(HANDLER, HANDLER, "hyinit$startCommonPool", POOL_MESSAGE, true, false),
            new Patch("com/hypixel/hytale/logger/HytaleLogger", HANDLER, "setup", POOL_MESSAGE, true, false),
            new Patch(
                    HANDLER,
                    "hyinit$blameCrashes",
                    "Hyinit could not patch HytaleUncaughtExceptionHandler: crash traces after Hytale's logger starts"
                            + " do not name the Mixin JAR"),
            new Patch(
                    "com/hypixel/hytale/server/core/util/thread/TickingThread",
                    "hyinit$blameCrash",
                    "Hyinit could not patch TickingThread: a crash that ends a world thread does not name the Mixin"
                            + " JAR"));

    @Override
    public boolean checkActive(MixinEnvironment environment) {
        return true;
    }

    @Override
    public void preApply(ITargetClassContext context) {}

    @Override
    public void postApply(ITargetClassContext context) {
        for (Patch patch : missing(context.getClassNode())) {
            if (patch.error()) {
                HyinitLogger.errorProblem(patch.message(), null, null);
            } else if (!patch.startsPool()) {
                HyinitLogger.warnProblem(patch.message(), null, null);
            } else if (!poolStarted.getAndSet(true)) {
                HyinitLogger.warnProblem(patch.message(), null, null);
                ForkJoinPool.commonPool();
            }
        }
    }

    @Override
    public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {}

    static List<Patch> missing(ClassNode node) {
        List<Patch> missing = new ArrayList<>();
        for (Patch patch : PATCHES) {
            if (patch.target().equals(node.name) && !calls(node, patch)) {
                missing.add(patch);
            }
        }
        return missing;
    }

    private static boolean calls(ClassNode node, Patch patch) {
        for (MethodNode candidate : node.methods) {
            for (AbstractInsnNode insn = candidate.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call
                        && call.owner.equals(patch.owner())
                        && (call.name.equals(patch.handler()) || call.name.endsWith("$" + patch.handler()))) {
                    return true;
                }
            }
        }
        return false;
    }
}
