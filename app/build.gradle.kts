import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import com.android.build.api.variant.BuildConfigField
import com.android.build.api.variant.FilterConfiguration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper
import java.util.Properties

// SMBJ-RPC uses a desktop-only exception for malformed replies. Remap the dependency's
// references before D8/R8 so decoding failures stay catchable IOExceptions on Android.
// This fixes the missing runtime type instead of suppressing R8's missing-class diagnostic.
abstract class SmbRpcExceptionCompatibility : AsmClassVisitorFactory<InstrumentationParameters.None> {
  override fun isInstrumentable(classData: ClassData): Boolean =
    classData.className.startsWith("com.rapid7.client.dcerpc.")

  override fun createClassVisitor(
    classContext: ClassContext,
    nextClassVisitor: ClassVisitor,
  ): ClassVisitor =
    ClassRemapper(
      nextClassVisitor,
      object : Remapper(Opcodes.ASM9) {
        override fun map(internalName: String): String =
          if (internalName == "java/rmi/UnmarshalException") {
            "app/gyrolet/mpvrx/data/network/client/SmbRpcDecodeException"
          } else {
            internalName
          }
      },
    )
}

val localProperties =
  Properties().apply {
    val localFile = rootProject.file("local.properties")
    if (localFile.exists()) {
      localFile.inputStream().use { load(it) }
    }
  }

val targetAbiProp = project.findProperty("targetAbi")?.toString() ?: localProperties.getProperty("targetAbi")
val enableX86 = project.findProperty("enableX86") != "false"
val x86Abis = if (enableX86) listOf("x86", "x86_64") else emptyList()
val activeAbis =
  if (!targetAbiProp.isNullOrBlank()) {
    targetAbiProp.split(",").map { it.trim() }
  } else {
    listOf("arm64-v8a", "armeabi-v7a") + x86Abis
  }
val universalOnlyDistributions = setOf("noVulkan", "fongmi", "playstore")
// Distributions outside Google Play. Play forbids downloaded executable code (yt-dlp) and torrent
// streaming, so only these flavors enable yt-dlp and ship yt-dlp and libtorrent native payloads.
val sideloadDistributions = setOf("standard", "noVulkan", "fongmi")
// AGP cannot build an app bundle while ABI splits produce multiple APKs (issuetracker 402800800).
val isBundleBuild =
  gradle.startParameter.taskNames.any { it.substringAfterLast(':').startsWith("bundle") }
val releaseVersionCode = 307
val versionCodeBandSize = 10_000
val stableVersionCode = releaseVersionCode * versionCodeBandSize + (versionCodeBandSize - 1)
val ciUpdateBaseCode =
  providers.gradleProperty("ciUpdateBaseCode").orNull?.let { value ->
    val code = value.toIntOrNull()
    require(code != null && code > stableVersionCode && code <= 209_999_999) { "Invalid CI update version code" }
    code
  }
val ciStableVersion = providers.gradleProperty("ciStableVersion").orNull.orEmpty()
require(ciUpdateBaseCode == null || ciStableVersion.matches(Regex("""\d+\.\d+\.\d+"""))) {
  "CI builds require the current master version name"
}

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose.compiler)
  alias(libs.plugins.kotlinx.serialization)
  alias(libs.plugins.ksp)
  alias(libs.plugins.room)
  alias(libs.plugins.ktlint)
}

androidComponents {
  onVariants(selector().all()) { variant ->
    variant.instrumentation.transformClassesWith(
      SmbRpcExceptionCompatibility::class.java,
      InstrumentationScope.ALL,
    ) {}
  }
}

