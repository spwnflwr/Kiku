# One-file Kiku (Enigma Virtual Box)

jpackage lays Kiku out as `Kiku.exe` + `app\` (the jars) + `runtime\` (the JVM). This folds the two
folders *into* the exe with a virtual filesystem: on disk there is only `Kiku.exe`, and the jars never
get unpacked where anyone can read them. Combined with the obfuscation in `windows/rules.pro`, that's
as far as a JVM app can realistically be hidden without paid tooling.

## First time (once, in the GUI)

1. Build the obfuscated app-image:
   `gradlew :windows:createReleaseDistributable`
   → `windows\build\compose\binaries\main-release\app\Kiku\`
2. Install **Enigma Virtual Box** (free, commercial use OK): https://enigmaprotector.com/en/downloads.html
3. Open it and:
   - **Enter Input File Name**: the `Kiku.exe` in the app-image folder above.
   - **Add → Add Folder Recursive**: pick the same app-image folder, so `app\` and `runtime\` go in.
     Drag the added `app` and `runtime` nodes under `%DEFAULT FOLDER%` if they aren't already.
   - **Files options**: tick **Compress Files**. Leave **Delete Extracted On Exit** off
     (nothing is extracted — it stays virtual).
   - **File → Save As** → `windows\pack\Kiku.evb`.
   - **Process** once to confirm it runs.
4. Run the packed exe and check it opens, plays, and shows the taskbar player.

## Every build after that

```
gradlew :windows:createReleaseDistributable
pwsh windows\pack\pack.ps1
```
→ `Kiku-<version>-portable.exe` in the repo root. `pack.ps1` reuses `Kiku.evb` and just repoints the
input/output, so no GUI needed — **unless the jar list changed** (new dependency / version). When that
happens, redo the GUI "Add Folder Recursive" so the new files are included, and Save again.

## Shipping it

The portable exe is the whole app in one file — it can ship as-is. To keep the installer experience,
have the Burn bundle lay down this single exe instead of the jpackage app-image tree; that's a separate
change to `installer\bundle.wxs`, do it once the portable exe is confirmed good on a clean machine.

## Note

Enigma's virtual FS raises the bar a lot but is not unbreakable — a determined attacker can still dump
the JVM's loaded classes from memory. The obfuscation is what makes those dumps useless to read.
