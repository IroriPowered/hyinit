package cc.irori.hyinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.irori.hyinit.mixin.HyinitClassLoader;
import cc.irori.hyinit.mixin.HyinitMixinService;
import cc.irori.hyinit.shared.SourceMetadata;
import cc.irori.hyinit.util.JsonUtil;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RequiredHyinitPatchesTest {

    private static final String CONFIG = "/_hyinit.mixins.json";
    private static final String OPTIONAL_CONFIG = "/_hyinit.optional.mixins.json";

    private static JsonObject config() {
        return config(CONFIG);
    }

    private static JsonObject config(String name) {
        try (InputStream in = RequiredHyinitPatchesTest.class.getResourceAsStream(name)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void anEarlyJarCannotShadowHyinitsOwnConfigs(@TempDir Path dir) throws IOException {
        Path early = TestJars.textJar(
                dir.resolve("shadow.jar"),
                Map.of(
                        CONFIG.substring(1), "{\"package\":\"example\",\"mixins\":[]}",
                        OPTIONAL_CONFIG.substring(1), "{\"package\":\"example\",\"mixins\":[]}"));
        HyinitClassLoader loader = new HyinitClassLoader();
        loader.addCodeSource(early, new SourceMetadata(true));
        HyinitMixinService.setGameClassLoader(loader);
        HyinitMixinService service = new HyinitMixinService();
        for (String name : List.of(CONFIG, OPTIONAL_CONFIG)) {
            try (InputStream in = service.getResourceAsStream(name.substring(1))) {
                assertEquals(
                        config(name), JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
    }

    @Test
    void hyinitsOwnConfigIsRequiredSoAMissedPatchStopsStartup() {
        JsonObject root = config();
        assertTrue(root.get("required").getAsBoolean());
        assertEquals(1, root.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
    }

    @Test
    void theSentryPatchAndTheOtherSmallPatchesKeepGoingWhenTheyMiss() {
        JsonObject optional = config(OPTIONAL_CONFIG);
        assertFalse(optional.get("required").getAsBoolean());
        assertEquals(
                0, optional.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
        assertEquals(
                List.of(
                        "MixinHytaleServer",
                        "MixinHytaleUncaughtExceptionHandler",
                        "MixinLateMain",
                        "MixinTickingThread"),
                JsonUtil.readStringOrStringArray(optional.get("mixins")));
    }

    @Test
    void everyListedPatchIsAClassOfTheDeclaredPackage() {
        for (String name : List.of(CONFIG, OPTIONAL_CONFIG)) {
            assertListedClassesExist(config(name));
        }
    }

    private static void assertListedClassesExist(JsonObject root) {
        String pkg = root.get("package").getAsString() + ".";
        List<String> mixins = JsonUtil.readStringOrStringArray(root.get("mixins"));
        List<String> missing = new ArrayList<>();
        for (String mixin : mixins) {
            try {
                Class.forName(pkg + mixin, false, RequiredHyinitPatchesTest.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                missing.add(pkg + mixin);
            }
        }
        assertEquals(List.of(), missing);
    }
}
