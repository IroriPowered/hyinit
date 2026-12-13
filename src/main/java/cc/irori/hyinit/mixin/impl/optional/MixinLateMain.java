package cc.irori.hyinit.mixin.impl.optional;

import cc.irori.hyinit.HyinitLogManager;
import cc.irori.hyinit.HyinitLogger;
import com.hypixel.hytale.LateMain;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.logger.backend.HytaleFileHandler;
import com.hypixel.hytale.logger.backend.HytaleLogManager;
import java.util.logging.LogRecord;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LateMain.class)
public class MixinLateMain {

    @Inject(
            method = "lateMain",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lcom/hypixel/hytale/logger/HytaleLogger;init()V",
                            shift = At.Shift.BEFORE))
    private static void hyinit$enableLoggerDelegate(String[] args, CallbackInfo ci) {
        HyinitLogManager.enableDelegate(new HytaleLogManager(), HytaleLogManager::resetFinally);
    }

    @Inject(
            method = "lateMain",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lcom/hypixel/hytale/logger/HytaleLogger;replaceStd()V",
                            shift = At.Shift.BEFORE))
    private static void hyinit$replayStartupLines(String[] args, CallbackInfo ci) {
        HytaleLogger logger = HytaleLogger.get("Hyinit");
        for (LogRecord line : HyinitLogger.drainStartupLines()) {
            if (logger.at(line.getLevel()).isEnabled()) {
                HytaleFileHandler.INSTANCE.log(line);
            }
        }
        HytaleLogManager manager = HytaleLogManager.instance;
        if (manager != null) {
            HyinitLogger.useHytaleLogging(manager.getLogger("Hyinit"));
        }
    }
}
