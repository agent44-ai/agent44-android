plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    `maven-publish`
}

/** The SDK's version: the User-Agent, the `sdk_version` attribute. Keep in step with CHANGELOG.md. */
val sdkVersion = "0.7.0"

group = "com.github.harithwick"
// JitPack builds from a tag and passes it as VERSION; local and CI builds use sdkVersion.
version = System.getenv("VERSION")?.takeIf { it.isNotBlank() } ?: sdkVersion

android {
    namespace = "ai.agent44"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "SDK_VERSION", "\"$sdkVersion\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric renders the Compose screens in the UI smoke tests.
        unitTests.isIncludeAndroidResources = true
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

// Apps compile against the SDK's Kotlin metadata, and a Kotlin compiler reads only one version
// ahead of its own. Built as Kotlin 2.2 (language, API and the kotlin-stdlib it asks for), the
// SDK works in apps on Kotlin 2.2 and newer, though it builds with the newer compiler.
// kotlinx-serialization stays on a release built with Kotlin 2.2 for the same reason. Check a
// change here by building an app on Kotlin 2.2 against publishReleasePublicationToMavenLocal.
kotlin {
    coreLibrariesVersion = "2.2.21"
    compilerOptions {
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
    }
}

dependencies {
    api(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.lifecycle.runtime.compose)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "com.github.harithwick"
            artifactId = "agent44-android"
            version = project.version.toString()
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("agent44 for Android")
                description.set("In-app support chat, help center with AI answers, in-app messages, force updates, What's New and push for Android apps.")
                url.set("https://github.com/harithwick/agent44-android")
                licenses {
                    license {
                        name.set("MIT")
                        url.set("https://github.com/harithwick/agent44-android/blob/main/LICENSE")
                    }
                }
            }
        }
    }
}
