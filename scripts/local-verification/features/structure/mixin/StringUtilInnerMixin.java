package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.util.StringUtil;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import local.hyinit.features.structure.Probes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = StringUtil.class, remap = false)
public class StringUtilInnerMixin {
    @Inject(method = "stripQuotes", at = @At("HEAD"), cancellable = true)
    private static void structure$inner(String s, CallbackInfoReturnable<String> cir) {
        if (!"structure-inner".equals(s)) {
            return;
        }
        Helper helper = new Helper("nested");
        Supplier<String> anonymous = new Supplier<>() {
            @Override
            public String get() {
                return "anonymous";
            }
        };
        Supplier<String> lambda = () -> "lambda:" + helper.value;
        Function<String, String> reference = String::toUpperCase;
        Probes.inner = List.of(
                helper.getClass().getName() + "=" + helper.value,
                anonymous.getClass().getName() + "=" + anonymous.get(),
                lambda.getClass().getName() + "=" + lambda.get(),
                reference.getClass().getName() + "=" + reference.apply("ref"));
        cir.setReturnValue("inner-done");
    }

    static final class Helper {
        final String value;

        Helper(String value) {
            this.value = value;
        }
    }
}
