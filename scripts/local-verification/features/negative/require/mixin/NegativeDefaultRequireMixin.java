package local.hyinit.negative.require.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.hypixel.hytale.LateMain", remap = false)
public class NegativeDefaultRequireMixin {
    @Inject(method = "lateMain", at = @At(value = "INVOKE", target = "Ljava/lang/Object;hashCode()I"))
    private static void negative$neverMatches(String[] args, CallbackInfo ci) {}
}
