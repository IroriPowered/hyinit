package local.hyinit.startup.crash;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.hypixel.hytale.server.core.HytaleServer", remap = false)
public class MixinCrashServer {
    @Inject(
            method = "<init>()V",
            at = @At(value = "INVOKE", target = "Lcom/hypixel/hytale/server/core/Constants;init()V"),
            require = 1)
    private void crash$failServer(CallbackInfo ci) {
        throw new IllegalStateException("server crash fixture");
    }
}
