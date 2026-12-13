package local.hyinit.structure.plugin.mixin;

import com.hypixel.hytale.common.semver.SemverRange;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = SemverRange.class, remap = false)
public class SkippedMixin {
    @Inject(method = "toString", at = @At("HEAD"), cancellable = true)
    private void structure$skipped(CallbackInfoReturnable<String> cir) {
        cir.setReturnValue("skipped");
    }
}
