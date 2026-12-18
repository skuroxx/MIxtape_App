// UNVERIFIED TEMPLATE. Not included in settings.gradle.kts on purpose, so it cannot break the app build.
// To use: add `include(":benchmark")` to settings.gradle.kts, replace every <VERSION> with the current release from
// https://developer.android.com/jetpack/androidx/releases/benchmark (and test / uiautomator pages), and adapt the
// plugin ids to the AGP version in gradle/libs.versions.toml (AGP 9.x changed plugin and Kotlin setup).
plugins {
  id("com.android.test")
}

android {
  namespace = "com.example.benchmark"
  compileSdk = 37
  defaultConfig {
    minSdk = 28
    targetSdk = 37
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
  // Benchmark the release-like variant that already exists in :app.
  targetProjectPath = ":app"
  buildTypes {
    create("minified") {
      isDebuggable = true // test APK only; the app under test is the non-debuggable, profileable :app minified variant
      signingConfig = signingConfigs.getByName("debug")
      matchingFallbacks += listOf("release")
    }
  }
  experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
  implementation("androidx.benchmark:benchmark-macro-junit4:<VERSION>")
  implementation("androidx.test.ext:junit:<VERSION>")
  implementation("androidx.test.uiautomator:uiautomator:<VERSION>")
}
