package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import local.hyinit.features.structure.Probes;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PluginIdentifier.class, remap = false)
public class PluginIdentifierDynamicMixin {
    @Dynamic("toString is a plain Hytale method used here to prove @Dynamic does not change injection")
    @Inject(method = "toString", at = @At("RETURN"), cancellable = true)
    private void structure$dynamic(CallbackInfoReturnable<String> cir) {
        Probes.DYNAMIC.incrementAndGet();
        cir.setReturnValue(cir.getReturnValue() + "|dynamic");
    }
}
