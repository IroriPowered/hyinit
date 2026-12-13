package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.semver.SemverComparator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = SemverComparator.ComparisonType.class, remap = false)
public class ComparisonTypeMixin {
    @Inject(method = "hasAPrefix", at = @At("HEAD"), cancellable = true)
    private static void structure$nested(String range, CallbackInfoReturnable<Boolean> cir) {
        if ("structure-nested".equals(range)) {
            cir.setReturnValue(true);
        }
    }
}
