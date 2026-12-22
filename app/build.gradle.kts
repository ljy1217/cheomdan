plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "kr.cheomdan.ai"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "kr.cheomdan.ai"
        minSdk = 29
        targetSdk = 35
        versionCode = 203
        versionName = "1.4.1"
        ndk { abiFilters += "arm64-v8a" }
    }
    // 서명은 늘 같은 열쇠로 한다. 열쇠가 바뀌면 덮어 설치가 안 되고 기억이 지워진다.
    signingConfigs {
        create("cheomdan-ai") {
            storeFile = System.getenv("CHEOMDAN_AI_KEY")?.let { file(it) }
            storePassword = System.getenv("CHEOMDAN_AI_KEY_PASSWORD")
            keyAlias = "cheomdan-ai"
            keyPassword = System.getenv("CHEOMDAN_AI_KEY_PASSWORD")
        }
    }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("cheomdan-ai") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.19.1")
    implementation("org.mozilla:rhino:1.8.1")
}
