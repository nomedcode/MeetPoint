import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kover)
}

val mapboxPublicToken = providers.environmentVariable("MAPBOX_PUBLIC_TOKEN").orElse("").get().trim()
require(mapboxPublicToken.isEmpty() || mapboxPublicToken.matches(Regex("pk\\.[A-Za-z0-9._-]+"))) {
    "MAPBOX_PUBLIC_TOKEN must be a public Mapbox token."
}

android {
    namespace = "com.example.meetpoint"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.meetpoint"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resValue("string", "mapbox_access_token", "")
    }

    buildTypes {
        debug {
            resValue("string", "mapbox_access_token", mapboxPublicToken)
        }
    }

    buildFeatures {
        compose = true
        resValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions.jvmTarget = JvmTarget.JVM_17
}

dependencies {
    implementation(project(":engine"))
    implementation(libs.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.mapbox.sdk)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation.layout)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

kover {
    reports {
        filters {
            includes {
                classes(
                    "com.example.meetpoint.MeetupViewModel*",
                    "com.example.meetpoint.RoadStartIndex*",
                    "com.example.meetpoint.AppContainerKt*",
                    "com.example.meetpoint.SearchReplayOverlayKt*",
                )
            }
        }
        verify {
            rule {
                minBound(80)
            }
        }
    }
}
