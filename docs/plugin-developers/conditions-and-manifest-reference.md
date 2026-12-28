---
title: "Conditions and manifest reference"
order: 2
published: true
---

## Conditions

Use `cc.irori.hyinit.api` annotations to gate Mixin classes or members. Add Hyinit or its [API JAR](https://github.com/IroriPowered/hyinit/releases) as `compileOnly`:

```kotlin
compileOnly(files("libs/hyinit-api-0.6.0.jar"))
```

Annotations need no config `plugin`.

| Annotation | Keeps the Mixin or member when |
| --- | --- |
| `@IfHytale("range")` | The server version is in the [range](#version-ranges) |
| `@IfPlugin("Group:Name")` | The [plugin](#plugin-conditions) is listed and enabled |
| `@IfPlugin(value = "Group:Name", version = "range")` | The plugin is listed and enabled and its version is in the range |
| `@UnlessPlugin("Group:Name")` | The plugin is absent or disabled |
| `@UnlessPlugin(value = "Group:Name", version = "range")` | The plugin is absent, disabled or outside the range |

All conditions on an element must pass. Failure skips the class, even one added by `getMixins()`, or removes just the annotated member. This includes handlers, `@Shadow`, `@Accessor`, `@Invoker` and `@Unique`. Annotate one overload to drop only that overload.

```java
@Mixin(targets = "com.hypixel.hytale.server.core.HytaleServer", remap = false)
public class MixinHytaleServer {
    @IfHytale("<1.0.0")
    @Inject(method = "boot", at = @At(value = "INVOKE", target = "Lcom/example/Old;call()V"))
    private void examplemod$bootOld(CallbackInfo ci) {}

    @IfHytale(">=1.0.0")
    @Inject(method = "boot", at = @At(value = "INVOKE", target = "Lcom/example/New;call()V"))
    private void examplemod$bootNew(CallbackInfo ci) {}
}
```

Guard callers with the same condition or put version-specific code in its own conditional Mixin. Otherwise calls to removed members throw `NoSuchMethodError` or similar errors.

Skips never fail `"required": true` or `--check-mixins`. Hyinit logs a count per JAR. `--check-mixins --report` and [`conditionSkips`](/mod/hyinit/diagnostics-reference#condition-skips) list each skipped element and condition. If every Mixin class in a JAR has `@IfHytale` and none matches, Hyinit warns once for that JAR and lists its ranges.

### Version ranges

`@IfHytale` uses Hytale ranges:

- Use `>=`, `>`, `<=`, `<` or `=`. Spaces require all comparisons to match, as in `>=1.0.0-pre.1 <2.0.0`.
- `||` separates alternatives, as in `<1.0.0 || >=2.0.0`.
- Hytale supports `^1.0.1`, `~1.0.1`, `1.0.0 - 1.0.4`, `1.0` and `1.0.x`. Some ranges are wider than npm: `~1.0.0` matches `1.9.0` and `0.x` matches `3.0.0`.
- `*` or an empty range matches any version.

For pre-releases, a comparator must name a pre-release with the same major, minor and patch. `>=1.0.0` excludes `1.1.0-pre.2`. Adding `|| >=1.1.0-pre.1` includes it, but not `1.1.1-pre.1`. This applies to `@IfHytale`, plugin conditions, `Dependencies` and `ServerVersion`.

Hyinit reads `Implementation-Version` from the server JAR's `META-INF/MANIFEST.MF`. If it is missing or not a version, all `@IfHytale` conditions fail with one warning.

For each Hytale line, compile a separate source set and Mixin package against its server JAR. Mark each class with `@IfHytale`. Record a [baseline](#changed-hytale-methods) per version with `--fingerprint-server=<version>=<jar>`. [Refixes](https://github.com/IroriPowered/refixes) follows this layout.

### Plugin IDs

`@IfPlugin` and `@UnlessPlugin` use `Group:Name`, the `Mods` key in `config.json`. Hyinit lists enabled plugins once before native loading. It excludes plugins Hytale refuses for [dependencies](#required-plugins) or invalid `ServerVersion`. It includes:

- Enabled early plugins and `IroriPowered:Hyinit`.
- `mods` and `--mods` JARs by manifest only. Unreadable manifests warn and are ignored. `Mods` takes priority. Otherwise `DisabledByDefault` must be false and `DefaultModsEnabled` true. The latter defaults to `true` on dedicated servers and `false` with `--singleplayer`, except below config version 4.
- Enabled core modules such as `Hytale:AssetModule` and `Hytale:Universe`, and plugins in the server JAR's `manifests.json` such as `Hytale:Teleport`.
- `SubPlugins` as `<Group or parent Group>:<Name>`, inheriting the parent `Version` when omitted.

### Plugin conditions

Each annotation names one plugin. `version` defaults to `*`. Repeat for multiple plugins:

```java
@IfPlugin("Hytale:AssetModule")
@IfPlugin(value = "Example:Lib", version = ">=1.2.0")
@UnlessPlugin(value = "Example:Old", version = "<2.0.0")
```

Every `@IfPlugin` must match. Any matching `@UnlessPlugin` skips the element. An unreadable version matches only `*` and warns once for other ranges. [Invalid ranges and IDs](/mod/hyinit/troubleshooting#mixins) warn once per element. `--write-fingerprints` treats both annotations as passing.

### Changed Hytale methods

Record a baseline for each tested server JAR:

```shell
java -jar Hyinit-X.X.X.jar --write-fingerprints build/libs/my-plugin.jar \
    --fingerprint-server Server-A.jar --fingerprint-server Server-B.jar
```

Hyinit writes `META-INF/hyinit/fingerprints.json` into the built JAR. Run it in `tasks.jar.doLast` so Gradle keeps the result. Without `--fingerprint-server`, Hyinit uses `--server-jar` or the [discovered](/mod/hyinit/installing-hyinit#jar-discovery) server JAR. `--write-fingerprints` and `--fingerprint-server` only work when you start Hyinit with `java -jar`.

Baselines use `Implementation-Version`. If it is missing, `0.0.0-dev` or not a version, pass `--fingerprint-server=<version>=HytaleServer.jar` or the run fails. The run also fails for two server JARs with the same version, a listed config or Mixin class missing from the JAR, or a config without `package`. Hyinit evaluates `@IfHytale` per baseline and includes applicable Mixins even without recorded members. If the config `plugin` has a `getMixins()` that does more than return `null` or an empty list, every `@Mixin` class in the config package that no list names counts as listed. Fingerprints cover:

- Overwrites, with or without `@Overwrite`, injections by `method` or `target = @Desc` and `@Invoker`: method or constructor bytecode, excluding line numbers, stack map frames, annotations, lambda numbers and constant pool order. Changes inside lambdas go undetected because only references count.
- `@Accessor` fields: owner, name, type and modifiers.
- Kind `at`: server members named by `@At` with `INVOKE`, `INVOKE_ASSIGN`, `INVOKE_STRING`, `FIELD` or `NEW`, by `@Desc` or by MixinExtras `@Definition`, including the `@At` of `@Slice`. Hyinit resolves superclasses and interfaces and records method body hashes or field metadata, or that the member does not exist.

[`--check-mixins`](/mod/hyinit/installing-hyinit#check-mixins-after-an-update) compares the matching baseline or the newest earlier one. A Mixin absent from it is `unverified`. With an earlier baseline, so is a target that an active Mixin has now but the baseline does not list, such as a new overload that its selector matches. A removed method is `missing`, or `changed` if the selector matches another overload.

Even without fingerprints, Hyinit checks active Mixins for missing Hytale classes, methods and fields through superclasses and interfaces. It checks active `@Shadow` members in the target itself, stripping `prefix` and checking `aliases` and additions by the same JAR's Mixins. Missing members get status `missing` and kind `call` or `shadow`. Used members get status `changed` and kind `call` if they exist but the code cannot access them: they are too private, `final` for a write, or switched between static and instance. [`--check-mods`](/mod/hyinit/installing-hyinit#check-mods-after-an-update) checks other plugin code.

To run both checks at startup, add this to `manifest.json`:

```json
{
  "HyinitChangedTargets": "compare"
}
```

`"compare"` fills [`changedTargets`](/mod/hyinit/diagnostics-reference#changed-targets) and [`fingerprintChecks`](/mod/hyinit/diagnostics-reference#fingerprint-checks) before config preparation. It neither logs changes nor skips Mixins. Any other value warns once and acts as `"compare"`.

An unknown Hytale version, an unsupported format or no matching or earlier baseline warns and reports `failed`. Missing fingerprints with `HyinitChangedTargets` warn and report `notShipped`. Used-member and `@Shadow` checks run either way.

Use [`comparedBaseline` and `changedMixins`](/mod/hyinit/diagnostics-reference#methods) in a config plugin to decide per Mixin. Many flagged methods only changed through refactors, so test a flagged Mixin before skipping it.

## manifest.json reference

### Hytale fields

| Field | Type | Meaning |
| --- | --- | --- |
| `Group`, `Name` | string | Form the plugin ID `Group:Name`. |
| `Version` | string | Semantic version, not checked by Hyinit itself. |
| `ServerVersion` | string | Supported [server versions](#server-version), or `*` for any. |
| `Main` | string | Native entry point, loaded only for `JavaPlugin` subclasses and omitted for early-only JARs. |
| `DisabledByDefault` | boolean | Disable the plugin and its Mixins unless `config.json` enables it. |
| `Dependencies` | object of `"Group:Name": "range"` | [Required plugins](#required-plugins) for JARs with `Main`. |
| `OptionalDependencies` | object of `"Group:Name": "range"` | Plugins loaded first when present, ignored by Hyinit. |
| `LoadBefore` | object of `"Group:Name": "range"` | Plugins this one loads before, ignored by Hyinit. |
| `SubPlugins` | array of manifests | Extra [plugin IDs](#plugin-ids) of this JAR. |

### Required plugins

For JARs with `Main`, Hytale refuses the native plugin if a dependency is missing, disabled or outside its range. Hyinit warns and skips the JAR's Mixins. The refused plugin and its sub-plugins count as missing for dependents.

- Only native plugins satisfy `Dependencies`, not early-only JARs or Hyinit. For early-only JARs use `@IfPlugin` instead.
- Core modules use the server version. Server `manifests.json` plugins use their manifest `Version`, such as `1.0.0` for `Hytale:Teleport`.
- Invalid ranges in `Dependencies`, `OptionalDependencies` or `LoadBefore` make a native manifest unreadable and skip its Mixins. Valid `OptionalDependencies` and `LoadBefore` never skip Mixins.

### Server version

- A mismatch warns but allows Mixins. Hytale warns for native plugins and Hyinit for early-only JARs.
- Omitting `ServerVersion` is valid. Hytale treats `YYYY.MM.DD-<sha>` as `*`.
- An invalid range, such as a bare `1.2.3`, makes a native manifest unreadable. Hyinit warns and skips the JAR's Mixins. This check excludes early-only JARs.

### Hyinit fields

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `Mixins` | string or array of strings | `[]` | [Mixin configs](#mixins) |
| `HyinitVersion` | string | absent | [Hyinit versions the JAR needs](#hyinitversion) |
| `HyinitMixinCompatibility` | string `0.x.y` | `"0.17.5"` | [Fabric Mixin behaviour](#hyinitmixincompatibility) |
| `HyinitSharedPackages` | array of package names | `[]` | [Packages shared with the native plugin](#hyinitsharedpackages) |
| `HyinitChangedTargets` | `"compare"` | absent | [Reaction to changed Hytale methods](#changed-hytale-methods) |

#### Mixins

List paths relative to the JAR root in `manifest.json` only. Hyinit ignores `IMixinConnector` and the `MixinConnector` and `MixinConfigs` entries in `META-INF/MANIFEST.MF`. To toggle Mixins, implement `shouldApplyMixin` in a config `plugin`.

Hyinit reads `"Hyxin": {"Configs": ...}` as a string or array only when `Mixins` is absent. `[]` counts as present.

#### HyinitVersion

Set a [range](#version-ranges) such as `">=0.6.0"` if your Mixins depend on Hyinit features. Otherwise a loader that ignores unknown keys or annotations may apply them anyway.

Only this field compares pre-releases by version order: `0.6.0` precedes `0.7.0-pre.1`, which precedes `0.7.0`. So `">=0.6.0"` includes that pre-release.

An invalid or unmet range stops startup. Disabled plugins are exempt.

#### HyinitMixinCompatibility

Sets the Fabric Mixin compatibility level for all configs of the JAR. Set it only when Mixin logs `Set "HyinitMixinCompatibility": "<version>" in the plugin's manifest.json`.

Levels newer than Hyinit supports stop startup for enabled plugins. Values that are not `0.x.y` warn and are ignored.

#### HyinitSharedPackages

In combined JARs, Mixins see early classes and other plugins see native copies with separate static state. List packages to share the early classes instead. Include any `.mixin.` packages your plugin needs, as they are not shared automatically.

Sharing includes subpackages but only classes in this JAR. It requires `Main`. Keep `Main`, `ServiceLoader` providers and classes needing native resources outside shared packages. **Shared classes keep static state across plugin reloads until restart.**

Invalid values or entries warn and are ignored.

### Mixin config settings

- `minVersion` is compared with the Mixin version after `+mixin.` in the dependency, not the Fabric release number before it. A value like `0.17.5` skips the config, or stops startup if it is required.
- MixinExtras `@Expression` needs `"mixinextras": {"minVersion": "0.5.0"}` in the config.

### Config and refmap names

Give configs, parent configs and refmaps unique names. Mixin resolves the latter two across JARs. For duplicate config names:

- Identical configs warn and apply once.
- Separate Mixin packages warn and use the alias `<jar>!/<name>`.
- Overlapping packages stop startup.

Ship each listed config in its JAR.
