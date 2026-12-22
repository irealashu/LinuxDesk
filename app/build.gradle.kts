import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

val sdkRootDir: String? = System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME")
val hasNativeBuildToolchain: Boolean =
  sdkRootDir != null &&
    file("$sdkRootDir/ndk").listFiles()?.any { it.isDirectory } == true &&
    file("$sdkRootDir/cmake").listFiles()?.any { it.isDirectory } == true

val linuxdeskCompileSdk: Int = providers.gradleProperty("linuxdesk.compileSdk").map(String::toInt).getOrElse(36)
val linuxdeskMinSdk: Int = providers.gradleProperty("linuxdesk.minSdk").map(String::toInt).getOrElse(26)
val linuxdeskTargetSdk: Int = providers.gradleProperty("linuxdesk.targetSdk").map(String::toInt).getOrElse(28)

android {
  namespace = "com.example"
  if (linuxdeskCompileSdk == 36) {
    compileSdk { version = release(36) { minorApiLevel = 1 } }
  } else {
    compileSdk = linuxdeskCompileSdk
  }

  defaultConfig {
    applicationId = "com.linuxdesk.app"
    minSdk = linuxdeskMinSdk
    targetSdk = linuxdeskTargetSdk
    versionCode = 4
    versionName = "2.2.0-gt7"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    if (hasNativeBuildToolchain) {
      externalNativeBuild {
        cmake {
          cppFlags += listOf("-std=c++17", "-O2", "-Wall", "-Wextra")
          arguments += listOf("-DANDROID_STL=c++_shared")
        }
      }
    }
  }

  if (hasNativeBuildToolchain) {
    externalNativeBuild {
      cmake {
        path = file("src/main/cpp/CMakeLists.txt")
      }
    }
  }

  // Required for SELinux W^X / execve() execution of bundled native binaries from nativeLibraryDir
  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      ndk {
        // Release builds ship arm64-v8a only (Dimensity 9400e / Realme GT 7; never armeabi-v7a)
        abiFilters += listOf("arm64-v8a")
      }
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      ndk {
        // Debug/CI builds support arm64-v8a and x86_64 emulators (never armeabi-v7a)
        abiFilters += listOf("arm64-v8a", "x86_64")
      }
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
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
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Copy latest built APK to the project root folder without altering default build output locations
val copyDebugApkToRoot by tasks.registering {
  val apkFile = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
  val destFile = rootProject.layout.projectDirectory.file("app-debug.apk")
  doLast {
    val src = apkFile.get().asFile
    if (src.exists()) {
      src.copyTo(destFile.asFile, overwrite = true)
    }
  }
}

val copyReleaseApkToRoot by tasks.registering {
  val apkFile = layout.buildDirectory.file("outputs/apk/release/app-release.apk")
  val destFile = rootProject.layout.projectDirectory.file("app-release.apk")
  doLast {
    val src = apkFile.get().asFile
    if (src.exists()) {
      src.copyTo(destFile.asFile, overwrite = true)
    }
  }
}

tasks.matching { it.name == "assembleDebug" }.configureEach {
  finalizedBy(copyDebugApkToRoot)
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
  finalizedBy(copyReleaseApkToRoot)
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.documentfile)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)
  implementation(libs.tukaani.xz)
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
}
