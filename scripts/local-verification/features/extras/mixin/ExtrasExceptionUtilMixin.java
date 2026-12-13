package local.hyinit.features.extras.mixin;

import com.hypixel.hytale.common.util.ExceptionUtil;
import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import java.io.PrintWriter;
import java.io.StringWriter;
import local.hyinit.features.extras.Hits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ExceptionUtil.class, remap = false)
public class ExtrasExceptionUtilMixin {
    @WrapOperation(method = "toStringWithStack", at = @At(value = "NEW", target = "java/io/PrintWriter"))
    private static PrintWriter extras$wrapNew(java.io.Writer out, Operation<PrintWriter> operation) {
        Hits.wrapNew++;
        return operation.call(out);
    }

    @WrapWithCondition(
            method = "toStringWithStack",
            at = @At(value = "INVOKE", target = "Ljava/lang/Throwable;printStackTrace(Ljava/io/PrintWriter;)V"))
    private static boolean extras$skipTrace(Throwable thrown, PrintWriter writer) {
        return !"extras-skip-trace".equals(thrown.getMessage());
    }

    @ModifyReceiver(
            method = "combineMessages",
            at = @At(value = "INVOKE", target = "Ljava/lang/StringBuilder;append(Ljava/lang/String;)Ljava/lang/StringBuilder;", ordinal = 1))
    private static StringBuilder extras$receiver(StringBuilder receiver, String joiner) {
        return receiver.append('<');
    }
}
