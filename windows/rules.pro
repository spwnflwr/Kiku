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
# unused serialization crap
-dontwarn kotlinx.datetime.**
-dontwarn kotlinx.serialization.**

# ---- real obfuscation. rename the whole thing to a.b.c garbage, keep only what actually breaks ----
# mapping.txt decodes our own crash logs (retrace). git-ignored, never ship it
-printmapping build/kiku-mapping.txt
-repackageclasses ''
-allowaccessmodification
# kotlin chokes without its metadata + annotations
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod,Exceptions,SourceFile,LineNumberTable
# traces stay recoverable w/ mapping.txt + retrace, but leak no filename
-renamesourcefileattribute ''
-keep class kotlin.Metadata { *; }
# jpackage launches us by this exact name
-keep class com.kiku.player.MainKt { public static void main(java.lang.String[]); }
# enums get saved to kiku.json by .name. keep the constants or settings break on upgrade
-keepclassmembers enum * { *; }
# skia/skiko get called from native by name. rename them = black window
-keep class org.jetbrains.skiko.** { *; }
-keep class org.jetbrains.skia.** { *; }
# one more coroutines main-dispatcher service, same deal as the swing one above
-keep class * implements kotlinx.coroutines.internal.MainDispatcherFactory { *; }
