import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.mobulum.dawarichcartracker"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.mobulum.dawarichcartracker"
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "1.0.5"

        buildConfigField("String", "APP_VERSION", "\"1.0.5\"")
    }

    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.exists()) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }
    val hasKeystoreProps = keystorePropsFile.exists() &&
        !keystoreProps.getProperty("storeFile").isNullOrBlank() &&
        !keystoreProps.getProperty("storePassword").isNullOrBlank() &&
        !keystoreProps.getProperty("keyAlias").isNullOrBlank() &&
        !keystoreProps.getProperty("keyPassword").isNullOrBlank()
    val hasGradleSigningProps = project.hasProperty("DAWARICH_UPLOAD_STORE_FILE") &&
        project.hasProperty("DAWARICH_UPLOAD_STORE_PASSWORD") &&
        project.hasProperty("DAWARICH_UPLOAD_KEY_ALIAS") &&
        project.hasProperty("DAWARICH_UPLOAD_KEY_PASSWORD")

    signingConfigs {
        create("release") {
            if (hasKeystoreProps) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            } else if (hasGradleSigningProps) {
                storeFile = rootProject.file(project.property("DAWARICH_UPLOAD_STORE_FILE") as String)
                storePassword = project.property("DAWARICH_UPLOAD_STORE_PASSWORD") as String
                keyAlias = project.property("DAWARICH_UPLOAD_KEY_ALIAS") as String
                keyPassword = project.property("DAWARICH_UPLOAD_KEY_PASSWORD") as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasKeystoreProps || hasGradleSigningProps) {
                signingConfig = signingConfigs.getByName("release")
            }
            manifestPlaceholders["appName"] = "@string/app_name"
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appName"] = "Dawarich Car (Debug)"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.play.review)
    implementation(libs.play.review.ktx)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)
}
