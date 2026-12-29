import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) {
        file.reader(Charsets.UTF_8).use { load(it) }
    }
}

fun signingValue(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

val releaseStorePath = signingValue("ANDROID_KEYSTORE_PATH", "storeFile")
val releaseStorePassword = signingValue("ANDROID_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingValue("ANDROID_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("ANDROID_KEY_PASSWORD", "keyPassword")
val resolvedReleaseStoreFile = releaseStorePath?.let { path ->
    val f = File(path)
    if (f.isAbsolute) f else rootProject.file(path)
}
val hasReleaseSigning = resolvedReleaseStoreFile != null &&
    resolvedReleaseStoreFile.exists() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

val resolvedAppId: String = (
    project.findProperty("SOUNDCUT_APP_ID")?.toString()
        ?: System.getenv("SOUNDCUT_APP_ID")
        ?: keystoreProps.getProperty("applicationId")
    )?.trim()?.takeIf { it.isNotBlank() } ?: "com.soundcut.app"

android {
    namespace = "com.soundcut.app"
    compileSdk = 35

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = resolvedReleaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    defaultConfig {
        applicationId = resolvedAppId
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Keep only mainstream physical ARM ABIs to eliminate unused x86/x86_64 native libs in APK
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    androidResources {
        // Default resources are English (values), Simplified Chinese in values-zh; synced with res/xml/locales_config.xml & i18n package
        localeFilters += listOf("en", "zh", "zh-rCN")
        noCompress += listOf("mp4", "mov", "webm", "mkv")
    }

    bundle {
        language {
            // Keep both en and zh-CN inside AAB installs so in-app language switching works immediately offline
            enableSplit = false
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            enableUnitTestCoverage = true
            buildConfigField("String", "LOG_LEVEL", "\"DEBUG\"")
            buildConfigField("boolean", "LOG_VERBOSE_COMPILED", "true")
        }
        release {
            // Shrink unused framework/Compose classes & resources while keeping LGPL jump3r unobfuscated.
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField("String", "LOG_LEVEL", "\"INFO\"")
            buildConfigField("boolean", "LOG_VERBOSE_COMPILED", "false")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            pickFirsts += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }
}

// Consistent JVM unit test locale across Windows / macOS / Linux hosts
tasks.withType<Test>().configureEach {
    systemProperty("user.language", "zh")
    systemProperty("user.country", "CN")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.lottie.compose)

    // Media3 ExoPlayer for local audio preview playback
    implementation(libs.androidx.media3.exoplayer)

    // Pure-Java LAME 3.98.4 MP3 encoder (LGPL-2.1), ABI-independent DEX fallback
    implementation(libs.jump3r)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}

// Pre-packaging i18n parity gate: missing/mismatched string keys or hardcoded UI literals fail the build immediately
afterEvaluate {
    val unitTest = tasks.named<Test>("testDebugUnitTest").get()
    val localeGate = tasks.register<Test>("validateLocaleCatalog") {
        group = "verification"
        description = "Validates 100% zh-CN / en string resource parity before packaging assets"
        testClassesDirs = unitTest.testClassesDirs
        classpath = unitTest.classpath
        workingDir = unitTest.workingDir
        inputs.dir("src/main/res")
        filter {
            includeTestsMatching("com.soundcut.app.i18n.LocaleCatalogTest")
        }
    }
    tasks.matching { it.name == "mergeDebugAssets" || it.name == "mergeReleaseAssets" }.configureEach {
        dependsOn(localeGate)
    }
}

// Use ASCII release filename with version + timestamp to avoid cross-platform path encoding issues
val releaseTimestamp: String = SimpleDateFormat("yyyyMMdd_HHmm").format(Date())
@Suppress("DEPRECATION")
android.applicationVariants.all {
    if (buildType.name == "release") {
        val variantVersion = versionName
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                "SoundCut_v${variantVersion}_$releaseTimestamp.apk"
        }
    }
}

// Fail fast instead of silently emitting an un-installable unsigned Release APK/AAB
tasks.configureEach {
    if (!hasReleaseSigning && (name == "packageRelease" || name == "signReleaseBundle")) {
        doFirst {
            throw GradleException(
                "Missing release signing config: set ANDROID_KEYSTORE_PATH / ANDROID_KEYSTORE_PASSWORD / " +
                    "ANDROID_KEY_ALIAS / ANDROID_KEY_PASSWORD env vars, copy keystore.properties.template -> keystore.properties, " +
                    "or run ./scripts/sign_keystore.ps1 -Action init (or ./scripts/sign_keystore.sh init) to generate release.jks.",
            )
        }
    }
}
