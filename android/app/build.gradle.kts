import java.time.Instant

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose.compiler)
}

fun buildConfigString(value: String): String =
    "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

val buildCommit =
    providers
        .gradleProperty("tagesschauCommit")
        .orElse(providers.environmentVariable("GITHUB_SHA"))
        .orElse("unknown")
        .get()
val buildDate =
    providers
        .gradleProperty("tagesschauBuildDate")
        .orElse(providers.environmentVariable("BUILD_DATE"))
        .orElse(Instant.now().toString())
        .get()

// Counts commits (scripts/version-code.sh), so that every build updates the one before it. Without
// the full git history it is 2, which checkReleaseVersionCode refuses: never publish that.
val configuredVersionCode =
    providers
        .gradleProperty("versionCode")
        .orElse(
            providers
                .exec {
                    commandLine(rootProject.file("scripts/version-code.sh").path)
                    isIgnoreExitValue = true
                }
                .standardOutput
                .asText
                .map { it.trim().ifEmpty { "2" } }
        )
        .map { value ->
            value.toIntOrNull()?.takeIf { it > 0 }
                ?: error("versionCode must be a positive integer")
        }
        .get()
val configuredVersionName =
    providers.gradleProperty("versionName").orElse("0.1.1").get().also { name ->
        require(name.isNotBlank()) { "versionName must not be blank" }
    }

android {
    namespace = "dev.pschmitt.tagesschau"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.pschmitt.tagesschau"
        minSdk = 26
        targetSdk = 36
        versionCode = configuredVersionCode
        versionName = configuredVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "BUILD_COMMIT", buildConfigString(buildCommit))
        buildConfigField("String", "BUILD_DATE", buildConfigString(buildDate))
        buildConfigField(
            "String",
            "SENTRY_DSN",
            buildConfigString(
                "https://c9c4639b3c5a990fe50be9d720676aa7@o4510765664501760.ingest.de.sentry.io/4512515431399504"
            ),
        )
    }

    buildTypes {
        named("debug") {
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "tagesschau (debug)")
        }
        named("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            resValue("string", "app_name", "tagesschau")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    androidResources { localeFilters += listOf("de", "en", "fr") }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    signingConfigs {
        named("debug") {
            System.getenv("CI_KEYSTORE_PATH")?.let { path ->
                storeFile = file(path)
                storePassword = System.getenv("CI_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CI_KEY_ALIAS")
                keyPassword = System.getenv("CI_KEY_PASSWORD")
            }
        }
    }

    buildTypes.named("release") { signingConfig = signingConfigs.getByName("debug") }

    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    implementation(libs.media3.cast)
    implementation(libs.media3.datasource)
    implementation(libs.media3.database)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.hiddenapibypass)
    implementation(libs.sentry.android)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.sentry.android)
}

// Reads the versionCode back from the built release APK; the release workflows run it.
tasks.register<Exec>("checkReleaseVersionCode") {
    dependsOn("assembleRelease")
    commandLine(
        rootProject.file("scripts/check-apk-version.sh").path,
        layout.buildDirectory.file("outputs/apk/release/app-release.apk").get().asFile.path,
    )
}

// Upload R8 mappings when CI supplies its Sentry token. Keep plugin instrumentation and telemetry
// disabled; the app initializes the SDK itself and strips event data before it is sent.
apply(plugin = "io.sentry.android.gradle")

extensions.configure<io.sentry.android.gradle.extensions.SentryPluginExtension> {
    org.set("brknlol")
    projectName.set("tagesschau")
    includeProguardMapping.set(true)
    autoUploadProguardMapping.set(!System.getenv("SENTRY_AUTH_TOKEN").isNullOrBlank())
    uploadNativeSymbols.set(false)
    includeNativeSources.set(false)
    includeSourceContext.set(false)
    includeDependenciesReport.set(false)
    telemetry.set(false)
    ignoredBuildTypes.set(setOf("debug"))
    tracingInstrumentation { enabled.set(false) }
    autoInstallation { enabled.set(false) }
}
