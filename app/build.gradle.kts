import java.util.Properties
import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.sentry)
}

// Discord Application ID (public, not a secret) is read from .env; "0" = not configured -> feature stays unavailable.
val envProps = Properties().apply {
  val envFile = rootProject.file(".env")
  if (envFile.exists()) envFile.inputStream().use { load(it) }
}
val discordAppId: String = (System.getenv("DISCORD_APPLICATION_ID") ?: envProps.getProperty("DISCORD_APPLICATION_ID"))?.trim().orEmpty().ifBlank { "0" }
// Sentry DSN (public ingest URL) comes from the SENTRY_DSN env var or .env. Empty = crash reporting is compiled in but
// inactive and Settings shows its switch as unavailable. No DSN is committed: a fork must never report to someone else.
val sentryDsn: String = (System.getenv("SENTRY_DSN") ?: envProps.getProperty("SENTRY_DSN")).orEmpty().trim()
// Where the anonymous daily user count is sent (see server/user-counter.js). Empty = nothing is sent.
val installCounterUrl: String = (System.getenv("INSTALL_COUNTER_URL") ?: envProps.getProperty("INSTALL_COUNTER_URL")).orEmpty().trim()
// Public GitHub repository slug ("owner/repo") for stable release update checks.
val githubUpdateRepo: String = (System.getenv("GITHUB_UPDATE_REPO") ?: envProps.getProperty("GITHUB_UPDATE_REPO"))
  ?.trim().orEmpty().ifBlank { "skuroxx/MIxtape_App" }
// Optional proprietary Discord Social SDK AAR (obtained separately from Discord Developer Portal; not bundled in GPL-3.0 source).
val hasDiscordSdk: Boolean = file("libs/discord_partner_sdk.aar").isFile

