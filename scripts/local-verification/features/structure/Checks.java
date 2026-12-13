package local.hyinit.features.structure;

import com.hypixel.hytale.codec.validation.LateValidator;
import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.common.semver.Semver;
import com.hypixel.hytale.common.semver.SemverComparator;
import com.hypixel.hytale.common.semver.SemverRange;
import com.hypixel.hytale.common.semver.SemverSatisfies;
import com.hypixel.hytale.common.util.StringUtil;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import local.hyinit.features.Results;
import local.hyinit.features.structure.mixin.PluginIdentifierAccessor;
import local.hyinit.features.structure.mixin.SemverRangeInvoker;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

public final class Checks {
    public static void run(Results results) {
        results.expect("structure.overwrite", "overwritten:b1", () -> Semver.fromString("1.2.3+b1").getBuild());
        results.expect("structure.shadow.method", "1:2:true", () -> ((SemverDuck) (Object) Semver.fromString("1.2.3-pre")).structure$shadowed());
        results.expect("structure.shadow.field", "7:8:false", () -> ((SemverDuck) (Object) new Semver(7, 8, 9)).structure$shadowed());
        results.check("structure.shadow.final-mutable", () -> {
            Semver semver = new Semver(1, 2, 3);
            ((SemverDuck) (Object) semver).structure$setPatch(42);
            boolean finalStripped = !Modifier.isFinal(Semver.class.getDeclaredField("patch").getModifiers());
            return semver.getPatch() == 42 && finalStripped ? Boolean.TRUE : "patch=" + semver.getPatch() + " finalStripped=" + finalStripped;
        });
        results.check("structure.unique.field", () -> {
            Semver semver = Semver.fromString("1.0.0+x");
            semver.getBuild();
            semver.getBuild();
            int calls = ((SemverDuck) (Object) semver).structure$overwriteCalls();
            boolean renamed = Arrays.stream(Semver.class.getDeclaredFields())
                    .anyMatch(f -> f.getName().contains("structure$overwriteCalls") && f.isAnnotationPresent(MixinMerged.class));
            return calls == 2 && renamed ? Boolean.TRUE : "calls=" + calls + " fieldPresent=" + renamed;
        });
        results.check("structure.unique.clash", () -> {
            Semver semver = new Semver(5, 0, 0);
            long clash = ((SemverClashDuck) (Object) semver).structure$clashMajor();
            long fields = Arrays.stream(Semver.class.getDeclaredFields()).filter(f -> f.getName().contains("major")).count();
            return clash == 4243L && semver.getMajor() == 5 && fields == 2
                    ? Boolean.TRUE : "clash=" + clash + " getMajor=" + semver.getMajor() + " majorFields=" + fields;
        });
        results.expect("structure.accessor.getter", "grp", () -> ((PluginIdentifierAccessor) new PluginIdentifier("grp", "nm")).structure$getGroup());
        results.expect("structure.accessor.setter", "grp:changed", () -> {
            PluginIdentifier id = new PluginIdentifier("grp", "nm");
            ((PluginIdentifierAccessor) id).structure$setName("changed");
            return id.getGroup() + ":" + id.getName().split("\\|")[0];
        });
        results.expect("structure.accessor.static", "ThirdParty", PluginIdentifierAccessor::structure$thirdPartyLoaderName);
        results.expect("structure.invoker.instance", "inv", () -> ((PluginIdentifierAccessor) new PluginIdentifier("inv", "x")).structure$invokeGetGroup());
        results.check("structure.invoker.static", () -> {
            Semver pre = Semver.fromString("1.0.0-pre.1");
            SemverSatisfies[] set = {new SemverComparator(SemverComparator.ComparisonType.GTE, Semver.fromString("1.0.0-pre.0"))};
            boolean yes = SemverRangeInvoker.structure$matchesPreReleaseRule(pre, set);
            boolean no = SemverRangeInvoker.structure$matchesPreReleaseRule(pre, new SemverSatisfies[0]);
            return yes && !no ? Boolean.TRUE : "yes=" + yes + " no=" + no;
        });
        results.expect("structure.invoker.constructor", "ctor-group:PluginIdentifier", () -> {
            PluginIdentifier id = PluginIdentifierAccessor.structure$create("ctor-group", "n");
            return id.getGroup() + ":" + id.getClass().getSimpleName();
        });
        results.check("structure.interface.duck", () -> {
            Object semver = new Semver(1, 0, 0);
            return semver instanceof SemverDuck && List.of(Semver.class.getInterfaces()).contains(SemverDuck.class)
                    ? Boolean.TRUE : "interfaces=" + Arrays.toString(Semver.class.getInterfaces());
        });
        results.expect("structure.interface.implements-prefix", "range-and=false", () -> ((RangeDescriber) (Object) SemverRange.fromString(">=1.0.0")).describe());
        results.expect("structure.interface.default-method", "tagged:SemverComparator", () -> {
            SemverSatisfies satisfies = new SemverComparator(SemverComparator.ComparisonType.GTE, new Semver(1, 0, 0));
            return ((SatisfiesTagged) satisfies).structure$tag();
        });
        results.check("structure.interface.inject-default", () -> {
            RecordingValidator validator = new RecordingValidator();
            int before = Probes.LATE_DEFAULT.get();
            LateValidator<String> late = validator.late();
            return late != null && Probes.LATE_DEFAULT.get() == before + 1 ? Boolean.TRUE : "count=" + Probes.LATE_DEFAULT.get();
        });
        results.check("structure.target.anonymous", () -> {
            RecordingValidator validator = new RecordingValidator();
            LateValidator<String> late = validator.late();
            int before = Probes.LATE_ANONYMOUS.get();
            late.acceptLate("v", null, null);
            String name = late.getClass().getName();
            return Probes.LATE_ANONYMOUS.get() == before + 1 && validator.accepted.equals(List.of("v"))
                    && name.equals("com.hypixel.hytale.codec.validation.Validator$1")
                    ? Boolean.TRUE : "count=" + Probes.LATE_ANONYMOUS.get() + " class=" + name + " accepted=" + validator.accepted;
        });
        results.check("structure.target.nested", () -> SemverComparator.ComparisonType.hasAPrefix("structure-nested")
                && SemverComparator.ComparisonType.hasAPrefix(">=1") && !SemverComparator.ComparisonType.hasAPrefix("x")
                ? Boolean.TRUE : "nested injection not observed");
        results.expect("structure.target.enum", "[INDEX_DIFFERENCE, EQUALS, CASE_INSENSITIVE, STRUCTURE_PROBE]:3:STRUCTURE_PROBE", () -> {
            StringUtil.MatchType probe = StringUtil.MatchType.valueOf("STRUCTURE_PROBE");
            return Arrays.toString(StringUtil.MatchType.values()) + ":" + probe.ordinal() + ":"
                    + StringUtil.parseEnum(StringUtil.MatchType.values(), "STRUCTURE_PROBE");
        });
        results.check("structure.target.clinit", () -> {
            StringUtil.isNumericString("1");
            List<String> seen = Probes.clinit;
            return List.of("field-initializer", "clinit-inject").equals(seen) ? Boolean.TRUE : "clinit=" + seen;
        });
        results.check("structure.target.unique-static-field", () -> {
            Field field = Arrays.stream(StringUtil.class.getDeclaredFields())
                    .filter(f -> f.getName().contains("STRUCTURE$INIT")).findFirst().orElse(null);
            if (field == null) {
                return "no field " + Arrays.toString(StringUtil.class.getDeclaredFields());
            }
            field.setAccessible(true);
            Object value = field.get(null);
            return Modifier.isStatic(field.getModifiers()) && List.of("field-initializer", "clinit-inject").equals(value)
                    ? Boolean.TRUE : field.getName() + "=" + value;
        });
        results.expect("structure.inner.run", "inner-done", () -> StringUtil.stripQuotes("structure-inner"));
        String target = "com.hypixel.hytale.common.util.StringUtil$";
        results.check("structure.inner.static-nested", () -> innerEntry(0, target + "Helper$", "=nested"));
        results.check("structure.inner.anonymous", () -> innerEntry(1, target + "Anonymous$", "=anonymous"));
        results.check("structure.inner.lambda", () -> innerEntry(2, "com.hypixel.hytale.common.util.StringUtil$$Lambda", "=lambda:nested"));
        results.check("structure.inner.method-reference", () -> innerEntry(3, "com.hypixel.hytale.common.util.StringUtil$$Lambda", "=REF"));
        results.check("structure.pseudo.existing", () -> StringUtil.isGlobPattern("x*") && !StringUtil.isGlobPattern("structure-pseudo*")
                ? Boolean.TRUE : "pseudo injection not observed");
        results.check("structure.pseudo.missing", () -> {
            try {
                Class.forName("com.hypixel.hytale.structure.DoesNotExist");
                return "missing @Pseudo target loaded";
            } catch (ClassNotFoundException expected) {
                return true;
            }
        });
        results.check("structure.dynamic", () -> {
            int before = Probes.DYNAMIC.get();
            String text = new PluginIdentifier("d", "y").toString();
            return text.equals("d:y|dynamic") && Probes.DYNAMIC.get() == before + 1 ? Boolean.TRUE : text;
        });
        results.check("structure.plugin.should-apply-false", () -> {
            String text = SemverRange.fromString(">=1.0.0").toString();
            boolean asked = Probes.PLUGIN_CALLS.contains("shouldApply:SkippedMixin");
            boolean merged = Arrays.stream(SemverRange.class.getDeclaredMethods()).anyMatch(m -> m.getName().contains("structure$skipped"));
            return text.equals(">=1.0.0") && asked && !merged ? Boolean.TRUE
                    : "toString=" + text + " asked=" + asked + " merged=" + merged + " calls=" + Probes.PLUGIN_CALLS;
        });
        results.check("structure.plugin.get-mixins", () -> {
            PluginIdentifier id = PluginIdentifier.identifyThirdPartyPlugin(new RuntimeException("structure-added"));
            boolean listed = Probes.PLUGIN_CALLS.contains("getMixins") && Probes.PLUGIN_CALLS.contains("postApply:AddedMixin");
            return id != null && "added".equals(id.getGroup()) && listed ? Boolean.TRUE : "id=" + id + " calls=" + Probes.PLUGIN_CALLS;
        });
        results.check("structure.refmap.missing-file", () -> Probes.PLUGIN_CALLS.contains("postApply:AddedMixin")
                ? Boolean.TRUE : "config with missing refmap did not apply, calls=" + Probes.PLUGIN_CALLS);
        results.expect("structure.priority.return-value", "n|B|A", () -> new PluginIdentifier("g", "n").getName());
        results.expect("structure.priority.inject-order", "[B, A]", () -> {
            Probes.PRIORITY_HEAD.clear();
            new PluginIdentifier("g", "n").getName();
            return Probes.PRIORITY_HEAD.toString();
        });
        results.expect("structure.priority.overwrite", 1100, () -> new PluginIdentifier("g", "n").hashCode());
    }

    private static Object innerEntry(int index, String prefix, String suffix) {
        List<String> seen = Probes.inner;
        if (seen == null) {
            return "handler did not run";
        }
        String entry = seen.get(index);
        return entry.startsWith(prefix) && entry.endsWith(suffix) ? Boolean.TRUE : entry;
    }
}
