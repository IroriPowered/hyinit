package local.hyinit.features.extras;

import java.util.ArrayList;
import java.util.List;

public final class Hits {
    public static volatile int wrapCall;
    public static volatile int wrapField;
    public static volatile int wrapNew;
    public static volatile int wrapInstanceof;
    public static volatile int wrapMethod;
    public static volatile int localOrdinal = Integer.MIN_VALUE;
    public static volatile String localType;
    public static volatile int localArgsOnly = Integer.MIN_VALUE;
    public static volatile int injectLocal = Integer.MIN_VALUE;
    public static volatile String localName;
    public static volatile int injectShare = Integer.MIN_VALUE;
    public static volatile long shareSame = Long.MIN_VALUE;
    public static volatile String shareAcross;
    public static volatile int expressionCall;
    public static volatile int expressionCompare;
    public static final List<String> refClasses = new ArrayList<>();

    private Hits() {}
}
