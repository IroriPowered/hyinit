import argparse
import json
import os
from pathlib import Path
import shutil
import sys
import zipfile

from verify_common import EXE, digest, runner

MODES = ("launcher", "early-plugin", "drop-in", "check-mixins")
PLUGIN_JAR = "FeaturesPlugin.jar"
PSEUDO_WARNING = "[Hyinit/WARN] Catching java.lang.ClassNotFoundException: com/hypixel/hytale/structure/DoesNotExist"
NEGATIVE = {
    "FeaturesNegative.jar": {
        "launcher": (1, [["[Hyinit/ERROR] Mixin transformation of com.hypixel.hytale.LateMain failed (applied by FeaturesNegative.jar"],
                         ["InjectionError: Critical injection failure: Callback method negative$neverMatches", "(0/1) succeeded"]]),
        "check-mixins": (1, [["InvalidInjectionException Injection validation failed: Callback method negative$neverMatches",
                              "expected 1 invocation(s) but 0 succeeded"],
                             ["[Hyinit/INFO] FeaturesNegative.jar: 0 of 1 targets loaded"],
                             ["[Hyinit/ERROR] 1 of ", " Mixin target classes failed: com.hypixel.hytale.LateMain"]]),
    },
    "FeaturesExpect.jar": {
        "launcher": (0, [["HYINIT_NEGATIVE_EXPECT_RAN"]]),
        "check-mixins": (1, [["InvalidInjectionException Injection validation failed: Callback method negative$expectTwo",
                              "expected 2 invocation(s) but 1 succeeded"],
                             ["[Hyinit/INFO] FeaturesExpect.jar: 0 of 1 targets loaded"],
                             ["[Hyinit/ERROR] 1 of ", " Mixin target classes failed: com.hypixel.hytale.LateMain"]]),
    },
    "FeaturesAllow.jar": {
        "launcher": (1, [["[Hyinit/ERROR] Mixin transformation of com.hypixel.hytale.LateMain failed (applied by FeaturesAllow.jar"],
                         ["InjectionError: Critical injection failure: Callback method negative$allowOne", "2 succeeded of 1 allowed"]]),
        "check-mixins": (1, [["InjectionError: Critical injection failure: Callback method negative$allowOne", "2 succeeded of 1 allowed"],
                             ["[Hyinit/INFO] FeaturesAllow.jar: 0 of 1 targets loaded"],
                             ["[Hyinit/ERROR] 1 of ", " Mixin target classes failed: com.hypixel.hytale.LateMain"]]),
    },
}
EXPECTED_TARGETS = sorted([
    "com.hypixel.hytale.LateMain",
    "com.hypixel.hytale.codec.validation.Validator",
    "com.hypixel.hytale.codec.validation.Validator$1",
    "com.hypixel.hytale.common.plugin.PluginIdentifier",
    "com.hypixel.hytale.common.semver.Semver",
    "com.hypixel.hytale.common.semver.SemverComparator$ComparisonType",
    "com.hypixel.hytale.common.semver.SemverRange",
    "com.hypixel.hytale.common.semver.SemverSatisfies",
    "com.hypixel.hytale.common.util.ArrayUtil",
    "com.hypixel.hytale.common.util.BitUtil",
    "com.hypixel.hytale.common.util.ExceptionUtil",
    "com.hypixel.hytale.common.util.FormatUtil",
    "com.hypixel.hytale.common.util.ListUtil",
    "com.hypixel.hytale.common.util.MapUtil",
    "com.hypixel.hytale.common.util.NetworkUtil",
    "com.hypixel.hytale.common.util.StringCompareUtil",
    "com.hypixel.hytale.common.util.StringUtil",
    "com.hypixel.hytale.common.util.StringUtil$MatchType",
    "com.hypixel.hytale.math.util.MathUtil",
    "local.hyinit.features.core.target.ArgsTarget",
])


