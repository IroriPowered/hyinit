package cc.irori.hyinit.mixin.impl.optional;

import cc.irori.hyinit.mixin.CrashBlame;
import com.hypixel.hytale.logger.backend.HytaleUncaughtExceptionHandler;
import java.util.concurrent.ForkJoinPool;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HytaleUncaughtExceptionHandler.class)
public class MixinHytaleUncaughtExceptionHandler {

    @Inject(method = "setup", at = @At("HEAD"))
    private static void hyinit$startCommonPool(CallbackInfo ci) {
        ForkJoinPool.commonPool();
    }

    @Inject(method = "setup", at = @At("TAIL"))
    private static void hyinit$blameCrashes(CallbackInfo ci) {
        CrashBlame.install();
    }
}
