import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.application)
}

android {
  namespace = "com.saraviah.audiostickerstudio"
  compileSdk = 35

  defaultConfig {
    applicationId = "com.saraviah.audiostickerstudio.user"
    minSdk = 26
    targetSdk = 35
    versionCode = 3
    versionName = "V2.usuario"

    buildConfigField("boolean", "REQUIRE_ACCESS_CODE", "true")
    buildConfigField("boolean", "ENABLE_CUSTOM_AUDIO", "true")
    buildConfigField("boolean", "BLOCK_SCREENSHOTS", "true")
    buildConfigField("String", "FIXED_STICKER_DESCRIPTION", "\"shinju.n\"")
    buildConfigField("int", "MAX_STICKER_DURATION_SEC", "20")
    buildConfigField("int", "LOCAL_HTTP_PORT", "8775")
    buildConfigField("int", "WA_BRIDGE_PORT", "8776")

    ndk {
      abiFilters += listOf("arm64-v8a")
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    buildConfig = true
    aidl = false
    shaders = false
  }

  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_17)
  }
}

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.webkit)
  implementation(libs.ffmpeg.kit.full.gpl)
}
