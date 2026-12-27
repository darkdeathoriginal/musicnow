import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The release key lives outside the project so it can't be committed. Every release needs the same one.
val signingDir = File(providers.gradleProperty("signingDir").getOrElse(System.getProperty("user.home") + "/musicnow-signing"))
val signing = providers.fileContents(layout.file(provider { signingDir.resolve("keystore.properties") })).asText.orNull
    ?.let { text -> Properties().apply { load(text.reader()) } }
if (signing == null) logger.warn("No release key in $signingDir: release builds use the debug key and can't update published ones.")

// one place for the version; the release tag on GitHub must match it (v1.1.0)
val appVersion = providers.gradleProperty("appVersion").getOrElse("1.1.0")
val updateUrl = providers.gradleProperty("updateUrl")
    .getOrElse("https://api.github.com/repos/darkdeathoriginal/musicnow/releases/latest")

android {
    namespace = "app.musicnow"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "app.musicnow"
        minSdk = 29
        targetSdk = 36
        versionCode = appVersion.split(".").fold(0) { code, part -> code * 100 + part.toInt() }
        versionName = appVersion
        buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"")
    }

    signingConfigs {
        if (signing != null) {
            create("release") {
                storeFile = signingDir.resolve(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("password")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("password")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfig = signingConfigs.getByName(if (signing != null) "release" else "debug")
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
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    testImplementation(libs.junit)
}
