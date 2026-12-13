package local.hyinit.negative.expect.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.hypixel.hytale.LateMain", remap = false)
public class NegativeExpectMixin {
    @Inject(
            method = "lateMain",
            at = @At(value = "INVOKE", target = "Lcom/hypixel/hytale/server/core/Options;parse([Ljava/lang/String;)Z"),
            require = 1,
            expect = 2)
    private static void negative$expectTwo(String[] args, CallbackInfo ci) {
        System.out.println("HYINIT_NEGATIVE_EXPECT_RAN");
        System.out.flush();
        Runtime.getRuntime().halt(0);
    }
}
