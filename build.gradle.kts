// Toolchain pins follow BitChord's proven combination (same machine class and
// CI): Gradle 8.11.1 wrapper + AGP 8.10.1 + Kotlin 2.3.20, plus the R8
// override below.
buildscript {
    repositories {
        google()
    }
    dependencies {
        // AGP 8.10.x debug-dexing miscompiles large Compose functions (register
        // allocation past v255) and cannot read Kotlin 2.3 @Metadata; both are
        // fixed in newer R8. Gradle conflict resolution picks the higher
        // version, so this classpath is the whole mechanism. Removable once
        // AGP itself bundles >= 8.11.32.
        classpath("com.android.tools:r8:8.13.23")
    }
}

// Base version for local and dev-channel builds. Release builds take their
// version from the pushed tag instead (release.yml passes
// -Pdownnet.versionName=<tag without "v">), so the tag is the single source of
// truth for what ships; this value only has to stay >= the latest tag.
// versionCode is derived from the name (see app/build.gradle.kts) — never
// hand-maintained.
extra["downnetVersionName"] = "0.2.0"

plugins {
    id("com.android.application") version "8.10.1" apply false
    id("org.jetbrains.kotlin.android") version "2.3.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.20" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.20" apply false
    id("com.chaquo.python") version "17.2.0" apply false
}
