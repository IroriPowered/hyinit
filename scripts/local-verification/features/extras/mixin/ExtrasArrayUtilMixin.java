package local.hyinit.features.extras.mixin;

import com.hypixel.hytale.common.util.ArrayUtil;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import local.hyinit.features.extras.Hits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ArrayUtil.class, remap = false)
public class ExtrasArrayUtilMixin {
    @WrapOperation(
            method = "combine",
            at = @At(value = "INVOKE", target = "Ljava/util/Arrays;copyOf([Ljava/lang/Object;I)[Ljava/lang/Object;"))
    private static Object[] extras$wrapCall(Object[] original, int length, Operation<Object[]> operation) {
        Hits.wrapCall++;
        return operation.call(original, length);
    }

    @WrapOperation(
            method = "emptyArray",
            at = @At(value = "FIELD", target = "Lcom/hypixel/hytale/common/util/ArrayUtil;EMPTY_OBJECT_ARRAY:[Ljava/lang/Object;"))
    private static Object[] extras$wrapField(Operation<Object[]> operation) {
        Hits.wrapField++;
        return operation.call();
    }

    @ModifyReturnValue(method = "contains([Ljava/lang/Object;Ljava/lang/Object;)Z", at = @At("RETURN"))
    private static boolean extras$returnValue(boolean original, Object[] array, Object obj) {
        return "extras-always-present".equals(obj) || original;
    }
}
