# Add project specific ProGuard rules here.

# Preserve stack traces for crash reporting
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room — entities, DAOs, TypeConverters
-keep class com.nightjournal.app.data.** { *; }
-keepclassmembers class * {
    @androidx.room.TypeConverter *;
}

# LiteRT-LM native bindings
-keep class com.google.ai.edge.litertlm.** { *; }
-keepclassmembers class com.google.ai.edge.litertlm.** { *; }

# Kotlin coroutines
-keepclassmembernames class kotlinx.** { volatile <fields>; }

# Kotlin metadata (needed for reflection in coroutines)
-keep class kotlin.Metadata { *; }

# ViewBinding generated classes
-keep class com.nightjournal.app.databinding.** { *; }

# ViewModel constructors (needed by SavedStateViewModelFactory)
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}