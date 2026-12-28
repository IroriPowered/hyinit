---
title: "Diagnostics reference"
order: 3
published: true
---

`cc.irori.hyinit.shared.HyinitDiagnostics` is a read-only API for plugins and tools. It uses JDK types and needs no Hyinit compile dependency.

## Finding the class

Use your plugin's class loader. The system loader finds the API only in `-jar` mode.

```java
Class<?> api = Class.forName("cc.irori.hyinit.shared.HyinitDiagnostics", false, MyPlugin.class.getClassLoader());
```

`ClassNotFoundException` means Hyinit is absent. The system property `hyinit.version` also signals Hyinit. Other Hyinit classes are internal and may change.

## Methods

All methods are `public static` and thread-safe. They never throw, read files, load classes or wait for class loading. Results are unmodifiable copies.

| Method | Returns |
| --- | --- |
| `int apiVersion()` | `3` |
| `Map<String, Object> snapshot()` | The [snapshot](#snapshot) |
| `List<Map<String, String>> mixinsFor(String className, String methodName)` | [Mixin entries](#mixin-entries) across overloads, empty if untouched |
| `List<Map<String, String>> mixinsFor(String className, String methodName, String descriptor)` | Entries for one overload or all if `descriptor` is `null`, empty if untouched |
| `Map<String, Map<String, List<Map<String, String>>>> methodMap()` | Recorded methods and entries by class, excluding untouched classes |
| `String hytaleVersion()` | Version used by [`@IfHytale`](/mod/hyinit/conditions-and-manifest-reference#version-ranges), or `null` if unknown |
| `boolean hytaleVersionMatches(String range)` | `@IfHytale(range)` including pre-releases, `true` for empty ranges and `false` for invalid ranges or unknown versions |
| `boolean mixinApplied(String mixinClass)` | Whether a listed Mixin passed class conditions and was not refused for every target |
| `String comparedBaseline(String pluginId)` | Common [fingerprint baseline](/mod/hyinit/conditions-and-manifest-reference#changed-hytale-methods) for the plugin's JARs, or `null` |
| `Map<String, List<Map<String, String>>> changedMixins(String pluginId)` | [Changed targets](#changed-targets) by Mixin class, empty if none were recorded or `null` on an internal error |

`className` accepts binary names like `a.b.Outer$Inner` or `/`-separated internal names. `descriptor` is a JVM method descriptor like `(FLjava/lang/Object;)V`.

From a config plugin's `onLoad`:

- `mixinApplied` reports `true` for plugin refusals until the first Mixin applies. Hyinit asks `shouldApplyMixin` twice, so return the same answer each time.
- Both `pluginId` methods take `Group:Name`. `comparedBaseline` needs at least one [check](#fingerprint-checks). All checks must share a baseline, `status` of `compared` and `usedMembers` of `checked`.
- An empty `changedMixins` result means unchanged only if `comparedBaseline` is not `null`. A `null` result means an internal error, logged in [problems](#problems).

Hyinit populates `sources`, `hytaleVersion`, `changedTargets`, `fingerprintChecks` and `conditionSkips` before config preparation for use in `onLoad` and `shouldApplyMixin`. `configs` and `methodMap` fill as classes load.

## Snapshot

| Key | Type | Meaning |
| --- | --- | --- |
| `apiVersion` | Integer | `3` |
| `hyinitVersion` | String | Hyinit version |
| `launchMode` | String | `launcher` for `-jar` or `earlyPlugin` |
| `mixinVersion` | String | Bundled Mixin version, such as `0.8.7` |
| `fabricMixinVersion` | String | Highest supported Fabric Mixin compatibility level, such as `0.17.5` |
| `mixinExtrasVersion` | String | Bundled MixinExtras version, such as `0.5.5` |
| `hytaleVersion` | String | Server JAR `Implementation-Version`, or `null` |
| `sources` | List of Map | One [source](#sources) per loaded early-plugin JAR |
| `configs` | List of Map | One [config](#configs) per registered Mixin config |
| `conditionSkips` | List of Map | [Removed Mixins, handlers and fields](#condition-skips), excluding config plugin refusals |
| `changedTargets` | List of Map | One [changed target](#changed-targets) per changed or missing member of a checked JAR |
| `fingerprintChecks` | List of Map | One [fingerprint check](#fingerprint-checks) per checked JAR |
| `problems` | List of Map | [Warnings and errors](#problems) since startup |
| `problemsOmitted` | Long | Count of problems dropped past the 1000 cap |
| `classesTransformed` | Long | Classes passed to Mixin |
| `transformNanos` | Long | Total Mixin transform time, in nanoseconds |
| `mixinTargetClasses` | Long | Classes with at least one recorded Mixin method |
| `bootstrapMillis` | Long | Milliseconds from Hyinit start to Hytale `main` |

Keys not yet known hold `null`.

### Sources

Hyxin, Ignite, other Hyinit JARs, identical copies and unreadable JARs appear only in [problems](#problems).

| Key | Type | Meaning |
| --- | --- | --- |
| `file` | String | JAR filename |
| `pluginId` | String | `Group:Name` from `manifest.json`, or `null` |
| `version` | String | `Version` from `manifest.json`, or `null` |
| `hasMain` | Boolean | Declares a native plugin `Main` |
| `mixinsSkipped` | Boolean | Disabled at startup, so Mixins were skipped |
| `mixinCompatibility` | String | Declared `HyinitMixinCompatibility`, or `null` |
| `sha256` | String | Lowercase hex SHA-256 of the JAR, or `null` if unreadable |
| `configs` | List of String | Registered Mixin config names from this JAR |

### Configs

| Key | Type | Meaning |
| --- | --- | --- |
| `name` | String | Resource name allowing `/`, with aliases like `other.jar!/name.mixins.json` for renamed duplicates, suffixed `#2` or higher if JAR filenames also match |
| `source` | String | JAR filename, or the Hyinit JAR for Hyinit's own configs |
| `mixinPackage` | String | Mixin package |
| `mixins` | List of String | Mixin class names, or `null` if unreadable |
| `targets` | List of String | Target class names |
| `compatibility` | String | Applied Fabric Mixin compatibility level |
| `priority` | Integer | Config priority |
| `required` | Boolean | `"required"` in the config |

### Condition skips

| Key | Type | Meaning |
| --- | --- | --- |
| `mixin` | String | Mixin class name |
| `method` | String | Removed method name, or `null` |
| `field` | String | Removed field name, or `null` |
| `source` | String | JAR filename |
| `kind` | String | `condition` |
| `condition` | String | `@IfHytale <range>`, `@IfPlugin <Group:Name> [<range>]` or `@UnlessPlugin <Group:Name> [<range>]` |

### Changed targets

Includes JARs with [`HyinitChangedTargets`](/mod/hyinit/conditions-and-manifest-reference#changed-hytale-methods) or all JARs with `--check-mixins`. Shipping fingerprints alone adds nothing. Check [fingerprintChecks](#fingerprint-checks) before trusting an empty list. `--check-mods` findings appear only in the [report](#report-file) under `check.mods`.

| Key | Type | Meaning |
| --- | --- | --- |
| `jar` | String | JAR filename |
| `mixin` | String | Mixin class using the member |
| `class` | String | Hytale class of the member |
| `member` | String | `name(descriptor)` or `name:descriptor`, or `null` for a missing class or a Mixin absent from the baseline |
| `kind` | String | `method`, `field`, `at` for [`@At` targets](/mod/hyinit/conditions-and-manifest-reference#changed-hytale-methods), `call` for used members or `shadow` for `@Shadow` |
| `status` | String | `changed`, `missing` or `unverified` |
| `baseline` | String | Compared baseline Hytale version, or `null` for `call` and `shadow` |
| `pluginId` | String | Manifest `Group:Name` matched by `changedMixins`, or `null` |

### Fingerprint checks

| Key | Type | Meaning |
| --- | --- | --- |
| `jar` | String | JAR filename |
| `pluginId` | String | `Group:Name` from `manifest.json`, or `null` |
| `status` | String | `compared`, `notShipped` or `failed` |
| `baseline` | String | Compared baseline Hytale version, or `null` if no baseline was compared |
| `usedMembers` | String | `checked` if the used-member and `@Shadow` check ran, else `failed` |
| `detail` | String | Logged failure warnings, or `null` |

Complete `method`, `field` and `at` entries require `status` of `compared`. Complete `call` and `shadow` entries require `usedMembers` of `checked`. Missing JARs were not checked.

### Problems

| Key | Type | Meaning |
| --- | --- | --- |
| `level` | String | `warn` or `error` |
| `message` | String | Logged message with filenames in place of paths |
| `source` | String | Blamed JAR filename, or `null` |
| `detail` | String | Cause chain exception types and messages on one line, or `null` |
| `stackTrace` | String | `printStackTrace` format with filenames in place of paths, or `null` |

Only the first 50 problems with exceptions keep `stackTrace`. Each exception keeps up to 64 frames, then `... N frames not kept`.

For `--check-mods`, `message` uses relative paths like `mods/foo.jar`.

Problems include Hyinit's warnings and errors, skipped optional Mixins and Mixin warnings or errors with exceptions. Each failure appears once.

## Mixin entries

| Key | Meaning |
| --- | --- |
| `mixin` | Mixin class name |
| `config` | Owning Mixin config name, or `null` |
| `source` | JAR filename, or `null` |
| `kind` | `merged` or `changed` |
| `descriptor` | Method JVM descriptor, such as `(FLjava/lang/Object;)V` |
| `firstLine` | Lowest line number as a decimal string, or `null` |
| `lastLine` | Highest line number as a decimal string, or `null` |

All values are strings. Each overload, Mixin and kind gets one entry. `merged` marks Mixin code in the target: handlers, `@Unique`, `@Overwrite` or lambdas. `changed` marks original methods calling Mixin code through `@Inject`, `@Redirect`, `@WrapOperation` or similar.

## Finding the overload of a frame

Match overloads separately. `tick(F)V` and `tick(FLjava/lang/Object;)V` may have different Mixins.

- **JFR:** pass `RecordedMethod.getDescriptor()` to `mixinsFor(className, methodName, descriptor)`.
- **`StackTraceElement`:** filter `mixinsFor(className, methodName)` to entries whose `firstLine`..`lastLine` includes `getLineNumber()`. Keep all if either side lacks line numbers, as for `@Inject` at `HEAD`.

Mixin moves merged code after the target's lines, so compare with loaded class lines. An empty filtered list means no Mixin changed that overload.

## Limits

- Calling another Mixin's `@Unique` helper alone counts as `changed`. Label frames "changed by Mixin", not as the cause.
- A failed injector in an optional config leaves its unused handler marked `merged`.
- Values omit absolute file paths.

## Stability

`apiVersion` increases for documented method or snapshot key additions, removals or meaning changes. Within a version, meanings stay fixed and keys can only be added. Ignore unknown keys. Treat missing keys and `null` as unknown.

## Report file

`--check-mixins --report=<file>` or `--check-mods --report=<file>` writes one JSON object. Only the listed keys are part of the API. New keys may appear. `reportVersion` increases when a documented key disappears or changes meaning.

| Key | Meaning |
| --- | --- |
| `reportVersion` | `2` |
| All [snapshot keys](#snapshot) from `apiVersion` on | Diagnostics at the end of the check |
| `methodMap` | All classes with recorded methods, as in [`methodMap()`](#methods) |
| `check.strict` | `true` with `--strict` |
| `check.warnings` | Logged `--strict` warnings from `--check-mixins`, then `--check-mods` |
| `check.result` | `passed` or `failed`, matching the exit status |

With `--check-mixins`:

| Key | Meaning |
| --- | --- |
| `check.targets` | Target count including `com.hypixel.hytale.Main` |
| `check.loaded` | Number loaded |
| `check.failed` | Targets that failed to load |
| `check.notFound` | Missing targets |
| `check.notPrepared` | Per failed config: `jar`, `config`, `mixin`, `message` |
| `check.notApplied` | Per skipped optional Mixin: `jar`, `config`, `mixin`, `target`, with `null` for a target if preparation failed |
| `check.fingerprints` | [Changed targets](#changed-targets) |
| `check.jars` | One entry per early-plugin JAR |

Each `check.jars` entry has `jar`, `pluginId`, `state` and `fingerprints`, the [fingerprint check](#fingerprint-checks) `status` or `null`.

- `checked` and `notChecked` include summary counts for `targets`, `loaded`, `skippedByConditions` and `notApplied`. If Mixin could not prepare configs, `state` is `notChecked` and `loaded` is `null`.
- Other states: `notPrepared`, `noMixins`, `disabled`, `refused` by Hytale, `unreadable`, `hyxin`, `ignite`, `hyinit` for another Hyinit JAR, or `copy` for an identical copy. Config plugin refusals do not count as `refused`.

With `--check-mods`:

| Key | Meaning |
| --- | --- |
| `check.mods.jars` | Checked JAR paths relative to the working directory |
| `check.mods.warnings` | Warnings as logged |
| `check.mods.findings` | Per finding: `jar`, `user`, `class`, `member`, `kind` and `status` |

`user` names the class using the member. `status` is `changed` for a member that exists but is no longer accessible, else `missing`. `kind` is `use` for a missing or inaccessible Hytale member or `implement` for an unimplemented abstract method. For both, `class` and `member` name the Hytale member as in [changed targets](#changed-targets). An unlogged `override` finding names a method of the plugin class `class` with the same name as the missing method and another descriptor, likely the previous signature.
