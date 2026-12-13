package cc.irori.hyinit.mixin.impl;

import cc.irori.hyinit.HyinitLogManager;
import com.hypixel.hytale.logger.HytaleLogger;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(HytaleLogger.class)
public class MixinHytaleLogger {

    @WrapOperation(
            method = "<clinit>",
            at = @At(value = "INVOKE", target = "Ljava/lang/String;equals(Ljava/lang/Object;)Z"))
    private static boolean hyinit$allowHyinitLogManager(String str, Object other, Operation<Boolean> original) {
        return original.call(str, other) || str.equals(HyinitLogManager.class.getName());
    }
}
