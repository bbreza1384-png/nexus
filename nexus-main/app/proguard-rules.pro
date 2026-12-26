# libbox (Go via gomobile) is called through JNI and reflection-like bridges.
-keep class go.** { *; }
-keep class io.nekohasekai.libbox.** { *; }
-dontwarn go.**

# Keep line numbers so release crash traces can be mapped back with mapping.txt.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Called from libnexusxray through JNI.
-keep class app.nexusvpn.engine.XrayNative { *; }
-keep interface app.nexusvpn.engine.SocketProtector { *; }
-keepclassmembers class * implements app.nexusvpn.engine.SocketProtector { boolean protect(int); }
