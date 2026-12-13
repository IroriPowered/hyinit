package local.hyinit.features.extras.mixin;

import com.hypixel.hytale.common.util.NetworkUtil;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.net.Inet6Address;
import local.hyinit.features.extras.Hits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;

@Mixin(value = NetworkUtil.class, remap = false)
public class ExtrasNetworkUtilMixin {
    @WrapOperation(method = "toSocketString", constant = @Constant(classValue = Inet6Address.class))
    private static boolean extras$wrapInstanceof(Object address, Operation<Boolean> operation) {
        Hits.wrapInstanceof++;
        return operation.call(address);
    }
}
