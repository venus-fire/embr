import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Credentials live in secret.properties at the repo root, which .gitignore
// keeps out of the tree. The consumer secret is compiled into the APK on
// purpose: a shipped OAuth 1.0a client cannot hide it, and every user still
// authorizes with their own Tumblr account.
val secretFile = rootProject.file("secret.properties")
val secrets = Properties().apply {
    if (secretFile.exists()) secretFile.inputStream().use { load(it) }
}
fun secret(key: String): String = secrets.getProperty(key, "")

// Release signing. The keystore and its password live beside secret.properties,
// both gitignored, because a sideloaded app only upgrades over itself if the
// signature matches. Losing embr-release.jks means uninstalling before the next
// install, so it is the one file here worth backing up.
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply {
    if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) }
}

android {
    namespace = "dev.venus.embr"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.venus.embr"
        minSdk = 26
        targetSdk = 36
        versionCode = 101
        versionName = "0.35.0"

        buildConfigField("String", "TUMBLR_CONSUMER_KEY", "\"${secret("tumblr.consumerKey")}\"")
        buildConfigField("String", "TUMBLR_CONSUMER_SECRET", "\"${secret("tumblr.consumerSecret")}\"")
        buildConfigField("String", "TUMBLR_CALLBACK", "\"${secret("tumblr.callback")}\"")
        buildConfigField("String", "TUMBLR_BLOG", "\"${secret("tumblr.blog")}\"")
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // Minifying is deferred until the serialization keep-rules have been
            // proven against a release build: R8 renaming @Serializable models
            // fails at runtime, not at build time.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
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
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    // Periodic activity checks. WorkManager is the only scheduler Google allows
    // to run a job every fifteen minutes in the background without a foreground
    // service notification sitting in the shade all day.
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt:coil-compose:2.7.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
