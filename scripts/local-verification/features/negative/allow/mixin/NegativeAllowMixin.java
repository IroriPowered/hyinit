package local.hyinit.negative.allow.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.hypixel.hytale.LateMain", remap = false)
public class NegativeAllowMixin {
    @Inject(
            method = "lateMain",
            at = @At(value = "INVOKE", target = "Lcom/hypixel/hytale/server/core/Options;getOptionSet()Ljoptsimple/OptionSet;"),
            allow = 1)
    private static void negative$allowOne(String[] args, CallbackInfo ci) {
        System.out.println("HYINIT_NEGATIVE_ALLOW_RAN");
        System.out.flush();
        Runtime.getRuntime().halt(0);
    }
}
