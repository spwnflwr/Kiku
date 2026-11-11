import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin { jvmToolchain(17) }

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
            packageVersion = "1.3.1"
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
                upgradeUuid = "5a0f3c7e-9b8d-4e21-a6f4-2c1d7e9b4a63" // never change: it's how Windows knows a new version replaces the old
            }
        }
    }
}

// Tests unpack FFmpeg's DLLs inside the build folder, not into the home folder.
tasks.test { systemProperty("org.bytedeco.javacpp.cachedir", layout.buildDirectory.dir("javacpp").get().asFile.path) }

// The terms people read in the app are the published documents themselves.
sourceSets["main"].resources.srcDir(rootProject.file("docs/legal"))
