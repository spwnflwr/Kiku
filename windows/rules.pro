# FFmpeg's bridge (JavaCPP) and JNA find classes, fields and methods by name from native code, so nothing in them may
# be renamed or removed. Everything else, mostly the unused icons, is shrunk away.
-keep class org.bytedeco.** { *; }
# FFmpeg calls Kiku's own callbacks (reading a song still arriving) by their method name, call.
-keep class * extends org.bytedeco.javacpp.FunctionPointer { *; }
-keep class com.sun.jna.** { *; }
-keep interface com.kiku.player.Dwm { *; }
-keep interface com.kiku.player.User32Extra { *; }
-keep interface com.kiku.player.Shell { *; }
-keep class org.json.** { *; }
-dontwarn org.bytedeco.**
-dontwarn com.sun.jna.**
-dontwarn org.json.**
-dontobfuscate
# A library Compose pulls in can turn dates into JSON with kotlinx.serialization, which Kiku doesn't use.
-dontwarn kotlinx.datetime.**
-dontwarn kotlinx.serialization.**
