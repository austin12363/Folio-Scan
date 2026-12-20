# Preserve Room entities and DAOs
-keep class com.folioscan.data.db.** { *; }

# Preserve kotlinx.serialization metadata
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve GitHub release update models for serialization
-keep class com.folioscan.update.** { *; }

# Preserve ONNX Runtime Java/JNI classes
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Preserve JNI entrypoints
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.folioscan.ocr.LlamaJniBridge { *; }
