import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

// Release signing reads keystore.properties at the project root (kept out of version control); see keystore.properties.example
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

// "Connect YouTube / Facebook" in the live-stream dialog needs the developer's own app registrations; see
// social.properties.example. Without the file the buttons stay hidden and streaming works with a pasted key as before.
val socialProperties = Properties().apply {
    val file = rootProject.file("social.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val facebookAppId = socialProperties.getProperty("facebook.appId").orEmpty().trim()
val facebookClientToken = socialProperties.getProperty("facebook.clientToken").orEmpty().trim()
val youtubeConnect = socialProperties.getProperty("youtube.enabled").orEmpty().trim().toBoolean()
// Where the premium edition looks for its own updates. Premium only, and only if set: a Play app may not update
// itself (Play's Device and Network Abuse policy), so this URL never reaches that APK.
val premiumUpdateUrl = socialProperties.getProperty("premium.updateUrl").orEmpty().trim()
// Turns a phone's device ID into its unlock code. Premium only, and never in the Play APK: that edition is
// free and unlimited, so it has no trial to lift and nothing to unlock.
val premiumLicenceSecret = socialProperties.getProperty("premium.licenceSecret").orEmpty().trim()
// AdMob, per edition, each registered as its own app in AdMob because each has its own package name.
// Leave an edition's pair empty and it carries the SDK but shows nothing. The premium pair is left empty: an app
// that isn't on a supported store stays on AdMob's "limited ad serving", so its banners earned next to nothing.
val admobBannerUnitId = socialProperties.getProperty("admob.bannerUnitId").orEmpty().trim()
val premiumAdmobBannerUnitId = socialProperties.getProperty("premium.admob.bannerUnitId").orEmpty().trim()
// The full-screen formats (see ads/FullScreenAds.kt). Each is off while its unit is empty.
fun socialProperty(key: String) = socialProperties.getProperty(key).orEmpty().trim()
// The SDK refuses to start without an application id in the manifest, so an unconfigured build gets
// Google's public test id. It never serves a real ad; the empty banner unit is what keeps ads off.
fun admobManifestAppId(key: String) =
    socialProperties.getProperty(key).orEmpty().trim().ifEmpty { "ca-app-pub-3940256099942544~3347511713" }

android {
    namespace = "com.osmanit.screenrecorder"
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }
    defaultConfig {
        applicationId = "com.osmanit.screenrecorder"
        // CameraX and Media3 only need 23, but dev.rikka.shizuku:api (Calls tab) requires 24 - raised for that
        minSdk = 24
        targetSdk = 36
        versionCode = 16
        versionName = "1.4.0"

        resValue("string", "facebook_app_id", facebookAppId)
        resValue("string", "facebook_client_token", facebookClientToken)
        resValue("bool", "youtube_connect_enabled", youtubeConnect.toString())
        // Facebook's browser login returns to fb<app id>://; a never-matching scheme keeps the filter inert when unset
        manifestPlaceholders["facebookLoginScheme"] = if (facebookAppId.isNotEmpty()) "fb$facebookAppId" else "fb-not-configured"
    }

    // Two editions from one codebase. "play" is what goes on Google Play: no call recording, because that needs a
    // privileged permission, hidden APIs (Shizuku) and an always-on microphone service, which Play policy forbids.
    // "premium" has everything and is distributed directly (and through the Magisk module) to premium customers.
    // It has its own package name so both can be installed side by side and never fight over updates.
    flavorDimensions += "edition"
    productFlavors {
        create("play") {
            dimension = "edition"
            manifestPlaceholders["admobAppId"] = admobManifestAppId("admob.appId")
            resValue("string", "admob_banner_unit_id", admobBannerUnitId)
            resValue("string", "admob_app_open_unit_id", socialProperty("admob.appOpenUnitId"))
            resValue("string", "admob_interstitial_unit_id", socialProperty("admob.interstitialUnitId"))
        }
        create("premium") {
            dimension = "edition"
            applicationIdSuffix = ".premium"
            versionNameSuffix = "-premium"
            manifestPlaceholders["admobAppId"] = admobManifestAppId("premium.admob.appId")
            resValue("string", "admob_banner_unit_id", premiumAdmobBannerUnitId)
            resValue("string", "admob_app_open_unit_id", socialProperty("premium.admob.appOpenUnitId"))
            resValue("string", "admob_interstitial_unit_id", socialProperty("premium.admob.interstitialUnitId"))
            // Empty when social.properties has no premium.updateUrl; the updater then hides itself
            resValue("string", "premium_update_url", premiumUpdateUrl)
            // Empty when no secret is configured, which leaves the edition unlimited and hides the unlock screen
            resValue("string", "premium_licence_secret", premiumLicenceSecret)
        }
    }

    signingConfigs {
        if (keystoreProperties.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
      compose = true
      aidl = true // ICallRecorderUserService.aidl (premium only), for the Calls tab's Shizuku no-root path
      buildConfig = false
      resValues = true
      shaders = false
    }

    testOptions {
        // Code under test logs through android.util.Log; without this every call throws in a plain JVM test
        unitTests.isReturnDefaultValues = true
    }

    packaging {
      resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
      }
    }
}

// A debug build never asks for a real ad. Real ads on the developer's own phone count as invalid traffic and can
// get the AdMob account suspended, so every configured unit is swapped for Google's matching test unit. An edition
// with no ads (an empty unit) stays without them.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val testUnits = mapOf(
            "admob_banner_unit_id" to "ca-app-pub-3940256099942544/9214589741",
            "admob_app_open_unit_id" to "ca-app-pub-3940256099942544/9257395921",
            "admob_interstitial_unit_id" to "ca-app-pub-3940256099942544/1033173712",
        )
        val prefix = if (variant.flavorName == "premium") "premium." else ""
        val configured = mapOf(
            "admob_banner_unit_id" to socialProperty("${prefix}admob.bannerUnitId"),
            "admob_app_open_unit_id" to socialProperty("${prefix}admob.appOpenUnitId"),
            "admob_interstitial_unit_id" to socialProperty("${prefix}admob.interstitialUnitId"),
        )
        testUnits.forEach { (name, testId) ->
            if (configured[name].orEmpty().isNotEmpty()) {
                variant.resValues.put(
                    variant.makeResValueKey("string", name),
                    com.android.build.api.variant.ResValue(testId, "Google test unit: debug builds never show real ads"),
                )
            }
        }
        if (configured.values.any { it.isNotEmpty() }) {
            variant.manifestPlaceholders.put("admobAppId", "ca-app-pub-3940256099942544~3347511713")
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.lifecycle.service)
  // Facecam
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  // Video editor
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.transformer)
  implementation(libs.androidx.media3.effect)
  // Calls tab (premium only): no-root call recording path
  "premiumImplementation"(libs.shizuku.api)
  "premiumImplementation"(libs.shizuku.provider)
  // Ads: the SDK is in both editions, but only the Play edition has an ad unit (premium.admob.* is left empty)
  implementation(libs.play.services.ads)
  implementation(libs.user.messaging.platform)
  // Play's own update prompt. Premium updates itself from the website instead, so it has no use for this.
  "playImplementation"(libs.play.app.update.ktx)
  // Play's in-app rating sheet, asked for after a few saved recordings (store/StoreReview.kt)
  "playImplementation"(libs.play.review)
  // Live streaming: sign in to YouTube / Facebook and create the live event, so the stream key fills in by itself
  implementation(libs.play.services.auth)
  implementation(libs.facebook.login)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)

  // Local tests
  testImplementation(libs.junit)
}
