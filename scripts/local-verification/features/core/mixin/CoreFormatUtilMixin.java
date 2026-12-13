package local.hyinit.features.core.mixin;

import com.hypixel.hytale.common.util.FormatUtil;
import java.util.Formatter;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import local.hyinit.features.core.Hits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Mixin(value = FormatUtil.class, remap = false)
public class CoreFormatUtilMixin {
    @Inject(method = "formatArray", at = @At("TAIL"))
    private static void core$tail(Formatter formatter, String format, Object[] args, CallbackInfo ci) {
        Hits.tail++;
    }

    @Inject(method = "formatArray", at = @At(value = "INVOKE", target = "Ljava/util/Formatter;format(Ljava/lang/String;[Ljava/lang/Object;)Ljava/util/Formatter;", shift = At.Shift.AFTER))
    private static void core$shiftAfter(Formatter formatter, String format, Object[] args, CallbackInfo ci) {
        synchronized (Hits.shifted) {
            Hits.shifted.add(formatter.toString());
        }
    }

    @Inject(method = "formatArgs", at = @At("HEAD"), cancellable = true)
    private static void core$cancel(Formatter formatter, String format, Object[] args, CallbackInfo ci) {
        if ("core-cancel".equals(format)) {
            ci.cancel();
        }
    }

    @Inject(method = "simpleTimeUnitFormat(JLjava/util/concurrent/TimeUnit;I)Ljava/lang/String;",
            at = @At(value = "INVOKE", target = "Lcom/hypixel/hytale/common/util/FormatUtil;largestUnit(JLjava/util/concurrent/TimeUnit;)Ljava/util/concurrent/TimeUnit;"))
    private static void core$invoke(long value, TimeUnit timeUnit, int rounding, CallbackInfoReturnable<String> cir) {
        Hits.invokeUnit = timeUnit;
    }

    @Inject(method = "largestUnit", at = @At(value = "FIELD", opcode = 178, target = "Lcom/hypixel/hytale/common/util/FormatUtil;DAY_AS_NANOS:J"))
    private static void core$field(long value, TimeUnit unit, CallbackInfoReturnable<TimeUnit> cir) {
        Hits.fieldGet++;
    }

    @Inject(method = "timeUnitToString(JLjava/util/concurrent/TimeUnit;Z)Ljava/lang/String;", at = @At(value = "NEW", target = "java/lang/StringBuilder"))
    private static void core$new(long value, TimeUnit timeUnit, boolean paddingBetween, CallbackInfoReturnable<String> cir) {
        Hits.newSb++;
    }

    @Redirect(method = "timeUnitToString(JLjava/util/concurrent/TimeUnit;Z)Ljava/lang/String;", at = @At(value = "NEW", target = "java/util/concurrent/atomic/AtomicLong"))
    private static AtomicLong core$redirectNew(long value) {
        return new AtomicLong(value * 2);
    }

    @Inject(method = "simpleFormat(IDD)Ljava/lang/String;", at = @At(value = "CONSTANT", args = "doubleValue=10.0"))
    private static void core$constant(int rounding, double average, double range, CallbackInfoReturnable<String> cir) {
        Hits.constant++;
    }

    @Inject(method = "bytesToString(JZ)Ljava/lang/String;",
            at = @At(value = "INVOKE", target = "Ljava/lang/String;format(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;"),
            locals = LocalCapture.CAPTURE_FAILHARD)
    private static void core$locals(long bytes, boolean si, CallbackInfoReturnable<String> cir, int unit, int exp) {
        Hits.localUnit = unit;
        Hits.localExp = exp;
    }

    @Redirect(method = "addNumberSuffix", at = @At(value = "FIELD", target = "Lcom/hypixel/hytale/common/util/FormatUtil;NUMBER_SUFFIXES:[Ljava/lang/String;", args = "array=get"))
    private static String core$arrayGet(String[] array, int index) {
        return "zz";
    }

    @Redirect(method = "timeToStringPart", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/atomic/AtomicLong;get()J", ordinal = 0))
    private static long core$coerce(@Coerce Number time) {
        Hits.coerceType = time.getClass().getName();
        return time.longValue();
    }
}
