package local.hyinit.features.extras.mixin;

import com.hypixel.hytale.common.util.BitUtil;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalByteRef;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BitUtil.class, remap = false)
public class ExtrasBitUtilMixin {
    @ModifyExpressionValue(method = "getNibble", at = @At(value = "CONSTANT", args = "intValue=15"))
    private static int extras$cancellable(
            int original, @Local(argsOnly = true) int idx, @Cancellable CallbackInfoReturnable<Byte> cir) {
        if (idx == 99) {
            cir.setReturnValue((byte) 42);
        }
        return original;
    }

    @ModifyExpressionValue(method = "getAndSetNibble", at = @At(value = "CONSTANT", args = "intValue=15", ordinal = 1))
    private static int extras$localRefWrite(int original, @Local(ordinal = 2) LocalByteRef oldVal) {
        oldVal.set((byte) 0x70);
        return original;
    }
}
