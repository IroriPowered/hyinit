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

`ClassNotFoundException` means Hyinit is absent or lacks this API. Check `hyinit.version` for presence alone. Other Hyinit classes are internal and may change. For version ranges outside the running server, use Hytale's `SemverRange`.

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
| `Map<String, List<Map<String, String>>> changedMixins(String pluginId)` | [Changed targets](#changed-targets) by Mixin class, empty for none or `null` on failure |

`className` accepts binary names like `a.b.Outer$Inner` from `StackTraceElement.getClassName()` or `/`-separated internal names. `descriptor` is a JVM method descriptor like `(FLjava/lang/Object;)V` from JFR's `RecordedMethod.getDescriptor()`.

From a config plugin's `onLoad`:

- `mixinApplied` reports `true` for plugin refusals until the first Mixin applies. Hyinit asks `shouldApplyMixin` twice, so return the same answer each time.
- Both `pluginId` methods take `Group:Name`. `comparedBaseline` needs at least one [check](#fingerprint-checks). All checks must share a baseline, `status` of `compared` and `usedMembers` of `checked`.
- `changedMixins` is complete only with a non-null `comparedBaseline`. A `null` result means unknown, not unchanged. See [problems](#problems).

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

For skipped JARs see [problems](#problems).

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
| `name` | String | Resource name allowing `/`, with aliases like `other.jar!/name.mixins.json` for renamed duplicates |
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

Includes JARs with [`HyinitChangedTargets`](/mod/hyinit/conditions-and-manifest-reference#changed-hytale-methods) or all JARs with `--check-mixins`. Shipping fingerprints alone adds nothing. Check [fingerprintChecks](#fingerprint-checks) before trusting an empty list. `--check-mods` findings appear only in the [report](/mod/hyinit/installing-hyinit#report-file) under `check.mods`.

| Key | Type | Meaning |
| --- | --- | --- |
| `jar` | String | JAR filename |
| `mixin` | String | Mixin class using the member |
| `class` | String | Hytale class of the member |
| `member` | String | `name(descriptor)` or `name:descriptor`, or `null` for `unverified` or a missing class |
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

For [`--check-mods`](/mod/hyinit/installing-hyinit#check-mods-after-an-update), `message` uses relative paths like `mods/foo.jar` or `earlyplugins/foo.jar`. `source` uses the filename.

Problems include startup JAR warnings, class and Mixin conflicts across JARs, fingerprint and member warnings, skipped optional Mixins, transformation failures, plugins enabled after startup and Mixin warnings or errors with exceptions. Failures appear once.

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

Use loaded class lines, not Mixin source lines. Mixin moves merged code after the target's lines. An empty filtered list means no Mixin changed that overload.

## Limits

- Calling another Mixin's `@Unique` helper alone counts as `changed`. Label frames "changed by Mixin", not as the cause.
- A failed injector in an optional config leaves its unused handler marked `merged`.
- Values omit absolute file paths. `/` can appear in config names, relative JAR paths, URLs in `detail` or `stackTrace` and module prefixes like `java.base/java.lang.Thread.run(Thread.java:1474)`.

## Stability

`apiVersion` increases for documented method or snapshot key additions, removals or meaning changes. Within a version, meanings stay fixed and keys can only be added. Ignore unknown keys. Treat missing keys and `null` as unknown.

API 3 added `comparedBaseline` and `changedMixins`. It removed `mixinsFor(String className)`, `applyNanosBySource`, the `requirement`, `configPlugin` and `changedTarget` kinds of `conditionSkips`, their `Dependency` and `ServerVersion` conditions and `@IfMixin` conditions.

## Report versions

[`reportVersion`](/mod/hyinit/installing-hyinit#report-file) increases when a documented key disappears or changes meaning. Report 2 uses [API 3](#stability) snapshot keys and adds `check.mods` with `--check-mods`.

`check.jars` uses `state: refused` for plugins Hytale refuses. It omits `skippedByRequirements`, `offBySettings` and `skippedByChangedTargets`. Config plugin refusals do not count.

## Example

Match Mixins on a stack frame:

```java
Class<?> api = Class.forName("cc.irori.hyinit.shared.HyinitDiagnostics", false, MyPlugin.class.getClassLoader());
List<Map<String, String>> entries = (List<Map<String, String>>) api.getMethod("mixinsFor", String.class, String.class)
        .invoke(null, frame.getClassName(), frame.getMethodName());
int line = frame.getLineNumber();
List<Map<String, String>> exact = entries.stream()
        .filter(entry -> line <= 0
                || entry.get("firstLine") == null
                || (Integer.parseInt(entry.get("firstLine")) <= line && line <= Integer.parseInt(entry.get("lastLine"))))
        .toList();
```

For JFR, query the exact overload:

```java
RecordedMethod method = recordedFrame.getMethod();
List<Map<String, String>> entries = (List<Map<String, String>>) api.getMethod("mixinsFor", String.class, String.class, String.class)
        .invoke(null, method.getType().getName(), method.getName(), method.getDescriptor());
```