def build(fixtures, hyinit, server, java_home, output, run):
    classes = output / "classes"
    classes.mkdir()
    sources = sorted(fixtures.rglob("*.java"))
    code, text = run([java_home / "bin/javac", "-J-Xmx512m", "--release", "25", "-proc:none", "-g", "-parameters",
                      "-cp", os.pathsep.join(map(str, (hyinit, server))), "-d", classes, *sources],
                     output, output / "compile.log")
    if code:
        raise RuntimeError("Compilation failed: " + text[-12000:])
    configs = {path.name: path for path in fixtures.rglob("*.mixins.json")}
    jars = {}
    for manifest_path in sorted(fixtures.rglob("manifest.json")):
        manifest = json.loads(manifest_path.read_text())
        jar_path = output / (manifest["Name"] + ".jar")
        packages = [package.replace(".", "/") + "/" for package in manifest.pop("FixturePackages")]
        excluded = [package.replace(".", "/") + "/" for package in manifest.pop("FixtureExcludedPackages", [])]
        with zipfile.ZipFile(jar_path, "w", compression=zipfile.ZIP_DEFLATED) as jar:
            for path in sorted(classes.rglob("*.class")):
                name = path.relative_to(classes).as_posix()
                if any(name.startswith(package) for package in packages) \
                        and not any(name.startswith(package) for package in excluded):
                    jar.write(path, name)
            for config in manifest.get("Mixins", []):
                jar.writestr(config, configs[config].read_text())
            jar.writestr("manifest.json", json.dumps(manifest))
        jars[jar_path.name] = jar_path
    return jars


def boot(mode, jars, hyinit, server, java_home, runtime, run):
    plugins = runtime / "earlyplugins"
    plugins.mkdir(parents=True)
    for path in jars:
        shutil.copy2(path, plugins / path.name)
    flags = ["--accept-early-plugins", "--disable-sentry"]
    if mode == "early-plugin":
        shutil.copy2(hyinit, plugins / "Hyinit.jar")
        launch = ["-jar", server, *flags]
    elif mode == "drop-in":
        shutil.copy2(hyinit, runtime / "HytaleServer.jar")
        shutil.copy2(server, runtime / "HytaleServer-original.jar")
        launch = ["-jar", runtime / "HytaleServer.jar", *flags]
    elif mode == "check-mixins":
        launch = ["-jar", hyinit, "--server-jar", server, *flags, "--check-mixins", "--report", runtime / "report.json"]
    else:
        launch = ["-jar", hyinit, "--server-jar", server, *flags]
    return run([java_home / "bin/java", "-Xmx768m", "-XX:ActiveProcessorCount=2", "-Djava.awt.headless=true",
                *launch], runtime, runtime / "runtime.log")


