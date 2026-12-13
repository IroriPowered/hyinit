package local.hyinit.features;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;

public final class Results {
    private final Map<String, String> statuses = new TreeMap<>();

    public void check(String id, Callable<Object> check) {
        String status;
        try {
            Object value = check.call();
            status = Boolean.TRUE.equals(value) ? "PASS" : "FAIL observed " + value;
        } catch (Throwable failure) {
            status = "FAIL " + failure;
        }
        record(id, status);
    }

    public void expect(String id, Object expected, Callable<Object> actual) {
        check(id, () -> {
            Object value = actual.call();
            return expected.equals(value) ? Boolean.TRUE : "expected " + expected + " got " + value;
        });
    }

    public void record(String id, String status) {
        String line = status.replace('\n', ' ').replace('\r', ' ');
        statuses.put(id, line);
        System.out.println("HYINIT_FEATURE " + id + " " + line);
    }

    void write(Path path) throws Exception {
        StringBuilder text = new StringBuilder();
        statuses.forEach((id, status) -> text.append(id).append('\t').append(status).append('\n'));
        Files.writeString(path, text);
    }
}
