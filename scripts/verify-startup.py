import argparse
import json
import os
import re
import shutil
import subprocess
from pathlib import Path
import sys
from urllib.request import url2pathname
import zipfile

from verify_common import ENV, EXE, runner


def main():
    parser = argparse.ArgumentParser(description="Check fail-fast plugin validation, class conflicts and server startup through the real Hyinit launcher.")
    parser.add_argument("--hyinit-jar", required=True, type=Path)
    parser.add_argument("--server-jar", required=True, type=Path)
    parser.add_argument("--java-home", required=True, type=Path)
    parser.add_argument("--output-dir", required=True, type=Path)
    parser.add_argument("--timeout", type=int, default=120)
    parser.add_argument("--only", metavar="CASE",
                        help="run only the case with this check name (a named substring match errors out)")
    parser.add_argument("--allow-skip", metavar="CASE", action="append", default=[],
                        help="permit this case to be skipped; a skipped case fails the run unless allowed by name")
    args = parser.parse_args()
    only_case = args.only
    allowed_skips = set(args.allow_skip)
    hyinit, server = args.hyinit_jar.resolve(), args.server_jar.resolve()
    java_home, output = args.java_home.resolve(), args.output_dir.resolve()
    for path in (hyinit, server, java_home / ("bin/java" + EXE), java_home / ("bin/javac" + EXE)):
        if not path.is_file():
            parser.error("Required file not found: " + str(path))
    output.mkdir(parents=True, exist_ok=False)
    result = {"status": "running", "phases": {}}

    run = runner(args.timeout)

    def compile_java(name, groups):
        classes = output / ("classes-" + name)
        sources = sorted({source for group in groups.values() for source in group})
        code, text = run([java_home / "bin/javac", "-J-Xmx256m", "--release", "25", "-proc:none",
                          "-cp", os.pathsep.join(map(str, (hyinit, server))), "-d", classes, *sources],
                         output, output / ("compile-" + name + ".log"))
        if code:
            raise RuntimeError("Compilation failed: " + text[-8000:])
        compiled = {}
        for group, group_sources in groups.items():
            target = output / ("classes-" + group)
            for source in group_sources:
                package = re.search(r"^\s*package\s+([\w.]+)\s*;", source.read_text(), re.MULTILINE)
                directory = Path(*package.group(1).split(".")) if package else Path()
                for file in [*(classes / directory).glob(source.stem + ".class"),
                             *(classes / directory).glob(source.stem + "$*.class")]:
                    (target / directory).mkdir(parents=True, exist_ok=True)
                    shutil.copyfile(file, target / directory / file.name)
            compiled[group] = target
        return compiled

    def write_source(name, text):
        path = output / "sources" / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
        return path

    def jar(path, classes, manifest, extra=None):
        with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as out:
            if classes:
                for file in sorted(classes.rglob("*.class")):
                    out.write(file, file.relative_to(classes).as_posix())
            if manifest is not None:
                out.writestr("manifest.json", json.dumps(manifest))
            for name, data in (extra or {}).items():
                out.writestr(name, data)

    def wanted(name):
        return only_case is None or name == only_case

    def not_run(name):
        result["phases"][name] = {"status": "not-run", "detail": "skipped by --only " + only_case}

    def launch(name, plugins, properties=(), *, links=(), repeat_directory=False, disabled_plugins=(), arguments=(),
               files=(), feeds=()):
        if not wanted(name) and not any(map(wanted, feeds)):
            return (0, "", "started", [])
        runtime = output / name
        plugin_dir = runtime / "earlyplugins"
        plugin_dir.mkdir(parents=True)
        for source, target in files:
            (runtime / target).parent.mkdir(parents=True, exist_ok=True)
            (runtime / target).write_bytes(source.read_bytes())
        for source, target in plugins:
            (plugin_dir / target).write_bytes(source.read_bytes())
        for source, target in links:
            (plugin_dir / target).symlink_to(plugin_dir / source)
        extra_args = []
        if repeat_directory:
            (runtime / "earlyplugins-link").symlink_to(plugin_dir, target_is_directory=True)
            extra_args = ["--early-plugins", "earlyplugins,./earlyplugins,earlyplugins-link"]
        if disabled_plugins:
            (runtime / "config.json").write_text(json.dumps({"Version": 3, "Mods": {
                plugin_id: {"Enabled": False} for plugin_id in disabled_plugins}}))
        code, text = run([java_home / "bin/java", "-Xmx512m", *properties, "-jar", hyinit, "--server-jar", server,
                          "--accept-early-plugins", "--disable-sentry", *extra_args, *arguments], runtime, runtime / "runtime.log")
        marker = runtime / "startup-result.txt"
        configs = runtime / "startup-configs.txt"
        return (code, text, marker.read_text().strip() if marker.is_file() else None,
                configs.read_text().splitlines() if configs.is_file() else [])

    def check(name, condition, detail):
        if not wanted(name):
            not_run(name)
            return True
        result["phases"][name] = {"status": "passed" if condition else "failed", "detail": detail}
        print(name + ": " + ("passed" if condition else "failed - " + detail), flush=True)
        return condition

    unallowed_skips = []

    def skip(name, detail):
        if not wanted(name):
            not_run(name)
        elif name in allowed_skips:
            result["phases"][name] = {"status": "skipped", "detail": detail}
            print(name + ": skipped - " + detail, flush=True)
        else:
            unallowed_skips.append(name)
            result["phases"][name] = {"status": "failed",
                                      "detail": "skipped without --allow-skip " + name + ": " + detail}
            print(name + ": failed - skipped without --allow-skip " + name + ": " + detail, flush=True)

    def check_started(name, observed, *, configs=("local.hyinit.startup.mixin",), warnings=()):
        code, text, marker, loaded = observed
        warning_text = "\n".join(line for line in text.splitlines() if "Hyinit/WARN" in line)
        missing = [value for value in warnings if value not in warning_text]
        return check(name, code == 0 and marker == "started" and "HYINIT_STARTUP_REACHED_MAIN" in text
                     and sorted(loaded) == sorted(configs) and not missing,
                     "exit=%s marker=%s configs=%s missing warning identities=%s" % (code, marker, loaded, missing))

    def lines_with(text, level, *identities):
        return [line for line in text.splitlines() if level in line and all(value in line for value in identities)]

    def check_rejected(name, observed, identities):
        code, text, marker, loaded = observed
        errors = "\n".join(line for line in text.splitlines() if "Hyinit/ERROR" in line or "Exception" in line)
        missing = [value for value in identities if value not in errors]
        return check(name, code != 0 and marker is None and "HYINIT_STARTUP_REACHED_MAIN" not in text and not missing,
                     "exit=%s marker=%s configs=%s missing error identities=%s" % (code, marker, loaded, missing))

    try:
        verification = Path(__file__).resolve().parent / "local-verification"
        startup_sources = sorted((verification / "startup").glob("*.java"))
        overwrite_sources = {"overwrite-" + side: [write_source(
            "overwrite-" + side + "/MixinClasspath.java",
            "package local.hyinit.overwrite." + side + "; @org.spongepowered.asm.mixin.Mixin(targets = \"com.hypixel.hytale.Main\", remap = false) "
            "public class MixinClasspath { @org.spongepowered.asm.mixin.Overwrite "
            "private static java.net.URL[] getClasspathUrls() { return new java.net.URL[0]; } }")] for side in ("a", "b")}
        classes = compile_java("all", {
            "probe": startup_sources,
            "conditions": startup_sources + sorted((verification / "conditions").glob("*.java")),
            "if-plugin": [write_source("ifplugin/MixinIfLib.java",
                "package local.hyinit.startup.ifplugin; @cc.irori.hyinit.api.IfPlugin(\"LocalVerification:Lib\")"
                " @org.spongepowered.asm.mixin.Mixin(targets = \"local.hyinit.startup.absent.Missing\", remap = false)"
                " public class MixinIfLib {}")],
            "crash": sorted((verification / "crash").glob("*.java")),
            "generated": sorted((verification / "generated").rglob("*.java")),
            "second": [write_source("second/MixinSecond.java",
                "package local.hyinit.startup.second;"
                " @org.spongepowered.asm.mixin.Mixin(targets = \"local.hyinit.startup.second.Missing\", remap = false)"
                " public class MixinSecond {}")],
            "lib-a": [write_source("a/local/hyinit/conflict/Dup.java",
                'package local.hyinit.conflict; public class Dup { public static String v() { return "a"; } }')],
            **overwrite_sources,
            "transformer": [write_source("transformer/Passthrough.java",
                "package local.hyinit.transformer; public class Passthrough implements"
                " com.hypixel.hytale.plugin.early.ClassTransformer {"
                " public Passthrough() throws Exception { String main = \"com/hypixel/hytale/Main.class\";"
                " System.setProperty(\"java.util.concurrent.ForkJoinPool.common.parallelism\", \"7\");"
                " Runtime.getRuntime().addShutdownHook(new Thread(() -> { Thread.UncaughtExceptionHandler handler ="
                " java.util.concurrent.ForkJoinPool.commonPool().getUncaughtExceptionHandler();"
                " System.out.println(\"HYINIT_COMMON_POOL parallelism=\" + java.util.concurrent.ForkJoinPool.getCommonPoolParallelism()"
                " + \" handler=\" + (handler == null ? \"none\" : handler.getClass().getClassLoader())); }));"
                " System.out.println(\"HYINIT_SYSTEM_LOADER server=\""
                " + (ClassLoader.getSystemResource(main) != null)"
                " + \" resources=\" + java.util.Collections.list(getClass().getClassLoader().getResources(main)).size()); }"
                " public byte[] transform(String name, String path, byte[] bytes) { return null; } }")],
            "mover": [write_source("mover/Mover.java",
                "package local.hyinit.mover; public class Mover implements"
                " com.hypixel.hytale.plugin.early.ClassTransformer {"
                " public byte[] transform(String name, String path, byte[] bytes) {"
                " if (!path.startsWith(\"com/hypixel/hytale/logger/\")) { return null; }"
                " org.objectweb.asm.ClassReader reader = new org.objectweb.asm.ClassReader(bytes);"
                " org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(0);"
                " reader.accept(new org.objectweb.asm.commons.ClassRemapper(writer, new org.objectweb.asm.commons.SimpleRemapper("
                " \"com/hypixel/hytale/logger/backend/HytaleUncaughtExceptionHandler.setup()V\", \"movedSetup\")), 0);"
                " return writer.toByteArray(); } }")],
            "copied": [write_source("copied/CopiedPlugin.java",
                "package local.hyinit.copied; public class CopiedPlugin extends"
                " com.hypixel.hytale.server.core.plugin.JavaPlugin {"
                " public CopiedPlugin(com.hypixel.hytale.server.core.plugin.JavaPluginInit init) { super(init); } }")]})
        classes |= compile_java("conflict", {"lib-b": [write_source("b/local/hyinit/conflict/Dup.java",
            'package local.hyinit.conflict; public class Dup { public static String v() { return "b"; } public static int extra() { return 1; } }')]})
        probe = classes["probe"]
        config_name = "startup.mixins.json"
        mixin_package = "local.hyinit.startup.mixin"
        mixin_config = {"required": True, "minVersion": "0.8", "compatibilityLevel": "JAVA_21",
                        "package": mixin_package, "plugin": "local.hyinit.startup.StartupConfig", "mixins": ["MixinMain"],
                        "injectors": {"defaultRequire": 1}}
        mixins = {config_name: json.dumps(mixin_config)}
        startup_manifest = {"Group": "LocalVerification", "Name": "Startup", "Version": "1.2.0", "Mixins": [config_name]}

        old, new = output / "startup-1.2.0.jar", output / "startup-1.10.0.jar"
        jar(old, probe, startup_manifest, mixins)
        jar(new, probe, {**startup_manifest, "Version": "1.10.0"}, mixins)
        failed = False

        failed |= not check_rejected("duplicate-versions", launch("duplicate-versions", [
            (old, "startup-old.jar"), (new, "startup-new.jar")]),
            ("LocalVerification:Startup", "startup-old.jar", "startup-new.jar"))
        failed |= not check_started("duplicate-identical", launch("duplicate-identical", [
            (old, "startup-copy-a.jar"), (old, "startup-copy-b.jar")],
            links=[("startup-copy-a.jar", "startup-link.jar")], repeat_directory=True),
            warnings=("startup-copy-a.jar", "startup-copy-b.jar"))

        identical = output / "startup-identical.jar"
        jar(identical, probe, {**startup_manifest, "Name": "StartupIdentical"}, mixins)
        failed |= not check_started("config-shared", launch("config-shared", [
            (old, "startup.jar"), (identical, "startup-identical.jar")]),
            warnings=("Mixin config " + config_name + " in startup.jar is identical to the one in startup-identical.jar."
                      " It is applied once. The next minor version of Hyinit stops startup on this.",))

        conflicting_config = output / "startup-config-conflict.jar"
        jar(conflicting_config, probe, {**startup_manifest, "Name": "StartupConfigConflict"},
            {config_name: json.dumps({**mixin_config, "priority": 1100})})
        failed |= not check_rejected("config-overlap", launch("config-overlap", [
            (old, "config-a.jar"), (conflicting_config, "config-b.jar")]),
            (config_name, "config-a.jar", "config-b.jar"))

        ghost = output / "a-ghost.jar"
        jar(ghost, None, {"Group": "LocalVerification", "Name": "Ghost", "Version": "1.0.0", "Mixins": [config_name]})
        failed |= not check_started("config-listed-not-bundled", launch("config-listed-not-bundled", [
            (old, "startup.jar"), (ghost, "a-ghost.jar")]),
            warnings=("Mixin config " + config_name + " is listed by a-ghost.jar but is not in that JAR. Using the copy in"
                      " startup.jar. The next minor version of Hyinit stops startup on this.",))
        failed |= not check_rejected("config-listed-nowhere", launch("config-listed-nowhere", [(ghost, "a-ghost.jar")]),
                                     ("a-ghost.jar lists Mixin config " + config_name + ", which is not in that JAR",))

        broken = output / "startup-broken.jar"
        broken_package = "local.hyinit.startup.broken"
        jar(broken, None, {**startup_manifest, "Name": "Broken", "Mixins": ["broken.mixins.json"]},
            {"broken.mixins.json": json.dumps({"required": True, "package": broken_package, "mixins": ["MixinGone"]})})
        code, text, marker, _ = launch("config-missing-mixin", [(old, "startup.jar"), (broken, "broken.jar")])
        errors = "\n".join(line for line in text.splitlines() if "Hyinit/ERROR" in line)
        missing = [value for value in ("broken.mixins.json", "broken.jar", broken_package + ".MixinGone", "Update or remove")
                   if value not in errors]
        failed |= not check("config-missing-mixin", code == 1 and marker is None and not missing
                            and "Exception" not in text and "HYINIT_STARTUP_REACHED_MAIN" not in text,
                            "exit=%s marker=%s missing error identities=%s stack trace=%s"
                            % (code, marker, missing, "Exception" in text))

        unreadable_package = "local.hyinit.startup.unreadable"
        for name, extra, identities, expect_trace in (
                ("config-unparsable", {"unreadable.mixins.json": "{ not json"},
                 ("unreadable.mixins.json", "unreadable.jar", "Update or remove unreadable.jar"), True),
                ("mixin-class-unreadable",
                 {"unreadable.mixins.json": json.dumps({"required": True, "package": unreadable_package,
                                                        "mixins": ["MixinTruncated"]}),
                  unreadable_package.replace(".", "/") + "/MixinTruncated.class": b"\xca\xfe\xba\xbe\x00\x00"},
                 (unreadable_package + ".MixinTruncated", "unreadable.jar", "Update or remove unreadable.jar"), False)):
            unreadable = output / ("startup-" + name + ".jar")
            jar(unreadable, None, {**startup_manifest, "Name": "Unreadable", "Mixins": ["unreadable.mixins.json"]},
                extra)
            code, text, marker, _ = launch(name, [(old, "startup.jar"), (unreadable, "unreadable.jar")])
            errors = [line for line in text.splitlines() if "Hyinit/ERROR" in line]
            missing = [value for value in identities if not any(value in line for line in errors)]
            after = text.split(errors[0], 1)[-1] if errors else text
            traced = any(line.startswith("\tat ") or line.startswith("Exception in thread") for line in after.splitlines())
            failed |= not check(name, code == 1 and marker is None and len(errors) == 1 and not missing
                                and traced == expect_trace and "HYINIT_STARTUP_REACHED_MAIN" not in text,
                                "exit=%s marker=%s errors=%s missing error identities=%s stack trace=%s"
                                % (code, marker, errors, missing, traced))

        absent_package = "local.hyinit.startup.absent"
        absent_config = {"absent.mixins.json": json.dumps({"required": True, "minVersion": "0.8",
                         "compatibilityLevel": "JAVA_21", "package": absent_package, "mixins": ["MixinAbsent"]})}
        absent_manifest = {**startup_manifest, "Name": "Absent", "Mixins": ["absent.mixins.json"]}
        absent, absent_legacy = output / "startup-absent.jar", output / "startup-absent-legacy.jar"
        jar(absent, probe, absent_manifest, absent_config)
        jar(absent_legacy, probe, {**absent_manifest, "HyinitMixinCompatibility": "0.17.0"}, absent_config)
        absent_plugins = [(old, "startup.jar"), (absent, "absent.jar")]
        code, text, marker, _ = launch("target-missing", absent_plugins)
        last = (text.rstrip().splitlines() or [""])[-1]
        missing = [value for value in ("Hyinit/ERROR", absent_package + ".Missing", "absent.mixins.json",
                                       "Update or remove absent.jar") if value not in last]
        failed |= not check("target-missing", code == 1 and marker is None and not missing,
                            "exit=%s marker=%s missing in last line=%s" % (code, marker, missing))
        code, text, marker, _ = launch("target-missing-legacy", [(old, "startup.jar"), (absent_legacy, "absent.jar")])
        warned = absent_package + ".Missing" in text
        failed |= not check("target-missing-legacy", code == 0 and marker == "started" and warned,
                            "exit=%s marker=%s target named in output=%s" % (code, marker, warned))
        second = output / "startup-second.jar"
        jar(second, classes["second"], {**startup_manifest, "Name": "Second", "Mixins": ["second.mixins.json"]},
            {"second.mixins.json": json.dumps({"required": True, "minVersion": "0.8", "compatibilityLevel": "JAVA_21",
                                               "package": "local.hyinit.startup.second", "mixins": ["MixinSecond"]})})
        broken_report = output / "target-missing-report.json"
        code, text, marker, _ = launch("check-mixins-target-missing", absent_plugins + [(second, "second.jar")],
                                       arguments=["--check-mixins", "--report", broken_report])
        last = (text.rstrip().splitlines() or [""])[-1]
        named = [len(lines_with(text, "Hyinit/ERROR", target, "Update or remove " + name + "."))
                 for target, name in ((absent_package + ".Missing", "absent.jar"),
                                      ("local.hyinit.startup.second.Missing", "second.jar"))]
        summed = all(value in last for value in ("Hyinit/ERROR", "2 JARs", "absent.jar, second.jar"))
        reported = json.loads(broken_report.read_text()).get("check", {}) if broken_report.is_file() else {}
        listed = sorted((entry["jar"], entry["mixin"]) for entry in reported.get("notPrepared", []))
        failed |= not check("check-mixins-target-missing", code == 1 and named == [1, 1] and summed
                            and "Re-entrance" not in text and reported.get("result") == "failed"
                            and listed == [("absent.jar", absent_package + ".MixinAbsent"),
                                           ("second.jar", "local.hyinit.startup.second.MixinSecond")],
                            "exit=%s error lines per broken JAR=%s last line=%s report=%s re-entrance=%s"
                            % (code, named, last, listed, "Re-entrance" in text))
        code, text, marker, _ = launch("check-mixins-one-missing", absent_plugins, arguments=["--check-mixins"])
        last = (text.rstrip().splitlines() or [""])[-1]
        missing = [value for value in ("Hyinit/ERROR", absent_package + ".Missing", "Update or remove absent.jar")
                   if value not in last]
        failed |= not check("check-mixins-one-missing", code == 1 and not missing and "Re-entrance" not in text,
                            "exit=%s missing in last line=%s re-entrance=%s" % (code, missing, "Re-entrance" in text))

        conditional_classes = classes["conditions"]
        conditional_package = "local.hyinit.startup.cond"
        conditional = output / "startup-conditions.jar"
        jar(conditional, conditional_classes, {**startup_manifest, "Name": "Conditions", "Mixins": ["cond.mixins.json"]},
            {"cond.mixins.json": json.dumps({**mixin_config, "package": conditional_package,
                                             "plugin": "local.hyinit.startup.condconfig.CondConfig",
                                             "mixins": ["MixinCondApplied", "MixinCondSkipped", "MixinCondSkippedTarget", "MixinCondAccess"]})})
        code, text, marker, loaded = launch("conditions", [(conditional, "conditions.jar")], feeds=("diagnostics-api",))
        summaries = [line.split("Conditions skipped ", 1)[1] for line in text.splitlines()
                     if "Conditions skipped" in line and "conditions.jar" in line]
        warnings = [line for line in text.splitlines() if "Hyinit/WARN" in line and "conditions.jar" in line]
        failed |= not check("conditions", code == 0 and marker == "started" and loaded == [conditional_package]
                            and [summary.split(" on Hytale")[0] for summary in summaries] == [
                                "2 Mixins, 7 handlers and 1 field of conditions.jar", "1 Mixin of conditions.jar"]
                            and max(map(len, summaries), default=0) < 120 and not warnings,
                            "exit=%s marker=%s configs=%s summaries=%s conditions.jar warnings=%s"
                            % (code, marker, loaded, summaries, warnings))
        conditions_report = output / "conditions-report.json"
        code, text, marker, _ = launch("check-mixins-conditions", [(conditional, "conditions.jar")],
                                       arguments=["--check-mixins", "--report", conditions_report])
        reported = json.loads(conditions_report.read_text()) if conditions_report.is_file() else {}
        with zipfile.ZipFile(server) as server_zip:
            server_manifest = server_zip.read("META-INF/MANIFEST.MF").decode()
        server_version = next((line.split(":", 1)[1].strip() for line in server_manifest.splitlines()
                               if line.startswith("Implementation-Version:")), None)
        skips = sorted(((skip.get("mixin"), skip.get("method"), skip.get("field"), skip.get("source"), skip.get("kind"),
                         skip.get("condition")) for skip in reported.get("conditionSkips", [])), key=repr)
        mixin = conditional_package + ".MixinCondApplied"
        expected_skips = sorted([
            (mixin, None, "fieldThatDoesNotExist", "conditions.jar", "condition", "@IfHytale <0.1.0"),
            (mixin, "cond$oldHytale", None, "conditions.jar", "condition", "@IfHytale <0.1.0"),
            (mixin, "cond$withoutSelf", None, "conditions.jar", "condition", "@UnlessPlugin LocalVerification:Conditions"),
            (mixin, "cond$withoutAssetModule", None, "conditions.jar", "condition", "@UnlessPlugin Hytale:AssetModule"),
            (mixin, "cond$oldAssetModule", None, "conditions.jar", "condition", "@IfPlugin Hytale:AssetModule <0.1.0"),
            (mixin, "cond$oneOldPlugin", None, "conditions.jar", "condition", "@IfPlugin Hytale:Universe <0.1.0"),
            (mixin, "cond$unlessEitherPlugin", None, "conditions.jar", "condition",
             "@UnlessPlugin Hytale:Universe >=0.1.0 || >=0.9.0-pre.1"),
            (conditional_package + ".MixinCondAccess", "cond$getMissing", None, "conditions.jar", "condition",
             "@IfHytale <0.1.0"),
            (conditional_package + ".MixinCondSkipped", None, None, "conditions.jar", "condition", "@IfHytale <0.1.0"),
            (conditional_package + ".MixinCondSkippedTarget", None, None, "conditions.jar", "condition",
             "@IfHytale <0.1.0"),
            (conditional_package + ".MixinCondLate", None, None, "conditions.jar", "condition", "@IfHytale <0.1.0")],
            key=repr)
        api_seen = output / "conditions" / "diagnostics-api.txt"
        api_seen = api_seen.read_text().strip() if api_seen.is_file() else None
        failed |= not check("diagnostics-api", api_seen == "%s true false true false" % server_version,
                            "onLoad saw=%s" % api_seen)
        failed |= not check("check-mixins-conditions", code == 0 and "Mixin target classes loaded" in text
                            and server_version is not None and reported.get("hytaleVersion") == server_version
                            and skips == expected_skips,
                            "exit=%s hytaleVersion=%s expected %s conditionSkips=%s"
                            % (code, reported.get("hytaleVersion"), server_version, skips))

        same_name = output / "startup-same-name.jar"
        jar(same_name, None, {**startup_manifest, "Name": "SameName", "Mixins": [], "Main": "local.SameName",
                              "Dependencies": {"LocalVerification:Gone": "*"}})
        observed = launch("same-file-name", [(same_name, "mod.jar")], files=[(old, "more/mod.jar")],
                          arguments=["--early-plugins", "more"])
        failed |= not check_started("same-file-name", observed)

        if_plugin_package = "local.hyinit.startup.ifplugin"
        if_plugin = output / "startup-if-plugin.jar"
        jar(if_plugin, classes["if-plugin"],
            {**startup_manifest, "Name": "IfLib", "Mixins": ["iflib.mixins.json"]},
            {"iflib.mixins.json": json.dumps({**mixin_config, "package": if_plugin_package, "plugin": None,
                                              "mixins": ["MixinIfLib"]})})
        lib_mod = output / "mods-lib.jar"
        jar(lib_mod, None, {"Group": "LocalVerification", "Name": "Lib", "Version": "1.0.0", "Main": "local.Lib"})
        code, text, marker, _ = launch("if-plugin-in-mods", [(old, "startup.jar"), (if_plugin, "iflib.jar")],
                                       files=[(lib_mod, "mods/lib.jar")])
        applied = "Update or remove iflib.jar" in text
        failed |= not check("if-plugin-in-mods", code == 1 and applied,
                            "exit=%s (1 proves MixinIfLib applied, since its target is missing and only"
                            " mods/lib.jar provides LocalVerification:Lib) mixin applied=%s" % (code, applied))

        unreadable_mod = output / "mods-unreadable.JAR"
        unreadable_mod.write_text("not a zip")
        code, text, marker, _ = launch("plugin-in-mods-fails", [], files=[(unreadable_mod, "mods/unreadable.JAR")])
        vanilla_code, vanilla_text = None, ""
        if wanted("plugin-in-mods-fails"):
            vanilla = output / "plugin-in-mods-fails-vanilla"
            (vanilla / "mods").mkdir(parents=True)
            (vanilla / "mods/unreadable.JAR").write_bytes(unreadable_mod.read_bytes())
            vanilla_code, vanilla_text = run([java_home / "bin/java", "-Xmx512m", "-jar", server, "--disable-sentry"],
                                             vanilla, vanilla / "runtime.log")
        stopped = ["Failed to boot HytaleServer!" in log and "ProviderNotFoundException" in log
                   for log in (vanilla_text, text)]
        failed |= not check("plugin-in-mods-fails", stopped == [True, True] and code == vanilla_code and marker is None,
                            "Hytale alone stopped=%s exit=%s, under Hyinit stopped=%s exit=%s marker=%s"
                            % (stopped[0], vanilla_code, stopped[1], code, marker))

        crash_package = "local.hyinit.startup.crash"
        crasher = output / "startup-crash.jar"
        jar(crasher, classes["crash"],
            {**startup_manifest, "Name": "Crash", "Mixins": ["crash.mixins.json"]},
            {"crash.mixins.json": json.dumps({**mixin_config, "package": crash_package, "plugin": None,
                                              "mixins": ["MixinCrash"]})})
        server_crasher = output / "startup-crash-server.jar"
        jar(server_crasher, classes["crash"],
            {**startup_manifest, "Name": "CrashServer", "Mixins": ["crash-server.mixins.json"]},
            {"crash-server.mixins.json": json.dumps({**mixin_config, "package": crash_package, "plugin": None,
                                                     "mixins": ["MixinCrashServer"]})})
        late_crasher = output / "startup-crash-late.jar"
        jar(late_crasher, classes["crash"],
            {**startup_manifest, "Name": "CrashLate", "Mixins": ["crash-late.mixins.json"]},
            {"crash-late.mixins.json": json.dumps({**mixin_config, "package": crash_package, "plugin": None,
                                                   "mixins": ["MixinCrashLate"]})})
        code, text, marker, _ = launch("crash-blame", [(crasher, "crash.jar")])
        lines = text.rstrip().splitlines()
        blame = ("This crash passed through com.hypixel.hytale.Main.")
        blamed = [line for line in lines if blame in line]
        traced = "java.lang.IllegalStateException: crash fixture" in text
        failed |= not check("crash-blame", code == 1 and marker is None and traced and len(blamed) == 1
                            and crash_package + ".MixinCrash from crash.jar." in blamed[0]
                            and text.index("crash fixture") < text.index(blame),
                            "exit=%s marker=%s trace=%s blame lines=%s" % (code, marker, traced, blamed))
        code, text, marker, _ = launch("crash-blame-late", [(late_crasher, "crash-late.jar")])
        blamed = [line for line in text.splitlines() if "This crash passed through" in line]
        traced = "java.lang.IllegalStateException: late crash fixture" in text
        failed |= not check("crash-blame-late", code != 0 and marker is None and traced and len(blamed) == 1
                            and "com.hypixel.hytale.server.core.console.ConsoleModule." in blamed[0]
                            and crash_package + ".MixinCrashLate from crash-late.jar." in blamed[0]
                            and "Hyinit" not in blamed[0].split("This crash passed through", 1)[1],
                            "exit=%s marker=%s trace=%s blame lines=%s" % (code, marker, traced, blamed))
        code, text, marker, _ = launch("crash-vanilla", [], arguments=["--bogus-flag"])
        blamed = [line for line in text.splitlines() if "This crash passed through" in line]
        failed |= not check("crash-vanilla", marker is None and "bogus-flag" in text and not blamed,
                            "exit=%s marker=%s blame lines=%s" % (code, marker, blamed))
        code, text = None, ""
        if wanted("crash-server-exits"):
            runtime = output / "crash-server-exits"
            (runtime / "earlyplugins").mkdir(parents=True)
            (runtime / "earlyplugins/crash-server.jar").write_bytes(server_crasher.read_bytes())
            with (runtime / "runtime.log").open("wb") as stream:
                process = subprocess.Popen([java_home / "bin/java", "-Xmx512m", "-jar", hyinit, "--server-jar", server,
                                            "--accept-early-plugins", "--disable-sentry"], cwd=runtime, env=ENV,
                                           stdout=stream, stderr=subprocess.STDOUT)
                try:
                    code = process.wait(30)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
                    code = "still running after 30 s"
            text = (runtime / "runtime.log").read_text(errors="replace")
        blamed = [line for line in text.splitlines() if "This crash passed through" in line]
        traced = "java.lang.IllegalStateException: server crash fixture" in text
        failed |= not check("crash-server-exits", code == 1 and traced and len(blamed) == 1
                            and crash_package + ".MixinCrashServer from crash-server.jar." in blamed[0],
                            "exit=%s trace=%s blame lines=%s" % (code, traced, blamed))
        running_crasher = output / "startup-crash-running.jar"
        jar(running_crasher, classes["crash"],
            {**startup_manifest, "Name": "CrashRunning", "Mixins": ["crash-running.mixins.json"]},
            {"crash-running.mixins.json": json.dumps({**mixin_config, "package": crash_package, "plugin": None,
                                                      "mixins": ["MixinCrashRunning"]})})
        for state in ("booted", "shutdown"):
            name = "crash-" + state + "-keeps-running"
            code, text, marker, _ = launch(name, [(running_crasher, "crash-running.jar")],
                                           ["-Dlocal.hyinit.crash.state=" + state])
            traced = "java.lang.IllegalStateException: running crash fixture" in text
            failed |= not check(name, code == 0 and marker == "still running" and traced,
                                "exit=%s marker=%s trace=%s" % (code, marker, traced))

        generated = output / "startup-generated.jar"
        jar(generated, classes["generated"], {**startup_manifest, "Name": "Generated", "Mixins": ["generated.mixins.json"]},
            {"generated.mixins.json": json.dumps({**mixin_config, "package": "local.hyinit.startup.generated.mixin",
                                                  "plugin": None,
                                                  "mixins": ["MixinGeneratedMain", "MixinGeneratedTarget"]})})
        code, text, marker, _ = launch("mixin-synthetic-args", [(generated, "generated.jar")])
        failed |= not check("mixin-synthetic-args",
                            code == 0 and re.fullmatch(r"modified-org\.spongepowered\.asm\.synthetic\.args\.Args\$\d+:2", marker or ""),
                            "exit=%s @ModifyArgs result=%s" % (code, marker))

        for loader_id, loader_name in (("vectrix.space", "Ignite"), ("Build-9", "Hyxin")):
            loader = output / (loader_name.lower() + ".jar")
            jar(loader, None, {"Group": loader_id, "Name": loader_name, "Version": "v0.1.0"})
            code, text, marker, loaded = launch(loader_name.lower() + "-skipped", [
                (old, "startup.jar"), (loader, loader.name)])
            skipped = lines_with(text, "Hyinit/WARN", "Skipping", loader.name)
            failed |= not check(loader_name.lower() + "-skipped", code == 0 and marker == "started" and len(skipped) == 1,
                                "exit=%s marker=%s warning lines=%s" % (code, marker, skipped))

        ignite_only = output / "ignite-only.jar"
        jar(ignite_only, probe, {"Group": "LocalVerification", "Name": "IgniteOnly", "Version": "1.0.0", "Mixins": [],
                                 "Ignite": {"Mixins": [config_name], "Wideners": ["ignite-only.accesswidener"]}}, mixins)
        dual = output / "ignite-dual.jar"
        jar(dual, probe, {**startup_manifest, "Name": "IgniteDual", "Ignite": {"Mixins": [config_name]}}, mixins)
        code, text, marker, loaded = launch("ignite-only-warned", [(ignite_only, "ignite-only.jar")])
        only_warned = lines_with(text, "Hyinit/WARN", "The Mixins of ignite-only.jar are not applied",
                                 "Ignite.Mixins", "access wideners", "\"Mixins\": [...]")
        code_dual, text_dual, marker_dual, loaded_dual = launch("ignite-dual-silent", [(dual, "ignite-dual.jar")],
                                                                feeds=("ignite-only-warned",))
        dual_warned = [line for line in text_dual.splitlines() if "Ignite.Mixins" in line]
        failed |= not check("ignite-only-warned", code in (0, 7) and len(only_warned) == 1 and not loaded
                            and code_dual == 0 and marker_dual == "started" and loaded_dual and not dual_warned,
                            "exit=%s warning lines=%s configs=%s dual exit=%s dual marker=%s dual configs=%s dual warnings=%s"
                            % (code, only_warned, loaded, code_dual, marker_dual, loaded_dual, dual_warned))

        blocked = output / "directory-unreadable" / "blocked"
        blocked.mkdir(parents=True)
        blocked.chmod(0)
        try:
            observed = None if os.access(blocked, os.R_OK) else launch(
                "directory-unreadable", [(old, "startup.jar")], arguments=["--early-plugins", "blocked"])
        finally:
            blocked.chmod(0o755)
        if observed:
            code, text, marker, _ = observed
            last = (text.rstrip().splitlines() or [""])[-1]
            missing = [value for value in ("Hyinit/ERROR", "Cannot read the early-plugin directory", "blocked")
                       if value not in last]
            failed |= not check("directory-unreadable", code == 1 and marker is None and not missing,
                                "exit=%s marker=%s missing in last line=%s" % (code, marker, missing))
        else:
            skip("directory-unreadable", "the directory stays readable for this user")

        future = output / "startup-future.jar"
        jar(future, probe, {**startup_manifest, "Name": "Future", "Mixins": ["future.mixins.json"],
                           "HyinitMixinCompatibility": "0.999.999"}, {"future.mixins.json": mixins[config_name]})
        failed |= not check_rejected("compatibility-future", launch("compatibility-future", [(future, "future.jar")]),
            ("HyinitMixinCompatibility", "0.999.999", "future.jar"))

        future_default = output / "startup-future-default.jar"
        jar(future_default, probe, {**startup_manifest, "Name": "FutureDefault", "Mixins": ["future.mixins.json"],
                                   "HyinitMixinCompatibility": "0.999.999", "DisabledByDefault": True},
            {"future.mixins.json": mixins[config_name]})
        failed |= not check_started("compatibility-future-disabled", launch("compatibility-future-disabled", [
            (old, "startup.jar"), (future, "future.jar"), (future_default, "future-default.jar")],
            disabled_plugins=("LocalVerification:Future",)), warnings=("LocalVerification:FutureDefault",))

        lib_a, lib_b = classes["lib-a"], classes["lib-b"]
        conflict_a, conflict_b = output / "conflict-a.jar", output / "conflict-b.jar"
        jar(conflict_a, lib_a, None)
        jar(conflict_b, lib_b, None)
        conflict = [(old, "startup.jar"), (conflict_a, "conflict-a.jar"), (conflict_b, "conflict-b.jar")]
        conflict_identities = ("conflict-a.jar", "conflict-b.jar", "local.hyinit.conflict.Dup")

        failed |= not check_rejected("conflict-strict", launch("conflict-strict", conflict,
            ["-Dhyinit.failOnClassConflicts=true"]), (*conflict_identities, "hyinit.failOnClassConflicts=true"))
        failed |= not check_started("conflict-strict-off", launch("conflict-strict-off", conflict,
            ["-Dhyinit.failOnClassConflicts=false"]), warnings=conflict_identities)

        overwrite_plugins = [(old, "startup.jar")]
        for side in ("a", "b"):
            overwrite_package = "local.hyinit.overwrite." + side
            overwrite_classes = classes["overwrite-" + side]
            overwrite = output / ("overwrite-" + side + ".jar")
            jar(overwrite, overwrite_classes, {"Group": "LocalVerification", "Name": "Overwrite" + side.upper(), "Version": "1.0.0",
                                               "Mixins": ["overwrite-" + side + ".mixins.json"]},
                {"overwrite-" + side + ".mixins.json": json.dumps({"required": True, "minVersion": "0.8", "compatibilityLevel": "JAVA_21",
                                                                   "package": overwrite_package, "mixins": ["MixinClasspath"]})})
            overwrite_plugins.append((overwrite, "overwrite-" + side + ".jar"))
        overwrite_ids = ("Method overwrite conflict for getClasspathUrls", "overwrite-b.jar",
                         "local.hyinit.overwrite.a.MixinClasspath")
        code, text, marker, _ = launch("conflicts-warn", conflict + overwrite_plugins[1:])
        warning_text = "\n".join(lines_with(text, "Hyinit/WARN"))
        class_warned = all(value in warning_text for value in conflict_identities)
        overwrite_warnings = len(lines_with(text, "Hyinit/WARN", *overwrite_ids))
        failed |= not check("conflicts-warn", code == 0 and marker == "started" and class_warned and overwrite_warnings == 1,
                            "exit=%s marker=%s class conflict warned=%s overwrite conflict warnings=%s"
                            % (code, marker, class_warned, overwrite_warnings))
        fingerprinted = output / "startup-fingerprinted.jar"
        fingerprinted.write_bytes(old.read_bytes())
        written = None
        if any(map(wanted, ("fingerprints-warn", "check-mixins-report", "check-mixins-strict", "report-needs-file"))):
            code, text = run([java_home / "bin/java", "-jar", hyinit, "--write-fingerprints=" + str(fingerprinted),
                              "--server-jar", server], output, output / "write-fingerprints.log")
            with zipfile.ZipFile(fingerprinted) as source:
                entries = {name: source.read(name) for name in source.namelist()}
            recorded = json.loads(entries["META-INF/hyinit/fingerprints.json"])
            baseline = recorded.get("servers", {}).get(server_version, {})
            written = (code == 0 and recorded.get("format") == 1
                       and baseline.get("methods", {}).get("com.hypixel.hytale.Main", {}).get("main([Ljava/lang/String;)V"))
            recorded["servers"][server_version]["methods"]["com.hypixel.hytale.Main"]["main([Ljava/lang/String;)V"] = "0"
            with zipfile.ZipFile(fingerprinted, "w") as target:
                for name, data in entries.items():
                    target.writestr(name, json.dumps(recorded) if name == "META-INF/hyinit/fingerprints.json" else data)
        report = output / "fingerprints-report.json"
        code, text, _, _ = launch("check-mixins-fingerprints", [(fingerprinted, "startup.jar")],
                                  arguments=["--check-mixins", "--report", report],
                                  feeds=("fingerprints-warn", "check-mixins-report"))
        fingerprint_warning = ("Hytale changed 1 method(s) that startup.jar was built against, compared with its "
                               "fingerprints for Hytale " + server_version + ". Check that its Mixins still behave. See "
                               + str(report) + ".")
        checked = json.loads(report.read_text()) if report.is_file() else {}
        detail = checked.get("check", {}).get("fingerprints")
        count = sum("Hytale changed" in line for line in text.splitlines())
        failed |= not check("fingerprints-warn", bool(written) and count == 1
                            and fingerprint_warning in text and detail == [{"jar": "startup.jar", "mixin": mixin_package + ".MixinMain",
                                                                            "class": "com.hypixel.hytale.Main",
                                                                            "member": "main([Ljava/lang/String;)V", "kind": "method",
                                                                            "status": "changed", "baseline": server_version,
                                                                            "pluginId": "LocalVerification:Startup"}],
                            "written=%s warnings in the check=%s report=%s" % (written, count, detail))
        umask = os.umask(0)
        os.umask(umask)
        mode = report.stat().st_mode & 0o777 if report.is_file() else None
        failed |= not check("check-mixins-report", code == 0 and checked.get("check", {}).get("result") == "passed"
                            and checked.get("check", {}).get("strict") is False and "problems" in checked
                            and checked.get("reportVersion") == 2 and mode == 0o666 & ~umask,
                            "exit=%s mode=%s check=%s" % (code, oct(mode or 0), checked.get("check")))
        code, text, _, _ = launch("check-mixins-strict", [(fingerprinted, "startup.jar"), *overwrite_plugins[1:]],
                                  arguments=["--check-mixins", "--strict"])
        last = (text.rstrip().splitlines() or [""])[-1]
        strict_warnings = [len(lines_with(text, "Hyinit/WARN", *ids)) for ids in (overwrite_ids, ("Hytale changed 1 method(s)",))]
        code_bare, text_bare, _, _ = launch("check-mixins-report-missing", [(fingerprinted, "startup.jar")],
                                            arguments=["--check-mixins", "--report"], feeds=("report-needs-file",))
        code_flag, text_flag, _, _ = launch("check-mixins-report-flag", [(fingerprinted, "startup.jar")],
                                            arguments=["--check-mixins", "--report", "--strict"], feeds=("report-needs-file",))
        report_errors = [bool(lines_with(log, "Hyinit/ERROR", "--report")) for log in (text_bare, text_flag)]
        failed |= not check("report-needs-file", [code_bare, code_flag] == [1, 1] and report_errors == [True, True]
                            and not (output / "check-mixins-report-flag" / "--strict").exists(),
                            "exits=%s errors=%s" % ([code_bare, code_flag], report_errors))
        observed = {}
        if wanted("option-misuse"):
            misused = output / "option-misuse"
            misused.mkdir()
            misuses = {"--fingerprint-server only works together with --write-fingerprints.":
                           ["--server-jar", server, "--fingerprint-server", server],
                       "--server-jar needs a value.": ["--accept-early-plugins", "--server-jar"]}
            for index, (message, arguments) in enumerate(misuses.items()):
                misuse_code, misuse_text = run([java_home / "bin/java", "-Xmx512m", "-jar", hyinit, *arguments],
                                               misused, misused / ("runtime-%d.log" % index))
                observed[message] = (misuse_code, misuse_text.strip().splitlines())
        failed |= not check("option-misuse", all(code == 1 and len(lines) == 1 and lines[0].endswith("[Hyinit/ERROR] " + message)
                                                 for message, (code, lines) in observed.items()),
                            "exit and output per expected message=%s" % observed)
        failed |= not check("check-mixins-strict", code == 1 and "Hyinit/ERROR" in last and "--strict" in last
                            and "2 warning(s)" in last and "overwrite-a.jar and overwrite-b.jar conflict" in last
                            and strict_warnings == [1, 1],
                            "exit=%s overwrite conflict and fingerprint warnings=%s last line=%s" % (code, strict_warnings, last))
        split_package = "local.hyinit.startup.split"
        inject = ('@org.spongepowered.asm.mixin.Mixin(targets = "com.hypixel.hytale.Main", remap = false) public class %s {'
                  ' @org.spongepowered.asm.mixin.injection.Inject(method = "main", at = @org.spongepowered.asm.mixin.'
                  'injection.At("HEAD"), require = 1) private static void split$%s(String[] args,'
                  ' org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {} }')
        fingerprint_classes = compile_java("fingerprints", {
            "split": [write_source("split/MixinSplitOld.java", "package " + split_package + "; @cc.irori.hyinit.api.IfHytale(\"<0.0.2\") "
                                   + inject % ("MixinSplitOld", "old")),
                      write_source("split/MixinSplitNew.java", "package " + split_package + "; @cc.irori.hyinit.api.IfHytale(\">="
                                   + server_version + "\") " + inject % ("MixinSplitNew", "new")),
                      write_source("split/SplitConfig.java", "package " + split_package + "; public class SplitConfig implements"
                                   " org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin {"
                                   " public void onLoad(String p) { try { java.util.Map<?, ?> s = (java.util.Map<?, ?>)"
                                   " Class.forName(\"cc.irori.hyinit.shared.HyinitDiagnostics\").getMethod(\"snapshot\")"
                                   ".invoke(null); java.nio.file.Files.writeString(java.nio.file.Path.of("
                                   "\"changed-targets.txt\"), s.get(\"changedTargets\") + \"\\n\""
                                   " + s.get(\"fingerprintChecks\")); } catch (Exception e) {"
                                   " throw new RuntimeException(e); } }"
                                   " public String getRefMapperConfig() { return null; }"
                                   " public boolean shouldApplyMixin(String t, String m) { return true; }"
                                   " public void acceptTargets(java.util.Set<String> a, java.util.Set<String> b) {}"
                                   " public java.util.List<String> getMixins() { return null; }"
                                   " public void preApply(String t, org.objectweb.asm.tree.ClassNode n, String m,"
                                   " org.spongepowered.asm.mixin.extensibility.IMixinInfo i) {}"
                                   " public void postApply(String t, org.objectweb.asm.tree.ClassNode n, String m,"
                                   " org.spongepowered.asm.mixin.extensibility.IMixinInfo i) {} }"),
                      write_source("split/MixinCalls.java", "package " + split_package
                                   + '; @org.spongepowered.asm.mixin.Mixin(targets = "com.hypixel.hytale.Main", remap = false)'
                                   " public class MixinCalls { private static void calls$missing() {"
                                   " com.hypixel.hytale.Main.hyinitMissing(); } }")],
            "caller": [write_source("caller/CallerPlugin.java", "package local.hyinit.startup.caller; public class CallerPlugin"
                                    " extends com.hypixel.hytale.server.core.plugin.JavaPlugin {"
                                    " public CallerPlugin(com.hypixel.hytale.server.core.plugin.JavaPluginInit init) { super(init); }"
                                    " protected void setup() { com.hypixel.hytale.Main.hyinitMissing(); } }")],
            "oldgen": [write_source("oldgen/OldTransformer.java", "package local.hyinit.startup.oldgen; public class"
                                    " OldTransformer implements com.hypixel.hytale.plugin.early.ClassTransformer {"
                                    " public byte[] transform(String name, byte[] bytes) { return null; } }")],
            "stub": [write_source("stub/com/hypixel/hytale/Main.java",
                                  "package com.hypixel.hytale; public class Main { public static void hyinitMissing() {} }"),
                     write_source("stub/com/hypixel/hytale/plugin/early/ClassTransformer.java",
                                  "package com.hypixel.hytale.plugin.early; public interface ClassTransformer {"
                                  " byte[] transform(String name, byte[] bytes); }")]})
        split_classes = fingerprint_classes["split"]
        split = output / "startup-split.jar"
        split_manifest = {**startup_manifest, "Name": "Split", "Mixins": ["split.mixins.json"],
                          "HyinitChangedTargets": "compare"}
        jar(split, split_classes, split_manifest,
            {"split.mixins.json": json.dumps({"required": True, "minVersion": "0.8", "compatibilityLevel": "JAVA_21",
                                              "package": split_package, "plugin": split_package + ".SplitConfig",
                                              "mixins": ["MixinSplitOld", "MixinSplitNew"]})})
        calls = output / "startup-calls.jar"
        jar(calls, split_classes, {**startup_manifest, "Name": "Calls", "Mixins": ["calls.mixins.json"]},
            {"calls.mixins.json": json.dumps({"required": True, "minVersion": "0.8", "compatibilityLevel": "JAVA_21",
                                              "package": split_package, "mixins": ["MixinCalls"]})})
        split_wanted = any(map(wanted, (
            "fingerprints-split-written", "fingerprints-split",
            "changed-targets-snapshot", "checks-not-run-unasked", "changed-targets-warn", "changed-targets-invalid",
            "fingerprints-hyxin-manifest", "fingerprints-failed-comparison", "compare-stays-quiet")))
        baselines = None
        if split_wanted:
            code, text = run([java_home / "bin/java", "-jar", hyinit, "--write-fingerprints", split, "--fingerprint-server",
                              server, "--fingerprint-server=0.0.1=" + str(server)], output,
                             output / "write-fingerprints-split.log")
            with zipfile.ZipFile(split) as source:
                entries = {name: source.read(name) for name in source.namelist()}
            recorded = json.loads(entries["META-INF/hyinit/fingerprints.json"])
            baselines = {version: sorted(baseline["mixins"]) for version, baseline in recorded.get("servers", {}).items()}
        failed |= not check("fingerprints-split-written", code == 0 and baselines == {
            "0.0.1": [split_package + ".MixinSplitOld"], server_version: [split_package + ".MixinSplitNew"]},
                            "exit=%s baselines=%s" % (code, baselines))

        main_hash = "main([Ljava/lang/String;)V"
        tampered = output / "startup-split-tampered.jar"
        if split_wanted:
            data = json.loads(json.dumps(recorded))
            data["servers"][server_version]["methods"]["com.hypixel.hytale.Main"][main_hash] = "0"
            with zipfile.ZipFile(tampered, "w") as target:
                for entry, content in entries.items():
                    target.writestr(entry, json.dumps(data) if entry == "META-INF/hyinit/fingerprints.json" else content)
        report = output / "split.json"
        code, text, _, _ = launch("fingerprints-split", [(tampered, "split.jar"), (calls, "calls.jar")],
                                  arguments=["--check-mixins", "--report", report])
        checked = json.loads(report.read_text()) if report.is_file() else {}
        observed = (code, {entry["jar"]: (entry["status"], entry["baseline"], entry["usedMembers"])
                           for entry in checked.get("fingerprintChecks", [])},
                    sorted((entry["mixin"].rsplit(".", 1)[-1], entry["member"], entry["kind"], entry["status"])
                           for entry in checked.get("check", {}).get("fingerprints", [])))
        compared = ("compared", server_version, "checked")
        expected = (0, {"split.jar": compared, "calls.jar": ("notShipped", None, "checked")},
                    [("MixinCalls", "hyinitMissing()V", "call", "missing"), ("MixinSplitNew", main_hash, "method", "changed")])
        failed |= not check("fingerprints-split", observed == expected, "observed=%s" % (observed,))

        def snapshot_start(check_name, name, manifest, fingerprints, jars=()):
            if not wanted(check_name):
                return (0, "started", None, None, [])
            variant = output / ("startup-snapshot-" + name + ".jar")
            with zipfile.ZipFile(output / "startup-split-tampered.jar") as source, zipfile.ZipFile(variant, "w") as target:
                for entry in source.namelist():
                    data = source.read(entry)
                    if entry == "manifest.json":
                        data = json.dumps(manifest)
                    elif entry == "META-INF/hyinit/fingerprints.json":
                        data = fingerprints(data)
                    if data is not None:
                        target.writestr(entry, data)
            code, text, marker, _ = launch("snapshot-" + name, [(old, "startup.jar"), (variant, "split.jar"), *jars],
                                           feeds=(check_name,))
            seen = output / ("snapshot-" + name) / "changed-targets.txt"
            targets, checks = seen.read_text().split("\n") if seen.is_file() else (None, None)
            return (code, marker, targets, checks,
                    [line for line in text.splitlines() if "Hyinit/WARN" in line
                     and any(target in line for _, target in [(variant, "split.jar"), *jars])])

        def without(key):
            return {name: value for name, value in split_manifest.items() if name != key}

        code, marker, targets, checks, warned = snapshot_start("changed-targets-snapshot", "compare", split_manifest,
                                                               lambda data: data)
        failed |= not check("changed-targets-snapshot", code == 0 and marker == "started" and targets is not None
                            and "MixinSplitNew" in targets and "status=changed" in targets
                            and "baseline=" + server_version in targets and "jar=split.jar" in checks
                            and "pluginId=LocalVerification:Split" in checks and "status=compared" in checks
                            and "baseline=" + server_version in checks and "usedMembers=checked" in checks
                            and not warned,
                            "exit=%s marker=%s onLoad saw=%s and %s warnings=%s" % (code, marker, targets, checks, warned))
        code, marker, targets, checks, warned = snapshot_start(
            "checks-not-run-unasked", "not-asked", without("HyinitChangedTargets"), lambda data: data, [(calls, "calls.jar")])
        kept = (output / "snapshot-not-asked" / ".hyinit").exists()
        failed |= not check("checks-not-run-unasked", code == 0 and marker == "started"
                            and (targets, checks) == ("[]", "[]") and not warned and not kept,
                            "exit=%s marker=%s onLoad saw=%s and %s warnings=%s .hyinit=%s"
                            % (code, marker, targets, checks, warned, kept))
        code, marker, targets, checks, warned = snapshot_start(
            "changed-targets-warn", "warn", {**split_manifest, "HyinitChangedTargets": "warn"}, lambda data: data)
        compared = [line for line in warned if "sets HyinitChangedTargets to \"warn\"" in line
                    and "It is treated as \"compare\", the only valid value." in line]
        announced = [line for line in warned if "Hytale changed" in line]
        failed |= not check("changed-targets-warn", code == 0 and marker == "started" and len(compared) == 1
                            and not announced and "MixinSplitNew" in (targets or "")
                            and "status=compared" in (checks or ""),
                            "exit=%s marker=%s onLoad saw=%s and %s warnings=%s" % (code, marker, targets, checks, warned))
        code, marker, targets, checks, warned = snapshot_start(
            "changed-targets-invalid", "invalid", {**split_manifest, "HyinitChangedTargets": "off"}, lambda data: data)
        unknown = [line for line in warned if "sets HyinitChangedTargets to \"off\"" in line
                   and "It is treated as \"compare\", the only valid value." in line]
        failed |= not check("changed-targets-invalid", code == 0 and marker == "started" and len(unknown) == 1
                            and "status=compared" in (checks or ""),
                            "exit=%s marker=%s checks=%s warnings=%s" % (code, marker, checks, warned))
        hyxin_manifest = {**without("Mixins"), "Hyxin": {"Configs": ["split.mixins.json"]}, "HyinitChangedTargets": "compare"}
        hyxin_written = output / "startup-hyxin-written.jar"
        code, written = None, {}
        if wanted("fingerprints-hyxin-written"):
            with zipfile.ZipFile(split) as source, zipfile.ZipFile(hyxin_written, "w") as target:
                for entry in source.namelist():
                    if entry != "META-INF/hyinit/fingerprints.json":
                        target.writestr(entry, json.dumps(hyxin_manifest) if entry == "manifest.json" else source.read(entry))
            code, _ = run([java_home / "bin/java", "-jar", hyinit, "--write-fingerprints", hyxin_written, "--fingerprint-server",
                           server], output, output / "write-fingerprints-hyxin.log")
            with zipfile.ZipFile(hyxin_written) as source:
                written = json.loads(source.read("META-INF/hyinit/fingerprints.json")) if "META-INF/hyinit/fingerprints.json" in source.namelist() else {}
        hyxin_baselines = {version: sorted(baseline["mixins"]) for version, baseline in written.get("servers", {}).items()}
        failed |= not check("fingerprints-hyxin-written", code == 0 and hyxin_baselines == {
            server_version: [split_package + ".MixinSplitNew"]},
                            "exit=%s baselines=%s" % (code, hyxin_baselines))
        code, marker, targets, checks, warned = snapshot_start("fingerprints-hyxin-manifest", "hyxin", hyxin_manifest,
                                                               lambda data: data)
        failed |= not check("fingerprints-hyxin-manifest", code == 0 and marker == "started" and not warned
                            and "MixinSplitNew" in (targets or "") and "status=compared" in (checks or ""),
                            "exit=%s marker=%s onLoad saw=%s and %s warnings=%s" % (code, marker, targets, checks, warned))
        bare = output / "startup-bare.jar"
        jar(bare, None, {**startup_manifest, "Name": "Bare", "Mixins": [], "HyinitChangedTargets": "compare"})
        code, marker, targets, checks, warned = snapshot_start("fingerprints-failed-comparison", "failed", split_manifest,
                                                               lambda data: b"{not json",
                                                               [(bare, "bare.jar")])
        reported = {piece.split(",")[0]: piece for piece in (checks or "").split("{jar=")[1:]}
        observed = {
            "unreadable fingerprints failed": "status=failed" in reported.get("split.jar", "")
                                              and "baseline=null" in reported.get("split.jar", ""),
            "missing fingerprints not shipped": "status=notShipped" in reported.get("bare.jar", ""),
            "each warned once": sorted(("split.jar" in line and "Cannot compare the fingerprints" in line,
                                        "bare.jar" in line and "has no fingerprints" in line) for line in warned)
                                == [(False, True), (True, False)]}
        failed |= not check("fingerprints-failed-comparison", code == 0 and marker == "started" and targets == "[]"
                            and all(observed.values()),
                            "exit=%s marker=%s changed targets=%s %s warnings=%s" % (code, marker, targets, observed, warned))
        caller_manifest = {"Group": "LocalVerification", "Name": "Caller", "Version": "1.0.0",
                           "Main": "local.hyinit.startup.caller.CallerPlugin"}
        caller = output / "startup-caller.jar"
        jar(caller, fingerprint_classes["caller"], caller_manifest)
        code, text, marker, _ = launch("members-plain-default", [(old, "startup.jar"), (caller, "caller.jar")],
                                       feeds=("members-plain-checked-on-request",))
        plain_default = lines_with(text, "Hyinit/WARN", "caller.jar")
        code_check, text_check, _, _ = launch("members-plain-check-mixins", [(old, "startup.jar"), (caller, "caller.jar")],
                                              arguments=["--check-mixins"], feeds=("members-plain-checked-on-request",))
        plain_checked = lines_with(text_check, "Hyinit/WARN", "caller.jar")
        caller_warning = ("caller.jar uses 1 member(s) that Hytale " + server_version + " does not have. The first is"
                          " com.hypixel.hytale.Main.hyinitMissing()V, used by local.hyinit.startup.caller.CallerPlugin."
                          " It fails when local.hyinit.startup.caller.CallerPlugin is used.")
        failed |= not check("members-plain-checked-on-request", code == 0 and marker == "started" and not plain_default
                            and code_check == 0 and [caller_warning in line for line in plain_checked] == [True],
                            "exit=%s marker=%s normal start warnings=%s --check-mixins exit=%s warnings=%s"
                            % (code, marker, plain_default, code_check, plain_checked))
        oldgen = output / "startup-oldgen.jar"
        jar(oldgen, fingerprint_classes["oldgen"], {"Group": "LocalVerification", "Name": "OldGen", "Version": "1.0.0"})
        extra_gen = output / "startup-extra-gen.jar"
        jar(extra_gen, fingerprint_classes["oldgen"], {"Group": "LocalVerification", "Name": "ExtraGen", "Version": "1.0.0"})
        healthy = output / "startup-healthy.jar"
        jar(healthy, classes["copied"], {"Group": "LocalVerification", "Name": "Healthy", "Version": "1.0.0",
                                         "Main": "local.hyinit.copied.CopiedPlugin"})
        disabled = output / "startup-disabled.jar"
        jar(disabled, fingerprint_classes["caller"], {**caller_manifest, "Name": "ModsDisabled"})
        off_by_default = output / "startup-off-by-default.jar"
        jar(off_by_default, fingerprint_classes["oldgen"], {"Group": "LocalVerification", "Name": "OffByDefault",
                                                            "Version": "1.0.0", "DisabledByDefault": True})
        mods_files = [(caller, "mods/caller.jar"), (oldgen, "mods/oldgen.jar"), (healthy, "mods/healthy.jar"),
                      (disabled, "mods/disabled.jar"), (off_by_default, "mods/off-by-default.jar"),
                      (extra_gen, "extra/extra-gen.jar")]
        oldgen_warning = ("mods/oldgen.jar does not implement 1 method(s) that Hytale " + server_version + " requires. The first is"
                          " com.hypixel.hytale.plugin.early.ClassTransformer.transform(Ljava/lang/String;Ljava/lang/String;[B)[B,"
                          " missing in local.hyinit.startup.oldgen.OldTransformer."
                          " It fails when local.hyinit.startup.oldgen.OldTransformer is used.")
        mods_caller_warning = ("mods/caller.jar uses 1 member(s) that Hytale " + server_version + " does not have. The first is"
                               " com.hypixel.hytale.Main.hyinitMissing()V, used by local.hyinit.startup.caller.CallerPlugin."
                               " It fails when local.hyinit.startup.caller.CallerPlugin is used.")
        mod_expected = [("extra/extra-gen.jar", "OldTransformer", "implement"),
                        ("extra/extra-gen.jar", "OldTransformer", "override"),
                        ("mods/caller.jar", "CallerPlugin", "use"),
                        ("mods/oldgen.jar", "OldTransformer", "implement"),
                        ("mods/oldgen.jar", "OldTransformer", "override")]
        mod_jars = ["earlyplugins/startup.jar", "extra/extra-gen.jar", "mods/caller.jar", "mods/healthy.jar", "mods/oldgen.jar"]
        mods_disabled = ("LocalVerification:ModsDisabled",)
        early_off = output / "startup-early-off.jar"
        jar(early_off, fingerprint_classes["caller"], {**caller_manifest, "Name": "EarlyOff"})
        early_off_mixins = output / "startup-early-off-mixins.jar"
        jar(early_off_mixins, fingerprint_classes["oldgen"],
            {"Group": "LocalVerification", "Name": "EarlyOffMixins", "Version": "1.0.0", "Mixins": ["early-off.mixins.json"]},
            {"early-off.mixins.json": json.dumps({"required": True, "minVersion": "0.8", "compatibilityLevel": "JAVA_21",
                                                  "package": "local.hyinit.startup.earlyoff.mixin", "mixins": []})})
        early_off_ids = ("LocalVerification:EarlyOff", "LocalVerification:EarlyOffMixins")
        early_off_files = [(early_off, "early-off.jar"), (early_off_mixins, "early-off-mixins.jar")]

        def mod_findings(reported):
            return sorted((entry["jar"], entry["user"].rsplit(".", 1)[-1], entry["kind"])
                          for entry in reported.get("check", {}).get("mods", {}).get("findings", []))

        def check_run(name, *flags, feeds=()):
            report_file = output / (name + ".json")
            code, text, marker, _ = launch(name, [(old, "startup.jar"), *early_off_files], files=mods_files,
                                           disabled_plugins=mods_disabled + early_off_ids,
                                           arguments=["--mods", "extra", *flags, "--report", report_file], feeds=feeds)
            reported = json.loads(report_file.read_text()) if report_file.is_file() else {}
            return code, text, marker, reported

        code, text, marker, _ = launch("mods-not-scanned", [(old, "startup.jar")], files=mods_files,
                                       disabled_plugins=mods_disabled, arguments=["--mods", "extra"])
        scanned = [line for line in text.splitlines() if "Hyinit/" in line
                   and ("mods/" in line or "extra/" in line or "plugin JAR(s) against Hytale" in line
                        or any(name in line for name in ("caller.jar", "oldgen.jar", "extra-gen.jar", "healthy.jar")))]
        failed |= not check("mods-not-scanned", code == 0 and marker == "started" and not scanned,
                            "exit=%s marker=%s Hyinit lines about mods JARs=%s" % (code, marker, scanned))
        check_mods_cases = ("check-mods-members", "check-mods-implement", "check-mods-disabled-skipped", "check-mods-report")
        code, text, marker, reported = check_run("check-mods", "--check-mods", feeds=check_mods_cases)
        warned = {name: lines_with(text, "Hyinit/WARN", name)
                  for name in ("caller.jar", "oldgen.jar", "extra-gen.jar", "healthy.jar", "disabled.jar", "off-by-default.jar",
                               "early-off.jar", "early-off-mixins.jar")}
        stopped = code == 0 and marker is None and "HYINIT_STARTUP_REACHED_MAIN" not in text
        failed |= not check("check-mods-members", stopped and [mods_caller_warning in line for line in warned["caller.jar"]] == [True],
                            "exit=%s marker=%s warnings=%s" % (code, marker, warned["caller.jar"]))
        failed |= not check("check-mods-implement", stopped and [oldgen_warning in line for line in warned["oldgen.jar"]] == [True]
                            and [oldgen_warning.replace("mods/oldgen.jar", "extra/extra-gen.jar") in line
                                 for line in warned["extra-gen.jar"]] == [True],
                            "exit=%s marker=%s warnings=%s and %s" % (code, marker, warned["oldgen.jar"], warned["extra-gen.jar"]))
        mod_check = reported.get("check", {}).get("mods", {})
        failed |= not check("check-mods-disabled-skipped", stopped and not warned["healthy.jar"] and not warned["disabled.jar"]
                            and not warned["off-by-default.jar"] and not warned["early-off.jar"]
                            and not warned["early-off-mixins.jar"] and sorted(mod_check.get("jars", [])) == mod_jars,
                            "exit=%s marker=%s warnings=%s checked=%s" % (code, marker, warned, mod_check.get("jars")))
        summary = "Checked 5 plugin JAR(s) against Hytale " + server_version + ": 3 warning(s)."
        failed |= not check("check-mods-report", stopped and mod_findings(reported) == mod_expected
                            and reported.get("check", {}).get("result") == "passed"
                            and reported.get("check", {}).get("strict") is False
                            and len(reported.get("check", {}).get("warnings", [])) == 3
                            and "targets" not in reported.get("check", {})
                            and any(line.endswith(summary) for line in lines_with(text, "Hyinit/INFO")),
                            "exit=%s findings=%s check keys=%s summary=%s" % (code, mod_findings(reported),
                                                                               sorted(reported.get("check", {})), summary))
        refused_mod = output / "startup-refused-mod.jar"
        jar(refused_mod, fingerprint_classes["caller"], {**caller_manifest, "Name": "RefusedMod",
                                                         "Dependencies": {"LocalVerification:Absent": "*"}})
        refused_report = output / "check-mods-refused.json"
        code, text, marker, _ = launch("check-mods-refused", [(old, "startup.jar")],
                                       files=[(refused_mod, "mods/refused-mod.jar")],
                                       arguments=["--check-mods", "--strict", "--report", refused_report])
        refused_check = json.loads(refused_report.read_text()).get("check", {}) if refused_report.is_file() else {}
        failed |= not check("check-mods-refused", code == 0 and not lines_with(text, "Hyinit/WARN", "refused-mod.jar uses")
                            and "mods/refused-mod.jar" not in refused_check.get("mods", {}).get("jars", [])
                            and refused_check.get("result") == "passed",
                            "exit=%s checked=%s result=%s" % (code, refused_check.get("mods", {}).get("jars"),
                                                              refused_check.get("result")))
        code, text, marker, reported = check_run("check-mods-strict", "--check-mods", "--strict")
        last = (text.rstrip().splitlines() or [""])[-1]
        failed |= not check("check-mods-strict", code == 1 and marker is None and "Hyinit/ERROR" in last
                            and "3 warning(s) count as failures with --strict: " in last
                            and reported.get("check", {}).get("result") == "failed"
                            and reported.get("check", {}).get("strict") is True,
                            "exit=%s marker=%s last line=%s result=%s" % (code, marker, last,
                                                                          reported.get("check", {}).get("result")))
        code, text, marker, reported = check_run("check-mixins-and-mods", "--check-mixins", "--check-mods")
        code_strict, text_strict, _, reported_strict = check_run("check-mixins-and-mods-strict", "--check-mixins",
                                                                 "--check-mods", "--strict",
                                                                 feeds=("check-mixins-and-mods",))
        last = (text_strict.rstrip().splitlines() or [""])[-1]
        early_off_warned = {name: [line for line in lines_with(text, "Hyinit/WARN", name)
                                   if "does not have" in line or "does not implement" in line]
                            for name in ("early-off.jar", "early-off-mixins.jar")}
        failed |= not check("check-mixins-and-mods", code == 0 and marker is None and mod_findings(reported) == mod_expected
                            and reported.get("check", {}).get("targets", 0) > 0
                            and "Mixin target classes loaded" in text and summary in text
                            and reported.get("check", {}).get("result") == "passed"
                            and len(reported.get("check", {}).get("warnings", [])) == 5
                            and all(len(lines) == 1 for lines in early_off_warned.values())
                            and code_strict == 1 and "--strict" in last
                            and reported_strict.get("check", {}).get("result") == "failed",
                            "exit=%s findings=%s targets=%s warnings=%s disabled early warnings=%s strict exit=%s last line=%s"
                            % (code, mod_findings(reported), reported.get("check", {}).get("targets"),
                               reported.get("check", {}).get("warnings"), early_off_warned, code_strict, last))
        combined_package = "local.hyinit.startup.combined"
        combined_classes = compile_java("combined-all", {
            "combined": [write_source("combined/CombinedPlugin.java", "package " + combined_package + "; public class"
                                      " CombinedPlugin extends com.hypixel.hytale.server.core.plugin.JavaPlugin {"
                                      " public CombinedPlugin(com.hypixel.hytale.server.core.plugin.JavaPluginInit init)"
                                      " { super(init); } protected void setup() { com.hypixel.hytale.Main.hyinitMissing(); } }"),
                         write_source("combined/mixin/MixinCombined.java", "package " + combined_package + ".mixin;"
                                      ' @org.spongepowered.asm.mixin.Mixin(targets = "com.hypixel.hytale.Main", remap = false)'
                                      " public class MixinCombined { private static void combined$missing() {"
                                      " com.hypixel.hytale.Main.hyinitMixinMissing(); } }")],
            "combined-stub": [write_source("combined-stub/com/hypixel/hytale/Main.java", "package com.hypixel.hytale;"
                                           " public class Main { public static void hyinitMissing() {}"
                                           " public static void hyinitMixinMissing() {} }")]})["combined"]
        combined = output / "startup-combined.jar"
        jar(combined, combined_classes, {"Group": "LocalVerification", "Name": "Combined", "Version": "1.0.0",
                                         "Main": combined_package + ".CombinedPlugin", "Mixins": ["combined.mixins.json"]},
            {"combined.mixins.json": json.dumps({"required": True, "minVersion": "0.8", "compatibilityLevel": "JAVA_21",
                                                 "package": combined_package + ".mixin", "mixins": ["MixinCombined"]})})
        combined_warning = ("earlyplugins/combined.jar uses 1 member(s) that Hytale " + server_version + " does not have."
                            " The first is com.hypixel.hytale.Main.hyinitMissing()V, used by " + combined_package
                            + ".CombinedPlugin.")
        combined_found = [("earlyplugins/combined.jar", "CombinedPlugin", "use")]

        def combined_run(name, *flags, files=()):
            report_file = output / (name + ".json")
            code, text, marker, _ = launch(name, [(combined, "combined.jar")], files=files,
                                           arguments=[*flags, "--report", report_file], feeds=("check-mods-combined",))
            reported = json.loads(report_file.read_text()) if report_file.is_file() else {}
            warned = lines_with(text, "Hyinit/WARN")
            return {"exit": code, "stopped": marker is None and "HYINIT_STARTUP_REACHED_MAIN" not in text,
                    "plain": [line for line in warned if "Main.hyinitMissing" in line or "CombinedPlugin" in line],
                    "mixin": [line for line in warned if "hyinitMixinMissing" in line or "MixinCombined" in line],
                    "jars": reported.get("check", {}).get("mods", {}).get("jars"), "found": mod_findings(reported),
                    "calls": sorted((entry["mixin"].rsplit(".", 1)[-1], entry["member"])
                                    for entry in reported.get("changedTargets", []) if entry["kind"] == "call")}

        def plain_once(run):
            return ([combined_warning in line for line in run["plain"]] == [True] and run["found"] == combined_found
                    and run["jars"] == ["earlyplugins/combined.jar"])

        def mixin_once(run):
            return len(run["mixin"]) == 1 and run["calls"] == [("MixinCombined", "hyinitMixinMissing()V")]

        combined_runs = {
            "mods": combined_run("check-mods-combined-mods", "--check-mods"),
            "mixins": combined_run("check-mods-combined-mixins", "--check-mixins"),
            "both": combined_run("check-mods-combined-both", "--check-mixins", "--check-mods"),
            "copy": combined_run("check-mods-combined-copy", "--check-mods", files=[(combined, "mods/combined.jar")])}
        failed |= not check("check-mods-combined", all(run["exit"] == 0 and run["stopped"] for run in combined_runs.values())
                            and plain_once(combined_runs["mods"]) and not combined_runs["mods"]["mixin"]
                            and not combined_runs["mods"]["calls"]
                            and mixin_once(combined_runs["mixins"])
                            and [combined_warning.removeprefix("earlyplugins/") in line
                                 for line in combined_runs["mixins"]["plain"]] == [True]
                            and combined_runs["mixins"]["jars"] is None
                            and plain_once(combined_runs["both"]) and mixin_once(combined_runs["both"])
                            and plain_once(combined_runs["copy"]) and not combined_runs["copy"]["mixin"],
                            "runs=%s" % combined_runs)
        loud_caller = output / "startup-caller-warn.jar"
        jar(loud_caller, fingerprint_classes["caller"], {**caller_manifest, "Name": "CallerWarn", "HyinitChangedTargets": "warn"})
        quiet_caller = output / "startup-caller-compare.jar"
        jar(quiet_caller, fingerprint_classes["caller"], {**caller_manifest, "Name": "CallerCompare",
                                                          "HyinitChangedTargets": "compare"})
        quiet_split = output / "startup-split-compare.jar"
        if split_wanted:
            with zipfile.ZipFile(tampered) as source, zipfile.ZipFile(quiet_split, "w") as target:
                for entry in source.namelist():
                    target.writestr(entry, json.dumps({**split_manifest, "Name": "SplitCompare"}) if entry == "manifest.json"
                                    else source.read(entry))
        code, text, marker, _ = launch("compare-stays-quiet", [(old, "startup.jar"), (loud_caller, "caller-warn.jar"),
                                                               (quiet_caller, "caller-compare.jar"),
                                                               (quiet_split, "split-compare.jar")])
        quiet = [line for jar_name in ("caller-warn.jar", "caller-compare.jar", "split-compare.jar")
                 for line in lines_with(text, "Hyinit/WARN", jar_name) if "does not have" in line or "Hytale changed" in line]
        failed |= not check("compare-stays-quiet", code == 0 and marker == "started" and not quiet,
                            "exit=%s marker=%s change warnings=%s" % (code, marker, quiet))
        absent_class = output / "startup-absent-class.jar"
        jar(absent_class, split_classes, {**startup_manifest, "Name": "AbsentClass", "Mixins": ["absent.mixins.json"]},
            {"absent.mixins.json": json.dumps({"required": True, "minVersion": "0.8", "compatibilityLevel": "JAVA_21",
                                               "package": split_package, "mixins": ["MixinCalls", "MixinAbsent"]})})
        code, text, absent_written = None, "", None
        if wanted("write-fingerprints-missing-class"):
            code, text = run([java_home / "bin/java", "-jar", hyinit, "--write-fingerprints", absent_class,
                              "--fingerprint-server", server], output, output / "write-fingerprints-absent-class.log")
            with zipfile.ZipFile(absent_class) as source:
                absent_written = "META-INF/hyinit/fingerprints.json" in source.namelist()
        absent_error = ("startup-absent-class.jar has no Mixin class " + split_package
                        + ".MixinAbsent, which absent.mixins.json lists.")
        failed |= not check("write-fingerprints-missing-class", code != 0 and absent_error in text and not absent_written,
                            "exit=%s error named=%s written=%s" % (code, absent_error in text, absent_written))
        late_package = "local.hyinit.startup.late"
        late = output / "startup-late.jar"
        jar(late, probe, {**startup_manifest, "Name": "Late", "Mixins": ["late.mixins.json"]},
            {"late.mixins.json": json.dumps({**mixin_config, "package": late_package, "mixins": ["MixinLate"]})})
        late_plugins = [(old, "startup.jar"), (late, "late.jar")]
        failed |= not check_started("late-mixin-starts", launch("late-mixin-starts", late_plugins),
                                    configs=(mixin_package, late_package))
        code, text, marker, _ = launch("check-mixins-late", late_plugins, arguments=["--check-mixins"])
        errors = "\n".join(line for line in text.splitlines() if "Hyinit/ERROR" in line)
        missing = [value for value in ("late.jar", "com.hypixel.hytale.LateMain", "Mixin target classes failed") if value not in errors]
        failed |= not check("check-mixins-late", code == 1 and marker is None and not missing,
                            "exit=%s marker=%s missing error identities=%s" % (code, marker, missing))

        optional = output / "startup-optional.jar"
        jar(optional, probe, {**startup_manifest, "Name": "Optional", "Mixins": ["optional.mixins.json"]},
            {"optional.mixins.json": json.dumps({**mixin_config, "package": late_package, "mixins": ["MixinLate"],
                                                 "injectors": {}})})
        optional_plugins = [(old, "startup.jar"), (optional, "optional.jar")]
        code, text, marker, _ = launch("check-mixins-optional", optional_plugins, ["-Dmixin.debug.countInjections=false"],
                                       arguments=["--check-mixins"])
        failed |= not check("check-mixins-optional", code == 0 and marker is None and "Mixin target classes loaded" in text,
                            "exit=%s marker=%s" % (code, marker))
        code, text, marker, _ = launch("check-mixins-count", optional_plugins, arguments=["--check-mixins"])
        errors = "\n".join(line for line in text.splitlines() if "Hyinit/ERROR" in line)
        missing = [value for value in ("optional.jar", "com.hypixel.hytale.LateMain", "Mixin target classes failed")
                   if value not in errors]
        named = "methodThatDoesNotExist" in text
        failed |= not check("check-mixins-count", code == 1 and marker is None and not missing and named,
                            "exit=%s marker=%s missing error identities=%s injector named=%s"
                            % (code, marker, missing, named))

        lenient = output / "startup-lenient.jar"
        jar(lenient, probe, {**startup_manifest, "Name": "Lenient", "Mixins": ["lenient.mixins.json"]},
            {"lenient.mixins.json": json.dumps({**mixin_config, "required": False, "package": late_package,
                                                "mixins": ["MixinLate"]})})
        lenient_report = output / "check-mixins-not-applied.json"
        code, text, marker, _ = launch("check-mixins-not-applied", [(old, "startup.jar"), (lenient, "lenient.jar")],
                                       arguments=["--check-mixins", "--report", lenient_report])
        last = (text.rstrip().splitlines() or [""])[-1]
        reported = json.loads(lenient_report.read_text()) if lenient_report.is_file() else {}
        summary = [line for line in text.splitlines() if "lenient.jar: " in line and "1 Mixin not applied" in line]
        failed |= not check("check-mixins-not-applied", code == 1 and marker is None and "Hyinit/ERROR" in last
                            and "1 Mixin(s) of optional configs could not be applied and were skipped: "
                            + late_package + ".MixinLate" in last and len(summary) == 1
                            and text.count("methodThatDoesNotExist") >= 1
                            and [entry.get("mixin") for entry in reported.get("check", {}).get("notApplied", [])]
                            == [late_package + ".MixinLate"]
                            and reported.get("check", {}).get("result") == "failed",
                            "exit=%s marker=%s last line=%s summary=%s report=%s"
                            % (code, marker, last, summary, reported.get("check", {}).get("notApplied")))

        code, text = None, ""
        if wanted("server-several"):
            several = output / "server-several"
            several.mkdir()
            for name in ("server-a.jar", "server-b.jar"):
                jar(several / name, None, None, {"manifests.json": "{}"})
            code, text = run([java_home / "bin/java", "-Xmx512m", "-jar", hyinit, "--check-mixins"], several,
                             several / "runtime.log")
        errors = "\n".join(line for line in text.splitlines() if "Hyinit/ERROR" in line)
        missing = [value for value in ("server-a.jar", "server-b.jar", "--server-jar") if value not in errors]
        failed |= not check("server-several", code == 1 and not missing, "exit=%s missing error identities=%s" % (code, missing))

        code, text = None, ""
        if wanted("server-renamed"):
            renamed = output / "server-renamed"
            renamed.mkdir()
            (renamed / "server.jar").symlink_to(server)
            (renamed / "server-link.jar").symlink_to(renamed / "server.jar")
            code, text = run([java_home / "bin/java", "-Xmx512m", "-jar", hyinit, "--check-mixins"], renamed,
                             renamed / "runtime.log")
        failed |= not check("server-renamed", code == 0 and "Mixin target classes loaded" in text, "exit=%s" % code)

        def link_or_copy(source, target):
            try:
                os.link(source, target)
            except OSError:
                shutil.copyfile(source, target)

        if os.name == "nt":
            skip("server-path-non-bmp", "the Windows java launcher reads argv in the ANSI code page")
        elif wanted("server-path-non-bmp"):
            non_bmp = output / "server-path-non-bmp"
            (non_bmp / "server-\U0001F600").mkdir(parents=True)
            (non_bmp / "cwd").mkdir()
            link_or_copy(server, non_bmp / "server-\U0001F600/Server.jar")
            started = subprocess.run([str(java_home / "bin/java"), "-Xmx512m", "-jar", str(hyinit), "--server-jar",
                                      "../server-\U0001F600/Server.jar", "--check-mixins"], cwd=non_bmp / "cwd",
                                     env=dict(ENV, LC_ALL="C.UTF-8"), stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                     timeout=args.timeout)
            (non_bmp / "runtime.log").write_bytes(started.stdout)
            code, text = started.returncode, started.stdout.decode(errors="replace")
            thrown = [line for line in text.splitlines() if "Exception" in line]
            noted = any("Hyinit/INFO" in line and "Cannot add Server.jar" in line for line in text.splitlines())
            warned = [line for line in text.splitlines() if "Hyinit/WARN" in line]
            failed |= not check("server-path-non-bmp", code == 0 and "Mixin target classes loaded" in text and noted
                                and not warned and not thrown,
                                "exit=%s system class path info=%s warnings=%s exceptions=%s"
                                % (code, noted, warned[:3], thrown[:3]))

        code, text = None, ""
        if wanted("class-path-start"):
            class_path = output / "class-path-start"
            class_path.mkdir()
            code, text = run([java_home / "bin/java", "-Xmx512m", "-cp", hyinit, "cc.irori.hyinit.Main", "--server-jar",
                              server, "--check-mixins"], class_path, class_path / "runtime.log")
        noted = any("Hyinit/INFO" in line and "Cannot add" in line for line in text.splitlines())
        warned = [line for line in text.splitlines() if "Hyinit/WARN" in line]
        failed |= not check("class-path-start", code == 0 and "Mixin target classes loaded" in text and noted and not warned,
                            "exit=%s system class path info=%s warnings=%s" % (code, noted, warned[:3]))

        code, text = None, ""
        if wanted("class-path-other-server"):
            other_server = output / "class-path-other-server"
            other_server.mkdir()
            jar(other_server / "old-server.jar", None, None, {"com/hypixel/hytale/Main.class": b"\xca\xfe\xba\xbe"})
            code, text = run([java_home / "bin/java", "-Xmx512m", "-cp",
                              os.pathsep.join(map(str, (hyinit, other_server / "old-server.jar"))),
                              "cc.irori.hyinit.Main", "--server-jar", server, "--check-mixins"], other_server,
                             other_server / "runtime.log")
        noted = any("Hyinit/INFO" in line and "already holds another copy" in line and "old-server.jar" in line
                    for line in text.splitlines())
        failed |= not check("class-path-other-server", code == 0 and noted, "exit=%s other copy info=%s" % (code, noted))

        latin1 = output / "hyinit-path-latin1"
        locale_dir = latin1 / "locale"
        locale_dir.mkdir(parents=True)
        locale_env = dict(ENV, LOCPATH=str(locale_dir), LC_ALL="en_US.ISO-8859-1")
        encoding = ""
        if wanted("hyinit-path-latin1") and shutil.which("localedef"):
            run(["localedef", "-i", "en_US", "-f", "ISO-8859-1", locale_dir / "en_US.ISO-8859-1"], latin1,
                latin1 / "localedef.log")
            settings = subprocess.run([str(java_home / "bin/java"), "-XshowSettings:properties", "-version"],
                                      env=locale_env, capture_output=True, text=True, timeout=args.timeout)
            encoding = "".join(line.split("=", 1)[1].strip() for line in settings.stderr.splitlines()
                               if line.strip().startswith("sun.jnu.encoding"))
        if encoding == "ISO-8859-1":
            latin1_jar = os.fsencode(latin1) + b"/dir-\xe9/Hyinit.jar"
            os.makedirs(os.path.dirname(latin1_jar))
            shutil.copyfile(os.fsencode(hyinit), latin1_jar)
            started = subprocess.run([os.fsencode(java_home / "bin/java"), b"-jar", latin1_jar, b"--version"],
                                     env=locale_env, capture_output=True, timeout=args.timeout)
            (latin1 / "runtime.log").write_bytes(started.stdout + started.stderr)
            failed |= not check("hyinit-path-latin1", started.returncode == 0 and started.stdout.startswith(b"Hyinit "),
                                "exit=%s output=%r" % (started.returncode, (started.stdout + started.stderr)[-300:]))
        else:
            skip("hyinit-path-latin1", "no en_US.ISO-8859-1 locale (localedef missing or failed)")

        class_loader_urls = "com/hypixel/hytale/plugin/early/ClassLoaderUrls.class"
        with zipfile.ZipFile(server) as server_zip:
            early_supported = class_loader_urls in server_zip.namelist()
        for name, early_plugin in (("path-exclamation-mark", False), ("path-exclamation-mark-early-plugin", True)):
            if early_plugin and not early_supported:
                result["phases"][name] = {"status": "not-run", "detail": "this Hytale cannot start from such a path"}
                if wanted(name):
                    print(name + ": not run - this Hytale cannot start from such a path", flush=True)
                continue
            version_code, version_text, code, text, marker = 0, "Hyinit ", None, "", None
            if wanted(name):
                runtime = output / name / "My Server!"
                (runtime / "earlyplugins").mkdir(parents=True)
                (runtime / "earlyplugins/startup.jar").write_bytes(old.read_bytes())
                own_hyinit = runtime / ("earlyplugins/hyinit.jar" if early_plugin else "Hyinit.jar")
                own_hyinit.write_bytes(hyinit.read_bytes())
                link_or_copy(server, runtime / "HytaleServer.jar")
                command = [java_home / "bin/java", "-Xmx512m", "-jar"]
                if early_plugin:
                    command += ["HytaleServer.jar"]
                else:
                    version_code, version_text = run(command + ["Hyinit.jar", "--version"], runtime,
                                                     runtime / "version.log")
                    command += ["Hyinit.jar", "--server-jar", "HytaleServer.jar"]
                code, text = run(command + ["--accept-early-plugins", "--disable-sentry"], runtime,
                                 runtime / "runtime.log")
                started = runtime / "startup-result.txt"
                marker = started.read_text().strip() if started.is_file() else None
            warned = lines_with(text, "Hyinit/WARN", "java.util.logging was set up")
            failed |= not check(name, version_code == 0 and version_text.startswith("Hyinit ") and code == 0
                                and marker == "started" and not warned,
                                "version exit=%s exit=%s marker=%s log manager warnings=%s"
                                % (version_code, code, marker, warned))

        def start_server(name, early_plugin, extra_plugins=()):
            runtime = output / name
            if not wanted(name):
                return runtime, runtime / "server dir/Server copy.jar", runtime / "class-load.log", ""
            transformer_name = "local.hyinit.transformer.Passthrough"
            (runtime / "earlyplugins").mkdir(parents=True)
            jar(runtime / "earlyplugins/transformer.jar", classes["transformer"],
                {"Group": "LocalVerification", "Name": "Transformer", "Version": "1.0.0", "Main": transformer_name},
                {"META-INF/services/com.hypixel.hytale.plugin.early.ClassTransformer": transformer_name + "\n"})
            jar(runtime / "earlyplugins/copied.jar", classes["copied"],
                {"Group": "LocalVerification", "Name": "Copied", "Version": "1.0.0", "Main": "local.hyinit.copied.CopiedPlugin"})
            (runtime / "mods").mkdir()
            (runtime / "mods/copied.jar").write_bytes((runtime / "earlyplugins/copied.jar").read_bytes())
            jar(runtime / "mods/badmanifest.jar", None, None, {"manifest.json": "{not json"})
            for target, group, service in extra_plugins:
                jar(runtime / "earlyplugins" / target, classes[group],
                    {"Group": "LocalVerification", "Name": group.capitalize(), "Version": "1.0.0"},
                    {"META-INF/services/com.hypixel.hytale.plugin.early.ClassTransformer": service + "\n"})
            (runtime / "server dir").mkdir()
            started_server = runtime / "server dir/Server copy.jar"
            link_or_copy(server, started_server)
            class_log = runtime / "class-load.log"
            jvm = [java_home / "bin/java", "-Xmx1g", "-XX:ActiveProcessorCount=2",
                   "-Xlog:class+load=debug:file=" + str(class_log) + ":tid:filecount=0"]
            if early_plugin:
                (runtime / "earlyplugins/hyinit.jar").write_bytes(hyinit.read_bytes())
                command = jvm + ["-jar", started_server]
            else:
                command = jvm + ["-jar", hyinit, "--server-jar", started_server]
            code, text = run(command + ["--accept-early-plugins", "--disable-sentry"], runtime, runtime / "runtime.log")
            return runtime, started_server, class_log, text

        runtime, started_server, class_log, text = start_server("server-start", False)
        class_lines = class_log.read_text(errors="replace").splitlines() if class_log.is_file() else []

        def class_source(message):
            source = message.rpartition(" source: ")[2]
            if source.startswith("jar:"):
                source = source[len("jar:"):].removesuffix("!/")
            return url2pathname(source[len("file:"):]) if source.startswith("file:") else None

        loading, server_classes, app_defined = {}, 0, []
        for line in class_lines:
            tid, _, message = line.partition("]")
            if " source: " in message and class_source(message) == str(started_server):
                loading[tid] = message.split()[0]
                server_classes += 1
            elif " klass: " in message and tid in loading:
                name = loading.pop(tid)
                if "AppClassLoader" in message:
                    app_defined.append(name)
        problems = [line for line in text.splitlines() if any(token in line for token in (
            "Hyinit/ERROR", "InvalidInjectionException", "Critical injection failure", "MixinApplyError",
            "NoSuchMethodError", "NoClassDefFoundError", "ClassCastException", "LinkageError",
            "Tried to load duplicate plugin"))]
        reached = "Loading pending classpath plugins!" in text
        logs = [path.read_text(errors="replace") for path in (runtime / "logs").rglob("*.log")]
        replayed = any("Mixin config(s)" in log and "FINE] [Hyinit]" not in log and "FINEST] [Hyinit]" not in log
                       for log in logs)
        traced = any("Ignoring badmanifest.jar" in log and "\tat " in log for log in logs)
        printed = sum("Mixin config(s)" in line for line in text.splitlines())
        skipped = any("identical copy" in line and "copied.jar" in line for line in text.splitlines())
        system = re.findall(r"HYINIT_SYSTEM_LOADER server=\w+ resources=\d+", text)
        pool = re.findall(r"HYINIT_COMMON_POOL parallelism=\d+ handler=\w+", text)
        failed |= not check("server-start", reached and replayed and traced and printed == 1 and skipped and not problems
                            and system == ["HYINIT_SYSTEM_LOADER server=true resources=1"] and server_classes > 0
                            and not app_defined and pool == ["HYINIT_COMMON_POOL parallelism=7 handler=none"],
                            "reached plugin loading=%s launcher lines in log file=%s launcher stack trace in log file=%s"
                            " launcher lines on console=%s identical mods copy skipped=%s system loader view=%s"
                            " server classes loaded=%s server classes defined by the app loader=%s common pool=%s"
                            " problems=%s"
                            % (reached, replayed, traced, printed, skipped, system, server_classes, app_defined[:5],
                               pool, problems[:3]))

        def started_view(runtime, started_server, class_log, text):
            app_defined = []
            loading = {}
            lines = class_log.read_text(errors="replace").splitlines() if class_log.is_file() else []
            for line in lines:
                tid, _, message = line.partition("]")
                if " source: " in message and class_source(message) == str(started_server):
                    loading[tid] = message.split()[0]
                elif " klass: " in message and tid in loading:
                    name = loading.pop(tid)
                    if "AppClassLoader" in message and name.startswith("com.hypixel.hytale.logger."):
                        app_defined.append(name)
            return {"reached": "Loading pending classpath plugins!" in text,
                    "pool": re.findall(r"HYINIT_COMMON_POOL parallelism=\d+ handler=\w+", text),
                    "system": re.findall(r"HYINIT_SYSTEM_LOADER server=\w+ resources=\d+", text),
                    "pool warnings": len(lines_with(text, "Hyinit/WARN", "HytaleUncaughtExceptionHandler")),
                    "system class path lines": len([line for line in text.splitlines() if "Hyinit/" in line and (
                        "Cannot add" in line or "already holds another copy" in line)]),
                    "logger classes defined by the app loader": app_defined[:5]}

        early = started_view(*start_server("server-start-early-plugin", True))
        failed |= not check("server-start-early-plugin", early["reached"] and early["pool"]
                            and set(early["pool"]) == {"HYINIT_COMMON_POOL parallelism=7 handler=none"}
                            and early["system"] and set(early["system"]) == {"HYINIT_SYSTEM_LOADER server=true resources=1"}
                            and early["system class path lines"] == 0 and early["pool warnings"] == 0
                            and not early["logger classes defined by the app loader"], str(early))

        moved_start = start_server("server-start-pool-fallback", False, [("mover.jar", "mover", "local.hyinit.mover.Mover")])
        moved = started_view(*moved_start)
        moved["stopped"] = bool(lines_with(moved_start[3], "Hyinit/ERROR"))
        pool_warning = lines_with(moved_start[3], "Hyinit/WARN", "Hyinit could not patch HytaleUncaughtExceptionHandler: the common pool")
        failed |= not check("server-start-pool-fallback", moved["reached"] and not moved["stopped"]
                            and len(pool_warning) == 1 and not moved["logger classes defined by the app loader"],
                            str(moved))

        if only_case is not None and only_case not in result["phases"]:
            raise RuntimeError("--only " + only_case + " names no check")
        result["status"] = "failed" if failed or unallowed_skips else "passed"
        return 1 if failed or unallowed_skips else 0
    except Exception as failure:
        result.update(status="failed", error=str(failure))
        print(str(failure), file=sys.stderr, flush=True)
        return 1
    finally:
        (output / "result.json").write_text(json.dumps(result, indent=2) + "\n")


if __name__ == "__main__":
    raise SystemExit(main())
