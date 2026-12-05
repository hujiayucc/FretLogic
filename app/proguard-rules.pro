# Keep annotation metadata used by the kotlinx.serialization compiler plugin.
-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod

# Generated serializers are the runtime implementation for persisted preferences,
# backup payloads, score API settings, theory models, and polymorphic score values.
-keep,allowoptimization @kotlinx.serialization.Serializable class * { *; }
-keep,allowoptimization class **$$serializer { *; }

# Preserve generated companion serializer entry points for serializer() lookups.
-keepclassmembers,allowoptimization class **$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
