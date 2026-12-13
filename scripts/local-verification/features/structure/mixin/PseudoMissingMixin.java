package local.hyinit.features.structure.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.hypixel.hytale.structure.DoesNotExist", remap = false)
public class PseudoMissingMixin {
    @Inject(method = "missing", at = @At("HEAD"))
    private void structure$missing(CallbackInfo ci) {}
}
