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
        versionCode = 11
        versionName = "0.5.6"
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
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}


val sherpaOnnxAar = layout.projectDirectory.file("libs/sherpa-onnx-1.13.4.aar")
val downloadSherpaOnnx by tasks.registering {
    outputs.file(sherpaOnnxAar)
    doLast {
        val file = sherpaOnnxAar.asFile
        if (file.exists()) return@doLast
        file.parentFile.mkdirs()
        val part = File(file.parentFile, file.name + ".part")
        val url = URI(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.4/sherpa-onnx-1.13.4.aar",
        ).toURL()
        url.openStream().use { input ->
            part.outputStream().use { output -> input.copyTo(output) }
        }
        if (!part.renameTo(file)) {
            part.copyTo(file, overwrite = true)
            part.delete()
        }
    }
}
tasks.named("preBuild") { dependsOn(downloadSherpaOnnx) }

dependencies {
    implementation(files(sherpaOnnxAar))
    implementation("org.apache.commons:commons-compress:1.21")
    implementation("org.jsoup:jsoup:1.18.3")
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
