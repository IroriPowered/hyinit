package cc.irori.hyinit.mixin.impl.optional;

import cc.irori.hyinit.mixin.CrashBlame;
import com.hypixel.hytale.server.core.util.thread.TickingThread;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TickingThread.class)
public class MixinTickingThread {

    @Inject(
            method = "run",
            at = {
                @At(
                        value = "INVOKE",
                        target =
                                "Lcom/hypixel/hytale/logger/HytaleLogger$Api;log(Ljava/lang/String;Ljava/lang/Object;)V",
                        shift = At.Shift.AFTER),
                @At(
                        value = "INVOKE",
                        target =
                                "Lcom/hypixel/hytale/logger/HytaleLogger$Api;log(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                        shift = At.Shift.AFTER)
            })
    private void hyinit$blameCrash(CallbackInfo ci, @Local Throwable failure) {
        CrashBlame.blame(failure);
    }
}
