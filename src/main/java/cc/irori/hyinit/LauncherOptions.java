package cc.irori.hyinit;

import java.util.ArrayList;
import java.util.List;

final class LauncherOptions {

    static final String SERVER_JAR = "--server-jar";
    static final String SERVER_JAR_ALIAS = "--serverJar";
    static final String EARLY_PLUGINS = "--early-plugins";
    static final String REPORT = "--report";
    static final String WRITE_FINGERPRINTS = "--write-fingerprints";
    static final String FINGERPRINT_SERVER = "--fingerprint-server";
    static final String CHECK_MIXINS = "--check-mixins";
    static final String CHECK_MODS = "--check-mods";
    static final String STRICT = "--strict";

    private static final List<String> HYINIT_VALUES =
            List.of(SERVER_JAR, SERVER_JAR_ALIAS, EARLY_PLUGINS, REPORT, WRITE_FINGERPRINTS, FINGERPRINT_SERVER);
    private static final List<String> HYINIT_FLAGS = List.of(CHECK_MIXINS, CHECK_MODS, STRICT);

    private LauncherOptions() {}

    static boolean flag(String[] args, String name) {
        return List.of(args).contains(name);
    }

    static String value(String[] args, String name) {
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals(name) && i + 1 < args.length) {
                return args[i + 1];
            }
            if (args[i].startsWith(name + "=")) {
                return args[i].substring(name.length() + 1);
            }
        }
        return null;
    }

    static String serverJar(String[] args) {
        String value = value(args, SERVER_JAR);
        return value != null ? value : value(args, SERVER_JAR_ALIAS);
    }

    static List<String> list(String[] args, String name) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String value = null;
            if (args[i].equals(name) && i + 1 < args.length) {
                value = args[++i];
            } else if (args[i].startsWith(name + "=")) {
                value = args[i].substring(name.length() + 1);
            }
            if (value != null) {
                for (String part : value.split(",")) {
                    if (!part.isBlank()) values.add(part.trim());
                }
            }
        }
        return values;
    }

    static List<String> values(String[] args, String name) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals(name) && i + 1 < args.length) {
                values.add(args[++i]);
            } else if (args[i].startsWith(name + "=")) {
                values.add(args[i].substring(name.length() + 1));
            }
        }
        return values;
    }

    static List<String> hytaleArgs(String[] args) {
        List<String> hytale = new ArrayList<>(args.length);
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (HYINIT_VALUES.contains(arg)) {
                i++;
            } else if (!HYINIT_FLAGS.contains(arg)
                    && HYINIT_VALUES.stream().noneMatch(name -> arg.startsWith(name + "="))) {
                hytale.add(arg);
            }
        }
        return hytale;
    }

    static void validate(String[] args) {
        for (int i = 0; i < args.length; i++) {
            for (String name : HYINIT_VALUES) {
                boolean bare = args[i].equals(name)
                        && (i + 1 == args.length || args[i + 1].isEmpty() || args[i + 1].startsWith("--"));
                if (bare || args[i].equals(name + "=")) {
                    throw new ConfigCollector.StartupValidationException(name + " needs a value.");
                }
            }
        }
        boolean checking = flag(args, CHECK_MIXINS) || flag(args, CHECK_MODS);
        if (!checking && flag(args, STRICT)) {
            ignored(STRICT);
        }
        if (!checking && value(args, REPORT) != null) {
            ignored(REPORT);
        }
        if (value(args, FINGERPRINT_SERVER) != null && value(args, WRITE_FINGERPRINTS) == null) {
            throw onlyWith(FINGERPRINT_SERVER, WRITE_FINGERPRINTS);
        }
    }

    private static void ignored(String name) {
        HyinitLogger.warnProblem(
                name + " only works together with " + CHECK_MIXINS + " or " + CHECK_MODS + ", so it is ignored."
                        + ConfigCollector.NEXT_MINOR_STOPS,
                null,
                null);
    }

    private static ConfigCollector.StartupValidationException onlyWith(String name, String needed) {
        return new ConfigCollector.StartupValidationException(name + " only works together with " + needed + ".");
    }
}
