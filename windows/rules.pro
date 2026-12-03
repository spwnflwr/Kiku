# javacpp/jna find shit by name from native. keep EVERYTHING or it all breaks. dont touch
-keep class org.bytedeco.** { *; }
# callbacks by name, proguard keep your hands off
-keep class * extends org.bytedeco.javacpp.FunctionPointer { *; }
-keep class com.sun.jna.** { *; }
# jna calls these back by reflection
-keep class * implements com.sun.jna.Callback { *; }
-keep interface com.kiku.player.Dwm { *; }
-keep interface com.kiku.player.User32Extra { *; }
-keep interface com.kiku.player.Shell { *; }
-keep class org.json.** { *; }
# Dispatchers.Main finds this thru a service file only. proguard ate it and Main blew up in 1.8.8 ("Main dispatcher had failed to initialize")
-keep class kotlinx.coroutines.swing.SwingDispatcherFactory { *; }
-dontwarn org.bytedeco.**
-dontwarn com.sun.jna.**
-dontwarn org.json.**
-dontobfuscate
# unused serialization crap
-dontwarn kotlinx.datetime.**
-dontwarn kotlinx.serialization.**