android {
  namespace = "app.gyrolet.mpvrx"
  compileSdk {
    version =
      release(37) {
        minorApiLevel = 2
      }
  }
  ndkVersion = "27.3.13750724"

  defaultConfig {
    applicationId = "app.gyrolet.mpvrx"
    minSdk = 26
    targetSdk = 36
    // Stable occupies the top of its version band.
    versionCode = stableVersionCode
    versionName = "3.3.0"

    vectorDrawables {
      useSupportLibrary = true
    }

    buildConfigField("String", "GIT_SHA", "\"${getCommitSha()}\"")
    buildConfigField("int", "GIT_COUNT", getCommitCount())

    externalNativeBuild {
      cmake {
        abiFilters += activeAbis
      }
    }
  }

  externalNativeBuild {
    cmake {
      path = file("src/main/cpp/CMakeLists.txt")
      version = "3.22.1"
    }
  }

  flavorDimensions += "distribution"

  productFlavors {
    create("standard") {
      dimension = "distribution"
      buildConfigField("boolean", "IS_PLAY_STORE_BUILD", "false")
      buildConfigField("boolean", "ENABLE_UPDATE_FEATURE", "true")
      buildConfigField("String", "UPDATE_APK_VARIANT", "\"standard\"")
      buildConfigField("boolean", "SCOPED_STORAGE_ONLY", "false")
      buildConfigField("boolean", "MPV_SUPPORTS_VULKAN", "true")
      buildConfigField("boolean", "MPV_SUPPORTS_MEDIACODEC_VULKAN", "false")
      // FongMi's mpv ships the GPU motion interpolation core.
      buildConfigField("boolean", "MPV_SUPPORTS_MOTION_INTERPOLATION", "false")
      // FongMi's mpv can send Dolby Vision straight to MediaCodec with a separate subtitle Surface.
      buildConfigField("boolean", "MPV_SUPPORTS_DOLBY_VISION_DIRECT", "false")
      // FongMi's mpv swaps the Android Surface inside the running video output.
      buildConfigField("boolean", "MPV_SUPPORTS_IN_PLACE_SURFACE", "false")
      // FongMi's mpv adds subtitle offset, image subtitle, live, passthrough, disc image,
      // renderer switch and Android Surface layout options, properties and commands.
      buildConfigField("boolean", "MPV_SUPPORTS_FONGMI_EXTENSIONS", "false")
    }

    create("playstore") {
      dimension = "distribution"
      // Google Play listing package; sideload builds keep app.gyrolet.mpvrx.
      applicationId = "com.gyrolet.mpvrx"
      buildConfigField("boolean", "IS_PLAY_STORE_BUILD", "true")
      buildConfigField("boolean", "ENABLE_UPDATE_FEATURE", "false")
      buildConfigField("String", "UPDATE_APK_VARIANT", "\"standard\"")
      buildConfigField("boolean", "SCOPED_STORAGE_ONLY", "true")
      buildConfigField("boolean", "MPV_SUPPORTS_VULKAN", "true")
      buildConfigField("boolean", "MPV_SUPPORTS_MEDIACODEC_VULKAN", "false")
      // FongMi's mpv ships the GPU motion interpolation core.
      buildConfigField("boolean", "MPV_SUPPORTS_MOTION_INTERPOLATION", "false")
      // FongMi's mpv can send Dolby Vision straight to MediaCodec with a separate subtitle Surface.
      buildConfigField("boolean", "MPV_SUPPORTS_DOLBY_VISION_DIRECT", "false")
      // FongMi's mpv swaps the Android Surface inside the running video output.
      buildConfigField("boolean", "MPV_SUPPORTS_IN_PLACE_SURFACE", "false")
      // FongMi's mpv adds subtitle offset, image subtitle, live, passthrough, disc image,
      // renderer switch and Android Surface layout options, properties and commands.
      buildConfigField("boolean", "MPV_SUPPORTS_FONGMI_EXTENSIONS", "false")
    }

    create("noVulkan") {
      dimension = "distribution"
      buildConfigField("boolean", "IS_PLAY_STORE_BUILD", "false")
      buildConfigField("boolean", "ENABLE_UPDATE_FEATURE", "true")
      buildConfigField("String", "UPDATE_APK_VARIANT", "\"no-vulkan\"")
      buildConfigField("boolean", "SCOPED_STORAGE_ONLY", "false")
      buildConfigField("boolean", "MPV_SUPPORTS_VULKAN", "false")
      buildConfigField("boolean", "MPV_SUPPORTS_MEDIACODEC_VULKAN", "false")
      // FongMi's mpv ships the GPU motion interpolation core.
      buildConfigField("boolean", "MPV_SUPPORTS_MOTION_INTERPOLATION", "false")
      // FongMi's mpv can send Dolby Vision straight to MediaCodec with a separate subtitle Surface.
      buildConfigField("boolean", "MPV_SUPPORTS_DOLBY_VISION_DIRECT", "false")
      // FongMi's mpv swaps the Android Surface inside the running video output.
      buildConfigField("boolean", "MPV_SUPPORTS_IN_PLACE_SURFACE", "false")
      // FongMi's mpv adds subtitle offset, image subtitle, live, passthrough, disc image,
      // renderer switch and Android Surface layout options, properties and commands.
      buildConfigField("boolean", "MPV_SUPPORTS_FONGMI_EXTENSIONS", "false")
    }

    create("fongmi") {
      dimension = "distribution"
      buildConfigField("boolean", "IS_PLAY_STORE_BUILD", "false")
      buildConfigField("boolean", "ENABLE_UPDATE_FEATURE", "true")
      buildConfigField("String", "UPDATE_APK_VARIANT", "\"fongmi\"")
      buildConfigField("boolean", "SCOPED_STORAGE_ONLY", "false")
      buildConfigField("boolean", "MPV_SUPPORTS_VULKAN", "true")
      buildConfigField("boolean", "MPV_SUPPORTS_MEDIACODEC_VULKAN", "true")
      // FongMi's mpv ships the GPU motion interpolation core.
      buildConfigField("boolean", "MPV_SUPPORTS_MOTION_INTERPOLATION", "true")
      // FongMi's mpv can send Dolby Vision straight to MediaCodec with a separate subtitle Surface.
      buildConfigField("boolean", "MPV_SUPPORTS_DOLBY_VISION_DIRECT", "true")
      // FongMi's mpv swaps the Android Surface inside the running video output.
      buildConfigField("boolean", "MPV_SUPPORTS_IN_PLACE_SURFACE", "true")
      // FongMi's mpv adds subtitle offset, image subtitle, live, passthrough, disc image,
      // renderer switch and Android Surface layout options, properties and commands.
      buildConfigField("boolean", "MPV_SUPPORTS_FONGMI_EXTENSIONS", "true")
    }

    configureEach {
      val enableYtdlp = name in sideloadDistributions
      buildConfigField("boolean", "ENABLE_YTDLP", enableYtdlp.toString())
      buildConfigField("boolean", "ENABLE_TORRENT", enableYtdlp.toString())
      if (enableYtdlp) proguardFile("src/sideload/proguard-rules.pro")
      externalNativeBuild {
        cmake {
          arguments += "-DMPVRX_ENABLE_YTDLP=${if (enableYtdlp) "ON" else "OFF"}"
        }
      }
    }
  }

  sourceSets {
    sideloadDistributions.forEach { flavor ->
      getByName(flavor).apply {
        // AGP's built-in Kotlin requires custom Kotlin directories on this source set.
        kotlin.directories.add("src/sideload/java")
        manifest.srcFile("src/sideload/AndroidManifest.xml")
        assets.directories.add("src/ytdlp/assets")
        jniLibs.directories.add("src/ytdlp/jniLibs")
      }
    }
  }

  dependenciesInfo {
    includeInApk = false
    includeInBundle = false
  }

  splits {
    abi {
      isEnable = !isBundleBuild
      reset()
      include(*activeAbis.toTypedArray())
      isUniversalApk = activeAbis.size > 1
    }
  }

  buildTypes {
    named("release") {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro",
      )
      ndk {
        // Include native symbol tables in Play Store app bundles for crash/ANR diagnosis.
        // Keep the smaller symbol-table level instead of bundling full DWARF info.
        debugSymbolLevel = "SYMBOL_TABLE"
      }
    }

    named("debug") {
      applicationIdSuffix = ".debug"
      versionNameSuffix = "-${getCommitCount()}"
      resValue("string", "app_name", "mpvRx-Debug")
    }
  }

  compileOptions {
    isCoreLibraryDesugaringEnabled = true
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    viewBinding = true
    buildConfig = true
    resValues = true
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
      excludes += "META-INF/DEPENDENCIES"
      excludes += "META-INF/LICENSE*"
      excludes += "META-INF/NOTICE*"
      excludes += "META-INF/*.kotlin_module"
      excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
    jniLibs {
      useLegacyPackaging = true
      pickFirsts += "**/libc++_shared.so"
    }
  }

  @Suppress("UnstableApiUsage")
  androidResources {
    // Android 11+ requires resources.arsc to be uncompressed and 4-byte aligned.
    // AGP's APK packaging/zipalign pipeline aligns the stored entry automatically.
    noCompress += "arsc"
    generateLocaleConfig = true
  }

  lint {
    checkReleaseBuilds = false
    abortOnError = false
  }
}

