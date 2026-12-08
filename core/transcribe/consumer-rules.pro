# ONNX Runtime Mobile JNI classes & callbacks
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Native JNI class & methods for SpeexDSP resampler (class name MUST NOT be obfuscated)
-keep class com.hujiayucc.fretlogic.core.transcribe.decode.SpeexResampler {
    native <methods>;
}

# kotlinx.serialization models for RawTranscription cache & Worker config JSON
-keep,allowoptimization @kotlinx.serialization.Serializable class com.hujiayucc.fretlogic.core.transcribe.** { *; }
-keep,allowoptimization class com.hujiayucc.fretlogic.core.transcribe.**$$serializer { *; }
-keepclassmembers,allowoptimization class com.hujiayucc.fretlogic.core.transcribe.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
