package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.semver.SemverRange;
import local.hyinit.features.structure.RangeDescriber;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Implements;
import org.spongepowered.asm.mixin.Interface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = SemverRange.class, remap = false)
@Implements(@Interface(iface = RangeDescriber.class, prefix = "describer$"))
public abstract class SemverRangeImplementsMixin {
    @Shadow
    @Final
    private boolean and;

    public String describer$describe() {
        return "range-and=" + and;
    }
}
