import java.net.URI
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Sherpa-ONNX v1.13.8 is built against ONNX Runtime 1.28.2.
// Microsoft Maven Central currently publishes 1.28.0 but not 1.28.2.
// Use the upstream Android AAR archive and verify its pinned checksum.
val onnxRuntimeAarFile = layout.buildDirectory.file(
    "generated/onnxruntime/onnxruntime-android-1.28.2.aar"
)
val downloadPinnedOnnxRuntimeAndroid by tasks.registering {
    outputs.file(onnxRuntimeAarFile)
    doLast {
        val target = onnxRuntimeAarFile.get().asFile
        val expectedSha256 = "01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d"
        fun sha256(file: java.io.File): String =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(file.readBytes())
                .joinToString("") { "%02x".format(it) }

        if (target.isFile && sha256(target) == expectedSha256) return@doLast
        target.parentFile.mkdirs()
        val temporary = java.io.File(target.parentFile, "${target.name}.part")
        try {
            val connection = java.net.URL(
                "https://github.com/csukuangfj/onnxruntime-libs/releases/download/v1.28.2/onnxruntime-android-1.28.2.zip"
            ).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 30_000
            connection.readTimeout = 180_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "ORION-Android-Build")
            connection.inputStream.use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            }
            check(sha256(temporary) == expectedSha256) {
                "ONNX Runtime 1.28.2 archive SHA-256 verification failed"
            }
            java.nio.file.Files.move(
                temporary.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        } catch (error: Exception) {
            temporary.delete()
            throw GradleException("Could not obtain verified ONNX Runtime 1.28.2 Android AAR", error)
        }
    }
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
            // Sherpa and the Java ONNX Runtime API use the same pinned 1.28.2 AAR.
            // The archive is verified before it is added to the Android runtime classpath.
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
    implementation(libs.sherpa.onnx)
    implementation(files(onnxRuntimeAarFile).builtBy(downloadPinnedOnnxRuntimeAndroid))
    implementation(libs.onnxruntime.extensions.android) {
        exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
    }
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
