-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.er605.monitor.data.model.**$$serializer { *; }
-keepclassmembers class com.er605.monitor.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.er605.monitor.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
