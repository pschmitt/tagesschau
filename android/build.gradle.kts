plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose.compiler) apply false
    alias(libs.plugins.sentry) apply false
}

tasks.register<Delete>("clean") { delete(rootProject.layout.buildDirectory) }
