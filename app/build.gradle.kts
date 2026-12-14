import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.gesturecontrol"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.gesturecontrol"
        minSdk = 26
        targetSdk = 34
        versionCode = 7
        versionName = "3.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-service:2.7.0")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
}

// App logo is stored as base64 text (brand/logo.png.b64); decode it at
// configuration time so the resource exists before AAPT runs.
for (name in listOf("logo", "about")) {
    val b64 = file("../brand/$name.png.b64")
    if (b64.exists()) {
        val png = file("src/main/res/drawable-nodpi/$name.png")
        png.parentFile.mkdirs()
        png.writeBytes(Base64.getMimeDecoder().decode(b64.readText()))
    }
}
