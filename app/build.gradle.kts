plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.wrick.DacVolumeFix"
    compileSdk = 36
    ndkVersion = "26.3.11579264"
    defaultConfig {
        applicationId = "com.wrick.DacVolumeFix"
        minSdk = 28
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"
    }

    signingConfigs {
        create("release") {
            val ksPath = providers.gradleProperty("KEYSTORE_PATH").orNull
                ?: providers.environmentVariable("KEYSTORE_PATH").orNull
            val ksPass = providers.gradleProperty("KEYSTORE_PASSWORD").orNull
                ?: providers.environmentVariable("KEYSTORE_PASSWORD").orNull
            val kAlias = providers.gradleProperty("KEY_ALIAS").orNull
                ?: providers.environmentVariable("KEY_ALIAS").orNull
            val kPass = providers.gradleProperty("KEY_PASSWORD").orNull
                ?: providers.environmentVariable("KEY_PASSWORD").orNull
            if (!ksPath.isNullOrBlank() && !ksPass.isNullOrBlank() && !kAlias.isNullOrBlank() && !kPass.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = kAlias
                keyPassword = kPass
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val ksPath = providers.gradleProperty("KEYSTORE_PATH").orNull
                ?: providers.environmentVariable("KEYSTORE_PATH").orNull
            val ksPass = providers.gradleProperty("KEYSTORE_PASSWORD").orNull
                ?: providers.environmentVariable("KEYSTORE_PASSWORD").orNull
            val kAlias = providers.gradleProperty("KEY_ALIAS").orNull
                ?: providers.environmentVariable("KEY_ALIAS").orNull
            val kPass = providers.gradleProperty("KEY_PASSWORD").orNull
                ?: providers.environmentVariable("KEY_PASSWORD").orNull
            if (!ksPath.isNullOrBlank() && !ksPass.isNullOrBlank() && !kAlias.isNullOrBlank() && !kPass.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    dependenciesInfo {
        // Excluded for F-Droid reproducible builds
        includeInApk = false
        includeInBundle = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
      compose = true
      aidl = false
      buildConfig = true
      shaders = false
    }

    packaging {
      resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
      }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api")
    }
}

composeCompiler {
    reportsDestination = layout.buildDirectory.dir("compose_compiler")
    metricsDestination = layout.buildDirectory.dir("compose_compiler")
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
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.compose.material.icons.extended)

  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)

  // Testing
  testImplementation(libs.junit)
}
