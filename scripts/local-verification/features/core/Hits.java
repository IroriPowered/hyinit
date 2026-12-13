package local.hyinit.features.core;

import java.util.ArrayList;
import java.util.List;

public final class Hits {
    public static volatile int headArg = Integer.MIN_VALUE;
    public static volatile int tail;
    public static volatile double returned = Double.NaN;
    public static volatile Object invokeUnit;
    public static volatile int fieldGet;
    public static volatile int newSb;
    public static volatile int constant;
    public static volatile int jump;
    public static volatile int localExp = -1;
    public static volatile int localUnit = -1;
    public static volatile float putValue = Float.NaN;
    public static volatile String coerceType;
    public static volatile int slice;
    public static volatile int ordinal;
    public static volatile int descTarget;
    public static volatile int descAt;
    public static volatile int requireExpectAllow;
    public static final List<String> shifted = new ArrayList<>();

    private Hits() {}
}
