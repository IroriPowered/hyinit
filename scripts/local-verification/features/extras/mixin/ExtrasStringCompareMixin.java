package local.hyinit.features.extras.mixin;

import com.hypixel.hytale.common.util.StringCompareUtil;
import com.llamalad7.mixinextras.expression.Definition;
import com.llamalad7.mixinextras.expression.Expression;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import local.hyinit.features.extras.Hits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = StringCompareUtil.class, remap = false)
public class ExtrasStringCompareMixin {
    @Definition(id = "charAt", method = "Ljava/lang/CharSequence;charAt(I)C")
    @Definition(id = "cs1", local = @com.llamalad7.mixinextras.sugar.Local(type = CharSequence.class, argsOnly = true, ordinal = 0))
    @Expression("cs1.charAt(?)")
    @ModifyExpressionValue(method = "indexOfDifference", at = @At("MIXINEXTRAS:EXPRESSION"))
    private static char extras$expressionCall(char original) {
        Hits.expressionCall++;
        return original == 'X' ? 'Y' : original;
    }

    @Expression("? == ?")
    @ModifyExpressionValue(method = "indexOfDifference", at = @At("MIXINEXTRAS:EXPRESSION"))
    private static boolean extras$expressionCompare(boolean original) {
        Hits.expressionCompare++;
        return original;
    }
}
