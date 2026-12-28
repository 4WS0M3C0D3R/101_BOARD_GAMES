plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.neo.boardgames101"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.neo.boardgames101"
        minSdk = 29
        targetSdk = 35
        val releaseVersionCode = providers.gradleProperty("releaseVersionCode")
            .orElse("1")
            .get()
            .toIntOrNull() ?: 1
        val releaseVersionName = providers.gradleProperty("releaseVersionName")
            .orElse("1.0.0")
            .get()
        versionCode = releaseVersionCode
        versionName = releaseVersionName
        buildConfigField("String", "GITHUB_REPO", "\"4WS0M3C0D3R/ALL_IN_ONE_GAMES\"")
        resValue("string", "app_name", "ALL IN ONE GAMES")
        resValue("string", "app_name_with_version", "ALL IN ONE GAMES v${versionName}")
    }

    signingConfigs {
        create("ciRelease") {
            val envStorePath = System.getenv("KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
            val propStorePath = providers.gradleProperty("boardGamesStoreFile").orNull?.takeIf { it.isNotBlank() }
            val resolvedPath = envStorePath ?: propStorePath

            val resolvedStorePassword = System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
                ?: providers.gradleProperty("boardGamesStorePassword").orNull?.takeIf { it.isNotBlank() }
            val resolvedKeyAlias = System.getenv("KEY_ALIAS")?.takeIf { it.isNotBlank() }
                ?: providers.gradleProperty("boardGamesKeyAlias").orNull?.takeIf { it.isNotBlank() }
            val resolvedKeyPassword = System.getenv("KEY_PASSWORD")?.takeIf { it.isNotBlank() }
                ?: providers.gradleProperty("boardGamesKeyPassword").orNull?.takeIf { it.isNotBlank() }

            if (resolvedPath != null &&
                file(resolvedPath).exists() &&
                resolvedStorePassword != null &&
                resolvedKeyAlias != null &&
                resolvedKeyPassword != null
            ) {
                storeFile = file(resolvedPath)
                storePassword = resolvedStorePassword
                keyAlias = resolvedKeyAlias
                keyPassword = resolvedKeyPassword
            }
        }
    }

    buildTypes {
        val isCi = System.getenv("CI") == "true"
        val ciSigning = signingConfigs.getByName("ciRelease")
        val hasCompleteCiSigning = ciSigning.storeFile != null &&
            !ciSigning.storePassword.isNullOrBlank() &&
            !ciSigning.keyAlias.isNullOrBlank() &&
            !ciSigning.keyPassword.isNullOrBlank()

        getByName("debug") {
            isMinifyEnabled = false
            if (hasCompleteCiSigning) {
                signingConfig = ciSigning
            } else if (isCi) {
                throw GradleException("CI build missing valid ciRelease keystore configuration (KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD)")
            }
        }
        getByName("release") {
            isMinifyEnabled = false
            if (hasCompleteCiSigning) {
                signingConfig = ciSigning
            } else if (isCi) {
                throw GradleException("CI build missing valid ciRelease keystore configuration (KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD)")
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    applicationVariants.all {
        if (buildType.name == "release") {
            outputs.all {
                val outputImpl = this as com.android.build.gradle.internal.api.BaseVariantOutputImpl
                outputImpl.outputFileName = "ALL_IN_ONE_GAMES_v${versionName}.apk"
            }
        }
    }
}

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
}
