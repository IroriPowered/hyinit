package local.hyinit.features.structure;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public final class Probes {
    public static final AtomicInteger LATE_DEFAULT = new AtomicInteger();
    public static final AtomicInteger LATE_ANONYMOUS = new AtomicInteger();
    public static final AtomicInteger DYNAMIC = new AtomicInteger();
    public static final List<String> PRIORITY_HEAD = new CopyOnWriteArrayList<>();
    public static final List<String> PLUGIN_CALLS = new CopyOnWriteArrayList<>();
    public static volatile List<String> clinit;
    public static volatile List<String> inner;

    private Probes() {}
}
