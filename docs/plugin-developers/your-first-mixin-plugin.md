---
title: "Your first Mixin plugin"
order: 1
published: true
---

This early-only JAR prints a line before Hytale's `main`. It needs one Mixin and no native plugin.

## Project setup

Use `compileOnly` for the server, Mixin and MixinExtras. Hyinit provides both libraries at runtime.

`build.gradle.kts`:

```kotlin
plugins {
    java
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()
    maven("https://maven.hytale.com/release")
}

dependencies {
    compileOnly("com.hypixel.hytale:Server:0.8.0")
    compileOnly("net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7")
}
```

Add `compileOnly("io.github.llamalad7:mixinextras-fabric:0.5.5")` only if you use MixinExtras.

Target Java 25, the highest class version the bundled Mixin supports. With a newer compiler, keep the Java 25 toolchain or set `JavaCompile.options.release` to 25.

Use server JAR names and `remap = false`. Hytale needs no refmap.

## manifest.json

`src/main/resources/manifest.json`:

```json
{
  "Group": "Example",
  "Name": "HelloMixin",
  "Version": "1.0.0",
  "Mixins": ["hellomixin.mixins.json"]
}
```

## Mixin config

`src/main/resources/hellomixin.mixins.json`:

```json
{
  "required": true,
  "minVersion": "0.8",
  "compatibilityLevel": "JAVA_21",
  "package": "com.example.hellomixin.mixin",
  "mixins": ["MixinMain"],
  "injectors": {
    "defaultRequire": 1
  }
}
```

Choose a unique config name. Keep `"required": true` and `"defaultRequire": 1` unless your Mixins are optional. Broken Mixins then fail when the target loads instead of just logging.

## The Mixin

`src/main/java/com/example/hellomixin/mixin/MixinMain.java`:

```java
package com.example.hellomixin.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.hypixel.hytale.Main", remap = false)
public class MixinMain {
    @Inject(method = "main", at = @At("HEAD"))
    private static void hellomixin$main(String[] args, CallbackInfo ci) {
        System.out.println("Hello from HelloMixin");
    }
}
```

