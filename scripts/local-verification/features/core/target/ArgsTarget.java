package local.hyinit.features.core.target;

public final class ArgsTarget {
    public static String join(int a, String b) {
        return pair(a, b);
    }

    private static String pair(int a, String b) {
        return a + b;
    }
}
