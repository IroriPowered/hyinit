package local.hyinit.features.extras;

import com.hypixel.hytale.common.util.ArrayUtil;
import com.hypixel.hytale.common.util.BitUtil;
import com.hypixel.hytale.common.util.ExceptionUtil;
import com.hypixel.hytale.common.util.ListUtil;
import com.hypixel.hytale.common.util.MapUtil;
import com.hypixel.hytale.common.util.NetworkUtil;
import com.hypixel.hytale.common.util.StringCompareUtil;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import local.hyinit.features.Results;

public final class Checks {
    public static void run(Results results) {
        results.check("extras.wrapOperation.call", () -> {
            int before = Hits.wrapCall;
            Object[] combined = ArrayUtil.combine(new Object[] {"a"}, new Object[] {"b"});
            return Hits.wrapCall == before + 1 && Arrays.equals(combined, new Object[] {"a", "b"})
                    ? true
                    : "calls=" + (Hits.wrapCall - before) + " result=" + Arrays.toString(combined);
        });
        results.check("extras.wrapOperation.field", () -> {
            int before = Hits.wrapField;
            Object[] empty = ArrayUtil.emptyArray();
            return Hits.wrapField == before + 1 && empty.length == 0 ? true : "gets=" + (Hits.wrapField - before);
        });
        results.check("extras.wrapOperation.new", () -> {
            int before = Hits.wrapNew;
            String text = ExceptionUtil.toStringWithStack(new IllegalStateException("x"));
            return Hits.wrapNew == before + 1 && text.contains("IllegalStateException")
                    ? true
                    : "news=" + (Hits.wrapNew - before);
        });
        results.check("extras.wrapOperation.instanceof", () -> {
            int before = Hits.wrapInstanceof;
            String text = NetworkUtil.toSocketString(InetSocketAddress.createUnresolved("example", 5));
            return Hits.wrapInstanceof == before + 1 && text.equals("example:5")
                    ? true
                    : "checks=" + (Hits.wrapInstanceof - before) + " text=" + text;
        });
        results.check("extras.wrapWithCondition", () -> {
            String skipped = ExceptionUtil.toStringWithStack(new IllegalStateException("extras-skip-trace"));
            String kept = ExceptionUtil.toStringWithStack(new IllegalStateException("kept"));
            return skipped.isEmpty() && kept.contains("kept") ? true : "skipped=" + skipped.length() + " kept=" + kept.length();
        });
        results.expect("extras.modifyReceiver", "outer<<inner<",
                () -> ExceptionUtil.combineMessages(new RuntimeException("outer", new RuntimeException("inner")), "<"));
        results.check("extras.modifyReturnValue", () -> ArrayUtil.contains(new Object[] {"a"}, "extras-always-present")
                && !ArrayUtil.contains(new Object[] {"a"}, "b"));
        results.check("extras.wrapMethod", () -> {
            int before = Hits.wrapMethod;
            boolean wrapped = ListUtil.emptyOrAllNull(List.of("extras-not-null"));
            boolean vanilla = ListUtil.emptyOrAllNull(new ArrayList<>(Arrays.asList(null, null)));
            return Hits.wrapMethod == before + 2 && wrapped && vanilla ? true : "calls=" + (Hits.wrapMethod - before);
        });
        results.expect("extras.modifyExpressionValue", -1, () ->
                ListUtil.binarySearch(List.of("a", "b", "extras-hide"), Function.identity(), "extras-hide", Comparator.naturalOrder()) < 0
                        ? -1 : 0);
        results.expect("extras.modifyExpressionValue.vanilla", 2, () ->
                ListUtil.binarySearch(List.of("a", "b", "c"), Function.identity(), "c", Comparator.naturalOrder()));
        results.expect("extras.local.ordinal", 2, () -> Hits.localOrdinal);
        results.expect("extras.local.argsOnly", 3, () -> Hits.localArgsOnly);
        results.expect("extras.local.type", "c", () -> Hits.localType);
        results.expect("extras.inject.local", 2, () -> Hits.injectLocal);
        results.expect("extras.inject.share", 2, () -> Hits.injectShare);
        results.expect("extras.local.name", "7:9:5", () -> {
            int found = ListUtil.binarySearch(List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j"),
                    Function.identity(), "h", Comparator.naturalOrder());
            return found + ":" + Hits.localName;
        });
        results.expect("extras.cancellable", (byte) 42, () -> BitUtil.getNibble(new byte[50], 99));
        results.expect("extras.localRef.write", (byte) 0x70, () -> BitUtil.getAndSetNibble(new byte[] {0}, 0, (byte) 1));
        results.check("extras.share.sameMixin", () -> {
            MapUtil.combineUnmodifiable(Map.of(1, 1, 2, 2), Map.of(3, 3));
            return Hits.shareSame == 2001L ? true : "shared=" + Hits.shareSame;
        });
        results.expect("extras.share.acrossMixins", "written-by-A", () -> Hits.shareAcross);
        results.check("extras.expression.call", () -> {
            int before = Hits.expressionCall;
            int difference = StringCompareUtil.indexOfDifference("aX", "aY");
            return Hits.expressionCall > before && difference == -1
                    ? true
                    : "calls=" + (Hits.expressionCall - before) + " difference=" + difference;
        });
        results.check("extras.expression.compare", () -> {
            int before = Hits.expressionCompare;
            StringCompareUtil.indexOfDifference("ab", "ab");
            return Hits.expressionCompare > before ? true : "compares=" + (Hits.expressionCompare - before);
        });
        results.check("extras.generated.localRefImpl", () -> {
            List<String> seen = List.copyOf(Hits.refClasses);
            boolean generated = !seen.isEmpty() && seen.stream().allMatch(entry ->
                    entry.startsWith("com.llamalad7.mixinextras.sugar.impl.ref.generated.") && !entry.endsWith("@bootstrap"));
            return generated ? true : "classes=" + seen;
        });
        System.out.println("HYINIT_FEATURE_INFO generated " + new java.util.TreeSet<>(Hits.refClasses));
    }
}
