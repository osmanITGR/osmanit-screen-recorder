import java.util.Properties

// OsmanIT SMS Relay: runs on the phone that holds the bKash and Nagad SIMs and passes each incoming payment SMS
// to the website (screenrecorder/buy/sms.php), so a customer's TrxID can be checked by itself.
// Never on Play: Play doesn't allow SMS permissions for this. Built and installed by hand on that one phone.

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
// The forwarding address, key included, from the same gitignored file as the app's other secrets
val socialProperties = Properties().apply {
    val file = rootProject.file("social.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val relayUrl = socialProperties.getProperty("smsRelay.url").orEmpty().trim()

android {
    namespace = "com.osmanit.smsrelay"
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }
    defaultConfig {
        applicationId = "com.osmanit.smsrelay"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        resValue("string", "relay_default_url", relayUrl)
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
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = false
        resValues = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    testImplementation(libs.junit)
}
