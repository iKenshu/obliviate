# kotlinx.serialization, OkHttp and Coil ship their own consumer rules.
# Keep DTO names readable in crash reports from TV testers.
-keepattributes SourceFile,LineNumberTable
-keep class io.github.ttvclient.emotes.providers.** { *; }
