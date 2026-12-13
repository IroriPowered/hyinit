package cc.irori.hyinit.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

class OptionalPatchCheckTest {

    private static final String LATE_MAIN = "com/hypixel/hytale/LateMain";
    private static final String HYTALE_SERVER = "com/hypixel/hytale/server/core/HytaleServer";
    private static final String HANDLER = "com/hypixel/hytale/logger/backend/HytaleUncaughtExceptionHandler";

    private static ClassNode target(String name, String method, String... calls) {
        ClassNode node = new ClassNode();
        node.name = name;
        MethodNode body = new MethodNode(Opcodes.ACC_PUBLIC, method, "()V", null, null);
        for (String call : calls) {
            body.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, name, call, "()V", false));
        }
        body.instructions.add(new InsnNode(Opcodes.RETURN));
        node.methods.add(body);
        return node;
    }

    private static List<String> missing(ClassNode node) {
        return OptionalPatchCheck.missing(node).stream()
                .map(OptionalPatchCheck.Patch::handler)
                .toList();
    }

    @Test
    void appliedPatchesAreNotReported() {
        ClassNode lateMain = target(
                LATE_MAIN,
                "lateMain",
                "handler$zza000$hyinit$enableLoggerDelegate",
                "handler$zza001$hyinit$replayStartupLines");
        assertEquals(List.of(), missing(lateMain));
    }

    @Test
    void eachMissingHandlerIsReported() {
        ClassNode lateMain = target(LATE_MAIN, "lateMain", "handler$zza000$hyinit$enableLoggerDelegate");
        assertEquals(List.of("hyinit$replayStartupLines"), missing(lateMain));
        assertEquals(List.of("hyinit$startCommonPool", "hyinit$blameCrashes"), missing(target(HANDLER, "setup")));
    }

    @Test
    void aHandlerInABodyThatAnotherMixinMovedStillCounts() {
        ClassNode thread = target(
                "com/hypixel/hytale/server/core/util/thread/TickingThread",
                "wrapped$run",
                "handler$zza000$hyinit$blameCrash");
        assertEquals(List.of(), missing(thread));
    }

    @Test
    void aMissedSentryPatchIsReportedAsAnError() {
        assertEquals(List.of("hyinit$treatAsModded"), missing(target(HYTALE_SERVER, "<init>")));
        assertEquals(List.of(), missing(target(HYTALE_SERVER, "<init>", "hyinit$treatAsModded")));
        assertTrue(OptionalPatchCheck.missing(target(HYTALE_SERVER, "<init>"))
                .getFirst()
                .error());
    }

    @Test
    void commonPoolPatchIsCheckedOnTheLoggerThatCallsTheHandler() {
        ClassNode logger = target("com/hypixel/hytale/logger/HytaleLogger", "<clinit>");
        logger.methods
                .getFirst()
                .instructions
                .insert(new MethodInsnNode(Opcodes.INVOKESTATIC, HANDLER, "setup", "()V", false));
        assertEquals(List.of(), missing(logger));
        assertEquals(List.of("setup"), missing(target("com/hypixel/hytale/logger/HytaleLogger", "<clinit>")));
    }
}
