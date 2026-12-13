package local.hyinit.structure.plugin.mixin;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PluginIdentifier.class, remap = false)
public class AddedMixin {
    @Inject(method = "identifyThirdPartyPlugin", at = @At("HEAD"), cancellable = true)
    private static void structure$added(Throwable t, CallbackInfoReturnable<PluginIdentifier> cir) {
        if (t != null && "structure-added".equals(t.getMessage())) {
            cir.setReturnValue(new PluginIdentifier("added", "plugin"));
        }
    }
}
