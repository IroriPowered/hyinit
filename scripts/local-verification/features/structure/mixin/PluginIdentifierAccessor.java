package local.hyinit.features.structure.mixin;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = PluginIdentifier.class, remap = false)
public interface PluginIdentifierAccessor {
    @Accessor("group")
    String structure$getGroup();

    @Accessor("name")
    @Mutable
    void structure$setName(String name);

    @Accessor("THIRD_PARTY_LOADER_NAME")
    static String structure$thirdPartyLoaderName() {
        throw new AssertionError();
    }

    @Invoker("getGroup")
    String structure$invokeGetGroup();

    @Invoker("<init>")
    static PluginIdentifier structure$create(String group, String name) {
        throw new AssertionError();
    }
}
