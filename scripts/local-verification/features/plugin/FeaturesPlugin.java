package local.hyinit.featuresplugin;

import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.plugin.PluginClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import local.hyinit.featuresplugin.shared.ServerDuck;

public final class FeaturesPlugin extends JavaPlugin {
    public FeaturesPlugin(JavaPluginInit init) {
        super(init);
        String status;
        try {
            HytaleServer server = HytaleServer.get();
            Object manager = ((ServerDuck) (Object) server).featuresplugin$pluginManager();
            boolean nativeLoader = getClass().getClassLoader() instanceof PluginClassLoader;
            String duckLoader = ServerDuck.class.getClassLoader().getClass().getName();
            status = nativeLoader && manager == server.getPluginManager()
                            && duckLoader.equals("cc.irori.hyinit.mixin.HyinitClassLoader")
                    ? "PASS"
                    : "FAIL observed nativeLoader=" + nativeLoader + " sameManager=" + (manager == server.getPluginManager())
                            + " duckLoader=" + duckLoader;
        } catch (Throwable failure) {
            status = "FAIL " + failure;
        }
        try {
            Files.writeString(Path.of("features-plugin.txt"), "plugin.duck.cast\t" + status.replace('\n', ' ') + "\n");
            System.out.println("HYINIT_FEATURE plugin.duck.cast " + status);
            System.out.flush();
        } catch (Throwable failure) {
            failure.printStackTrace();
        }
        Runtime.getRuntime().halt(0);
    }
}
