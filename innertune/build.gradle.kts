plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.kotlin.serialization)
}

// InnerTune's `innertube` module (https://github.com/z-huang/InnerTune, dev @ bfba5ec, Nov 2025),
// vendored because it is not published to a Maven repository. GPL-3.0, see LICENSE-InnerTune-GPL3.
// Differences from upstream: Ktor 3.x (matches the app) and no Brotli content-encoder (gzip/deflate only).

// The app compiles against Java 11, so the library must not emit newer bytecode.
java {
  sourceCompatibility = JavaVersion.VERSION_11
  targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
  compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
}

dependencies {
  implementation(libs.ktor.client.core)
  implementation(libs.ktor.client.okhttp)
  implementation(libs.okhttp)
  implementation(libs.ktor.client.content.negotiation)
  implementation(libs.ktor.serialization.kotlinx.json)
  implementation(libs.ktor.client.encoding)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.kotlinx.coroutines.core)
}
