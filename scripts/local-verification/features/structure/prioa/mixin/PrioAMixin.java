package local.hyinit.structure.prioa.mixin;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import local.hyinit.features.structure.Probes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PluginIdentifier.class, remap = false)
public class PrioAMixin {
    @Overwrite
    public int hashCode() {
        return 1100;
    }

    @Inject(method = "getName", at = @At("HEAD"))
    private void structure$prioHeadA(CallbackInfoReturnable<String> cir) {
        Probes.PRIORITY_HEAD.add("A");
    }

    @ModifyReturnValue(method = "getName", at = @At("RETURN"))
    private String structure$prioA(String original) {
        return original + "|A";
    }
}
