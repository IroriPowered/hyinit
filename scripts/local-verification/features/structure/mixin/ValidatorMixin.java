package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.codec.validation.LateValidator;
import com.hypixel.hytale.codec.validation.Validator;
import local.hyinit.features.structure.Probes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Validator.class, remap = false)
public interface ValidatorMixin {
    @Inject(method = "late", at = @At("HEAD"))
    private void structure$late(CallbackInfoReturnable<LateValidator<?>> cir) {
        Probes.LATE_DEFAULT.incrementAndGet();
    }
}
