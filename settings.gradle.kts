import java.util.Properties

pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
    maven("https://jitpack.io")
  }
}

// Android Studio normally writes local.properties; when it is missing (fresh checkout, CI, zip import) create it from
// ANDROID_HOME / ANDROID_SDK_ROOT or the SDK's default location, so "SDK location not found" can't stop the build.
run {
  val localProps = file("local.properties")
  if (!localProps.exists()) {
    val home = System.getProperty("user.home")
    val osName = System.getProperty("os.name").lowercase()
    val defaultSdk = when {
      osName.contains("win") -> "$home\\AppData\\Local\\Android\\Sdk"
      osName.contains("mac") -> "$home/Library/Android/sdk"
      else -> "$home/Android/Sdk"
    }
    val sdk = listOf(System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"), defaultSdk)
      .firstOrNull { !it.isNullOrBlank() && file(it).isDirectory }
    if (sdk != null) {
      localProps.outputStream().use { Properties().apply { setProperty("sdk.dir", sdk) }.store(it, null) }
    }
  }
}

rootProject.name = "MIxtape_App"

include(":app")
include(":innertune")
include(":audio:decent-usb-audio-driver")
