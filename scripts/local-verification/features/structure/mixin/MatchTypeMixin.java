package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.util.StringUtil;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = StringUtil.MatchType.class, remap = false)
public enum MatchTypeMixin {
    STRUCTURE_PROBE;
}
