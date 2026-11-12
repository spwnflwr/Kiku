# Open-source licences

Kiku is free software under the MIT License, made by hannya-man. It's built on other people's open-source work, listed here with the licence each comes under. The full licence texts follow.

## Kiku for Windows

- FFmpeg 7.1, which reads and decodes the music. LGPL 2.1 or later. Kiku uses it unchanged, as separate libraries from the bytedeco build, so it can be swapped for another build. Its source code is at ffmpeg.org and github.com/bytedeco/javacpp-presets.
- JavaCPP and its FFmpeg presets, by bytedeco, which connect Kiku to FFmpeg. Apache License 2.0.
- Compose Multiplatform by JetBrains, with Kotlin and kotlinx.coroutines. Apache License 2.0.
- Skia, which draws the screens, through Skiko. Skia: BSD 3-Clause License. Skiko: Apache License 2.0.
- Haze by Chris Banes, for the glass. Apache License 2.0.
- JNA, which lets Kiku use Windows' own features. Apache License 2.0, also offered under the LGPL 2.1.
- JSON-java (org.json). Public domain.
- The Java runtime (OpenJDK 17). GPL 2 with the Classpath Exception. Its own notices are in the runtime\legal folder inside Kiku's install folder.

## Kiku for Android

- Jetpack Compose, AndroidX (Activity, Core, Lifecycle, Palette) and Media3 (ExoPlayer and media sessions), by Google. Apache License 2.0.
- Kotlin and kotlinx.coroutines. Apache License 2.0.
- Haze by Chris Banes, for the glass. Apache License 2.0.

## Kiku for iPhone

Only Apple's own frameworks.
