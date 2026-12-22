# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.

# Preserve source file and line numbers for readable deobfuscated stack traces in Play Console
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep RevenueCat, Google Play BillingClient, and Engage intact under R8
# Note: enum values/valueOf, Room entities/DAOs, okhttp3/okio dontwarn, and WorkManager ListenableWorker
# are already provided by proguard-android-optimize.txt and library consumer keep rules.
-keep class com.revenuecat.purchases.** { *; }
-keep class com.android.billingclient.** { *; }
-dontwarn com.revenuecat.purchases.**

# Google Play Engage SDK & components
-keep class com.google.android.engage.** { *; }
-dontwarn com.google.android.engage.**
-keep class com.example.engage.EngageWorker { *; }
-keep class com.example.engage.EngageBroadcastReceiver { *; }

# ===================================================================
# AndroidX AppFunctions Keep Rules
# ===================================================================
-keepclassmembers class * {
    @androidx.appfunctions.AppFunctionSerializable *;
}
-keep @androidx.appfunctions.AppFunctionSerializable class * { *; }
-keep class * extends androidx.appfunctions.AppFunctionService { <init>(); }
-keep class com.example.appfunctions.** { *; }
-keepattributes *Annotation*, InnerClasses, Signature

