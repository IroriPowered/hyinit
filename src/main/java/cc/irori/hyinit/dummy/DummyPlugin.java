package cc.irori.hyinit.dummy;

import com.hypixel.hytale.Main;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import java.io.File;
import java.net.URISyntaxException;
import javax.annotation.Nonnull;

public class DummyPlugin extends JavaPlugin {

    private static final HytaleLogger LOGGER = HytaleLogger.get("Hyinit");

    public DummyPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void start() {
        File hytaleServer;
        try {
            hytaleServer = new File(Main.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        File pluginFile = getFile().toFile();

        if (System.getProperty("hyinit.version") != null) {
            LOGGER.atWarning().log("Hyinit is running, so the copy of Hyinit in mods does nothing and can be removed: "
                    + pluginFile.getName());
            return;
        }

        LOGGER.atSevere().log("========== HYINIT IS NOT A PLUGIN! ==========");
        LOGGER.atSevere().log("To use Hyinit, you must launch the server via");
        LOGGER.atSevere().log("the Hyinit JAR. In your launch argument, replace");
        LOGGER.atSevere().log(hytaleServer.getName() + " with " + pluginFile.getName() + ",");
        LOGGER.atSevere().log("or move " + pluginFile.getName() + " to an early-plugin directory.");
        LOGGER.atSevere().log("=============================================");
        LOGGER.atWarning().log("The next minor version of Hyinit stops the server when " + pluginFile.getName()
                + " is in mods without Hyinit running.");
    }
}
