plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.apkinstaller.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.apkinstaller.app"
        minSdk = 26
        targetSdk = 35
        // Every CI build gets a higher versionCode, so updates install over the old app.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "2.2"   // two parts, the second 0 to 9: 1.9 is followed by 2.0
    }

    // Always the same key, so new builds install over the old app. Never change it.
    signingConfigs {
        create("apkinstaller") {
            // The key is not in the repo: the build writes it from the repository secrets.
            storeFile = file(System.getenv("SIGNING_KEYSTORE") ?: "signing.jks")
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("apkinstaller")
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

// Only Shizuku, for "Install as Play Store"; plain Android views keep the APK tiny and fast.
dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
}
