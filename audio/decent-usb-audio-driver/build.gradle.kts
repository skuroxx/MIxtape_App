plugins { alias(libs.plugins.android.library) }

// Direct USB isochronous audio driver (usbdevfs), vendored unmodified from LastWave's `audio/decent-usb-audio-driver`
// (Marcelo Silva, MIT, see LICENSE). Only this module is MIT; LastWave's app code is GPL-3.0 and is NOT used here.
android {
  namespace = "com.decent.usbaudio"
  compileSdk { version = release(37) }
  ndkVersion = libs.versions.androidNdk.get()

  defaultConfig {
    minSdk = 29 // the app is minSdk 24: app manifest has tools:overrideLibrary, and the sink gates on SDK_INT >= 29
    ndk {
      val includeEmulators = providers.gradleProperty("includeEmulatorAbis").orNull == "true"
      abiFilters += if (includeEmulators) {
        listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
      } else {
        listOf("armeabi-v7a", "arm64-v8a")
      }
    }
    externalNativeBuild { cmake { cppFlags += "-fno-fast-math" } }
  }

  externalNativeBuild {
    cmake {
      path = file("src/main/jni/CMakeLists.txt")
      version = "3.22.1"
    }
  }
}

dependencies { implementation(libs.androidx.core.ktx) }
