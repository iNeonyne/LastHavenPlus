import com.neonyne.build.VerifyNoGooglePlayServicesInApkTask
import com.neonyne.build.VerifyNoGooglePlayServicesTask

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

// The emulator UI-test APK targets x86_64 and intentionally filters the ARM64-only
// GeckoView native library. Production builds remain ARM64-only.
val uiSmokeNoNativeLibs =
  providers.gradleProperty("uiSmokeNoNativeLibs").map { it.toBoolean() }.getOrElse(false)

val releaseStoreFile = System.getenv("ANDROID_KEYSTORE_PATH")
val releaseStorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
val releaseSigningConfigured =
  !releaseStoreFile.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() &&
    file(releaseStoreFile).isFile

android {
  namespace = "com.neonyne.lasthavenlauncher"
  compileSdk = 37
  compileSdkMinor = 2

  defaultConfig {
    applicationId = "com.neonyne.lasthavenlauncher"
    minSdk = 29
    targetSdk = 36
    versionCode = providers.gradleProperty("appVersionCode").orElse("1").get().toInt()
    versionName = providers.gradleProperty("appVersionName").orElse("0.1.0").get()

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    ndk {
      abiFilters.clear()
    }
  }

  signingConfigs {
    if (releaseSigningConfigured) {
      create("release") {
        storeFile = file(releaseStoreFile!!)
        storePassword = releaseStorePassword
        keyAlias = "lasthavenplus"
        keyPassword = releaseKeyPassword
      }
    }
  }

  buildTypes {
    debug {
      ndk {
        abiFilters += if (uiSmokeNoNativeLibs) "x86_64" else "arm64-v8a"
      }
    }

    release {
      ndk {
        abiFilters += "arm64-v8a"
      }
      isMinifyEnabled = true
      isShrinkResources = true
      if (releaseSigningConfigured) {
        signingConfig = signingConfigs.getByName("release")
      }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  buildFeatures {
    compose = true
  }

  // Keep legacy JNI packaging (Deflate-compressed lib/arm64-v8a/*.so with
  // extractNativeLibs="true"): LastHavenPlus distributes standalone APKs via
  // GitHub Releases (~90.1 MiB unsigned vs ~190.0 MiB with uncompressed STORED
  // native libraries), and GeckoView's GeckoLoader/GreBinD resolves
  // MOZ_ANDROID_LIBDIR as an extracted filesystem directory.
  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
  }
}

dependencies {
  // GeckoView's WebAuthn integration uses Google's proprietary FIDO2 client.
  // This app deliberately ships without Google Play services; passkey sign-in
  // is therefore unavailable, while other GeckoView/browser functionality remains.
  implementation(libs.geckoview.arm64) {
    exclude(group = "com.google.android.gms")
  }

  implementation(libs.androidx.core)
  implementation(libs.androidx.activity.compose)
  implementation(libs.commons.compress)

  testImplementation(libs.junit)

  val composeBom = platform(libs.androidx.compose.bom)
  androidTestImplementation(composeBom)
  androidTestImplementation("androidx.test:runner:1.7.0")
  androidTestImplementation("androidx.test.ext:junit:1.3.0")
  androidTestImplementation("androidx.compose.ui:ui-test-junit4")
  debugImplementation("androidx.compose.ui:ui-test-manifest")
  implementation(composeBom)
  implementation(libs.androidx.compose.animation)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.foundation)
  implementation(libs.androidx.compose.material3)
}

val verifyNoGooglePlayServices =
  tasks.register<VerifyNoGooglePlayServicesTask>("verifyNoGooglePlayServices")

// Use AGP's variant callback: the release runtime configuration is created only
// after the variant model is finalized. Keep dependency resolution lazy until the
// verification task consumes its declared input.
androidComponents {
  onVariants(selector().withBuildType("release")) { variant ->
    verifyNoGooglePlayServices.configure {
      resolvedModuleCoordinates.set(
        providers.provider {
          variant.runtimeConfiguration.incoming.resolutionResult.allComponents
            .mapNotNull { component ->
              val module =
                component.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier
                  ?: return@mapNotNull null
              "${module.group}:${module.module}:${module.version}"
            }
            .sorted()
        },
      )
    }
  }
}

val verifyNoGooglePlayServicesInApk =
  tasks.register<VerifyNoGooglePlayServicesInApkTask>("verifyNoGooglePlayServicesInApk") {
    unsignedApk.set(layout.buildDirectory.file("outputs/apk/release/app-release-unsigned.apk"))
    signedApk.set(layout.buildDirectory.file("outputs/apk/release/app-release.apk"))
  }

tasks.configureEach {
  if (name == "assembleRelease") {
    dependsOn(verifyNoGooglePlayServices)
    finalizedBy(verifyNoGooglePlayServicesInApk)
  }
}

// Asset-reading tests must be invalidated whenever bundled extension files change.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
  inputs.dir("src/main/assets").withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE)
}
