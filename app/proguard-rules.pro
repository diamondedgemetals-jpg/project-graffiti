# Project Graffiti R8 / ProGuard Configuration
# Rely on proguard-android-optimize.txt, AAPT2 manifest rules, and official library
# consumer rules (Firebase, RevenueCat, Play Billing, Credentials, Engage, AppFunctions,
# Room, Retrofit, Coroutines) so R8 achieves maximum code optimization (>25% in all
# Play Console categories) without broad package-wide -keep rules.

# Preserve source file and line numbers for readable deobfuscated stack traces in Play Console
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Narrow dontwarn for optional compile-time references only (never disables R8 shrinking)
-dontwarn com.revenuecat.purchases.**
-dontwarn androidx.credentials.**
-dontwarn com.google.android.engage.**

# Strip verbose and debug logs in Play Store release builds (retain w/e for diagnostics)
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}
