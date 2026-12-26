# Keep line numbers & sanitized source file name for R8 mapping.txt crash deobfuscation
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve kotlinx.serialization metadata for domain & migration backup JSON models (F-027)
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-if @kotlinx.serialization.Serializable class com.nullcost.core.model.**
-keepclassmembers class <1> {
    static <1>$Companion Companion;
    static ** serializer(...);
}
-if @kotlinx.serialization.Serializable class com.nullcost.core.model.**
-keep class <1>$$serializer { *; }

-if @kotlinx.serialization.Serializable class com.nullcost.core.storage.**
-keepclassmembers class <1> {
    static <1>$Companion Companion;
    static ** serializer(...);
}
-if @kotlinx.serialization.Serializable class com.nullcost.core.storage.**
-keep class <1>$$serializer { *; }

-keepclassmembers enum com.nullcost.core.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.nullcost.core.storage.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Defensive keep rules for Room generated database implementations
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class com.nullcost.core.database.**_Impl { *; }
