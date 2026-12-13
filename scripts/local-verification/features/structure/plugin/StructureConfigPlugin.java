package local.hyinit.structure.plugin;

import java.util.List;
import java.util.Set;
import local.hyinit.features.structure.Probes;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class StructureConfigPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
        Probes.PLUGIN_CALLS.add("onLoad:" + mixinPackage);
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        Probes.PLUGIN_CALLS.add("shouldApply:" + mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
        return !mixinClassName.endsWith(".SkippedMixin");
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        Probes.PLUGIN_CALLS.add("getMixins");
        return List.of("AddedMixin");
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        Probes.PLUGIN_CALLS.add("postApply:" + mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
    }
}
