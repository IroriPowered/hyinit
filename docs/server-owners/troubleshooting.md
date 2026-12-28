---
title: "Troubleshooting"
order: 2
published: true
---

`<...>` marks a variable and a trailing `...` marks shortened text. **Stops** means startup fails. Otherwise Hyinit continues unless an exit is noted. It lists all early-plugin and Mixin condition problems before `Hyinit found <count> problems. Fix all of them to start the server.`

Messages that name a file or directory Hyinit cannot read or list need read access for the server user. For a Hyinit warning or error not listed here that does not say what to do, update Hyinit. If it remains, report it on the [Support Discord](https://discord.gg/y5kTgtQtgX) with the full log.

## Server JAR

| Message | Cause and fix |
| --- | --- |
| `Could not locate HytaleServer. Specify the path using --server-jar` | **Stops:** Put `HytaleServer.jar` beside Hyinit or pass `--server-jar`. |
| `Found <count> server JARs in <directory>: <jar>, <jar>. Keep one or choose one with --server-jar.` | **Stops:** None is named `HytaleServer.jar`. |
| `Cannot add <server jar> to the system class path, so early plugins ...` | **Info:** Only matters for early plugins that read server classes through the system class loader. Remove `-Djava.system.class.loader` or add the server JAR to `-cp`. |
| `The system class path already holds another copy of the server (<url>), so early plugins ...` | **Info:** Match `-cp` to `--server-jar` or remove the extra JAR. |
| `The Hytale version of <server jar> is unknown. ...` | Use an official server JAR. |
| `<Mixin error>. Update or remove Hyinit-<version>.jar.` after `Mixin transformation of <class> failed (applied by Hyinit-<version>.jar)` | **Stops:** Update Hyinit for this Hytale version. |
| `Hyinit could not patch <class>: <effect>` | Update Hyinit to restore the missing feature. |
| `Hyinit could not patch HytaleServer: Hytale's crash reporting stays on, ...` **Error** | Update Hyinit or set `SentryDsn` in `config.json` for your own [Sentry project](/mod/hyinit/installing-hyinit#crash-reporting). |
| `java.util.logging was set up before Hyinit started, with <class> from <loader>. Hytale's log handling may not work.` | Remove the agent or other startup option that started logging first. |

## Plugins

For one conflicting class, the message says `class` instead of `classes`.

| Message | Cause and fix |
| --- | --- |
| `[Hyinit] This server has no console to confirm early plugins. Add --accept-early-plugins to the start command to accept them.` | **Stops:** Services and containers without a terminal need `--accept-early-plugins`. |
| `<jar> has an invalid HyinitVersion "<range>": <reason>. Valid is a version range such as ">=0.6.0".` | **Stops:** Ask the author to fix `manifest.json`. |
| `Duplicate early plugin ID <Group:Name> in <jar> and <jar>. Remove one of the JARs.` | **Stops:** Applies even to disabled JARs and equal versions. |
| `Skipping <jar>. Hyinit loads Hyxin mods itself, so Hyxin is not needed and can be removed.` | Keep the mods without Hyxin. |
| `The Mixins of <jar> are not applied. It lists them only under Ignite.Mixins, ...` | Ask the author to list the configs under `Mixins`. Hyinit skips Ignite and does not support access wideners. |
| `Skipping <path>. It is an identical copy of <jar>, which is already loaded as a plugin.` | Remove the copy in `mods`. |
| `Skipping duplicate plugin <Group:Name> from <url>` | Keep the first manifest in URL order and remove the other JAR. |
| `Skipping the Mixins of <jar>. It requires <Group:Name> <range>, which is not installed or not enabled, so Hytale does not load it. Install or enable <Group:Name>.` | Only native plugins satisfy [requirements](/mod/hyinit/conditions-and-manifest-reference#required-plugins). |
| `Skipping the Mixins of <jar>. It requires <Group:Name> <range>, but <Group:Name> has <version>, so Hytale does not load it. Update <Group:Name> or <jar>.` | `no version` means the dependency lacks a manifest version. |
| `Skipping the Mixins of <jar>. Its <problem>, so Hytale cannot load it. Ask the author to fix the manifest.` | Hytale skips the plugin too. `<problem>` is `manifest.json has no Name`, `manifest.json has no Group`, `Version <value> is not a valid version`, `ServerVersion <value> is not a valid version range`, `<key> entry <Group:Name> <value> is not a valid version range` or `<key> <value> is not a map of plugin IDs to version ranges`. JSON strings keep their quotes. |
| `<jar> targets Hytale <range>, not <version>. Its Mixins still apply. Check for an update of <jar>.` | Test the JAR on this version. |
| `Skipping mixins for disabled plugin <Group:Name>` | Check [`config.json` and `DisabledByDefault`](/mod/hyinit/installing-hyinit#disable-a-plugin). |
| `========== HYINIT IS NOT A PLUGIN! ==========` | The server runs without Mixins. Move Hyinit to `earlyplugins`. If Hyinit already runs, the copy in `mods` only warns. |
| `Skipping <jar>. It cannot be read: <error>. Replace or remove <jar>.` | Both loaders skip unreadable JARs but scan hidden `.jar` files in early-plugin directories and `mods`, including macOS `._name.jar` files. |
| `Cannot read the early plugin <jar>: <error>. Replace or remove <jar>.` | **Stops:** A listed Mixin config is unreadable. |
| `Ignoring HyinitSharedPackages in <jar>: <reason>. Valid is an array of Java package names such as ["com.example.shared"]. ...` | Packages are not shared until the author fixes `manifest.json`. |
| `Ignoring HyinitMixinCompatibility in <jar>: <reason>. Valid is a string of the form 0.x.y up to <latest>. ...` | Hyinit uses the [default](/mod/hyinit/conditions-and-manifest-reference#hyinit-fields). |
| `<jar> and <jar> contain different versions of <count> classes (<class>, <class>). ...` | Remove one JAR or ask the author to relocate the bundled library. |
| `Ignoring <jar> for @IfPlugin and @UnlessPlugin. Its manifest.json cannot be read.` | Fix or remove the JAR. Hytale rejects it too. |

## Mixins

If Hytale fails to start, the server exits with status 1 after the crash report. Hytale handles later crashes on world threads.

Conflicting overwrites, redirects of one call or injections into an overwritten method warn once per method. Multiple `@Inject`, `@WrapOperation` or `@WrapMethod` alone do not count.

Skipped optional Mixins appear in [problems](/mod/hyinit/diagnostics-reference#problems) beside Mixin's own warning, not as Hyinit log lines. The rest of the config applies.

For an invalid range or ID, `@UnlessPlugin` keeps the element and the message says `kept`.

| Message | Cause and fix |
| --- | --- |
| `<Mixin error>. Update or remove <jar>.` | **Stops:** Update or remove the JAR. |
| `Mixin transformation of <class> failed (applied by <jar>, <jar>)` | The list names every JAR targeting the class, including Hyinit. Use the trace to find the failing one. |
| `This crash passed through <class>.<method> changed by <mixin> from <jar>.` | Send the crash and trace to that JAR's author first. |
| `java.lang.RuntimeException: Failed to create HytaleServer`, then exit status 1 | Read the trace and blame line for the startup crash. |
| `<jar> lists Mixin config <config>. Config names that start with _hyinit. are reserved for Hyinit. Update or remove <jar>.` | **Stops:** Plugins cannot replace Hyinit configs. |
| `<jar> lists Mixin config <config>, which is not in that JAR. Update or remove <jar>.` | **Stops:** No JAR supplies the config. |
| `Mixin config <config> is listed by <jar> but is not in that JAR. Using the copy in <other jar>. ...` | Ask the author of `<jar>` to include the config. |
| `Mixin config <config> in <jar> has the same name as the one in <jar> and an overlapping mixin package. Give each config a unique name.` | **Stops:** Remove one JAR. |
| `Mixin config <config> in <jar> has the same name as the one in <jar>. It is applied as <alias>. ...` | Ask the author to rename the config. |
| `Mixin config <config> in <jar> is identical to the one in <jar>. It is applied once. ...` | Remove the duplicate copy. |
| `Mixin cannot read config <config> in <jar>: <error>. Update or remove <jar>.` | **Stops:** Invalid JSON or rejected config. |
| `Cannot read Mixin class <class> of <jar> from config <config>: <error>. Update or remove <jar>.` | **Stops:** Damaged class file. |
| `Mixin class <class> of <jar> uses @IfMixin...` | **Stops startup and `--write-fingerprints`:** Ask for a build without `@IfMixin`. |
| `Mixins from <jar> and <jar> conflict on <class>.<method>: @<kind> from <jar>, @<kind> from <jar>. They may not work together.` | Only one overwrite or redirect wins, and an overwrite can hide the original code from injectors. Report it to both authors or remove one JAR. |
| `No @IfHytale range on the Mixin classes of <jar> matches Hytale <version>, so every Mixin class of it with @IfHytale is skipped: ...` | Install a build of `<jar>` made for this Hytale version. |
| `The @IfHytale range "<range>" on <element> of <jar> is not a valid version range, so <element> is skipped. Update <jar>. ...` | Ask the author to fix the range. For `@IfPlugin` and `@UnlessPlugin`, the message reads `range "<range>" for <Group:Name>`. |
| `The <annotation> plugin ID "<id>" on <element> of <jar> is not a Group:Name ID, so <element> is skipped. Update <jar>. ...` | Ask the author for an ID with exactly two parts separated by `:`. |
| `<jar> asks for <Group:Name> <range> in <annotation>, but <Group:Name> has no readable version. The condition counts as not matching.` | Ask the author of `<Group:Name>` to set `Version`. |

## Fingerprints

`--check-mixins` reports these warnings. Changes do not stop Mixins from applying.

[Plugin code checks](/mod/hyinit/installing-hyinit#check-mods-after-an-update) run with `--check-mods` or for early plugins with `--check-mixins`. A JAR with both problems gets one message joining both parts.

| Message | Cause and fix |
| --- | --- |
| `Hytale changed <n> method(s) that <jar> was built against, compared with its fingerprints for Hytale <version>. Check that its Mixins still behave.` | Test or update the JAR. Changed fields read `<n> field(s)` or add `and <n> field(s)`. `--report` lists the changed members. |
| `<n> Mixin(s) of <jar> have targets without fingerprints for Hytale <version>. Check that they still behave.` | Test the JAR or ask for a build with fingerprints for this Hytale version. `--report` lists the Mixins and targets. |
| `<jar> has no fingerprints for Hytale <version> or older. Its Mixins are not compared.` | Ask for a build for this Hytale version. |
| `Mixins of <jar> use <n> member(s) that Hytale <version> does not have: <class>.<member>. They fail when that code runs.` | Update the JAR for this Hytale version. |
| `Mixins of <jar> use <n> member(s) that Hytale <version> does not let them access: <class>.<member>. They fail when that code runs.` | Update the JAR for this Hytale version. |
| `Mixins of <jar> shadow <n> member(s) that Hytale <version> does not have: <class>.<member>. Mixin cannot apply them.` | Update the JAR to fix the missing `@Shadow`. |
| `<jar> uses <n> member(s) that Hytale <version> does not have. The first is <class>.<member>, used by <class>. It fails when <class> is used.` | Update the plugin. The code throws `NoSuchMethodError`, `NoSuchFieldError` or `NoClassDefFoundError` when it runs. |
| `<jar> uses <n> member(s) that Hytale <version> does not let it access. The first is <class>.<member>, used by <class>. It fails when <class> is used.` | Update the plugin. The code throws `IllegalAccessError` or `IncompatibleClassChangeError` when it runs. |
| `<jar> does not implement <n> method(s) that Hytale <version> requires. The first is <class>.<member>, missing in <class>. It fails when <class> is used.` | Update the plugin. `AbstractMethodError` on a world thread crashes the world. |

## Check Mixins

| Message | Cause and fix |
| --- | --- |
| `<failed> of <total> Mixin target classes failed: <class>, <class>` | **Exit 1:** Update or remove the JAR named in the errors above. |
| `The Mixin configs of <count> JARs could not be prepared: <jar>, <jar>. Update or remove them.` | **Exit 1:** Earlier errors name each Mixin and missing target. |
| `<count> Mixin(s) of optional configs could not be applied and were skipped: <mixin>, <mixin>. The warnings above show why.` | **Exit 1:** Update or remove the JAR named in `Mixin apply for mod <jar> failed` or `Mixin prepare for mod <jar> failed`. |
| `Mixin could not prepare the Mixin configs. See the errors above.` | **Exit 1:** Update or remove the JAR named in the errors above. |
| `<count> warning(s) count as failures with --strict: <warning>` | **Exit 1:** Fix the warnings or drop `--strict`. |
| `Mixin target <class> was not found.` | Does not fail the check, even with `--strict`. |
| `<option> only works together with --check-mixins or --check-mods, so it is ignored. ...` | Remove the option or add a check. |
