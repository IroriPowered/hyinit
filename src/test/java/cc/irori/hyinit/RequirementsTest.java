package cc.irori.hyinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RequirementsTest {

    private static JsonObject manifest(String name, String extra) {
        return JsonParser.parseString("{\"Group\":\"Ex\",\"Name\":\"" + name + "\",\"Version\":\"1.0.0\"" + extra + "}")
                .getAsJsonObject();
    }

    @Test
    void aPluginThatHytaleRefusesSkipsItsMixinsAndThoseOfPluginsThatRequireIt() {
        Path missing = Path.of("missing.jar");
        Path chained = Path.of("chained.jar");
        Path old = Path.of("old.jar");
        Path invalid = Path.of("invalid.jar");
        Path fine = Path.of("fine.jar");
        Map<Path, JsonObject> manifests = new LinkedHashMap<>();
        manifests.put(missing, manifest("Missing", ",\"Dependencies\":{\"Ex:Gone\":\"*\"}"));
        manifests.put(chained, manifest("Chained", ",\"Dependencies\":{\"Ex:Missing\":\">=1.0.0\"}"));
        manifests.put(old, manifest("Old", ",\"Dependencies\":{\"Hytale:Teleport\":\">=2.0.0\"}"));
        manifests.put(invalid, manifest("Invalid", ",\"ServerVersion\":\"0.5.1\""));
        manifests.put(
                fine,
                manifest(
                        "Fine",
                        ",\"ServerVersion\":\">=9.0.0\",\"Dependencies\":{\"Hytale:Teleport\":\"\"},"
                                + "\"OptionalDependencies\":{\"Ex:Gone\":\"*\"}"));
        Map<Path, String> ids = new LinkedHashMap<>();
        manifests.forEach((jar, manifest) -> ids.put(jar, ConfigCollector.pluginId(manifest)));

        Map<Path, String> refused =
                Requirements.refused(manifests, ids, manifests.keySet(), Map.of("Hytale:Teleport", "1.0.0"), false);

        assertEquals(Set.of(missing, chained, old, invalid), refused.keySet());
        assertTrue(refused.get(missing).contains("requires Ex:Gone *, which is not installed"), refused.toString());
        assertTrue(refused.get(old).contains("but Hytale:Teleport has 1.0.0"), refused.toString());
        assertTrue(
                refused.get(invalid).contains("ServerVersion \"0.5.1\" is not a valid version range"),
                refused.toString());
    }

    @Test
    void aManifestThatHytaleCannotDecodeSkipsItsMixins() {
        Path version = Path.of("version.jar");
        Path optional = Path.of("optional.jar");
        Path loadBefore = Path.of("loadbefore.jar");
        Path noGroup = Path.of("nogroup.jar");
        Map<Path, JsonObject> manifests = new LinkedHashMap<>();
        manifests.put(version, manifest("Version", ",\"Version\":\"one\""));
        manifests.put(optional, manifest("Optional", ",\"OptionalDependencies\":{\"Ex:Gone\":\"bad range\"}"));
        manifests.put(loadBefore, manifest("LoadBefore", ",\"LoadBefore\":{\"NoColon\":\"*\"}"));
        manifests.put(
                noGroup,
                JsonParser.parseString("{\"Name\":\"NoGroup\",\"Version\":\"1.0.0\"}")
                        .getAsJsonObject());
        Map<Path, String> ids = new LinkedHashMap<>();
        manifests.forEach((jar, manifest) -> ids.put(jar, ConfigCollector.pluginId(manifest)));

        Map<Path, String> withGroupCheck = Requirements.refused(manifests, ids, manifests.keySet(), Map.of(), true);
        Map<Path, String> withoutGroupCheck = Requirements.refused(manifests, ids, manifests.keySet(), Map.of(), false);

        assertEquals(Set.of(version, optional, loadBefore, noGroup), withGroupCheck.keySet());
        assertEquals(Set.of(version, optional, loadBefore), withoutGroupCheck.keySet());
        assertTrue(withGroupCheck.get(noGroup).contains("has no Group"), withGroupCheck.toString());
    }

    @Test
    void anEarlyOnlyJarForAnotherHytaleVersionWarnsOnce() {
        Map<Path, JsonObject> manifests = new LinkedHashMap<>();
        manifests.put(Path.of("old.jar"), manifest("Old", ",\"ServerVersion\":\">=0.7.0 <0.8.0\""));
        manifests.put(Path.of("fine.jar"), manifest("Fine", ",\"ServerVersion\":\">=0.8.0\""));
        manifests.put(Path.of("invalid.jar"), manifest("Invalid", ",\"ServerVersion\":\"0.5.1\""));
        manifests.put(Path.of("none.jar"), manifest("None", ""));

        assertEquals(
                List.of("old.jar targets Hytale >=0.7.0 <0.8.0, not 0.8.1. Its Mixins still apply. Check for an update"
                        + " of old.jar."),
                Requirements.earlyOnlyServerVersions(manifests, "0.8.1").stream()
                        .map(ConfigCollector.Problem::message)
                        .toList());
        assertEquals(List.of(), Requirements.earlyOnlyServerVersions(manifests, null));
    }
}
