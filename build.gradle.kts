plugins {
    java
    `maven-publish`
    alias(libs.plugins.spotless)
    alias(libs.plugins.shadow)
}

/* Project Properties */
val projectGroup    = project.property("project_group")     as String
val projectVersion  = project.property("project_version")   as String

group = projectGroup
version = projectVersion

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of((findProperty("javaToolchain") as String?)?.toInt() ?: 25))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
}

val api: SourceSet = sourceSets.create("api")

spotless {
    java {
        palantirJavaFormat()
    }
}

repositories {
    mavenCentral()
    maven("https://maven.hytale.com/release") {
        content {
            includeGroup("com.hypixel.hytale")
        }
    }
    maven("https://maven.hytale.com/pre-release") {
        content { includeGroup("com.hypixel.hytale") }
    }
}

val localHytaleServerJar = (findProperty("hytaleServerJar") as String?)?.trim().orEmpty()

dependencyLocking {
    lockAllConfigurations()
    ignoredDependencies.add("com.hypixel.hytale:Server")
}

dependencies {
    if (localHytaleServerJar.isNotEmpty()) {
        val localJar = file(localHytaleServerJar)
        if (!localJar.isFile) {
            throw GradleException("hytaleServerJar does not exist: ${localJar.absolutePath}")
        }
        compileOnly(files(localJar))
        testCompileOnly(files(localJar))
        testRuntimeOnly(files(localJar))
    } else {
        compileOnly(libs.hytale)
        testCompileOnly(libs.hytale)
        testRuntimeOnly(libs.hytale)
    }

    implementation(api.output.classesDirs)
    implementation(libs.mixin)
    implementation(libs.mixinextras)
    implementation(libs.asm.tree)
    implementation(libs.gson)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    constraints {
        implementation(libs.asm.analysis)
        implementation(libs.asm.commons)
        implementation(libs.asm.util)
    }
}

base {
    archivesName.set("Hyinit")
}

val hytaleServerJar: FileCollection = if (localHytaleServerJar.isNotEmpty()) {
    files(localHytaleServerJar)
} else {
    configurations.detachedConfiguration(project.dependencies.create(libs.hytale.get())).apply {
        isTransitive = false
    }
}

tasks {
    withType<Jar>().configureEach {
        manifest.attributes("Hytale-Server" to libs.hytale.get().versionConstraint.requiredVersion)
    }

    processResources {
        inputs.property("version", version)
        filteringCharset = "UTF-8"

        filesMatching("manifest.json") {
            expand(
                "version" to version
            )
        }
    }

    compileJava {
        options.encoding = "UTF-8"
    }

    named<JavaCompile>(api.compileJavaTaskName) {
        options.encoding = "UTF-8"
        options.release.set(21)
    }

    compileTestJava {
        options.encoding = "UTF-8"
    }

    val hytaleParityTest = register<Test>("hytaleParityTest") {
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        filter {
            includeTestsMatching("cc.irori.hyinit.util.VersionRangeTest")
        }
    }

    test {
        dependsOn(hytaleParityTest)
        classpath = classpath.minus(hytaleServerJar)
        filter {
            excludeTestsMatching("cc.irori.hyinit.util.VersionRangeTest")
        }
        useJUnitPlatform()
        forkEvery = 1
        jvmArgs("--add-opens=java.base/jdk.internal.loader=ALL-UNNAMED")
        systemProperty("hyinit.projectVersion", projectVersion)
        val fabricMixin = libs.versions.mixin.get()
        systemProperty("hyinit.fabricMixinVersion", fabricMixin.substringBefore("+"))
        systemProperty("hyinit.mixinVersion", fabricMixin.substringAfter("+mixin."))
        systemProperty("hyinit.mixinExtrasVersion", libs.versions.mixinextras.get())
    }

    shadowJar {
        archiveClassifier.set("")
        relocate("com.google.gson", "$projectGroup.libs.com.google.gson")
        exclude(
            "org/spongepowered/tools/**",
            "com/llamalad7/mixinextras/ap/**",
            "com/llamalad7/mixinextras/utils/MixinAPInternals*.class",
            "META-INF/services/javax.annotation.processing.Processor",
            "META-INF/services/org.spongepowered.tools.*",
            "META-INF/services/cpw.mods.*",
            "com/google/errorprone/**",
            "org/spongepowered/asm/service/mojang/**",
            "org/spongepowered/asm/service/modlauncher/**",
            "org/spongepowered/asm/launch/platform/MixinPlatformAgentMinecraftForge*.class",
            "org/spongepowered/asm/launch/platform/MixinPlatformAgentFMLLegacy*.class",
            "org/spongepowered/asm/launch/platform/MixinPlatformAgentLiteLoaderLegacy*.class",
            "org/spongepowered/asm/launch/platform/container/ContainerHandleModLauncher*.class",
            "META-INF/maven/**",
            "META-INF/proguard/**",
            "fabric.mod.json",
            "LICENSE.txt",
            "LICENSE_MixinExtras")
        minimize {
            exclude(dependency("net.fabricmc:.*:.*"))
            exclude(dependency("io.github.llamalad7:.*:.*"))
            exclude(dependency("org.ow2.asm:.*:.*"))
            exclude(dependency("com.google.errorprone:.*:.*"))
        }
        from(listOf("LICENSE", "NOTICE")) {
            into("META-INF/hyinit")
        }
        from("licenses") {
            into("META-INF/hyinit/licenses")
        }
        addMultiReleaseAttribute.set(false)
    }

    val apiJar = register<Jar>("apiJar") {
        archiveBaseName.set("hyinit-api")
        from(api.output)
        from("LICENSE") {
            into("META-INF")
        }
    }

    val apiSourcesJar = register<Jar>("apiSourcesJar") {
        archiveBaseName.set("hyinit-api")
        archiveClassifier.set("sources")
        from(api.allSource)
        from("LICENSE") {
            into("META-INF")
        }
    }

    publishing {
        publications {
            create<MavenPublication>("api") {
                artifactId = "hyinit-api"
                artifact(apiJar)
                artifact(apiSourcesJar)
                pom {
                    name.set("Hyinit API")
                    description.set("Annotations for conditional Hyinit Mixins")
                    url.set("https://github.com/IroriPowered/hyinit")
                    licenses {
                        license {
                            name.set("MIT")
                            url.set("https://github.com/IroriPowered/hyinit/blob/master/LICENSE")
                        }
                    }
                }
            }
        }
    }

    build {
        dependsOn(spotlessCheck, shadowJar, "apiJar")
    }

    jar {
        enabled = false
        archiveClassifier.set("disabled")
        manifest {
            attributes(
                "Main-Class" to "cc.irori.hyinit.Main",
                "Add-Opens" to "java.base/jdk.internal.loader java.base/java.util",
                "Enable-Native-Access" to "ALL-UNNAMED",
            )
        }
    }

    register("printHytaleServerJar") {
        inputs.files(hytaleServerJar)
        doLast {
            println(hytaleServerJar.singleFile.absolutePath)
        }
    }
}
