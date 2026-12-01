import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.chaquo.python")
}

// --- Versioning -------------------------------------------------------------
// Release: CI passes the tag's version (-Pdownnet.versionName=1.2.3) and the
// versionCode is derived from it, so every tag is strictly newer than the last.
// Dev channel (debug build type): versionCode = CI run number, which grows
// monotonically per workflow; the in-app updater compares versionCodes.
val baseVersionName: String =
    providers.gradleProperty("downnet.versionName").orNull
        ?: rootProject.extra["downnetVersionName"] as String
val buildNumber: Int =
    providers.gradleProperty("downnet.buildNumber").orNull?.toIntOrNull() ?: 0
val gitSha: String =
    providers.gradleProperty("downnet.gitSha").orNull?.take(12) ?: "local"

fun semverCode(version: String): Int {
    val parts = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val (major, minor, patch) = (parts + listOf(0, 0, 0)).take(3)
    require(minor < 1000 && patch < 1000) { "version component out of range: $version" }
    return major * 1_000_000 + minor * 1_000 + patch
}

val githubRepo = "awokeBIPRO/DownNet"

// Release signing: keystore.properties at the repo root (gitignored), store
// file beside it. CI writes both from repository secrets. Absent -> unsigned
// release APK instead of a failed build.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.isFile) f.inputStream().use(::load)
}
val hasKeystore = keystoreProps.getProperty("storeFile") != null

// Release builds ship a single arm64 APK (Chaquopy's Python 3.12 runtimes are
// 64-bit only; 32-bit has been dead since 2019). Debug keeps x86_64 for the
// emulator. Pass -Pdownnet.armOnly=true to force arm64 everywhere.
val armOnly = providers.gradleProperty("downnet.armOnly").getOrElse("false").toBoolean()

android {
    namespace = "com.downnet"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.downnet"
        minSdk = 29
        targetSdk = 36
        versionCode = semverCode(baseVersionName)
        versionName = baseVersionName

        buildConfigField("String", "GITHUB_REPO", "\"$githubRepo\"")
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
        buildConfigField("int", "BUILD_NUMBER", "$buildNumber")

        ndk {
            abiFilters += if (armOnly) listOf("arm64-v8a") else listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        getByName("debug") {
            // Checked-in key: stable signature across CI runs so dev builds
            // update over each other. See .gitignore for the rationale;
            // conventionally shareable, carries no trust.
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // The dev channel: its own package so it installs beside the
            // stable app, and its own update feed (rolling "dev" pre-release).
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev.$buildNumber"
            buildConfigField("String", "UPDATE_CHANNEL", "\"dev\"")
            buildConfigField(
                "String", "UPDATE_MANIFEST_URL",
                "\"https://github.com/$githubRepo/releases/download/dev/downnet-dev.json\"",
            )
        }
        release {
            // R8 stays off until it can be verified on-device: Chaquopy and
            // kotlinx.serialization both lean on reflection, and a minified
            // build that CI can't exercise would fail only in users' hands.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasKeystore) signingConfig = signingConfigs.getByName("release")
            buildConfigField("String", "UPDATE_CHANNEL", "\"stable\"")
            buildConfigField(
                "String", "UPDATE_MANIFEST_URL",
                "\"https://github.com/$githubRepo/releases/latest/download/downnet-release.json\"",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // Extract native libs at install time so nativeLibraryDir contains
            // executable files — ffmpeg/ffprobe/qjs are exec()'d, not dlopen'd,
            // and AGP's default (load straight from the APK) leaves nothing on
            // disk to exec.
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// Dev builds count CI runs; releases derive their code from the version name.
// (Runtime code reads PackageInfo.longVersionCode, not BuildConfig.)
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.outputs.forEach { it.versionCode.set(buildNumber.coerceAtLeast(1)) }
    }
}

// Kotlin 2.3 removed the android.kotlinOptions DSL in favor of this.
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
}

chaquopy {
    defaultConfig {
        version = "3.12"
        // Must match the app's Python major.minor; CI provides it via
        // actions/setup-python.
        buildPython("python3")
        pip {
            // yt-dlp's pure-Python deps resolve from PyPI; brotli and
            // pycryptodomex come from Chaquopy's Android wheel repo.
            // curl_cffi has no Android wheels — it's optional for yt-dlp and
            // simply absent.
            install("yt-dlp[default]==2026.11.23")
        }
    }
}

dependencies {
    // Toolchain ceiling (AGP 8.10.1 + compileSdk 36): Compose 1.12.x (BOM
    // 2026.08.00+), material3 1.5+, core 1.19+, lifecycle 2.11+ and
    // navigation 2.10+ all hard-require compileSdk 37 + AGP 9.1 via AAR
    // metadata. Every pin below was checked against that metadata.
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core:1.18.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-process:2.10.0")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("androidx.work:work-runtime:2.11.2")
    // Deprecated upstream but functional; wrapped in a self-healing layer
    // for Keystore failures (see auth/).
    implementation("androidx.security:security-crypto:1.1.0")

    // Coil 3.5+ is built with Kotlin 2.4; 3.4.0 is the newest line built
    // with 2.3.x, matching this toolchain.
    implementation("io.coil-kt.coil3:coil-compose:3.4.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.4.0")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

tasks.withType<Test> {
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
