package local.hyinit.structure.priob.mixin;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import local.hyinit.features.structure.Probes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PluginIdentifier.class, remap = false)
public class PrioBMixin {
    @Overwrite
    public int hashCode() {
        return 900;
    }

    @Inject(method = "getName", at = @At("HEAD"))
    private void structure$prioHeadB(CallbackInfoReturnable<String> cir) {
        Probes.PRIORITY_HEAD.add("B");
    }

    @ModifyReturnValue(method = "getName", at = @At("RETURN"))
    private String structure$prioB(String original) {
        return original + "|B";
    }
}
