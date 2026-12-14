plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.kotlin.compose)
}

// Signatur kommt aus Umgebungsvariablen (im GitHub-Workflow aus den Repository-Secrets).
val releaseKeystore: String? = System.getenv("QEYVACY_KEYSTORE")
val releaseStorePassword: String? = System.getenv("QEYVACY_KEYSTORE_PASSWORD")
val releaseKeyAlias: String? = System.getenv("QEYVACY_KEY_ALIAS")
val releaseKeyPassword: String? = System.getenv("QEYVACY_KEY_PASSWORD")
val hasReleaseSigning = !releaseKeystore.isNullOrBlank() && file(releaseKeystore).exists()

android {
    namespace = "at.qeyvacy.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "at.qeyvacy.app"
        minSdk = 34
        targetSdk = 36
        // Jeder GitHub-Build bekommt eine höhere Versionsnummer, damit Updates installierbar sind
        val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        buildConfigField(
            "String",
            "RELEASES_URL",
            "\"https://github.com/foragario4-collab/Qeyvacy/releases/latest\""
        )
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(releaseKeystore!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            pickFirsts.add("META-INF/versions/9/OSGI-INF/MANIFEST.MF")
            pickFirsts.add("META-INF/LICENSE.md")
            excludes.add("META-INF/DEPENDENCIES")
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    dependenciesInfo {
        // Keine verschlüsselten Abhängigkeits-Infos von Google in die APK schreiben
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(project(":database"))

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)

    implementation(libs.androidx.biometric)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.autofill)
    implementation(libs.androidx.savedstate)

    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)

    implementation(libs.joda.time)
    implementation(libs.commons.io)
    implementation(libs.bouncycastle.pkix)
}
