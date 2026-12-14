# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.downnet.app.**$$serializer { *; }
-keepclassmembers class com.downnet.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.downnet.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep youtubedl-android native/JNI bridge
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**

# Keep Room entities & DAOs
-keep class com.downnet.app.data.db.** { *; }
