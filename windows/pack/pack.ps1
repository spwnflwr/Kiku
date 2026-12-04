# Packs the built Kiku app-image into a single Kiku.exe with Enigma Virtual Box.
# app\ and runtime\ get virtualized inside the exe - they never land on disk unpacked.
#
# One-time setup: install Enigma Virtual Box (free) from https://enigmaprotector.com/en/downloads.html,
# then create Kiku.evb once with the GUI (see README.md). After that this script rebuilds it headless.
param(
    [string]$Console = "C:\Program Files (x86)\Enigma Virtual Box\enigmavbconsole.exe",
    [string]$Evb = "$PSScriptRoot\Kiku.evb"
)
$ErrorActionPreference = "Stop"
$root = Resolve-Path "$PSScriptRoot\..\.."
$image = "$root\windows\build\compose\binaries\main-release\app\Kiku"
$version = (Get-Item "$image\Kiku.exe").VersionInfo.FileVersion
$out = "$root\Kiku-$version-portable.exe"

if (-not (Test-Path "$image\Kiku.exe")) { throw "No app-image. Run: gradlew :windows:createReleaseDistributable" }
if (-not (Test-Path $Console)) { throw "enigmavbconsole.exe not found at $Console. Install Enigma Virtual Box or pass -Console." }
if (-not (Test-Path $Evb)) { throw "No $Evb yet. Build it once in the Enigma GUI (see README.md), then re-run." }

# point the saved project at this build's input/output, leave the file tree alone
$xml = Get-Content $Evb -Raw
$xml = $xml -replace "(?s)<InputFile>.*?</InputFile>", "<InputFile>$image\Kiku.exe</InputFile>"
$xml = $xml -replace "(?s)<OutputFile>.*?</OutputFile>", "<OutputFile>$out</OutputFile>"
$tmp = "$PSScriptRoot\Kiku.build.evb"
Set-Content -Path $tmp -Value $xml -Encoding UTF8

& $Console $tmp
if ($LASTEXITCODE -ne 0) { throw "enigmavbconsole failed ($LASTEXITCODE)" }
Remove-Item $tmp -ErrorAction SilentlyContinue

if (-not (Test-Path $out)) { throw "Enigma made no output" }
"packed -> $out ({0:N0} KB)" -f ((Get-Item $out).Length / 1KB)
