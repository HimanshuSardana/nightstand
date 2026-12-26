import java.io.File
import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
    id("org.jetbrains.compose.hot-reload")
}

android {
    namespace = "com.nightstand.app"
    compileSdk = 36
    compileSdkExtension = 19

    defaultConfig {
        applicationId = "com.nightstand.app"
        minSdk = 31
        targetSdk = 36
        versionCode = 23
        versionName = "0.6.8"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(
                if (System.getenv("ANDROID_KEYSTORE_PATH").isNullOrBlank()) "debug" else "release",
            )
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            excludes += listOf(
                "**/libsherpa-onnx-c-api.so",
                "**/libsherpa-onnx-cxx-api.so",
                "**/libonnxruntime.so",
                "**/libsherpa-onnx-jni.so",
                "**/libptts_ffi.so",
            )
        }
        resources {
            excludes += listOf(
                "org/bouncycastle/pqc/**",
            )
        }
        dex {
            useLegacyPackaging = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}


dependencies {
    implementation("org.apache.commons:commons-compress:1.21")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("com.vladsch.flexmark:flexmark-html2md-converter:0.64.8")
    implementation("com.vladsch.flexmark:flexmark:0.64.8")
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation("androidx.compose.material3:material3-android:1.5.0-alpha01")
    implementation(compose.ui)
    implementation(compose.materialIconsExtended)
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("androidx.pdf:pdf-viewer:1.0.0-alpha18")
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.pdf:pdf-compose:1.0.0-alpha18")
    implementation("androidx.pdf:pdf-document-service:1.0.0-alpha18")
}
