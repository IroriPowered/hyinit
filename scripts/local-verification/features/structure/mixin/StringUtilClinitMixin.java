package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.util.StringUtil;
import java.util.ArrayList;
import java.util.List;
import local.hyinit.features.structure.Probes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = StringUtil.class, remap = false)
public class StringUtilClinitMixin {
    @Unique
    private static final List<String> STRUCTURE$INIT = new ArrayList<>(List.of("field-initializer"));

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void structure$clinit(CallbackInfo ci) {
        STRUCTURE$INIT.add("clinit-inject");
        Probes.clinit = List.copyOf(STRUCTURE$INIT);
    }
}
