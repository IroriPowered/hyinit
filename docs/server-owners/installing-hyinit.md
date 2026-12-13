---
title: "Installing Hyinit"
order: 1
published: true
---

Hyinit needs no config file. All install methods give mods the same Mixin setup.

## Install as an early plugin

Put Hyinit beside the Mixin JARs in `earlyplugins` and start the server normally. For single-player, use `UserData/EarlyPlugins` in the Hytale data folder.

- Dedicated servers need `--accept-early-plugins` or console confirmation. Single-player needs neither.
- Remove JARs Hyinit skips. Hytale runs their native transformers too.
- Hytale and Hyinit each create a separate copy of every native transformer. This can open files or ports twice. [Launch Hyinit directly](#start-hyinit-instead-of-the-server) to avoid this.
- `--server-jar` has no effect.

## Start Hyinit instead of the server

Put `HytaleServer.jar` beside Hyinit and the Mixin JARs in `earlyplugins`. Run:

```shell
java -jar Hyinit-X.X.X.jar --assets=../Assets.zip
```

See [Options](#options).

## Hosts that only start HytaleServer.jar

Rename Hyinit to `HytaleServer.jar` and put the server beside it as `HytaleServer-original.jar`.

## Crash reporting

Hyinit disables Hytale's crash reporting. For your own Sentry project, set `SentryDsn` in `config.json` on a dedicated server. Single-player ignores it.

## Managing plugins

Use `earlyplugins` for Mixin JARs and combined plugins. See [all scanned directories](#jar-discovery).

### Duplicate plugins

Hyinit compares only JARs with a `Group:Name` ID. Identical copies load once with a warning. Different JARs sharing an ID stop startup, even if disabled or the same version.

An early plugin with `Main` also loads as a native plugin. Hyinit warns and skips an identical copy in `mods`. A different copy there with the same ID stops startup.

### Disable a plugin

In `config.json`, set `Enabled` to `false` under `Mods` for the plugin's `Group:Name`. A plugin marked `DisabledByDefault` needs `Enabled` set to `true`.

This skips Mixins, not classes or native transformers. Remove the JAR from every scanned directory to disable it completely. Restart to apply Mixins after enabling a skipped plugin. Unloading cannot undo applied Mixins.

### Check Mixins after an update

Mixins can fail when a target first loads, well after startup. After updating Hytale, Hyinit or a plugin, run from the server working directory with your usual `--server-jar` and `--early-plugins` options:

```shell
java -jar earlyplugins/Hyinit-X.X.X.jar --check-mixins
```

Without starting the server, Hyinit tries every target even after a broken config. It exits with status 1 if:

- A target fails to load or an injector matches nothing, even without `require`.
- A required config fails to prepare.
- An optional Mixin fails to prepare or apply.

The check skips [conditional exclusions](/mod/hyinit/conditions-and-manifest-reference#conditions) and cannot detect missed injections with `expect = 0`. It runs neither static initialisers nor native transformers.

Hyinit checks [fingerprints](/mod/hyinit/conditions-and-manifest-reference#changed-hytale-methods), members used by Mixins and [other plugin code](#check-mods-after-an-update) even for disabled or refused early plugins. Other skipped JARs are excluded. Conflicts between JARs on one method also warn at normal startup.

Only this check prints a summary per early-plugin JAR, including disabled and skipped JARs. Examples:

- `mymod.jar: 84 of 84 targets loaded, 93 Mixins skipped by conditions, fingerprints compared`
- `lenient.jar: 12 of 12 targets loaded, 2 Mixins not applied, see the warnings above`
- `other.jar: no Mixins`
- `broken.jar: not prepared, see its error`

### Check mods after an update

Missing calls or unimplemented methods can break a plugin after startup. After updating Hytale or a plugin, run from the server working directory with your usual `--server-jar`, `--early-plugins`, `--mods`, `--bootstrap` or `--singleplayer` options:

```shell
java -jar earlyplugins/Hyinit-X.X.X.jar --check-mods
```

Hyinit checks plugin code against the server JAR without starting the server or running plugins. It checks early plugins, `mods` and `--mods` using Hytale's `Mods`, `DisabledByDefault` and `DefaultModsEnabled` rules. `DefaultModsEnabled` defaults to off with `--singleplayer`. `--bootstrap` skips `mods`.

The check excludes disabled plugins, other Hyinit JARs and identical copies of early plugins in `mods`. It leaves listed Mixins to `--check-mixins`. With both checks, enabled early plugins count once under `--check-mods`. Disabled or refused ones count under `--check-mixins`.

Each affected JAR gets one warning with its relative path, first member and calling class. Examples:

- `mods/foo.jar uses 2 member(s) that Hytale 0.8.0 does not have`
- `mods/foo.jar does not implement 1 method(s) that Hytale 0.8.0 requires`

The last line is `Checked <n> plugin JAR(s) against Hytale <version>: <n> warning(s).`

The check reports code behind version checks too. It misses changes in meaning and cannot check for unimplemented methods if a supertype comes from another plugin or external library. Normal startup skips this check.

## Launcher reference

### Options

| Option | Default | Meaning |
| --- | --- | --- |
| `--server-jar=<path>` | Auto-discovered | Use this server JAR instead of searching. |
| `--early-plugins=<dir1,dir2>` | Default directories | Add early-plugin directories in argument order. |
| `-Dmixin.debug.countInjections=false` | `true` with `--check-mixins` | Skip the injector check in `--check-mixins`. |
| `-Dhyinit.failOnClassConflicts=true` | `false` | Stop startup on conflicting class contents across JARs instead of warning. |
| `-Dhyinit.debugClassLoader=true` | `false` | Any value except `false` logs missing classes with stack traces. |
| `--check-mixins` | Off | [Check early-plugin Mixins](#check-mixins-after-an-update) and exit. |
| `--check-mods` | Off | [Check plugin code](#check-mods-after-an-update) and exit. |
| `--strict` | Off | Exit with status 1 on Mixin conflicts, fingerprint or used-member warnings, or any `--check-mods` warning. |
| `--report=<file>` | Off | Write a [JSON report](#report-file) for either or both checks. |
| `--write-fingerprints=<jar>` | Off | Write [fingerprints](/mod/hyinit/conditions-and-manifest-reference#changed-hytale-methods) into the JAR and exit in `-jar` mode only. |
| `--fingerprint-server=[<version>=]<server jar>` | `--server-jar` or [auto-discovery](#jar-discovery) | Repeat for each baseline, which defaults to the JAR's `Implementation-Version`. |
| `--version` | Off | In `-jar` mode only, print the Hyinit and detected Hytale versions or `unknown`, then exit. |

Place `-D` options before `-jar` and others after the Hyinit JAR. `--server-jar`, `--early-plugins`, `--report`, `--write-fingerprints` and `--fingerprint-server` accept a space instead of `=`. `--server-jar` overrides its alias `--serverJar`. Other arguments pass through to Hytale.

Without a check, Hyinit warns and ignores `--strict` and `--report`. The next minor release stops startup instead. A missing value or `--fingerprint-server` without `--write-fingerprints` gives one error and exits with status 1 before startup. See [check messages](/mod/hyinit/troubleshooting#check-mixins).

### Report file

`--check-mixins --report=<file>` or `--check-mods --report=<file>` writes one JSON object. Only the listed keys are part of the API. New keys may appear.

| Key | Meaning |
| --- | --- |
| `reportVersion` | [`2`](/mod/hyinit/diagnostics-reference#report-versions) |
| All [snapshot keys](/mod/hyinit/diagnostics-reference#snapshot) from `apiVersion` on | Diagnostics at the end of the check |
| `methodMap` | All classes with recorded methods, as in [`methodMap()`](/mod/hyinit/diagnostics-reference#methods) |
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
| `check.fingerprints` | [Changed targets](/mod/hyinit/diagnostics-reference#changed-targets) |
| `check.jars` | One entry per early-plugin JAR |

Each entry has `jar`, `pluginId`, `state` and `fingerprints`, the [fingerprint check](/mod/hyinit/diagnostics-reference#fingerprint-checks) `status` or `null`.

- `checked` and `notChecked` include summary counts for `targets`, `loaded`, `skippedByConditions` and `notApplied`. If Mixin could not prepare configs, `state` is `notChecked` and `loaded` is `null`.
- Other states: `notPrepared`, `noMixins`, `disabled`, `refused` by Hytale, `unreadable`, `hyxin`, `ignite`, `hyinit` for another Hyinit JAR, or `copy` for an identical copy.

With `--check-mods`:

| Key | Meaning |
| --- | --- |
| `check.mods.jars` | Checked JAR paths relative to the working directory |
| `check.mods.warnings` | Warnings as logged |
| `check.mods.findings` | Per finding: `jar`, `user`, `class`, `member` and `kind` |

`user` names the class using the member. `class` and `member` follow [changed targets](/mod/hyinit/diagnostics-reference#changed-targets). `kind` is `use` for a missing Hytale member or `implement` for an unimplemented abstract method. An unlogged `override` identifies a same-named method with another descriptor, likely the previous signature.

### JAR discovery

Hyinit searches the working directory, then its own. In each, a valid `HytaleServer.jar` wins. Otherwise Hyinit uses the only server JAR, regardless of name. Multiple matches stop startup.

Early-plugin directories are scanned in this order:

1. `earlyplugins` in the working directory.
2. `earlyplugins` beside Hyinit.
3. Directories added through `--early-plugins`.

Hyinit scans JARs by filename and follows each real path once, even through symlinks. For class conflicts, the server JAR wins, then early plugins in scan order.

Full real paths determine Mixin registration order, which identical copy loads and which config keeps its name. [Duplicate config names](/mod/hyinit/conditions-and-manifest-reference#config-and-refmap-names) warn or stop startup. The next minor release rejects all duplicates. Hyinit warns and skips Hyxin and Ignite.
