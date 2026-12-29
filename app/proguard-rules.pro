# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.

# Preserve source file and line numbers for readable deobfuscated stack traces in Play Console
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep RevenueCat, Google Play BillingClient, Credential Manager, and Engage intact under R8
# Note: enum values/valueOf, Room entities/DAOs, okhttp3/okio dontwarn, and WorkManager ListenableWorker
# are already provided by proguard-android-optimize.txt and library consumer keep rules.
-keep class com.revenuecat.purchases.** { *; }
-keep class com.android.billingclient.** { *; }
-dontwarn com.revenuecat.purchases.**
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn androidx.credentials.**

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
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations

# ===================================================================
# Firebase AI Logic, Ktor Client, and Kotlinx Serialization Keep Rules
# ===================================================================
-keep class com.google.firebase.ai.** { *; }
-dontwarn com.google.firebase.ai.**
-keep class io.ktor.** { *; }
-keep class io.ktor.client.plugins.contentnegotiation.** { *; }
-keep class io.ktor.serialization.** { *; }
-dontwarn io.ktor.**
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class * { *; }
-keepclassmembers class **$Companion {
    ** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn kotlinx.serialization.**