def main():
    parser = argparse.ArgumentParser(description="Run every Mixin and MixinExtras feature fixture through the real Hyinit launcher.")
    parser.add_argument("--hyinit-jar", required=True, type=Path)
    parser.add_argument("--server-jar", required=True, type=Path)
    parser.add_argument("--java-home", required=True, type=Path)
    parser.add_argument("--output-dir", required=True, type=Path)
    parser.add_argument("--mode", choices=MODES, action="append")
    parser.add_argument("--timeout", type=int, default=120)
    args = parser.parse_args()
    hyinit, server = args.hyinit_jar.resolve(), args.server_jar.resolve()
    java_home, output = args.java_home.resolve(), args.output_dir.resolve()
    for path in (hyinit, server, java_home / ("bin/java" + EXE), java_home / ("bin/javac" + EXE)):
        if not path.is_file():
            parser.error("Required file not found: " + str(path))
    output.mkdir(parents=True, exist_ok=False)
    result = {"status": "running", "hyinitSha256": digest(hyinit), "serverSha256": digest(server), "modes": {}}
    run = runner(args.timeout)
    failed = False
    try:
        fixtures = Path(__file__).resolve().parent / "local-verification/features"
        jars = build(fixtures, hyinit, server, java_home, output, run)
        main_jars = [path for name, path in jars.items() if name not in NEGATIVE and name != PLUGIN_JAR]
        cases = [(mode, mode, main_jars) for mode in args.mode or MODES]
        cases += [("plugin-" + mode, mode, [jars[PLUGIN_JAR]]) for mode in args.mode or MODES if mode != "check-mixins"]
        cases += [("negative-" + name.removesuffix(".jar") + "-" + mode, mode, [jars[name]])
                  for name in NEGATIVE for mode in ("launcher", "check-mixins") if mode in (args.mode or MODES)]
        for case, mode, case_jars in cases:
            runtime = output / case
            code, text = boot(mode, case_jars, hyinit, server, java_home, runtime, run)
            if case.startswith("negative-"):
                expected_code, groups = NEGATIVE[case_jars[0].name][mode]
                log = text.splitlines()
                missing = [" ... ".join(group) for group in groups
                           if not any(all(needle in line for needle in group) for line in log)]
                passed = code == expected_code and not missing
                result["modes"][case] = {"status": "passed" if passed else "failed", "exitCode": code,
                                         "expectedExitCode": expected_code, "missing": missing}
                if not passed:
                    result["modes"][case]["log"] = text[-6000:]
            elif case.startswith("plugin-"):
                lines = (runtime / "features-plugin.txt").read_text().splitlines() \
                    if (runtime / "features-plugin.txt").is_file() else []
                checks = dict(line.split("\t", 1) for line in lines if "\t" in line)
                failures = {check: status for check, status in checks.items() if status != "PASS"}
                passed = code == 0 and "plugin.duck.cast" in checks and not failures
                result["modes"][case] = {"status": "passed" if passed else "failed", "exitCode": code,
                                         "checks": checks, "failures": failures}
                if not checks:
                    result["modes"][case]["log"] = text[-6000:]
            elif mode == "check-mixins":
                report = runtime / "report.json"
                data = json.loads(report.read_text()) if report.is_file() else {}
                check = data.get("check", {})
                targets = sorted({target for config in data.get("configs", [])
                                  if not config.get("name", "").startswith("_hyinit")
                                  for target in config.get("targets", [])})
                passed = code == 0 and targets == EXPECTED_TARGETS and not check.get("failed") \
                    and not check.get("notFound") and not check.get("notPrepared") and not check.get("notApplied") \
                    and PSEUDO_WARNING in text
                result["modes"][case] = {"status": "passed" if passed else "failed", "exitCode": code,
                                         "check": {key: check.get(key) for key in (
                                             "targets", "loaded", "failed", "notFound", "notPrepared", "notApplied",
                                             "warnings", "result")},
                                         "missingTargets": sorted(set(EXPECTED_TARGETS) - set(targets)),
                                         "extraTargets": sorted(set(targets) - set(EXPECTED_TARGETS))}
                if not passed:
                    result["modes"][case]["log"] = text[-6000:]
            else:
                lines = (runtime / "features-result.txt").read_text().splitlines() \
                    if (runtime / "features-result.txt").is_file() else []
                checks = dict(line.split("\t", 1) for line in lines if "\t" in line)
                log = text.splitlines()
                warning = next((index for index, line in enumerate(log) if PSEUDO_WARNING in line), None)
                checks["structure.pseudo.missing-warning"] = "PASS" if warning is not None \
                    and warning + 2 < len(log) and log[warning + 2].startswith("\tat ") \
                    else "FAIL no WARN with stack trace for the missing @Pseudo target"
                failures = {check: status for check, status in checks.items() if status != "PASS"}
                passed = code == 0 and bool(checks) and not failures and "HYINIT_FEATURES_DONE" in text
                result["modes"][case] = {"status": "passed" if passed else "failed", "exitCode": code,
                                         "checks": checks, "failures": failures}
                if not lines:
                    result["modes"][case]["log"] = text[-6000:]
            failed |= not passed
            print(case + ": " + result["modes"][case]["status"], flush=True)
            for check, status in result["modes"][case].get("failures", {}).items():
                print("  " + check + ": " + status, flush=True)
            for needle in result["modes"][case].get("missing", []):
                print("  missing: " + needle, flush=True)
        result["status"] = "failed" if failed else "passed"
        return 1 if failed else 0
    except Exception as failure:
        result.update(status="failed", error=str(failure))
        print(str(failure), file=sys.stderr, flush=True)
        return 1
    finally:
        (output / "result.json").write_text(json.dumps(result, indent=2) + "\n")


if __name__ == "__main__":
    sys.exit(main())
