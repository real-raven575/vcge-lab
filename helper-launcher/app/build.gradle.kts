plugins {
    id("com.android.application") version "8.7.3"
    kotlin("android") version "2.0.21"
}

android {
    namespace = "com.herdofhelpers.helperlauncher"
    compileSdk = 35

    defaultConfig {
        // ".proto" keeps the store id free until the real app is ready.
        applicationId = "com.herdofhelpers.helperlauncher.proto"
        minSdk = 26 // Android 8 and up (raven575 card, 22:48 UTC 12-11)
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}-proto"
    }

    buildTypes {
        debug { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        // The prototype builds even with lint warnings; lint still runs in CI and its report is uploaded.
        abortOnError = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    // Only our own core rules. No third-party libraries, nothing that can reach the internet;
    // CI fails any build that asks for the internet permission.
    implementation(project(":core"))
}
