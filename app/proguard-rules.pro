# Keep R8 dead-code shrinking & Compose optimizations without breaking reflection or stack traces
-dontobfuscate
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable

# Keep kotlinx.serialization models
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

# Keep youtubedl-android, Jackson (used internally by YoutubeDL.getInfo), and Apache Commons IO
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.apache.commons.** { *; }
-dontwarn com.yausername.**
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**
-dontwarn java.nio.file.**
-dontwarn org.codehaus.mojo.animal_sniffer.**

# Keep Room entities & DAOs
-keep class com.downnet.app.data.db.** { *; }
