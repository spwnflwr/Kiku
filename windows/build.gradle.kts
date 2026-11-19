import java.security.MessageDigest
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import javax.inject.Inject

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin { jvmToolchain(17) }

val kikuVersion = "1.8.7" // Windows identifies an installed version by this, so every release gets a new one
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
tasks.test {
    systemProperty("org.bytedeco.javacpp.cachedir", layout.buildDirectory.dir("javacpp").get().asFile.path)
    System.getenv("KIKU_RENDER_API")?.let { systemProperty("skiko.renderApi", it) } // e.g. OPENGL, to try a drawing mode
}

// The terms people read in the app are the published documents themselves.
sourceSets["main"].resources.srcDir(rootProject.file("docs/legal"))

/*
 * The installer people download, Kiku-<version>.exe in build/installer: jpackage makes Kiku's MSI from the app Compose
 * built, the C# compiler that comes with Windows builds Kiku's installer screens (installer/Setup.cs and Setup.xaml),
 * and WiX's Burn wraps the two into one exe (installer/bundle.wxs).
 */
interface Injected {
    @get:Inject val exec: ExecOperations
}

val packageInstaller by tasks.registering {
    group = "compose desktop"
    description = "Builds the Windows installer with Kiku's own animated screens."
    dependsOn("createReleaseDistributable", ":unzipWix")
    val appImage = layout.buildDirectory.dir("compose/binaries/main-release/app/Kiku")
    val out = layout.buildDirectory.dir("installer")
    val temp = layout.buildDirectory.dir("installer-temp")
    val wix = rootProject.layout.buildDirectory.dir("wix311")
    val jpackage = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }
        .map { it.metadata.installationPath.file("bin/jpackage.exe").asFile.path }
    val dotnet = File(System.getenv("WINDIR") ?: "C:/Windows", "Microsoft.NET/Framework/v4.0.30319") // java.io.File turns the slashes round
    val installer = file("installer")
    val icon = file("kiku.ico")
    val png = file("src/main/resources/kiku.png")
    val exec = objects.newInstance<Injected>().exec
    inputs.dir(appImage)
    inputs.dir(installer)
    outputs.dir(out)
    doLast {
        delete(out, temp)
        val work = temp.get().asFile.apply { mkdirs() }
        val tools = wix.get().asFile
        exec.exec {
            environment("PATH", tools.path + File.pathSeparator + System.getenv("PATH"))
            commandLine(
                jpackage.get(), "--type", "msi", "--app-image", appImage.get().asFile.path,
                "--name", "Kiku", "--app-version", kikuVersion, "--vendor", "hannya-man", "--description", "Kiku music player",
                "--copyright", "Copyright (c) 2026 hannya-man. MIT License.", "--icon", icon.path,
                "--win-per-user-install", "--win-menu", "--win-menu-group", "Kiku", "--win-shortcut",
                "--win-upgrade-uuid", kikuUpgradeUuid, "--dest", work.path, "--temp", File(work, "jpackage").path,
            )
        }
        // Its fingerprint, for the installer's screens to check the copy they install against.
        val msiSha256 = MessageDigest.getInstance("SHA-256").digest(File(work, "Kiku-$kikuVersion.msi").readBytes())
            .joinToString("") { "%02x".format(it) }
        val wpf = File(dotnet, "WPF")
        exec.exec {
            commandLine(
                File(dotnet, "csc.exe").path, "-nologo", "-target:library", "-optimize+", "-out:" + File(work, "KikuSetup.dll").path,
                "-reference:" + File(tools, "sdk/BootstrapperCore.dll").path, "-reference:" + File(wpf, "PresentationFramework.dll").path,
                "-reference:" + File(wpf, "PresentationCore.dll").path, "-reference:" + File(wpf, "WindowsBase.dll").path,
                "-reference:" + File(dotnet, "System.Xaml.dll").path, "-resource:" + File(installer, "Setup.xaml").path + ",Setup.xaml",
                "-resource:" + png.path + ",kiku.png", File(installer, "Setup.cs").path,
            )
        }
        exec.exec {
            commandLine(
                File(tools, "candle.exe").path, "-nologo", "-ext", "WixBalExtension", "-dVersion=$kikuVersion",
                "-dUpgradeCode={${kikuUpgradeUuid.uppercase()}}",
                "-dMsi=" + File(work, "Kiku-$kikuVersion.msi").path, "-dMsiSha256=$msiSha256", "-dSetup=" + work.path, "-dHere=" + installer.path,
                "-dIcon=" + icon.path, "-out", File(work, "bundle.wixobj").path, File(installer, "bundle.wxs").path,
            )
        }
        exec.exec {
            commandLine(
                File(tools, "light.exe").path, "-nologo", "-ext", "WixBalExtension",
                "-pdbout", File(work, "bundle.wixpdb").path, "-out", File(out.get().asFile, "Kiku-$kikuVersion.exe").path, File(work, "bundle.wixobj").path,
            )
        }
    }
}
