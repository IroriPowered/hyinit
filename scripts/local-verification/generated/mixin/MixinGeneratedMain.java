package local.hyinit.startup.generated.mixin;

import local.hyinit.startup.generated.GeneratedProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.hypixel.hytale.Main", remap = false)
public class MixinGeneratedMain {
    @Inject(method = "main", at = @At("HEAD"), require = 1)
    private static void generated$run(String[] args, CallbackInfo ci) {
        GeneratedProbe.run();
    }
}
