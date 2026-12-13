package local.hyinit.features.extras.mixin;

import com.hypixel.hytale.common.util.MapUtil;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import local.hyinit.features.extras.Hits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MapUtil.class, remap = false)
public class ExtrasMapUtilShareB {
    @Inject(method = "combineUnmodifiable(Ljava/util/Map;Ljava/util/Map;)Ljava/util/Map;", at = @At("RETURN"))
    private static void extras$shareAcross(
            java.util.Map<?, ?> one,
            java.util.Map<?, ?> two,
            CallbackInfoReturnable<java.util.Map<?, ?>> cir,
            @Share(namespace = "hyinit-features", value = "across") LocalRef<String> across) {
        Hits.shareAcross = across.get();
    }
}
