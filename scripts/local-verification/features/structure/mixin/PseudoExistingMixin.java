package local.hyinit.features.structure.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.hypixel.hytale.common.util.StringUtil", remap = false)
public class PseudoExistingMixin {
    @Inject(method = "isGlobPattern", at = @At("HEAD"), cancellable = true)
    private static void structure$pseudo(String text, CallbackInfoReturnable<Boolean> cir) {
        if ("structure-pseudo*".equals(text)) {
            cir.setReturnValue(false);
        }
    }
}
