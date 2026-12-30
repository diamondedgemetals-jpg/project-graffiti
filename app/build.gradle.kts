import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk = 36

  // Release signing: reads <root>/keystore.properties (git-ignored), falling back to env vars.
  val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
  }

  defaultConfig {
    applicationId = "com.aistudio.graffiti.qpmkrz"
    minSdk = 24
    targetSdk = 36
    // Must stay monotonically above the last uploaded Play Store build (10950 / 3.18.25).
    versionCode = 10951
    versionName = "3.18.26"

    val renderApiBaseUrl = (System.getenv("RENDER_API_BASE_URL")
      ?: keystoreProps.getProperty("renderApiBaseUrl")
      ?: "https://project-graffiti-api-qolg.onrender.com").trim().trimEnd('/')
    buildConfigField("String", "RENDER_API_BASE_URL", "\"$renderApiBaseUrl\"")

    val admobAppId = keystoreProps.getProperty("admobAppId")
      ?: "ca-app-pub-4285355284769713~5204371892"
    manifestPlaceholders["admobAppId"] = admobAppId
    buildConfigField("String", "ADMOB_APP_ID", "\"$admobAppId\"")
    buildConfigField("String", "GEMINI_API_KEY", "\"\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH")
        ?: keystoreProps.getProperty("storeFile")?.let { "${rootDir}/$it" }
        ?: "${rootDir}/project-graffiti-upload.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD") ?: keystoreProps.getProperty("storePassword")
      keyAlias = keystoreProps.getProperty("keyAlias") ?: "upload"
      keyPassword = System.getenv("KEY_PASSWORD") ?: keystoreProps.getProperty("keyPassword")
    }
  }

  buildTypes {
    release {
      // Live AdMob App Open ad unit (ca-app-pub-XXXX/YYYY). Set `admobAppOpenId` in keystore.properties
      // or the ADMOB_APP_OPEN_ID env var. Blank = no ads (never falls back to Google's test ads).
      val appOpenId = System.getenv("ADMOB_APP_OPEN_ID")
        ?: keystoreProps.getProperty("admobAppOpenId")
        ?: "ca-app-pub-4285355284769713/8796082210"
      buildConfigField("String", "ADMOB_APP_OPEN_ID", "\"$appOpenId\"")
      // Live AdMob Banner ad unit (ca-app-pub-4285355284769713/3572942014).
      val bannerId = System.getenv("ADMOB_BANNER_ID")
        ?: keystoreProps.getProperty("admobBannerId")
        ?: "ca-app-pub-4285355284769713/3572942014"
      buildConfigField("String", "ADMOB_BANNER_ID", "\"$bannerId\"")
      // Production AdMob Rewarded unit for "watch ad = +1 spray can token". Set `admobRewardedId`
      // or `admobRewardedSuffix` in keystore.properties or env vars. Blank = disabled in release.
      val rewardedId = System.getenv("ADMOB_REWARDED_ID")
        ?: keystoreProps.getProperty("admobRewardedId")
        ?: ""
      buildConfigField("String", "ADMOB_REWARDED_ID", "\"$rewardedId\"")
      val rewardedSuffix = System.getenv("ADMOB_REWARDED_SUFFIX")
        ?: keystoreProps.getProperty("admobRewardedSuffix")
        ?: ""
      buildConfigField("String", "ADMOB_REWARDED_SUFFIX", "\"$rewardedSuffix\"")
      val skipR8 = providers.gradleProperty("skipReleaseR8").orNull?.toBoolean() == true
      isCrunchPngs = false
      isMinifyEnabled = !skipR8
      isShrinkResources = !skipR8
      ndk {
        debugSymbolLevel = "FULL"
      }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Google's official test App Open ad unit, safe for development.
      buildConfigField("String", "ADMOB_APP_OPEN_ID", "\"ca-app-pub-3940256099942544/9257395921\"")
      // Google's official test Banner ad unit, safe for development.
      buildConfigField("String", "ADMOB_BANNER_ID", "\"ca-app-pub-3940256099942544/6300978111\"")
      // Google's official test Rewarded ad unit.
      buildConfigField("String", "ADMOB_REWARDED_ID", "\"ca-app-pub-3940256099942544/5224354917\"")
      buildConfigField("String", "ADMOB_REWARDED_SUFFIX", "\"\"")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  bundle {
    language {
      enableSplit = true
    }
    density {
      enableSplit = true
    }
    abi {
      enableSplit = true
    }
  }
  packaging {
    resources {
      excludes += setOf(
        "/META-INF/{AL2.0,LGPL2.1}",
        "META-INF/DEPENDENCIES",
        "META-INF/LICENSE*",
        "META-INF/NOTICE*",
        "DebugProbesKt.bin"
      )
    }
  }
  dependenciesInfo {
    includeInApk = true
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files.
// Never leak backend API keys or server-only env vars into Android BuildConfig.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_.*")
  ignoreList.add("GEMINI_.*")
  ignoreList.add("MAGNIFIC_.*")
  ignoreList.add("GRAFFITI_8K_.*")
  ignoreList.add("RENDER_.*")
  ignoreList.add("PORT")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

tasks.matching { it.name.contains("AarMetadata") }.configureEach {
  enabled = false
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.functions)
  implementation(libs.firebase.auth)
  implementation(libs.firebase.config)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.revenuecat.purchases)
  implementation(libs.play.billing)
  implementation(libs.play.services.ads)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.process)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.converter.moshi)
  implementation(libs.firebase.ai)
  implementation(libs.firebase.appcheck.playintegrity)
  debugImplementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.retrofit)
  implementation(libs.engage.core)
  implementation(libs.play.review)
  implementation(libs.work.runtime.ktx)
  implementation(libs.kotlinx.coroutines.play.services)
  implementation(libs.androidx.appfunctions)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
  "ksp"(libs.androidx.appfunctions.compiler)
}