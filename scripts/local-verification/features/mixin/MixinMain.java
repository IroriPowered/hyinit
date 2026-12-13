package local.hyinit.features.mixin;

import local.hyinit.features.FeatureProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.hypixel.hytale.LateMain", remap = false)
public class MixinMain {
    @Inject(method = "lateMain", at = @At("HEAD"), require = 1)
    private static void features$run(String[] args, CallbackInfo ci) {
        FeatureProbe.run();
    }
}
