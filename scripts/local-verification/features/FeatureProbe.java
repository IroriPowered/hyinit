package local.hyinit.features;

import java.nio.file.Path;
import java.util.List;

public final class FeatureProbe {
    private static final List<String> GROUPS = List.of("core", "structure", "extras");

    public static void run() {
        Results results = new Results();
        results.expect("loader.lateMain", "cc.irori.hyinit.mixin.HyinitClassLoader",
                () -> FeatureProbe.class.getClassLoader().getClass().getName());
        for (String group : GROUPS) {
            try {
                Class.forName("local.hyinit.features." + group + ".Checks")
                        .getMethod("run", Results.class)
                        .invoke(null, results);
                results.record("group." + group, "PASS");
            } catch (Throwable failure) {
                results.record("group." + group, "FAIL " + failure);
            }
        }
        try {
            results.write(Path.of("features-result.txt"));
            System.out.println("HYINIT_FEATURES_DONE");
            System.out.flush();
        } catch (Throwable failure) {
            failure.printStackTrace();
        }
        Runtime.getRuntime().halt(0);
    }
}
