import com.neonyne.build.VerifyNoGooglePlayServicesInApkTask
import com.neonyne.build.VerifyNoGooglePlayServicesTask

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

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

    ndk {
      abiFilters += "arm64-v8a"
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
    release {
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

  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.mediarouter)
  implementation(libs.androidx.core)
  implementation(libs.androidx.browser)
  implementation(libs.androidx.activity.compose)
  implementation(libs.commons.compress)

  testImplementation(libs.junit)

  val composeBom = platform(libs.androidx.compose.bom)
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
