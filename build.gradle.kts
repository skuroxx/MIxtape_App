// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.google.devtools.ksp) apply false
  alias(libs.plugins.secrets) apply false
  alias(libs.plugins.google.services) apply false
  alias(libs.plugins.kotlin.serialization) apply false
  alias(libs.plugins.kotlin.jvm) apply false
  alias(libs.plugins.sentry) apply false
}

// PipePipeExtractor (commit 78e6f0d162) is built against nanojson 1d9e1aea (2020), which lacks
// JsonArray.streamAsJsonObjects(). PipePipe itself never calls that method; SimpMusic forces the newer commit because its
// Brave extractor does, and Mixtape keeps the same pin so both apps run the identical, field-proven nanojson.
// Source review found no PipePipe call whose signature differs between the two commits. Only remove this pin together
// with a device test of PipePipe extraction.
allprojects {
  configurations.all {
    resolutionStrategy {
      force("com.github.TeamNewPipe:nanojson:c7a6c1c08d16b6d5ecded34758e6415e07be2166")
    }
  }
}
