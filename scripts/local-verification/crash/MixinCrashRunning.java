package local.hyinit.startup.crash;

import com.hypixel.hytale.server.core.ShutdownReason;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.hypixel.hytale.server.core.HytaleServer", remap = false)
public class MixinCrashRunning {
    @Shadow
    @Final
    private AtomicBoolean booted;

    @Shadow
    @Final
    private AtomicReference<ShutdownReason> shutdown;

    @Inject(
            method = "<init>()V",
            at = @At(value = "INVOKE", target = "Lcom/hypixel/hytale/server/core/Constants;init()V"),
            require = 1)
    private void crash$failRunning(CallbackInfo ci) {
        if (System.getProperty("local.hyinit.crash.state").equals("booted")) {
            booted.set(true);
        } else {
            shutdown.set(ShutdownReason.SHUTDOWN);
        }
        Thread main = Thread.currentThread();
        new Thread(() -> {
                    try {
                        main.join();
                        Files.writeString(Path.of("startup-result.txt"), "still running");
                    } catch (Exception e) {
                        e.printStackTrace();
                    } finally {
                        Runtime.getRuntime().halt(0);
                    }
                })
                .start();
        throw new IllegalStateException("running crash fixture");
    }
}
