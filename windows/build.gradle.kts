import java.security.MessageDigest
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import javax.inject.Inject

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin { jvmToolchain(17) }

val kikuVersion = "1.8.15" // bump this every release or windows gets confused as hell
val kikuUpgradeUuid = "5a0f3c7e-9b8d-4e21-a6f4-2c1d7e9b4a63" // NEVER change this or upgrades break for everyone

dependencies {
    implementation(compose.desktop.windows_x64)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("dev.chrisbanes.haze:haze:1.1.1")
    // ffmpeg lgpl, does all the heavy lifting
    implementation("org.bytedeco:ffmpeg:7.1-1.5.11")
    implementation("org.bytedeco:ffmpeg:7.1-1.5.11:windows-x86_64")
    implementation("org.bytedeco:javacpp:1.5.11:windows-x86_64")
    implementation("net.java.dev.jna:jna-platform:5.15.0") // dark title bar
    implementation("org.json:json:20240303")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "com.kiku.player.MainKt"
        buildTypes.release.proguard {
            obfuscate.set(true) // compose jams in -dontobfuscate otherwise, rules.pro cant override it
            optimize.set(false) // optimizer wrecks stackmaps (VerifyError). rename+flatten is the protection anyway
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

// ffmpeg dlls in build dir
tasks.test {
    systemProperty("org.bytedeco.javacpp.cachedir", layout.buildDirectory.dir("javacpp").get().asFile.path)
    // sandbox by default. a test touching Store before any setup wrote into the REAL %APPDATA%\Kiku once (1 dec). never again
    val sandbox = File(System.getProperty("java.io.tmpdir"), "kiku-tests")
    systemProperty("kiku.data", File(sandbox, "data").path)
    systemProperty("kiku.music", File(sandbox, "music").path)
    systemProperty("kiku.documents", File(sandbox, "documents").path)
    System.getenv("KIKU_RENDER_API")?.let { systemProperty("skiko.renderApi", it) } // e.g. OPENGL
}

// legal docs
sourceSets["main"].resources.srcDir(rootProject.file("docs/legal"))

// installer: jpackage msi + csc screens + wix burn. its a frankenstein, dont touch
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
    val dotnet = File(System.getenv("WINDIR") ?: "C:/Windows", "Microsoft.NET/Framework/v4.0.30319") // java.io.File flips the slashes, whatever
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
        // msi sha256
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
