# Contributing to Kiku

Thanks for your interest in Kiku. Bug reports, fixes, documentation and testing on real devices are all welcome.

By taking part you agree to follow the [code of conduct](CODE_OF_CONDUCT.md).

## Before you start

- **Found a bug?** Search the [open issues](https://github.com/hannya-man/Kiku/issues) first, then open one using the bug report form.
- **Want to add a feature or make a large change?** Open an issue first, so we can agree on the direction before you spend time on it.
- **Found a security problem?** Don't open a public issue. Follow the [security policy](SECURITY.md) instead.

## Setting up

You need **JDK 17** and the **Android SDK with platform 35**. Android Studio can install the SDK for you. The app runs on Android 9 (API 28) and newer.

```sh
git clone https://github.com/hannya-man/Kiku.git
cd Kiku
./gradlew testDebugUnitTest   # on Windows: gradlew.bat testDebugUnitTest
./gradlew installDebug        # install on a connected device or emulator
```

If Gradle can't find the SDK, set `ANDROID_HOME`, or create a `local.properties` file containing `sdk.dir=/path/to/Android/Sdk`. That file is specific to your machine and is ignored by Git.

Two things are worth knowing about the build types:

- **Debug builds install beside a normal copy of Kiku** as `com.kiku.player.debug`, with their own separate data. Test on the debug copy so your real library and account stay untouched.
- **Debug builds stutter, and that's expected.** Compose only runs smoothly after R8 has optimised it, so judge animations and scrolling on a release build (`./gradlew assembleRelease`).

The iPhone version is a separate SwiftUI app in [`ios/`](ios), with no code shared with Android. Compiling it needs a Mac, or the [iOS workflow](.github/workflows/ios.yml), which runs on every change to it. A feature or fix in one should usually be made in the other too, and both have matching unit tests.

The Windows version is a Compose for Desktop module in [`windows/`](windows), in the same Gradle build. Its installer comes from `./gradlew :windows:packageInstaller`, with Kiku's own screens from [`windows/installer`](windows/installer). It follows the Android app's design but has its own code: FFmpeg does the decoding and Java's sound output plays it. `./gradlew :windows:test` runs its tests on Windows, and setting `KIKU_SHOTS` and `KIKU_SHOTS_MUSIC` makes its `Screenshots` test draw each screen to a PNG without opening a window.

## Ground rules for changes

### Privacy

Kiku tells people exactly what leaves their device. Keep that true:

- Anything new that sends data off the device must be listed in the [privacy notice](docs/legal/PRIVACY.md), and summed up under [What leaves your device](README.md#what-leaves-your-device), in the same pull request. The app shows the privacy notice and the [terms](docs/legal/TERMS.md) themselves, so keep them plain text: headings, paragraphs and `- ` lists only.
- Optional online features must stay off until the person turns them on.
- No analytics, tracking or advertising code.

### Network code

The Online screen connects to a real peer-to-peer network run by other people, so please be careful with it:

- **Never test against the real network, and never automate account creation.** The [protocol documentation](https://nicotine-plus.org/doc/SLSKPROTOCOL.html) asks developers not to. Use a local server such as [Soulfind](https://github.com/soulfind-dev/soulfind). Debug builds can point at one:

  ```sh
  adb shell am start -n com.kiku.player.debug/com.kiku.player.MainActivity --es kiku_server HOST:PORT
  ```

  On iPhone, set the `KIKU_SERVER` environment variable instead. [`ios/ci/fake_network.py`](ios/ci/fake_network.py) is a small stand-in network: it serves downloads, including refusals and fake files, and when sharing is on it plays strangers who browse, attack and download from Kiku, logging PASS or FAIL for each check. This override only exists in debug builds, because in a release build it could be used to redirect passwords. Debug builds without it refuse to connect at all, so a test copy with sharing on can't reach the real network by accident.
- **Treat everything from the network as hostile.** Peers control file names, paths, sizes and message contents. Keep the existing limits, and add a unit test for any new parsing.
- **Kiku stays outbound-only.** Please don't add listening sockets. Sharing stays opt-in and limited to Kiku's own downloads folder, and a path a peer asks for must only ever be compared with the shared list, never used to open a file.
- **The app's interface doesn't name the network.** It talks about "Online" and shared music, and the README explains which network that is.

### Design

- **Liquid glass everywhere.** Surfaces use `Modifier.liquidGlass`. Real blur needs Android 12, and older versions keep the glass see-through instead of falling back to a solid colour.
- **Check visual changes on both paths:** Android 12 or newer (blur) and Android 11 or older (no blur).

### Code style

- Follow the [official Kotlin style](https://kotlinlang.org/docs/coding-conventions.html). Match the code around your change.
- Write comments that explain *why*, not what.
- Mark a known limit with a comment in the form `// shortcut: <the limit>, <when to upgrade>`, so it can be found later.
- Be sparing with new dependencies. If a few lines of code can do the job, prefer those.

## Tests

Unit tests live in [KikuTest.kt](app/src/test/java/com/kiku/player/KikuTest.kt) and run on your computer, with no device needed:

```sh
./gradlew testDebugUnitTest
```

New logic should come with a test, especially anything that parses, sorts or handles data from the network. Screens aren't unit tested, so please try visual changes on a device or emulator and include screenshots in your pull request.

## Pull requests

1. Create a branch from `main`, and keep each pull request to one change.
2. Make sure `./gradlew testDebugUnitTest assembleRelease` succeeds.
3. Update the documentation if behaviour changed.
4. Open the pull request and fill in the template.

Write commit messages in the imperative mood with a short summary line, for example `Keep the queue when a song is renamed`. Add detail below it if the reason isn't obvious.

## License

By contributing, you agree that your contributions are licensed under the project's [MIT License](LICENSE).
