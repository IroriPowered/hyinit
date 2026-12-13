package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.semver.Semver;
import com.hypixel.hytale.common.semver.SemverRange;
import com.hypixel.hytale.common.semver.SemverSatisfies;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = SemverRange.class, remap = false)
public interface SemverRangeInvoker {
    @Invoker("matchesPreReleaseRule")
    static boolean structure$matchesPreReleaseRule(Semver version, SemverSatisfies[] set) {
        throw new AssertionError();
    }
}
