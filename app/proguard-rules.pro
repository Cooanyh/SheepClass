# Keep kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.sheepclass.app.asr.**$$serializer { *; }
-keep,includedescriptorclasses class com.sheepclass.app.llm.**$$serializer { *; }
-keepclassmembers class com.sheepclass.app.asr.** {
    *** Companion;
}
-keepclassmembers class com.sheepclass.app.llm.** {
    *** Companion;
}

# Keep OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# Keep Silero VAD & ONNX Runtime Mobile
-keep class com.konovalov.vad.silero.** { *; }
-keep class ai.onnxruntime.** { *; }
