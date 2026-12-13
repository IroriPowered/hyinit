package cc.irori.hyinit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LaunchPlanTest {

    private static JsonObject manifest(String version) {
        return JsonParser.parseString("{\"Group\":\"Ex\",\"Name\":\"Lib\",\"Version\":\"" + version + "\"}")
                .getAsJsonObject();
    }

    @Test
    void aSplitPluginConditionSeesTheVersionThatHytaleLoads() {
        Path early = Path.of("/srv/earlyplugins/a-lib-early.jar");
        Path mods = Path.of("/srv/mods/z-lib.jar");
        Map<String, String> versions = LaunchPlan.versions(
                "0.6.0",
                Map.of(mods, manifest("2.1.0")),
                Map.of(mods, "Ex:Lib"),
                Map.of(early, manifest("1.0.0")),
                Map.of(early, "Ex:Lib"),
                Map.of("Hytale:Core", "0.8.1"),
                Set.of());
        assertEquals("2.1.0", versions.get("Ex:Lib"));
        assertEquals("0.8.1", versions.get("Hytale:Core"));
        assertEquals("0.6.0", versions.get(ConfigCollector.HYINIT_ID));

        Map<String, String> refused = LaunchPlan.versions(
                "0.6.0",
                Map.of(mods, manifest("2.1.0")),
                Map.of(mods, "Ex:Lib"),
                Map.of(early, manifest("1.0.0")),
                Map.of(early, "Ex:Lib"),
                Map.of(),
                Set.of(mods));
        assertEquals("1.0.0", refused.get("Ex:Lib"));
    }
}
