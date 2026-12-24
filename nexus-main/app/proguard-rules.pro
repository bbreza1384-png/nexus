# libbox (Go via gomobile) is called through JNI and reflection-like bridges.
-keep class go.** { *; }
-keep class io.nekohasekai.libbox.** { *; }
-dontwarn go.**
