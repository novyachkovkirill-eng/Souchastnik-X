# JNI: имена функций в llama_bridge.cpp завязаны на dev.souchastnik.engine.LlamaBridge
-keep class dev.souchastnik.engine.LlamaBridge { *; }
-keep class dev.souchastnik.engine.IEngine** { *; }
-keepclassmembers class * { native <methods>; }
