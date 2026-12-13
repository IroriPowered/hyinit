package local.hyinit.startup.generated.mixin;

import local.hyinit.startup.generated.GeneratedTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(value = GeneratedTarget.class, remap = false)
public class MixinGeneratedTarget {
    @ModifyArgs(
            method = "join",
            at = @At(value = "INVOKE", target = "Llocal/hyinit/startup/generated/GeneratedTarget;pair(Ljava/lang/String;I)Ljava/lang/String;"),
            require = 1)
    private static void generated$args(Args args) {
        args.set(0, "modified-" + args.getClass().getName());
        args.set(1, (int) args.get(1) + 1);
    }
}
