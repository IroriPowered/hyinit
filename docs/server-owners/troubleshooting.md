---
title: "Troubleshooting"
order: 2
published: true
---

`<...>` marks a variable and a trailing `...` marks shortened text. **Stops** means startup fails. Otherwise Hyinit continues unless an exit is noted. It lists all early-plugin and Mixin condition problems before `Hyinit found <count> problems. Fix all of them to start the server.`

## Server JAR

| Message | Cause and fix |
| --- | --- |
| `Could not locate HytaleServer. Specify the path using --server-jar` | **Stops:** Check working directory permissions, put `HytaleServer.jar` beside Hyinit or pass `--server-jar`. |
| `<option> needs a value.` | **Exit 1 before startup:** Supply a nonempty value before the next [option](/mod/hyinit/installing-hyinit#options). |
| `Server JAR not found: <path>` | **Stops:** Correct `--server-jar`. |
| `Found <count> server JARs in <directory>: <jar>, <jar>. Keep one or choose one with --server-jar.` | **Stops:** None is named `HytaleServer.jar`. |
| `Cannot list <directory> to find the server JAR: <error>. Make it readable or pass --server-jar.` | **Stops:** Give the server user read access to Hyinit's directory. |
| `Failed to read <jar>` | Discovery skips unreadable JARs, so fix permissions or pass `--server-jar`. |
| `Cannot add <server jar> to the system class path, so early plugins ...` | **Info:** For early plugins to find server classes, remove `-Djava.system.class.loader`, use standard Java, add the server JAR to `-cp` or simplify its path. |
| `The system class path already holds another copy of the server (<url>), so early plugins ...` | **Info:** Early plugins see the wrong copy, so match `-cp` to `--server-jar` or remove the extra JAR. |
| `Cannot read the manifest of <server jar> to find the Hytale version` | Make the JAR readable or all `@IfHytale` elements are skipped. |
| `The Hytale version of <server jar> is unknown ...` | Use an official JAR with `Implementation-Version` or all `@IfHytale` elements are skipped. |
| `<Mixin error>. Update or remove Hyinit-<version>.jar.` after `Mixin transformation of <class> failed (applied by Hyinit-<version>.jar)` | **Stops:** Update Hyinit for this server or remove the early plugin that changed the class first. |
| `Hyinit could not patch <class>: <effect>` | Update Hyinit to restore the missing feature. |
| `Hyinit could not patch HytaleServer: Hytale's crash reporting stays on, ...` **Error** | Update Hyinit or set `SentryDsn` in `config.json` for your own [Sentry project](/mod/hyinit/installing-hyinit#crash-reporting). |
| `java.util.logging was set up before Hyinit started, with <class> from <loader>. Hytale's log handling may not work.` | Remove the agent or other startup option that started logging first. |

## Plugins

For one conflicting class, the message says `class` instead of `classes`.

| Message | Cause and fix |
| --- | --- |
| `[Hyinit] This server has no console to confirm early plugins. Add --accept-early-plugins to the start command to accept them.` | **Stops:** Services and containers without a terminal need `--accept-early-plugins`. |
| `<jar> needs Hyinit <range>, but this is Hyinit <version>. Update Hyinit or remove <jar>.` | **Stops:** Check the [required Hyinit version](/mod/hyinit/conditions-and-manifest-reference#hyinitversion). |
| `<jar> has an invalid HyinitVersion "<range>": <reason>. Valid is a version range such as ">=0.6.0".` | **Stops:** Ask the author to fix `manifest.json` or remove the JAR. |
| `Duplicate early plugin ID <Group:Name> in <jar> and <jar>. Remove one of the JARs.` | **Stops:** See [Duplicate plugins](/mod/hyinit/installing-hyinit#duplicate-plugins). |
| `Skipping <jar>. Hyinit loads Hyxin mods itself, so Hyxin is not needed and can be removed.` | Keep the mods without Hyxin. |
| `Skipping <jar>. Ignite cannot run together with Hyinit. Hyinit loads the Mixins that a mod lists under Mixins or Hyxin.Configs, so remove Ignite.` | Hyinit ignores `Ignite` and access wideners. |
| `Skipping <jar>. It is another Hyinit JAR. Hyinit runs from <jar>.` | Keep only the running copy. |
| `Skipping <jar>. It is an identical copy of <jar>.` | Remove one copy from the scanned directories. |
| `Skipping <path>. It is an identical copy of <jar>, which is already loaded as a plugin.` | Remove the [duplicate](/mod/hyinit/installing-hyinit#duplicate-plugins) of the early plugin with `Main` from `mods`. |
| `Skipping duplicate plugin <Group:Name> from <url>` | Keep the first manifest in URL order and remove the other JAR. |
| `Skipping the Mixins of <jar>. It requires <Group:Name> <range>, which is not installed or not enabled, so Hytale does not load it. Install or enable <Group:Name>.` | Remove the JAR if you cannot satisfy its [requirements](/mod/hyinit/conditions-and-manifest-reference#required-plugins). |
| `Skipping the Mixins of <jar>. It requires <Group:Name> <range>, but <Group:Name> has <version>, so Hytale does not load it. Update <Group:Name> or <jar>.` | `no version` means the dependency lacks a manifest version. |
| `Skipping the Mixins of <jar>. Its <Dependencies, OptionalDependencies or LoadBefore> entry <Group:Name> <range> is not a valid version range, so Hytale cannot load it. Ask the author to fix the manifest.` | Hytale skips the plugin too. |
| `Skipping the Mixins of <jar>. Its ServerVersion <range> is not a valid version range, so Hytale cannot load it. Ask the author to fix the manifest.` | Also check for `Version <value> is not a valid version`, `manifest.json has no Name` or, where required, `manifest.json has no Group`. |
| `<jar> targets Hytale <range>, not <version>. Its Mixins still apply. Check for an update of <jar>.` | Hyinit warns for early-only JARs with a mismatched `ServerVersion`. |
| `Skipping mixins for disabled plugin <Group:Name>` | Check [`config.json` and `DisabledByDefault`](/mod/hyinit/installing-hyinit#disable-a-plugin). |
| `========== HYINIT IS NOT A PLUGIN! ==========`, then `The next minor version of Hyinit stops the server when <jar> is in mods without Hyinit running.` | The server runs without Mixins, so move Hyinit from `mods` to `earlyplugins` or [launch it directly](/mod/hyinit/installing-hyinit#start-hyinit-instead-of-the-server). |
| `Hyinit is running, so the copy of Hyinit in mods does nothing and can be removed: <jar>` | Remove only the copy in `mods`. |
| `Skipping <jar>. It cannot be read: <error>. Replace or remove <jar>.` | Both loaders skip unreadable JARs but scan hidden `.jar` files in early-plugin directories and `mods`, including macOS `._name.jar` files. |
| `Ignoring the manifest.json of <jar>. It cannot be read: <error>. Its classes and class transformers still load, without Mixins or a plugin. Replace or remove <jar>.` | Ask the author to fix `manifest.json`. |
| `Cannot read the early plugin <jar>: <error>. Replace or remove <jar>.` | **Stops:** A listed Mixin config is unreadable. |
| `Ignoring HyinitSharedPackages in <jar>: <reason>. Valid is an array of Java package names such as ["com.example.shared"]. The next minor version of Hyinit stops startup on this.` | Ask the author to fix `manifest.json` to restore package sharing. |
| `Ignoring HyinitMixinCompatibility in <jar>: <reason>. Valid is a string of the form 0.x.y up to <latest>. The next minor version of Hyinit stops startup on this.` | Ask the author to set a valid version or Hyinit uses the [default](/mod/hyinit/conditions-and-manifest-reference#hyinit-fields). |
| `Failed to close plugin classloader for <path>` | The loader stays open after unload without stopping Mixins or the server. |
| `Cannot read the early-plugin directory <directory>: <error>` | **Stops:** Give the server user read access. |
| `Failed to compute the SHA-256 of <jar>` | Make the JAR readable to include its hash in [diagnostics](/mod/hyinit/diagnostics-reference). |
| `<jar> declares HyinitMixinCompatibility <version>, but this Hyinit supports Fabric Mixin <latest>. Update Hyinit.` | **Stops:** Disable the plugin if you cannot update Hyinit. |
| `Mixins of <plugin> were not applied at startup because it was disabled or Hytale refused it. Restart the server to apply them.` | Restart after enabling the plugin or fixing its requirements. |
| `The Mixins of <jar> are not applied. It lists them only under Ignite.Mixins, and Hyinit reads Mixins or Hyxin.Configs. The author can add "Mixins": [...] next to Ignite to support both loaders.` | For JARs with access wideners, look for `Hyinit does not support its access wideners either.` |
| `<jar> and <jar> contain different versions of <count> classes (<class>, <class>). ...` | Remove one JAR or ask the author to relocate the bundled library. |
| `Failed to check <jar> for conflicting classes: <error>` | Make the JAR readable to restore conflict warnings. |
| `<count> conflicting early plugin JAR pair(s) found and -Dhyinit.failOnClassConflicts=true is set. See the errors above.` | **Stops:** Fix the conflicts or remove the option. |
| `Failed to list <directory>` | Make `mods` or `--mods` readable so `@IfPlugin` and `@UnlessPlugin` see the plugins. |
| `Ignoring <jar> for @IfPlugin and @UnlessPlugin. Its manifest.json cannot be read.` | Fix or remove the JAR in `mods` or `--mods` since Hytale also rejects it. |
| `Hyinit could not read the core plugin IDs of <server jar>: <classes>. @IfPlugin and @UnlessPlugin on Hytale:<Name> IDs may not match.` | Update Hyinit because those IDs count as absent. |
| `Cannot list the plugins inside <server jar>. @IfPlugin, @UnlessPlugin and Dependencies only see early plugins and the mods folder` | `Hytale:` plugins count as absent, so send Hyinit the stack trace. |

## Mixins

After a server thread crash at startup, Hyinit exits after the crash report. Later server thread crashes trigger an orderly shutdown with status 1.

Duplicate config names that warn today stop startup in the next minor release. See [config names](/mod/hyinit/conditions-and-manifest-reference#config-and-refmap-names).

Conflicting overwrites, redirects of one call or injections into an overwritten method warn once per method. Report them to both authors or remove one JAR. Multiple `@Inject`, `@WrapOperation` or `@WrapMethod` alone do not count.

Skipped optional Mixins appear in [problems](/mod/hyinit/diagnostics-reference#problems) beside Mixin's own warning, not as Hyinit log lines. The rest of the config applies.

Invalid ranges and IDs warn once per element. `@IfHytale` and `@IfPlugin` skip it. `@UnlessPlugin` keeps it and says `kept`.

| Message | Cause and fix |
| --- | --- |
| `<Mixin error>. Update or remove <jar>.` | After updating for your Hytale version, run [`--check-mixins`](/mod/hyinit/installing-hyinit#check-mixins-after-an-update). |
| `Mixin transformation of <class> failed (applied by <jar>, <jar>)` | Use the trace to find and replace the failing JAR among all those targeting this class, including Hyinit. |
| `This crash passed through <class>.<method> changed by <mixin> from <jar>.` | Send the crash and trace to that JAR's author first, including any `Exception in thread <WorldThread>` line. |
| `RuntimeException: Failed to create HytaleServer`, then exit status 1 | Read the trace and blame line for the server thread crash. |
| `<jar> lists Mixin config <config>. Config names that start with _hyinit. are reserved for Hyinit. Update or remove <jar>.` | **Stops:** Plugins cannot replace Hyinit configs. |
| `<jar> lists Mixin config <config>, which is not in that JAR. Update or remove <jar>.` | **Stops:** No listing JAR, early plugin, server JAR or Hyinit supplies it. |
| `Mixin config <config> is listed by <jar> but is not in that JAR. Using the copy in <other jar>. The next minor version of Hyinit stops startup on this.` | Ask the author of `<jar>` to include the config. |
| `Mixin config <config> in <jar> requires <mixin>, which is not in that JAR. Update or remove <jar>.` | **Stops.** |
| `Mixin config <config> in <jar> has the same name as the one in <jar> and an overlapping mixin package. Give each config a unique name.` | **Stops:** Remove one JAR until its author renames the config. |
| `Mixin config <config> in <jar> has the same name as the one in <jar>. It is applied as <alias>. ...` | Ask the author to rename the config. |
| `Mixin config <config> in <jar> is identical to the one in <jar>. It is applied once. ...` | Remove the duplicate copy. |
| `Mixin cannot read config <config> in <jar>: <error>. Update or remove <jar>.` | **Stops:** Invalid JSON or rejected config. |
| `Cannot read Mixin class <class> of <jar> from config <config>: <error>. Update or remove <jar>.` | **Stops:** Damaged class file. |
| `Mixin class <class> of <jar> uses @IfMixin, which Hyinit 0.6.0 removed. Decide in IMixinConfigPlugin.shouldApplyMixin with HyinitDiagnostics.mixinApplied instead. Update or remove <jar>.` | **Stops startup and `--write-fingerprints`:** Request a build without `@IfMixin` to avoid unintended Mixins. |
| `Mixins from <jar> and <jar> conflict on <class>.<method>: @<kind> from <jar>, @<kind> from <jar>. They may not work together.` | Only one overwrite or redirect wins, and an overwrite can hide the original code from injectors. |
| `Hyinit could not check the Mixins of <class> for conflicts` | Send Hyinit the stack trace for the unchecked class. |
| `Mixin <mixin> from <config> could not be prepared and was skipped` | Update or remove the affected JAR. |
| `Mixin <mixin> from <config> could not be applied to <class> and was skipped` | Update or remove the JAR for this target. |
| `Class '<class>' is present in the parent classloader but does not have a valid resource URL <url>` | Report the class load failure to Hyinit with your start command. |
| `Skipping loadLocalClass with null class name` | Report this failed lookup to Hyinit with your plugin list. |
| `The <annotation> range "<range>" on <element> of <jar> is not a valid version range, so <element> is skipped. Update <jar>. The next minor version of Hyinit stops startup on this.` | Ask the author to fix the range. |
| `The <annotation> plugin ID "<id>" on <element> of <jar> is not a Group:Name ID, so <element> is skipped. Update <jar>. The next minor version of Hyinit stops startup on this.` | Ask the author for an ID with exactly two parts separated by `:`. |
| `<jar> asks for <Group:Name> <range> in @IfPlugin, but <Group:Name> has no readable version. The condition counts as not matching.` | Ask the author to set `Version` since `@IfPlugin` skips the element and `@UnlessPlugin` keeps it. |
| `Cannot list the Mixin classes of <config>` | Mixins apply, but send Hyinit the stack trace. |

## Fingerprints

`--check-mixins` reports Mixin member and fingerprint warnings. Changes do not prevent Mixins from applying. Changed fields add `and <n> field(s)` to the message.

[Plugin code checks](/mod/hyinit/installing-hyinit#check-mods-after-an-update) run with `--check-mods` or for early plugins with `--check-mixins`. They also flag code behind version checks. For classes or lambdas missing an abstract method, `override` in [`check.mods.findings`](/mod/hyinit/installing-hyinit#report-file) identifies a likely previous signature.

| Message | Cause and fix |
| --- | --- |
| `Hytale changed <n> method(s) that <jar> was built against, compared with its fingerprints for Hytale <version>. Check that its Mixins still behave.` | Test or update the JAR, using `--report` to see changed methods and fields. |
| `<n> Mixin(s) of <jar> have no fingerprints for Hytale <version>. Check that they still behave.` | Ask for a matching build that includes these active Mixins in the baseline. |
| `<jar> has no fingerprints for Hytale <version> or older. Its Mixins are not compared.` | All baselines are newer, so request a matching build. |
| `<jar> has fingerprints, but the Hytale version is unknown. Its Mixins are not compared.` | Use an official server JAR with `Implementation-Version`. |
| `Mixins of <jar> use <n> member(s) that Hytale <version> does not have: <class>.<member>. They fail when that code runs.` | Update the JAR for this Hytale version. |
| `Mixins of <jar> shadow <n> member(s) that Hytale <version> does not have: <class>.<member>. Mixin cannot apply them.` | Update the JAR to fix the missing `@Shadow`. |
| `<jar> uses <n> member(s) that Hytale <version> does not have. The first is <class>.<member>, used by <class>. It fails when <class> is used.` | Update the plugin to avoid `NoSuchMethodError`, `NoSuchFieldError` or `NoClassDefFoundError` when the affected code runs. |
| `<jar> does not implement <n> method(s) that Hytale <version> requires. The first is <class>.<member>, missing in <class>. It fails when <class> is used.` | Update the plugin because `AbstractMethodError` on the world thread can crash and reload the world. |
| `<jar> uses <n> member(s) that Hytale <version> does not have and does not implement <n> method(s) that Hytale <version> requires. The first is ...` | Update the plugin for both problems. |
| `Cannot check <jar>. It cannot be read.` | Check the trace for an unreadable JAR or class, which counts toward `--strict`. |
| `Cannot read <server jar> to check the plugin JARs` | Make the server JAR readable or `--check-mods` checks nothing. |
| `<jar> has fingerprints in an unknown format. Build it again with --write-fingerprints.` | Ask the author for a new build to restore comparisons. |
| `<jar> has fingerprints from a newer Hyinit. Update Hyinit.` | Comparisons are skipped. |
| `<jar> sets HyinitChangedTargets but has no fingerprints. Build it with --write-fingerprints.` | Mixins apply, but ask the author for a new build. |
| `<server jar> reports Hytale 0.0.0-dev, not a Maven version. Name it with --fingerprint-server=<version>=<server jar>.` | **Stops `--write-fingerprints`:** Supply the Maven version before the path, also for `<server jar> has no Hytale version`. |
| `Two server JARs give Hytale <version>: <jar> and <jar>.` | **Stops `--write-fingerprints`:** Drop one JAR or use distinct versions with `--fingerprint-server=<version>=<server jar>`. |
| `<jar> lists Mixin config <config>, which is not in the JAR.` | **Stops `--write-fingerprints`:** Fix `manifest.json` or add the config to avoid startup failures too. |
| `<jar> has no Mixin class <class>, which <config> lists.` | **Stops `--write-fingerprints`:** Fix or add the class, which startup checks skip. |
| `<jar> has Mixin config <config> without a package.` | **Stops `--write-fingerprints`:** Add `package` to the config, which startup checks skip. |
| `Cannot compare the fingerprints in <jar> with <server jar>` | Check the trace and request a build with readable fingerprints. |
| `Cannot check the members that <jar> uses against <server jar>` | Mixins apply, but check the trace for an unreadable class. |
| `Cannot check the plugin code of <jar> against <server jar>` | Check the `--check-mixins` trace for an unreadable plugin class. |
| `Cannot read <server jar> to compare the fingerprints` | Make the server JAR readable to restore comparisons. |
| `<jar> sets HyinitChangedTargets to "<value>", which this Hyinit does not know. It is treated as "compare", the only valid value.` | Replace `"warn"` or `"skip"` with `"compare"`, which neither logs changes at startup nor skips changed Mixins. |

## Check Mixins

| Message | Cause and fix |
| --- | --- |
| `<failed> of <total> Mixin target classes failed: <class>, <class>` | **Exit 1:** Update or remove the JAR named in the errors above. |
| `The Mixin configs of <count> JARs could not be prepared: <jar>, <jar>. Update or remove them.` | **Exit 1:** Earlier errors name each Mixin and missing target. |
| `<count> Mixin(s) of optional configs could not be applied and were skipped: <mixin>, <mixin>. The warnings above show why.` | **Exit 1:** Update or remove the JAR named in `Mixin prepare/apply for mod <jar> failed`. |
| `Loading <class> failed` | Read the trace below. |
| `Mixin target <class> was not found.` | This warning does not count as a failure. |
| `<jar>: not prepared, see its error` | See the earlier error for the Mixin and missing target, then update or remove the JAR. |
| `<count> warning(s) count as failures with --strict: <warning>` | **Exit 1:** Fix the warnings or drop `--strict`. |
| `Checked <n> plugin JAR(s) against Hytale <version>: <n> warning(s).` | `--check-mods` passed, with affected JARs listed above. |
| `<option> only works together with <option>.` | **Exit 1 before startup:** Use `--fingerprint-server` only with `--write-fingerprints`. |
| `<option> only works together with --check-mixins or --check-mods, so it is ignored. The next minor version of Hyinit stops startup on this.` | Add a check or remove `--strict` or `--report` before starting the server. |

## Debug switches

Put `-Dhyinit.failOnClassConflicts=true` or `-Dhyinit.debugClassLoader=true` before `-jar`. See [Options](/mod/hyinit/installing-hyinit#options) for defaults and effects.
