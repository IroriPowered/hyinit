# Hyinit

[Documentation](https://wiki.hytalemodding.dev/mod/hyinit)

## Releases

Each [release](https://github.com/IroriPowered/hyinit/releases) has two files: `Hyinit-<version>.jar` for servers, and `hyinit-api-<version>.jar` with only the `cc.irori.hyinit.api` annotations for plugin compile classpaths. `./gradlew build` writes both to `build/libs`. The release notes list what changed since the previous release.

The build resolves the latest Hytale release from Hytale Maven. To reproduce a build, pass `-PhytaleVersion=<version>` using `Hytale-Server` from `META-INF/MANIFEST.MF`, or supply the matching JAR with `-PhytaleServerJar=<path>`. CI checks that same launcher against the latest release and pre-release.

Both files and their `SHA256SUMS.txt` come from the CI run of the release tag: pushing a version tag builds and verifies that commit, and the release workflow attaches exactly the files that run tested to a draft release. To check a download, run `sha256sum -c SHA256SUMS.txt --ignore-missing` next to it.

## Licence

Hyinit is licensed under the [MIT License](LICENSE). Its class loader and Mixin service derive from Fabric Loader's Knot under the Apache License 2.0. See [NOTICE](NOTICE).
