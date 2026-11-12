import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin { jvmToolchain(17) }

val kikuVersion = "1.5.1" // Windows identifies an installed version by this, so every release gets a new one
val kikuUpgradeUuid = "5a0f3c7e-9b8d-4e21-a6f4-2c1d7e9b4a63" // never change: it's how Windows knows a new version replaces the old

dependencies {
    implementation(compose.desktop.windows_x64)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("dev.chrisbanes.haze:haze:1.1.1")
    // FFmpeg reads and decodes every format Kiku plays, FLAC included. The LGPL build, linked as separate DLLs.
    implementation("org.bytedeco:ffmpeg:7.1-1.5.11")
    implementation("org.bytedeco:ffmpeg:7.1-1.5.11:windows-x86_64")
    implementation("org.bytedeco:javacpp:1.5.11:windows-x86_64")
    implementation("net.java.dev.jna:jna-platform:5.15.0") // the dark title bar
    implementation("org.json:json:20240303")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "com.kiku.player.MainKt"
        buildTypes.release.proguard {
            configurationFiles.from(project.file("rules.pro"))
        }
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Kiku"
            packageVersion = kikuVersion
            description = "Kiku music player"
            vendor = "hannya-man"
            copyright = "Copyright (c) 2026 hannya-man. MIT License."
            licenseFile.set(rootProject.file("LICENSE"))
            modules("java.desktop", "java.logging", "java.management", "java.instrument", "java.naming", "jdk.unsupported", "jdk.crypto.ec")
            windows {
                iconFile.set(project.file("kiku.ico"))
                menuGroup = "Kiku"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = kikuUpgradeUuid
            }
        }
    }
}

// Tests unpack FFmpeg's DLLs inside the build folder, not into the home folder.
tasks.test { systemProperty("org.bytedeco.javacpp.cachedir", layout.buildDirectory.dir("javacpp").get().asFile.path) }

// The terms people read in the app are the published documents themselves.
sourceSets["main"].resources.srcDir(rootProject.file("docs/legal"))

/*
 * The installer people download, with Kiku's own black-and-white screens: jpackage wraps the app Compose built, using
 * installer/main.wxs. jpackage only copies files it knows into its build, so the picture's full path goes in through
 * the overrides.wxi written here. Builds build/installer/Kiku-<version>.exe.
 */
val packageInstaller by tasks.registering(Exec::class) {
    group = "compose desktop"
    description = "Builds the Windows installer with Kiku's own screens."
    dependsOn("createReleaseDistributable", ":unzipWix")
    val appImage = layout.buildDirectory.dir("compose/binaries/main-release/app/Kiku")
    val resources = layout.buildDirectory.dir("installer-resources")
    val out = layout.buildDirectory.dir("installer")
    val temp = layout.buildDirectory.dir("installer-temp")
    val wix = rootProject.layout.buildDirectory.dir("wix311")
    val jpackage = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }
        .map { it.metadata.installationPath.file("bin/jpackage.exe").asFile.path }
    inputs.dir(appImage)
    inputs.dir("installer")
    outputs.dir(out)
    doFirst {
        delete(out, resources, temp)
        val dir = resources.get().asFile.apply { mkdirs() }
        file("installer/main.wxs").copyTo(File(dir, "main.wxs"))
        val art = file("installer").absolutePath
        File(dir, "overrides.wxi").writeText("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<Include>\n  <?define KikuArtDir = \"$art\" ?>\n</Include>\n")
        environment("PATH", wix.get().asFile.path + File.pathSeparator + System.getenv("PATH"))
        commandLine(
            jpackage.get(), "--type", "exe", "--app-image", appImage.get().asFile.path,
            "--name", "Kiku", "--app-version", kikuVersion, "--vendor", "hannya-man", "--description", "Kiku music player",
            "--copyright", "Copyright (c) 2026 hannya-man. MIT License.", "--icon", file("kiku.ico").path,
            "--win-per-user-install", "--win-dir-chooser", "--win-menu", "--win-menu-group", "Kiku", "--win-shortcut",
            "--win-upgrade-uuid", kikuUpgradeUuid, "--resource-dir", dir.path, "--dest", out.get().asFile.path,
            "--temp", temp.get().asFile.path, // keeps the .msi inside, so its screens can be checked without installing
        )
    }
}
