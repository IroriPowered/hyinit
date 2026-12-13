package local.hyinit.features.core.mixin;

import local.hyinit.features.core.target.ArgsTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(value = ArgsTarget.class, remap = false)
public class CoreModifyArgsMixin {
    @ModifyArgs(method = "join", at = @At(value = "INVOKE", target = "Llocal/hyinit/features/core/target/ArgsTarget;pair(ILjava/lang/String;)Ljava/lang/String;"))
    private static void core$modifyArgs(Args args) {
        args.set(0, 7);
        args.set(1, "z");
    }
}
