# Release builds are shrunk and optimised with R8: a smaller download, a quicker start and less work per frame.

# Claude: the Anthropic SDK ships its own rules for Jackson and Kotlin reflection (META-INF/proguard in the jar).
-dontwarn com.fasterxml.jackson.**
-dontwarn com.anthropic.**

# Our own code may be shrunk and optimised, but keeps its names: WorkManager and the widgets store class names on the
# phone, where they must still fit after an update, and a crash report stays readable. (Serialization, Glance and
# WorkManager bring their own rules for what they look up.)
-keep,allowshrinking,allowoptimization class com.phoneuse.** { *; }
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations

# A crash report names the line it happened on.
-keepattributes SourceFile, LineNumberTable

# Map tiles.
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn org.jetbrains.annotations.**

# Compile-time only references in the SDK's dependencies (OpenTelemetry, the JSON schema generator).
-dontwarn com.google.auto.value.**
-dontwarn java.lang.reflect.AnnotatedParameterizedType
-dontwarn java.lang.reflect.AnnotatedType