Reserve `package` for Mixin classes. Prefix injected method names with your plugin name to avoid clashes. See [Mixin](https://github.com/SpongePowered/Mixin/wiki) and [MixinExtras](https://github.com/LlamaLad7/MixinExtras/wiki) for injectors.

## Build and run

Run `gradle wrapper` once, then build:

```shell
./gradlew build
```

Copy `build/libs/*.jar` to `earlyplugins` beside the server and [start Hyinit](/mod/hyinit/installing-hyinit). Record [fingerprints](/mod/hyinit/conditions-and-manifest-reference#changed-hytale-methods) to detect changed methods. After Hytale updates, run [`--check-mixins`](/mod/hyinit/installing-hyinit#check-mixins-after-an-update).

## Supported Mixin features

Hyinit bundles Fabric Mixin 0.17.5+mixin.0.8.7 and MixinExtras 0.5.5. The [feature probe](https://github.com/IroriPowered/hyinit) tests these features in all three launch modes:

- `@Inject` at `HEAD`, `TAIL`, `RETURN`, `INVOKE`, `FIELD`, `NEW`, `CONSTANT` and `JUMP`. Options include `cancellable`, `CallbackInfoReturnable`, `LocalCapture.CAPTURE_FAILHARD`, `ordinal` and `shift`.
- `@Redirect` for calls, field reads and writes, `new` and array elements. `@ModifyArg`, `@ModifyArgs` and `@ModifyConstant`. `@ModifyVariable` by ordinal or name.
- `@Slice`, `@Desc` and `@Coerce`. Injection counts below `require` or `injectors.defaultRequire`, or above `allow`, stop startup. See [debugging](#debugging-mixins) for `expect`.
- `@Overwrite` and `@Unique`. `@Shadow` on fields and methods, including `@Final` and `@Mutable`. Instance and static `@Accessor` and `@Invoker`, including constructor invokers.
- Interfaces, default methods, `@Implements` and duck interfaces cast from mod code or a combined JAR's native plugin. Nested, anonymous and enum classes, `<clinit>`, new static fields and `@Dynamic`. `@Pseudo` skips missing targets with a warning.
- Nested and anonymous classes, lambdas and method references inside Mixins.
- Config `plugin` with `IMixinConfigPlugin` and `mixinPriority` across plugins.
- MixinExtras: `@WrapOperation` for calls, fields, `new` and `instanceof`, `@WrapWithCondition`, `@ModifyExpressionValue`, `@ModifyReceiver`, `@ModifyReturnValue` and `@WrapMethod`.
- `@Local` by ordinal, type, name or `argsOnly`, `LocalRef` types, `@Share` within Mixins or across them with `namespace`, `@Cancellable`, sugar on `@Inject` and [`@Expression` with `@Definition`](/mod/hyinit/conditions-and-manifest-reference#mixin-config-settings).

`@ModifyVariable` and `@Local` can select by name where Hytale retains local names, as in the tested `MathUtil.abs` and `ListUtil.binarySearch` methods.

Mixins can target classes Hyinit loads, including libraries bundled with the server or plugins. Hyinit classes under `cc.irori.hyinit`, Mixin, MixinExtras and ASM each load once outside that loader, even if bundled. Neither those classes nor the Java runtime or Hytale's `ClassTransformer` can be targets. If a target loads before Mixin starts, startup fails with `was loaded too early`.

Hyinit checks the server JAR before early plugins in [scan order](/mod/hyinit/installing-hyinit#jar-discovery). Native transformers run first. With `java -jar`, read server classes through the system class loader only as resources. Loading by name gives unpatched copies. `java.class.path` lists only Hyinit.

## Debugging Mixins

Pass these Mixin system properties before `-jar`:

| Property | Effect |
| --- | --- |
| `-Dmixin.debug.export=true` | Writes changed classes to `.mixin.out/class` in the working directory. |
| `-Dmixin.dumpTargetOnFailure=true` | When an injection fails, writes the target class as Mixin saw it to `.mixin.out/class/<class>.target.class`. |
| `-Dmixin.debug.verify=true` | Runs the bytecode verifier on every changed class and fails on invalid code. |
| `-Dmixin.checks=true` | Turns on Mixin's extra interface and overwrite checks. |
| `-Dmixin.debug.countInjections=true` | Checks `expect` counts, enabled by [`--check-mixins`](/mod/hyinit/installing-hyinit#check-mixins-after-an-update). |

Inspect your exported plugin classes with `javap -c -p`. Use `require = 0` to make an injector optional while debugging. `-Dmixin.env.ignoreRequired=true` cannot override Hyinit configs and `"defaultRequire": 1`.

## Writing Mixins that would move to a native transformer

For portability to Hytale's early-plugin `ClassTransformer` or another Mixin host:

- Use standard Mixin and MixinExtras annotations and configs.
- Prefer class-level `@IfHytale`, `@IfPlugin` and `@UnlessPlugin`. A config plugin can replace them in `shouldApplyMixin`. Member conditions require Hyinit.
- Separate [source sets and Mixin packages](/mod/hyinit/conditions-and-manifest-reference#version-ranges) by Hytale line.
- Let the native plugin run without Mixins or `HyinitSharedPackages`.
- Avoid targets excluded by Hytale's `TransformingClassLoader`, including `com.google.gson.`, `com.google.flogger.`, `org.bouncycastle.` and `com.hypixel.fastutil.`. Hyinit transforms these libraries. Hytale's `server.io.netty.` and `server.io.sentry.` exclusions miss the actual packages, so Netty and Sentry targets may break if corrected.
- Provide fallbacks for Hyinit-only features. The `java.base/java.util` and `java.base/jdk.internal.loader` packages opened with `java -jar` are not an API.

## Next steps

- [Conditions](/mod/hyinit/conditions-and-manifest-reference#conditions) for multiple Hytale versions and plugin sets.
- [`HyinitSharedPackages`](/mod/hyinit/conditions-and-manifest-reference#hyinitsharedpackages) for combined JARs.
- [All manifest fields](/mod/hyinit/conditions-and-manifest-reference#manifestjson-reference).
