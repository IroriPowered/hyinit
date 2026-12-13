package local.hyinit.features.core;

import com.hypixel.hytale.common.util.FormatUtil;
import com.hypixel.hytale.math.util.MathUtil;
import java.util.Formatter;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import local.hyinit.features.Results;

public final class Checks {
    public static void run(Results results) {
        results.check("core.inject.head", () -> {
            MathUtil.abs(-5);
            return Hits.headArg == -5 ? true : "headArg=" + Hits.headArg;
        });
        results.check("core.inject.tail", () -> {
            int before = Hits.tail;
            FormatUtil.formatArray(new Formatter(), "%s", new Object[] {"a"});
            return Hits.tail == before + 1 ? true : "tail=" + Hits.tail;
        });
        results.check("core.inject.return", () -> {
            double value = MathUtil.round(1.23456, 2);
            return Hits.returned == 1.23 && value == 1.23 ? true : "returned=" + Hits.returned;
        });
        results.check("core.inject.invoke", () -> {
            FormatUtil.simpleTimeUnitFormat(1000L, TimeUnit.MILLISECONDS, 1);
            return Hits.invokeUnit == TimeUnit.MILLISECONDS ? true : "invokeUnit=" + Hits.invokeUnit;
        });
        results.check("core.inject.field", () -> {
            int before = Hits.fieldGet;
            FormatUtil.largestUnit(5L, TimeUnit.SECONDS);
            return Hits.fieldGet == before + 1 ? true : "fieldGet=" + (Hits.fieldGet - before);
        });
        results.check("core.inject.new", () -> {
            int before = Hits.newSb;
            FormatUtil.timeUnitToString(5L, TimeUnit.SECONDS, false);
            return Hits.newSb == before + 1 ? true : "newSb=" + (Hits.newSb - before);
        });
        results.check("core.inject.constant", () -> {
            int before = Hits.constant;
            FormatUtil.simpleFormat(2, 1.0, 0.5);
            return Hits.constant == before + 1 ? true : "constant=" + (Hits.constant - before);
        });
        results.check("core.inject.jump", () -> {
            int before = Hits.jump;
            MathUtil.clamp(5, 0, 10);
            return Hits.jump == before + 1 ? true : "jump=" + (Hits.jump - before);
        });
        results.check("core.inject.cancellable.cancel", () -> {
            Formatter formatter = new Formatter();
            FormatUtil.formatArgs(formatter, "core-cancel", "x");
            return formatter.toString().isEmpty() ? true : "formatted=" + formatter;
        });
        results.expect("core.inject.cancellable.setReturnValue", 4242, () -> MathUtil.getPercentageOf(-7, 10));
        results.check("core.inject.locals.captureFailhard", () -> {
            FormatUtil.bytesToString(2048L, false);
            return Hits.localUnit == 1024 && Hits.localExp == 1 ? true : "unit=" + Hits.localUnit + " exp=" + Hits.localExp;
        });
        results.expect("core.inject.at.shiftAfter", "a", () -> {
            synchronized (Hits.shifted) {
                Hits.shifted.clear();
            }
            Formatter formatter = new Formatter();
            FormatUtil.formatArray(formatter, "%s", new Object[] {"a"});
            synchronized (Hits.shifted) {
                return Hits.shifted.isEmpty() ? null : Hits.shifted.get(0);
            }
        });
        results.check("core.inject.at.ordinal", () -> {
            int before = Hits.ordinal;
            MathUtil.percentile(new long[] {1, 2, 3, 4}, 0.5);
            return Hits.ordinal == before + 1 ? true : "ordinal=" + (Hits.ordinal - before);
        });
        results.check("core.slice", () -> {
            int before = Hits.slice;
            MathUtil.percentile(new long[] {1, 2, 3, 4}, 0.5);
            return Hits.slice == before + 2 ? true : "slice=" + (Hits.slice - before);
        });
        results.check("core.desc.target", () -> {
            int before = Hits.descTarget;
            MathUtil.clamp(5.0, 0.0, 10.0);
            return Hits.descTarget > before ? true : "descTarget=" + (Hits.descTarget - before);
        });
        results.check("core.desc.at", () -> {
            int before = Hits.descAt;
            MathUtil.lerp(0.0, 10.0, 0.5);
            return Hits.descAt == before + 1 ? true : "descAt=" + (Hits.descAt - before);
        });
        results.check("core.injector.requireExpectAllow", () -> {
            int before = Hits.requireExpectAllow;
            MathUtil.closeToZero(0.0);
            return Hits.requireExpectAllow == before + 1 ? true : "hits=" + (Hits.requireExpectAllow - before);
        });
        results.check("core.redirect.invoke", () -> MathUtil.length(3.0, 4.0) == 777.0 ? true : "length=" + MathUtil.length(3.0, 4.0));
        results.check("core.redirect.fieldGet", () -> MathUtil.clipToZero(3.0) == 0.0 ? true : "clipToZero=" + MathUtil.clipToZero(3.0));
        results.check("core.redirect.fieldPut", () -> MathUtil.PITCH_EDGE_PADDING == 0.02f && Hits.putValue == 0.01f
                ? true : "padding=" + MathUtil.PITCH_EDGE_PADDING + " put=" + Hits.putValue);
        results.expect("core.redirect.new", "10sec", () -> FormatUtil.timeUnitToString(5L, TimeUnit.SECONDS, false));
        results.expect("core.redirect.arrayGet", "1zz", () -> FormatUtil.addNumberSuffix(1));
        results.check("core.coerce", () -> {
            Hits.coerceType = null;
            FormatUtil.timeUnitToString(5L, TimeUnit.SECONDS, false);
            return AtomicLong.class.getName().equals(Hits.coerceType) ? true : "coerceType=" + Hits.coerceType;
        });
        results.expect("core.modifyArg", 10.0f, () -> MathUtil.lerp(0.0f, 10.0f, 0.5f));
        results.expect("core.modifyArgs", "7z", () -> local.hyinit.features.core.target.ArgsTarget.join(1, "a"));
        results.expect("core.modifyVariable.ordinal", 101, () -> MathUtil.ceil(2.5));
        results.expect("core.modifyVariable.name", -5, () -> MathUtil.abs(-5));
        results.expect("core.modifyConstant", 100.0, () -> MathUtil.percent(1, 10));
    }
}
