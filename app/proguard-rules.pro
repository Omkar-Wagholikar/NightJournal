# Add project specific ProGuard rules here.

# Preserve stack traces for crash reporting
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room — keep all entity and DAO classes
-keep class com.example.nightjournal.data.** { *; }

# LiteRT-LM native bindings
-keep class com.google.ai.edge.litertlm.** { *; }
-keepclassmembers class com.google.ai.edge.litertlm.** { *; }

# Kotlin coroutines / serialization
-keepclassmembernames class kotlinx.** { volatile <fields>; }

# Kotlin metadata (needed for reflection in coroutines)
-keep class kotlin.Metadata { *; }

# Prevent stripping of ViewBinding generated classes
-keep class com.example.nightjournal.databinding.** { *; }
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile