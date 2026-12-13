package local.hyinit.features.extras.mixin;

import com.hypixel.hytale.common.util.ListUtil;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.List;
import local.hyinit.features.extras.Hits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ListUtil.class, remap = false)
public class ExtrasListUtilMixin {
    @WrapMethod(method = "emptyOrAllNull")
    private static boolean extras$wrapMethod(List<?> list, Operation<Boolean> original) {
        Hits.wrapMethod++;
        return list.contains("extras-not-null") ? true : original.call(list);
    }

    @ModifyExpressionValue(
            method = "binarySearch",
            at = @At(value = "INVOKE", target = "Ljava/util/Comparator;compare(Ljava/lang/Object;Ljava/lang/Object;)I"))
    private static int extras$expressionValue(
            int compared,
            @Local(ordinal = 2) int mid,
            @Local(argsOnly = true) List<?> list,
            @Local java.util.function.Function<Object, Object> func,
            @Local(ordinal = 1) LocalRef<Object> midVal,
            @Share("seen") LocalIntRef seen) {
        Hits.localOrdinal = mid;
        Hits.localArgsOnly = list.size();
        Hits.localType = String.valueOf(func.apply(midVal.get()));
        seen.set(seen.get() + 1);
        Hits.refClasses.add(midVal.getClass().getName() + "@" + loaderName(midVal.getClass()));
        Hits.refClasses.add(seen.getClass().getName() + "@" + loaderName(seen.getClass()));
        return "extras-hide".equals(midVal.get()) ? -1 : compared;
    }

    @Inject(method = "binarySearch", at = @At("RETURN"))
    private static void extras$injectSugar(
            List<?> list,
            java.util.function.Function<?, ?> func,
            Object key,
            java.util.Comparator<?> comparator,
            CallbackInfoReturnable<Integer> cir,
            @Local(ordinal = 0) int low,
            @Local(name = "high") int high,
            @Share("seen") LocalIntRef seen) {
        Hits.injectLocal = low;
        Hits.localName = high + ":" + low;
        Hits.injectShare = seen.get();
    }

    private static String loaderName(Class<?> type) {
        ClassLoader loader = type.getClassLoader();
        return loader == null ? "bootstrap" : loader.getClass().getName();
    }
}
