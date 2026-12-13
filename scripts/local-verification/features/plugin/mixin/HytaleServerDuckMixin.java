package local.hyinit.featuresplugin.mixin;

import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import local.hyinit.featuresplugin.shared.ServerDuck;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = HytaleServer.class, remap = false)
public abstract class HytaleServerDuckMixin implements ServerDuck {
    @Shadow
    @Final
    private PluginManager pluginManager;

    @Override
    public Object featuresplugin$pluginManager() {
        return pluginManager;
    }
}
