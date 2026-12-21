plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.gregg.launchdeck"
    // 最新版 Compose 要求编译时使用 Android 17.1 或更高的系统库，这里取 17.2。
    // 只影响编译时可用的接口，不影响应用运行所需的最低版本。
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.gregg.launchdeck"
        // 只面向 Android 17 的真机，不处理旧系统兼容。
        minSdk = 37
        targetSdk = 37
        versionCode = 3
        versionName = "1.1.0-beta1"
    }

    buildTypes {
        release {
            // 缩减代码与资源：Compose 和 Shizuku 里用不到的部分不打进安装包。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.ui.tooling.preview)
    testImplementation("junit:junit:4.13.2")
}