androidComponents {
  val abiCodes =
    mutableMapOf(
      "armeabi-v7a" to 1,
      "arm64-v8a" to 2,
    )
  if (enableX86) {
    abiCodes["x86"] = 3
    abiCodes["x86_64"] = 4
  }

  onVariants { variant ->
    val isUniversalOnly =
      variant.productFlavors.any { (dimension, flavor) ->
        dimension == "distribution" && flavor in universalOnlyDistributions
      }

    // Play Console requires a fresh code for each uploaded commit. Both the APK and AAB
    // use the same history-derived code; rebuilding a commit keeps its identity stable.
    val isPlayStoreRelease =
      variant.buildType == "release" &&
        variant.productFlavors.any { (dimension, flavor) ->
          dimension == "distribution" && flavor == "playstore"
        }
    val isCiUpdate =
      ciUpdateBaseCode != null &&
        variant.buildType == "release" &&
        variant.productFlavors.any { (dimension, flavor) ->
          dimension == "distribution" && flavor in sideloadDistributions
        }
    checkNotNull(variant.buildConfigFields) { "The update channel needs BuildConfig fields" }.put(
      "CI_STABLE_VERSION",
      BuildConfigField("String", "\"${if (isCiUpdate) ciStableVersion else ""}\"", null),
    )

    variant.outputs.forEach { output ->
      val abi =
        output.filters
          .find { it.filterType == FilterConfiguration.FilterType.ABI }
          ?.identifier

      if (isUniversalOnly && abi != null) {
        output.enabled.set(false)
      }

      if (isPlayStoreRelease) {
        output.versionCode.set(
          providers.provider {
            check(runCommand("git rev-parse --is-shallow-repository") == "false") {
              "Play Store release builds require full Git history (fetch-depth: 0)."
            }
            val commitCount = getCommitCount().toIntOrNull()
            check(commitCount != null && commitCount > 0) {
              "Cannot determine the Play Store version code without a Git commit count."
            }
            val playStoreVersionCode = stableVersionCode.toLong() * 10 + commitCount
            check(playStoreVersionCode <= 2_100_000_000L) {
              "Play Store version code exceeds Google Play's limit."
            }
            playStoreVersionCode.toInt()
          },
        )
      } else {
        val baseCode =
          if (isCiUpdate) {
            checkNotNull(ciUpdateBaseCode)
          } else {
            output.versionCode.orNull ?: stableVersionCode
          }
        output.versionCode.set(baseCode * 10 + (abiCodes[abi] ?: 0))
      }
    }
  }
}

