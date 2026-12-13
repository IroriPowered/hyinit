package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.validation.ValidationResults;
import local.hyinit.features.structure.Probes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.hypixel.hytale.codec.validation.Validator$1", remap = false)
public class ValidatorAnonymousMixin {
    @Inject(method = "acceptLate", at = @At("HEAD"))
    private void structure$acceptLate(Object value, ValidationResults results, ExtraInfo extraInfo, CallbackInfo ci) {
        Probes.LATE_ANONYMOUS.incrementAndGet();
    }
}
