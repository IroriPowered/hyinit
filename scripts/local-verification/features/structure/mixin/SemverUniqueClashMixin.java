package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.semver.Semver;
import local.hyinit.features.structure.SemverClashDuck;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = Semver.class, remap = false)
public abstract class SemverUniqueClashMixin implements SemverClashDuck {
    @Unique
    private long major = 4242L;

    @Unique
    private long getMajor() {
        return major + 1;
    }

    @Override
    public long structure$clashMajor() {
        return getMajor();
    }
}
