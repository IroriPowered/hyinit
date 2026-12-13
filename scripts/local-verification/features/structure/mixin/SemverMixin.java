package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.semver.Semver;
import local.hyinit.features.structure.SemverDuck;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = Semver.class, remap = false)
public abstract class SemverMixin implements SemverDuck {
    @Shadow
    @Final
    private long major;

    @Shadow
    @Final
    private long minor;

    @Shadow
    @Final
    @Mutable
    private long patch;

    @Shadow
    @Final
    private String build;

    @Unique
    private int structure$overwriteCalls;

    @Shadow
    public abstract boolean hasPreRelease();

    @Overwrite
    public String getBuild() {
        structure$overwriteCalls++;
        return build == null ? null : "overwritten:" + build;
    }

    @Override
    public String structure$shadowed() {
        return major + ":" + minor + ":" + hasPreRelease();
    }

    @Override
    public void structure$setPatch(long value) {
        patch = value;
    }

    @Override
    public int structure$overwriteCalls() {
        return structure$overwriteCalls;
    }
}
