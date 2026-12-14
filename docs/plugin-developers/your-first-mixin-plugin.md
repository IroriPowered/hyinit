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
    compileOnly("com.hypixel.hytale:Server:0.8.1")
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

Reserve `package` for Mixin classes. Prefix injected method names with your plugin name to avoid clashes. The [Mixin](https://github.com/SpongePowered/Mixin/wiki) and [MixinExtras](https://github.com/LlamaLad7/MixinExtras/wiki) wikis document all injectors.

## Build and run

Run `gradle wrapper` once, then build:

```shell
./gradlew build
```

Copy `build/libs/*.jar` to `earlyplugins` beside the server and [start Hyinit](/mod/hyinit/installing-hyinit). Record [fingerprints](/mod/hyinit/conditions-and-manifest-reference#changed-hytale-methods) to detect changed methods. After Hytale updates, run [`--check-mixins`](/mod/hyinit/installing-hyinit#check-mixins-after-an-update).

## Supported Mixin features

Hyinit bundles [Fabric Mixin](https://github.com/FabricMC/Mixin) and [MixinExtras](https://github.com/LlamaLad7/MixinExtras). Their features work in every launch mode, except [connectors](/mod/hyinit/conditions-and-manifest-reference#mixins). A combined JAR's native plugin can cast to duck interfaces. `@ModifyVariable` and `@Local` can select by name where Hytale retains local names.

Mixins can target classes Hyinit loads, including libraries bundled with the server or plugins. Hyinit's launcher classes, Mixin, MixinExtras and ASM load once outside that loader, even if bundled. Neither those classes nor the Java runtime or Hytale's `ClassTransformer` can be targets. If a target loads before Mixin starts, startup fails with `was loaded too early`.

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

Inspect your exported plugin classes with `javap -c -p`. Use `require = 0` to make an injector optional while debugging. `-Dmixin.env.ignoreRequired=true` turns off `"required": true` on every config, including Hyinit's own. It does not change `"defaultRequire"` or `require` counts. Hyinit stops startup anyway when a required config lists a Mixin class that is not in the JAR.

## Writing Mixins that would move to a native transformer

For portability to Hytale's early-plugin `ClassTransformer` or another Mixin host:

- Use standard Mixin and MixinExtras annotations and configs.
- Prefer class-level `@IfHytale`, `@IfPlugin` and `@UnlessPlugin`. A config plugin can replace them in `shouldApplyMixin`. Member conditions require Hyinit.
- Separate [source sets and Mixin packages](/mod/hyinit/conditions-and-manifest-reference#version-ranges) by Hytale line.
- Let the native plugin run without Mixins or `HyinitSharedPackages`.
- Avoid targets excluded by Hytale's `TransformingClassLoader`, including `com.google.gson.`, `com.google.flogger.`, `org.bouncycastle.` and `com.hypixel.fastutil.`. Hyinit transforms these libraries. Hytale's `server.io.netty.` and `server.io.sentry.` exclusions miss the actual packages, so Netty and Sentry targets may break if corrected.
- Provide fallbacks for Hyinit-only features. The `java.base/java.util` and `java.base/jdk.internal.loader` packages opened with `java -jar` are not an API.
