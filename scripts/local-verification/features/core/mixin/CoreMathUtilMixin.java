package local.hyinit.features.core.mixin;

import com.hypixel.hytale.math.util.MathUtil;
import local.hyinit.features.core.Hits;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Desc;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MathUtil.class, remap = false)
public class CoreMathUtilMixin {
    @Inject(method = "abs(I)I", at = @At("HEAD"))
    private static void core$head(int i, CallbackInfoReturnable<Integer> cir) {
        Hits.headArg = i;
    }

    @Inject(method = "round(DI)D", at = @At("RETURN"))
    private static void core$return(double d, int p, CallbackInfoReturnable<Double> cir) {
        Hits.returned = cir.getReturnValue();
    }

    @Inject(method = "getPercentageOf(II)I", at = @At("HEAD"), cancellable = true)
    private static void core$setReturnValue(int index, int max, CallbackInfoReturnable<Integer> cir) {
        if (index == -7) {
            cir.setReturnValue(4242);
        }
    }

    @Inject(method = "clamp(III)I", at = @At(value = "JUMP", opcode = Opcodes.IF_ICMPLE))
    private static void core$jump(int v, int min, int max, CallbackInfoReturnable<Integer> cir) {
        Hits.jump++;
    }

    @Redirect(method = "length(DD)D", at = @At(value = "INVOKE", target = "Ljava/lang/Math;sqrt(D)D"))
    private static double core$redirectInvoke(double value) {
        return 777.0;
    }

    @Redirect(method = "clipToZero(D)D", at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC, target = "Lcom/hypixel/hytale/math/util/MathUtil;EPSILON_DOUBLE:D"))
    private static double core$redirectGet() {
        return 5.0;
    }

    @Redirect(method = "<clinit>", at = @At(value = "FIELD", opcode = Opcodes.PUTSTATIC, target = "Lcom/hypixel/hytale/math/util/MathUtil;PITCH_EDGE_PADDING:F"))
    private static void core$redirectPut(float value) {
        Hits.putValue = value;
        MathUtil.PITCH_EDGE_PADDING = value * 2;
    }

    @ModifyArg(method = "lerp(FFF)F", at = @At(value = "INVOKE", target = "Lcom/hypixel/hytale/math/util/MathUtil;lerpUnclamped(FFF)F"), index = 2)
    private static float core$modifyArg(float t) {
        return 1.0f;
    }

    @ModifyVariable(method = "ceil(D)I", at = @At("STORE"), ordinal = 0)
    private static int core$modifyVariableOrdinal(int i) {
        return 100;
    }

    @ModifyVariable(method = "abs(I)I", at = @At("STORE"), name = "mask")
    private static int core$modifyVariableName(int mask) {
        return 0;
    }

    @ModifyConstant(method = "percent(II)D", constant = @Constant(doubleValue = 100.0))
    private static double core$modifyConstant(double value) {
        return 1000.0;
    }

    @Inject(method = "percentile", at = @At(value = "INVOKE", target = "Lcom/hypixel/hytale/math/util/MathUtil;floor(D)I"),
            slice = @Slice(from = @At(value = "INVOKE", target = "Lcom/hypixel/hytale/math/util/MathUtil;floor(D)I", ordinal = 1)))
    private static void core$slice(long[] sortedData, double percentile, CallbackInfoReturnable<Double> cir) {
        Hits.slice++;
    }

    @Inject(method = "percentile", at = @At(value = "INVOKE", target = "Lcom/hypixel/hytale/math/util/MathUtil;floor(D)I", ordinal = 2))
    private static void core$ordinal(long[] sortedData, double percentile, CallbackInfoReturnable<Double> cir) {
        Hits.ordinal++;
    }

    @Inject(target = @Desc(value = "clamp", args = {double.class, double.class, double.class}, ret = double.class), at = @At("HEAD"))
    private static void core$descTarget(double v, double min, double max, CallbackInfoReturnable<Double> cir) {
        Hits.descTarget++;
    }

    @Inject(method = "lerp(DDD)D", at = @At(value = "INVOKE", desc = @Desc(owner = MathUtil.class, value = "clamp", args = {double.class, double.class, double.class}, ret = double.class)))
    private static void core$descAt(double a, double b, double t, CallbackInfoReturnable<Double> cir) {
        Hits.descAt++;
    }

    @Inject(method = "closeToZero(D)Z", at = @At("HEAD"), require = 1, expect = 1, allow = 1)
    private static void core$requireExpectAllow(double v, CallbackInfoReturnable<Boolean> cir) {
        Hits.requireExpectAllow++;
    }
}
