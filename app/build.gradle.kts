import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "io.github.blindguesssenior.tasas"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "io.github.blindguesssenior.tasas"
        minSdk = 30
        targetSdk = 35
        versionCode = System.getenv("TASAS_VERSION_CODE")?.toIntOrNull() ?: 7
        versionName = System.getenv("TASAS_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.5.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        val signingProps = Properties().apply {
            val signingFile = rootProject.file("signing.properties")
            val localFile = rootProject.file("local.properties")
            when {
                signingFile.exists() -> signingFile.inputStream().use { load(it) }
                localFile.exists() -> localFile.inputStream().use { load(it) }
            }
        }
        fun signingValue(envKey: String, propKey: String): String? =
            System.getenv(envKey)?.takeIf { it.isNotBlank() }
                ?: signingProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

        val keystorePath = signingValue("TASAS_KEYSTORE_PATH", "keystore.path")
        if (!keystorePath.isNullOrBlank()) {
            create("release") {
                storeFile = file(keystorePath.replaceFirst("~", System.getProperty("user.home")))
                storePassword = signingValue("TASAS_KEYSTORE_PASSWORD", "keystore.password")
                keyAlias = signingValue("TASAS_KEY_ALIAS", "key.alias")
                keyPassword = signingValue("TASAS_KEY_PASSWORD", "key.password")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("beta") {
            initWith(getByName("release"))
            applicationIdSuffix = ".beta"
            matchingFallbacks += listOf("release")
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

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "1536m"
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.coil.compose)
    implementation(libs.androidx.media3.exoplayer)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
}