// Optional untracked local release signing properties (CI uses environment variables / GitHub secrets).
val signingProps = Properties().apply {
  val signingFile = rootProject.file("signing.properties")
  if (signingFile.exists()) signingFile.inputStream().use { load(it) }
}
fun releaseSigningProp(key: String): String? =
  System.getenv(key)?.takeIf { it.isNotBlank() } ?: signingProps.getProperty(key)?.trim()?.takeIf { it.isNotBlank() }

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 1 } }
  ndkVersion = libs.versions.androidNdk.get()

  defaultConfig {
    applicationId = "com.aistudio.pulsetube.xkrvnm"
    minSdk = 24
    buildConfigField("String", "DISCORD_APPLICATION_ID", "\"$discordAppId\"")
    buildConfigField("boolean", "DISCORD_SDK_BUNDLED", hasDiscordSdk.toString())
    buildConfigField("String", "GITHUB_UPDATE_REPO", "\"$githubUpdateRepo\"")
    buildConfigField("String", "SENTRY_DSN", "\"$sentryDsn\"")
    buildConfigField("String", "INSTALL_COUNTER_URL", "\"$installCounterUrl\"")
    targetSdk = 37
    versionCode = 11
    versionName = "1.7.0"

    externalNativeBuild {
      cmake {
        cppFlags += "-std=c++17"
        arguments += "-DANDROID_STL=c++_shared"
        arguments += "-DMIXTAPE_WITH_DISCORD=${if (hasDiscordSdk) "ON" else "OFF"}"
      }
    }
    ndk {
      // Ship physical-device ABIs by default (~23 MB smaller APK); pass -PincludeEmulatorAbis=true for x86/x86_64.
      val includeEmulators = providers.gradleProperty("includeEmulatorAbis").orNull == "true"
      abiFilters += if (includeEmulators) {
        listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
      } else {
        listOf("armeabi-v7a", "arm64-v8a")
      }
    }

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = releaseSigningProp("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = releaseSigningProp("STORE_PASSWORD")
      keyAlias = releaseSigningProp("KEY_ALIAS") ?: "upload"
      keyPassword = releaseSigningProp("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  lint {
    // Media3's @UnstableApi opt-in lint (UnsafeOptInUsageError) fires on every call site; the existing ones are recorded in
    // a baseline so only NEW violations fail the build. Regenerate with: ./gradlew :app:updateLintBaseline
    baseline = file("lint-baseline.xml")
    abortOnError = true
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
    create("minified") {
      initWith(getByName("release"))
      signingConfig = signingConfigs.getByName("debugConfig")
      matchingFallbacks += listOf("release", "debug")
    }
  }
  compileOptions {
    isCoreLibraryDesugaringEnabled = true // java.time / nio on minSdk < 33
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  packaging {
    resources {
      excludes += setOf(
        "/META-INF/DEPENDENCIES",
        "/META-INF/*.kotlin_module",
        "/META-INF/versions/**",
        "DebugProbesKt.bin",
        "kotlin-tooling-metadata.json"
      )
      merges += setOf(
        "META-INF/LICENSE*",
        "META-INF/NOTICE*",
        "META-INF/AL2.0",
        "META-INF/LGPL2.1"
      )
    }
  }
  buildFeatures {
    compose = true
    buildConfig = true
    prefab = hasDiscordSdk
  }
  sourceSets {
    getByName("main") {
      assets.directories.add("../third_party_licenses")
    }
  }
  externalNativeBuild {
    cmake {
      path = file("src/main/cpp/CMakeLists.txt")
      version = "3.22.1"
    }
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      isReturnDefaultValues = true
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

tasks.withType<Test>().configureEach {
  binaryResultsDirectory.set(temporaryDir.resolve("binary"))
}

// ---- Settings search: every SettingRow / SettingSwitchRow / SettingSliderRow is indexed at build time, so a new option
// is searchable without touching SettingsSearchIndex.kt. Hand-written entries there still win (better keywords).

abstract class GenerateSettingsIndex : DefaultTask() {
  @get:InputDirectory
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val sources: DirectoryProperty

  @get:OutputDirectory
  abstract val output: DirectoryProperty

  // BEGIN settings-index
  fun settingsIndexSource(dir: java.io.File): String {
    // files that are not called <Route>SettingsScreen.kt but are shown on one of those pages
    val extraFiles = mapOf("AtmosSettings.kt" to "Playback", "DiscordSettingsSection.kt" to "Integrations", "SoundEqPanel.kt" to "SoundEq",
      "AppLogoPickerRow.kt" to "Appearance", "AudioDiagnosticsPanel.kt" to "Playback",
      "AutoEqSettings.kt" to "SoundEq", "CustomEqEditor.kt" to "SoundEq")
    val routeSource = dir.listFiles().orEmpty().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
    val routes = Regex("""object\s+(\w+)\s*:\s*SettingsRoute""").findAll(routeSource).map { it.groupValues[1] }.toSet()
    val call = Regex("""(?<!fun )\b(SettingRow|SettingSwitchRow|SettingSliderRow|SettingCategoryHeader)\(""")
    val literal = "\"((?:[^\"\\\\\$]|\\\\.)*)\""
    val titleArg = Regex("""\btitle\s*=\s*$literal\s*[,)\r\n]""")
    val textArg = Regex("""\b(?:subtitle|description)\s*=\s*$literal\s*[,)\r\n]""")

    // index of the bracket closing the one at `open`, ignoring brackets inside strings and comments
    fun closing(s: String, open: Int): Int {
      var depth = 0
      var i = open
      while (i < s.length) {
        val c = s[i]
        if (c == '"') {
          i++
          while (i < s.length && s[i] != '"') i += if (s[i] == '\\') 2 else 1
        } else if (c == '/' && s.getOrNull(i + 1) == '/') {
          while (i < s.length && s[i] != '\n') i++
        } else if (c == '(') depth++
        else if (c == ')' && --depth == 0) return i
        i++
      }
      return s.length - 1
    }

    val lines = LinkedHashMap<String, String>()
    dir.listFiles().orEmpty().sortedBy { it.name }.forEach { file ->
      val route = extraFiles[file.name]
        ?: file.name.removeSuffix("SettingsScreen.kt").takeIf { file.name.endsWith("SettingsScreen.kt") && it.isNotEmpty() }
      if (route == null || route !in routes) return@forEach
      val source = file.readText()
      var section = ""
      call.findAll(source).forEach { m ->
        val open = m.range.last
        val args = source.substring(open, closing(source, open) + 1)
        val title = titleArg.find(args)?.groupValues?.get(1) ?: return@forEach
        if (m.groupValues[1] == "SettingCategoryHeader") section = title
        else lines.putIfAbsent(
          "$route/$title",
          "        SettingsSearchEntry(SettingsRoute.$route, \"$section\", \"$title\", \"${textArg.find(args)?.groupValues?.get(1).orEmpty()}\")"
        )
      }
    }
    return "package com.example.ui.settings\n\n// Generated by app/build.gradle.kts. Do not edit.\n" +
      "internal object GeneratedSettingsIndex {\n    val entries: List<SettingsSearchEntry> = listOf(\n" +
      lines.values.joinToString(",\n") + "\n    )\n}\n"
  }
  // END settings-index

  @TaskAction
  fun generate() {
    val folder = output.get().asFile.resolve("com/example/ui/settings")
    folder.mkdirs()
    folder.resolve("GeneratedSettingsIndex.kt").writeText(settingsIndexSource(sources.get().asFile))
  }
}

androidComponents {
  onVariants { variant ->
    val index = tasks.register<GenerateSettingsIndex>("generate${variant.name.replaceFirstChar { it.uppercase() }}SettingsIndex") {
      sources.set(layout.projectDirectory.dir("src/main/java/com/example/ui/settings"))
    }
    checkNotNull(variant.sources.kotlin ?: variant.sources.java).addGeneratedSourceDirectory(index, GenerateSettingsIndex::output)
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
  // Empty in .env.example would generate `String X = ;`; the value is wired via buildConfigField instead.
  ignoreList.add("DISCORD_APPLICATION_ID")
  ignoreList.add("GITHUB_UPDATE_REPO")
  ignoreList.add("SENTRY_DSN")
  ignoreList.add("INSTALL_COUNTER_URL")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  // Haze: backdrop blur + glass for the frosted queue panel in the player (see PrismUI pack)
  // installs the baseline profile (src/main/baseline-prof.txt) on sideloaded / debug builds too, not just Play installs
  implementation("androidx.profileinstaller:profileinstaller:1.4.1")
  implementation("dev.chrisbanes.haze:haze:2.1.0")
  implementation("dev.chrisbanes.haze:haze-glass:2.1.0")
  // Palette: colour extraction for the fluid-mesh fallback on Android 12 and older (see ui/applemusic)
  implementation("androidx.palette:palette-ktx:1.1.0")
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.innertubex) {
    exclude(group = "com.github.MetrolistGroup.quackjs")
  }
  implementation(libs.quackjs.jvm)
  // InnerTune (z-huang) InnerTube client, vendored as :innertune (search backup only).
  implementation(project(":innertune"))
  // Direct USB DAC output (usbdevfs). MIT, vendored from LastWave; the app only uses it when Settings > Direct USB is on.
  implementation(project(":audio:decent-usb-audio-driver"))
  coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
  implementation(libs.ktor.client.cio)
  implementation(libs.ktor.client.okhttp)
  implementation(libs.ktor.client.content.negotiation)
  implementation(libs.ktor.serialization.kotlinx.json)
  implementation(libs.ktor.client.encoding)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.exoplayer.dash)
  implementation(libs.androidx.media3.exoplayer.hls)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.datasource.okhttp)
  implementation(libs.kotlinx.serialization.json)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // PipePipe extractor (maxrave-dev fork, as in SimpMusic): last-resort stream resolver behind InnerTubeX
  // (PipePipeResolverModule, registered by ModuleManager). Declares okhttp 5.4.0 and JDK 17 bytecode, see libs.versions.toml.
  implementation(libs.pipepipe.extractor)
  implementation(libs.sentry.android)
  implementation(libs.androidx.work.runtime.ktx)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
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
  // "ksp"(libs.moshi.kotlin.codegen)
}

// Release signing guard: a release build must never be produced with missing credentials or the debug key.
// Debug/AI Studio builds are unaffected (only fires when a release-variant task is in the requested task graph).
gradle.taskGraph.whenReady {
  val releaseRequested = allTasks.any { it.project == project && it.name.contains("Release", ignoreCase = true) &&
    (it.name.startsWith("assemble") || it.name.startsWith("bundle") || it.name.startsWith("package") || it.name.startsWith("sign")) }
  if (releaseRequested) {
    val missing = listOf("KEYSTORE_PATH", "STORE_PASSWORD", "KEY_PASSWORD").filter { releaseSigningProp(it).isNullOrBlank() }
    if (missing.isNotEmpty()) {
      throw GradleException("Release signing is not configured. Missing ${missing.joinToString()} in environment variables or untracked signing.properties. " +
        "Release builds are never signed with the debug keystore.")
    }
    val ks = file(releaseSigningProp("KEYSTORE_PATH")!!)
    if (!ks.isFile) throw GradleException("KEYSTORE_PATH does not point to an existing keystore file.")
    if (ks.canonicalFile == file("${rootDir}/debug.keystore").canonicalFile) {
      throw GradleException("KEYSTORE_PATH points to debug.keystore; refusing to sign a release build with it.")
    }
  }
}

// Sentry: with SENTRY_AUTH_TOKEN (CI secret) each release build uploads its R8 mapping, source context and native symbols
// so crashes read as real code. Without it nothing uploads. SENTRY_ORG / SENTRY_PROJECT name the destination.
sentry {
  val sentryToken = System.getenv("SENTRY_AUTH_TOKEN")?.takeIf { it.isNotBlank() }
  org.set(providers.environmentVariable("SENTRY_ORG"))
  projectName.set(providers.environmentVariable("SENTRY_PROJECT"))
  authToken.set(sentryToken)
  autoUploadProguardMapping.set(sentryToken != null)
  includeSourceContext.set(sentryToken != null)
  uploadNativeSymbols.set(sentryToken != null)
  autoInstallation { enabled.set(false) }
  tracingInstrumentation {
    enabled.set(true)
    // No FILE_IO: one span per file read would eat the span quota.
    features.set(
      setOf(
        io.sentry.android.gradle.extensions.InstrumentationFeature.DATABASE,
        io.sentry.android.gradle.extensions.InstrumentationFeature.OKHTTP,
        io.sentry.android.gradle.extensions.InstrumentationFeature.COMPOSE,
      ),
    )
    // Errors only: the app logs warnings constantly, which would fill a log quota.
    logcat {
      enabled.set(true)
      minLevel.set(io.sentry.android.gradle.instrumentation.logcat.LogcatLevel.ERROR)
    }
  }
}

// Without SENTRY_AUTH_TOKEN there is nothing to upload, so skip the upload tasks instead of letting them run (and fail, e.g.
// on a workspace path containing spaces) for local builds.
tasks.matching { it.name.startsWith("uploadSentryProguardMappings") }.configureEach {
  onlyIf { !System.getenv("SENTRY_AUTH_TOKEN").isNullOrBlank() }
}

// Compose compiler stability / skippability reports, opt-in so normal builds are unchanged:
//   ./gradlew :app:assembleMinified -PcomposeReports
// Output: app/build/compose_compiler/*-classes.txt, *-composables.txt, *-module.json
composeCompiler {
  if (providers.gradleProperty("composeReports").isPresent) {
    val reportsDir = layout.buildDirectory.dir("compose_compiler")
    reportsDestination.set(reportsDir)
    metricsDestination.set(reportsDir)
  }
}

// Emit Mixtape-beta(<versionName>)universal.apk alongside AGP's standard variant APK output.
val betaUniversalApkName = "Mixtape-beta(${android.defaultConfig.versionName})universal.apk"
tasks.matching { it.name in setOf("packageRelease", "packageMinified", "packageDebug") }.configureEach {
  val outFileName = betaUniversalApkName
  doLast {
    outputs.files.files
      .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "apk" && !it.name.startsWith("Mixtape-beta(") }.toList() }
      .firstOrNull()
      ?.let { producedApk ->
        val dest = File(producedApk.parentFile, outFileName)
        if (producedApk.canonicalFile != dest.canonicalFile) {
          producedApk.copyTo(dest, overwrite = true)
        }
      }
  }
}
