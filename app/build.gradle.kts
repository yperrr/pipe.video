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

// Optional release signing: keystore.properties at the repo root names the key
// (storeFile / keyAlias). It is gitignored.
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    // Strip a leading BOM: Windows PowerShell writes UTF-8 with one, and
    // Properties.load() would fold it into the first key name, silently turning
    // "storeFile" into a key nobody ever asks for.
    if (file.exists()) load(file.readText().removePrefix("\uFEFF").reader())
}

// The password comes from the environment, set by scripts/release.ps1 after
// decrypting it with DPAPI, so no secret sits in a plaintext file. Falling back
// to keystore.properties keeps older setups working; when neither provides one,
// signingConfigs below is left empty and release builds use the debug key.
val keystorePassword: String? =
    System.getenv("PIPE_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty("storePassword")?.takeIf { it.isNotBlank() }

android {
    namespace = "pipe.video.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "pipe.video.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.4.0"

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
        // Whether the app looks for new GitHub releases; see the release build type.
        buildConfigField("boolean", "OTA_UPDATES", "false")

        // Assembly tests (src/androidTest) drive the real bundled ffmpeg, so
        // they only mean anything on a device - there is no desktop ffmpeg here.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // youtubedl-android bundles native Python/ffmpeg per-ABI. Limit to the
        // common phone ABIs to keep the APK reasonable.
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        val storePath = keystoreProps.getProperty("storeFile")
        if (storePath != null && keystorePassword != null) {
            create("release") {
                // The signing key belongs outside the repo, so storeFile is usually
                // "~/..." 遯ｶ繝ｻexpanded here because Project.file() would take the
                // tilde literally. Absolute and repo-relative paths still work.
                storeFile = if (storePath.startsWith("~/")) {
                    File(System.getProperty("user.home"), storePath.removePrefix("~/"))
                } else {
                    rootProject.file(storePath)
                }
                storePassword = keystorePassword
                keyAlias = keystoreProps.getProperty("keyAlias")
                // PKCS12 protects the key with the store password; keytool will not
                // let the two differ, so there is only ever one secret to carry.
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        debug {
            // Install alongside the release app instead of replacing it: the two
            // are signed with different keys, so Android would demand an uninstall
            // first - wiping settings and the Instagram session every time the
            // assembly tests run.
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val releaseSigning = signingConfigs.findByName("release")
            signingConfig = releaseSigning ?: signingConfigs.getByName("debug")
            // Published APKs carry the release key; Android refuses them over an
            // app signed with any other, so only release-signed builds update.
            buildConfigField("boolean", "OTA_UPDATES", (releaseSigning != null).toString())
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
    // YouTube hands out an HLS manifest for the clients whose progressive
    // URLs it now refuses to serve; playing it needs this extractor.
    implementation(libs.androidx.media3.exoplayer.hls)

    implementation(libs.coil.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)
    // Already on the runtime classpath through youtubedl-android.
    compileOnly(libs.jackson.databind)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
