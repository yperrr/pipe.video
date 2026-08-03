import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Optional release signing: create keystore.properties at the repo root with
// storeFile / storePassword / keyAlias / keyPassword. It is gitignored; without
// it, release builds fall back to the debug key so the APK stays installable.
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    // Strip a leading BOM: Windows PowerShell writes UTF-8 with one, and
    // Properties.load() would fold it into the first key name, silently turning
    // "storeFile" into a key nobody ever asks for.
    if (file.exists()) load(file.readText().removePrefix("\uFEFF").reader())
}

android {
    namespace = "pipe.video.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "pipe.video.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.0.0"

        // Build number shown by the splash screen: the CI-provided one, else the
        // git commit count, else the versionCode (source archive with no .git).
        val commitCount = runCatching {
            providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
                .standardOutput.asText.get().trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }
        val buildNumber = (
            System.getenv("BUILD_NUMBER")?.takeIf { it.isNotBlank() }
                ?: commitCount
                ?: (versionCode ?: 1).toString()
            ).padStart(5, '0')
        buildConfigField("String", "BUILD_NUMBER", "\"$buildNumber\"")

        // youtubedl-android bundles native Python/ffmpeg per-ABI. Limit to the
        // common phone ABIs to keep the APK reasonable.
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                // The signing key belongs outside the repo, so storeFile is usually
                // "~/..." — expanded here because Project.file() would take the
                // tilde literally. Absolute and repo-relative paths still work.
                val storePath = keystoreProps.getProperty("storeFile")
                storeFile = if (storePath.startsWith("~/")) {
                    File(System.getProperty("user.home"), storePath.removePrefix("~/"))
                } else {
                    rootProject.file(storePath)
                }
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // youtubedl-android reads its bundled Python/ffmpeg .so files from disk,
        // so the native libs must be extracted from the APK (not loaded compressed).
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// AGP 9 provides Kotlin itself, so the JVM target moves to the top-level
// `kotlin` extension (android { kotlinOptions } is gone).
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    // Backports per-app language preferences (AppCompatDelegate) below Android 13.
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3.window.size)
    implementation(libs.androidx.adaptive)
    implementation(libs.androidx.adaptive.layout)
    implementation(libs.androidx.adaptive.navigation)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.window)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)

    implementation(libs.coil.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)

    debugImplementation(libs.androidx.compose.ui.tooling)
}
