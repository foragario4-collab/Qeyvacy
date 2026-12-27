// Modul "database" aus KeePassDX (https://github.com/Kunzisoft/KeePassDX), GPL v3.
// Übernommen (Version 4.6.2), Anpassungen siehe SECURITY.md, nur die Build-Einstellungen sind an Qeyvacy angepasst.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.parcelize)
}

android {
    namespace = "com.kunzisoft.keepass.database"
    compileSdk = 36

    defaultConfig {
        minSdk = 34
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

    packaging {
        resources {
            pickFirsts.add("META-INF/versions/9/OSGI-INF/MANIFEST.MF")
            pickFirsts.add("META-INF/LICENSE.md")
        }
    }
}

dependencies {
    implementation(libs.joda.time)
    implementation(libs.commons.io)
    api(project(":crypto"))
}