kotlin {
  compilerOptions {
    freeCompilerArgs.addAll(
      "-opt-in=com.google.accompanist.permissions.ExperimentalPermissionsApi",
      "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
      "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
    )
    jvmTarget.set(JvmTarget.JVM_17)
  }
}

composeCompiler {
  includeSourceInformation = false
}

room {
  schemaDirectory("$projectDir/schemas")
}

ktlint {
  // 1.8 is the first release that accepts Kotlin's unnamed `val _` for deliberately ignored results.
  version.set(libs.versions.ktlintCli.get())
}

// Ship no ART profiles: AGP otherwise compiles the AndroidX libraries' own profiles into each release.
tasks.configureEach {
  if (name.startsWith("compile") && name.endsWith("ArtProfile")) enabled = false
}

configurations.configureEach {
  // AndroidX pulls ProfileInstaller in only to install those profiles.
  exclude(group = "androidx.profileinstaller", module = "profileinstaller")
}

dependencies {
  implementation(libs.androidx.activity.compose)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.ui)
  implementation(libs.androidx.ui.graphics)
  implementation(libs.androidsvg)
  implementation(libs.androidx.material3.android)
  implementation(libs.google.material)
  debugImplementation(libs.androidx.ui.tooling)
  implementation(libs.bundles.compose.navigation3)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.work.runtime)
  implementation(libs.androidx.core.splashscreen)
  implementation(libs.kmp.vibrate)
  implementation(libs.androidx.compose.constraintlayout)
  implementation(libs.androidx.constraintlayout)
  implementation(libs.composables.material.symbols.rounded.filled.android)
  implementation(libs.composables.material.symbols.rounded.filled.cmp)
  implementation(libs.mediasession)
  implementation(libs.androidx.documentfile)
  implementation(libs.androidx.palette)

  implementation(platform(libs.koin.bom))
  implementation(libs.bundles.koin)

  implementation(libs.seeker)
  implementation(libs.compose.prefs)
  implementation(libs.markdown.renderer.m3)

  implementation(libs.accompanist.permissions)

  implementation(libs.room.runtime)
  ksp(libs.room.compiler)

  implementation(libs.kotlinx.immutable.collections)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.timber)
  implementation(libs.okhttp)
  implementation(libs.jsoup)
  implementation(libs.androidx.media3.common)
  implementation(libs.androidx.media3.exoplayer.core)
  implementation(libs.androidx.media3.exoplayer.hls)
  implementation(libs.androidx.media3.effect)
  implementation(libs.androidx.media3.transformer)
  implementation(libs.androidx.media3.ui)
  implementation(platform(libs.sora.editor.bom))
  implementation(libs.sora.editor)
  implementation(libs.sora.language.textmate)

  coreLibraryDesugaring(libs.desugar.jdk.libs)

  implementation(libs.truetype.parser)
  implementation(libs.fsaf)
  implementation(libs.mediainfo.lib)
  implementation(libs.google.cast.framework)

  "standardImplementation"(variantOf(libs.mpvlib.standard) { artifactType("aar") })
  "playstoreImplementation"(variantOf(libs.mpvlib.standard) { artifactType("aar") })
  "noVulkanImplementation"(variantOf(libs.mpvlib.no.vulkan) { artifactType("aar") })
  "fongmiImplementation"(variantOf(libs.mpvlib.fongmi) { artifactType("aar") })

  // Network protocol libraries
  implementation(libs.smbj)
  implementation(libs.dcerpc) {
    // Reuse the existing SMBJ/crypto stack and use Android's Guava flavor.
    exclude(group = "com.hierynomus", module = "smbj")
    exclude(group = "org.bouncycastle", module = "bcprov-jdk18on")
    exclude(group = "com.google.guava", module = "guava")
  }
  implementation(libs.guava)
  implementation(libs.commons.net)
  implementation(libs.jsch)
  implementation(libs.sardine.android) {
    exclude(group = "xpp3", module = "xpp3")
  }
  implementation(libs.libarchive.android)
  implementation(libs.nanohttpd)
  implementation(libs.reorderable)
  implementation(libs.androidx.biometric)
  implementation(libs.telephoto.zoomable)
  implementation(libs.haze.blur)
  implementation(libs.kyant.backdrop)
  implementation(libs.kyant.shapes)

  // Keep both the Java API and native payloads out of the Play Store compilation classpath.
  sideloadDistributions.forEach { flavor ->
    "${flavor}Implementation"(libs.libtorrent4j)
    "${flavor}Implementation"(libs.libtorrent4j.android.arm64)
    "${flavor}Implementation"(libs.libtorrent4j.android.arm)
    if (enableX86) {
      "${flavor}Implementation"(libs.libtorrent4j.android.x86)
      "${flavor}Implementation"(libs.libtorrent4j.android.x8664)
    }
  }
}

// ---------------- Git helpers ----------------

fun getCommitCount(): String = runCommand("git rev-list --count HEAD") ?: "0"

fun getCommitSha(): String = runCommand("git rev-parse --short HEAD") ?: "unknown"

// Run through providers.exec: Gradle rejects processes started directly during configuration.
fun runCommand(command: String): String? =
  try {
    val execution =
      providers.exec {
        commandLine(command.split(' '))
        isIgnoreExitValue = true
      }
    if (execution.result.get().exitValue == 0) {
      execution.standardOutput.asText
        .get()
        .trim()
        .ifEmpty { null }
    } else {
      null
    }
  } catch (e: Exception) {
    null
  }
