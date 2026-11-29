import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.orion.voicelab"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aistudio.orionvoicelab.kxrqmw"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "0.8.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val githubClientId = providers.gradleProperty("ORION_GITHUB_CLIENT_ID").orNull
            ?: System.getenv("ORION_GITHUB_CLIENT_ID").orEmpty()
        buildConfigField(
            "String",
            "ORION_GITHUB_CLIENT_ID",
            "\"${githubClientId}\""
        )

        val socialBrokerBaseUrl = providers.gradleProperty("ORION_SOCIAL_BROKER_BASE_URL").orNull
            ?: System.getenv("ORION_SOCIAL_BROKER_BASE_URL").orEmpty()
        val socialBrokerUri = socialBrokerBaseUrl.takeIf { it.isNotBlank() }?.let {
            URI(it).also { uri ->
                require(
                    uri.scheme == "https" &&
                        !uri.host.isNullOrBlank() &&
                        uri.userInfo == null &&
                        uri.rawQuery == null &&
                        uri.rawFragment == null &&
                        uri.port in setOf(-1, 443) &&
                        (uri.rawPath.isNullOrBlank() || uri.rawPath == "/")
                ) {
                    "ORION_SOCIAL_BROKER_BASE_URL must be an HTTPS origin without path, query, fragment or user info"
                }
            }
        }
        buildConfigField(
            "String",
            "ORION_SOCIAL_BROKER_BASE_URL",
            "\"${socialBrokerBaseUrl}\""
        )
        manifestPlaceholders["orionSocialBrokerHost"] = socialBrokerUri?.host ?: "orion.example.com"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    val localDebugKeystore = file("${rootDir}/debug.keystore")
    val ciDebugKeystorePath = System.getenv("ORION_DEBUG_KEYSTORE_PATH")
    val ciDebugKeystore = ciDebugKeystorePath?.let { file(it) }
    val ciDebugStorePassword = System.getenv("ORION_DEBUG_STORE_PASSWORD")
    val ciDebugKeyAlias = System.getenv("ORION_DEBUG_KEY_ALIAS")
    val ciDebugKeyPassword = System.getenv("ORION_DEBUG_KEY_PASSWORD")
    val releaseStoreFilePath = providers.gradleProperty("ORION_RELEASE_STORE_FILE").orNull
        ?: System.getenv("ORION_RELEASE_STORE_FILE")
    val releaseStorePassword = providers.gradleProperty("ORION_RELEASE_STORE_PASSWORD").orNull
        ?: System.getenv("ORION_RELEASE_STORE_PASSWORD")
    val releaseKeyAlias = providers.gradleProperty("ORION_RELEASE_KEY_ALIAS").orNull
        ?: System.getenv("ORION_RELEASE_KEY_ALIAS")
    val releaseKeyPassword = providers.gradleProperty("ORION_RELEASE_KEY_PASSWORD").orNull
        ?: System.getenv("ORION_RELEASE_KEY_PASSWORD")

    val hasReleaseSigning = !releaseStoreFilePath.isNullOrBlank() &&
        file(releaseStoreFilePath).isFile &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        getByName("debug") {
            if (ciDebugKeystore?.isFile == true &&
                !ciDebugStorePassword.isNullOrBlank() &&
                !ciDebugKeyAlias.isNullOrBlank() &&
                !ciDebugKeyPassword.isNullOrBlank()
            ) {
                storeFile = ciDebugKeystore
                storeType = "PKCS12"
                storePassword = ciDebugStorePassword
                keyAlias = ciDebugKeyAlias
                keyPassword = ciDebugKeyPassword
            } else if (localDebugKeystore.isFile) {
                storeFile = localDebugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                null
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            // sherpa-onnx and the direct ONNX Runtime dependency ship the same SONAME.
            // Keep Sherpa-ONNX first: its JNI bridge is built against ONNX Runtime
            // 1.28.2 (upstream Android build pin). The duplicate SONAME must resolve
            // to Sherpa's matching native runtime, not the direct 1.28.0 AAR copy.
            pickFirsts += "**/libonnxruntime.so"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.work.runtime.ktx)
    // Order matters: pickFirst below must retain Sherpa's bundled ONNX Runtime 1.28.2.
    implementation(libs.sherpa.onnx)
    implementation(libs.onnxruntime.android)
    implementation(libs.onnxruntime.extensions.android)
    ksp(libs.androidx.room.compiler)
    implementation(libs.commons.compress)
    implementation(libs.llamacpp.kotlin)
    implementation(libs.google.play.services.auth)

    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
