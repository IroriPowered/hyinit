package local.hyinit.features.extras.mixin;

import com.hypixel.hytale.common.util.MapUtil;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalLongRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import local.hyinit.features.extras.Hits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MapUtil.class, remap = false)
public class ExtrasMapUtilShareA {
    @Inject(method = "combineUnmodifiable(Ljava/util/Map;Ljava/util/Map;)Ljava/util/Map;", at = @At("HEAD"))
    private static void extras$shareWrite(
            java.util.Map<?, ?> one,
            java.util.Map<?, ?> two,
            CallbackInfoReturnable<java.util.Map<?, ?>> cir,
            @Share("same") LocalLongRef same,
            @Share(namespace = "hyinit-features", value = "across") LocalRef<String> across) {
        same.set(one.size() * 1000L + two.size());
        across.set("written-by-A");
    }

    @Inject(method = "combineUnmodifiable(Ljava/util/Map;Ljava/util/Map;)Ljava/util/Map;", at = @At("RETURN"))
    private static void extras$shareRead(
            java.util.Map<?, ?> one,
            java.util.Map<?, ?> two,
            CallbackInfoReturnable<java.util.Map<?, ?>> cir,
            @Share("same") LocalLongRef same) {
        Hits.shareSame = same.get();
    }
}
