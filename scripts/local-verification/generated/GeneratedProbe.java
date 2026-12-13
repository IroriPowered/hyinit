package local.hyinit.startup.generated;

import java.nio.file.Files;
import java.nio.file.Path;

public final class GeneratedProbe {
    public static void run() {
        String outcome;
        try {
            outcome = GeneratedTarget.join("vanilla", 1);
        } catch (Throwable failure) {
            failure.printStackTrace();
            outcome = String.valueOf(failure);
        }
        try {
            Files.writeString(Path.of("startup-result.txt"), outcome + "\n");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        System.out.println("HYINIT_GENERATED " + outcome);
        System.out.flush();
        Runtime.getRuntime().halt(0);
    }
}
