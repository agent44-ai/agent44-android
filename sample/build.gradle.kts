plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "ai.agent44.sample"
    compileSdk = 36

    defaultConfig {
        applicationId = "ai.agent44.sample"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        // Pass your key with -Pagent44.key=a44_pub_… (or in ~/.gradle/gradle.properties).
        buildConfigField("String", "AGENT44_KEY", "\"${providers.gradleProperty("agent44.key").getOrElse("")}\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":agent44"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
}
