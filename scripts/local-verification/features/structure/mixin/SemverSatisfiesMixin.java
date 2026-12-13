package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.semver.SemverSatisfies;
import local.hyinit.features.structure.SatisfiesTagged;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = SemverSatisfies.class, remap = false)
public interface SemverSatisfiesMixin extends SatisfiesTagged {
    @Override
    default String structure$tag() {
        return "tagged:" + getClass().getSimpleName();
    }
}
