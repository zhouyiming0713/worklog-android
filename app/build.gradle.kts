import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 版本号统一由根目录 version.properties 控制，CI 每次发布后自动递增
val versionProps = Properties().apply {
    val f = rootProject.file("version.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.worklog.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.worklog.app"
        minSdk = 24
        targetSdk = 34
        versionCode = (versionProps.getProperty("versionCode") ?: "1").trim().toInt()
        versionName = (versionProps.getProperty("versionName") ?: "1.0").trim()
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.webkit:webkit:1.11.0")
}
