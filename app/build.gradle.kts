import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localPropsFile = rootProject.file("local.properties")
val sdkDirPath: String = run {
    val props = Properties()
    if (localPropsFile.isFile) {
        localPropsFile.inputStream().use { props.load(it) }
    }
    props.getProperty("sdk.dir")
        ?: System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: ""
}
val cmakeListsFile = file("src/main/cpp/CMakeLists.txt")
val installedCmakeVersion: String? = if (sdkDirPath.isNotBlank()) {
    val cmakeRoot = file("$sdkDirPath/cmake")
    if (cmakeRoot.isDirectory) {
        cmakeRoot.listFiles()
            ?.filter { it.isDirectory && file("${it.absolutePath}/bin/cmake").isFile }
            ?.map { it.name }
            ?.maxOrNull()
    } else {
        null
    }
} else {
    null
}
val enableNativeBuild = cmakeListsFile.isFile && installedCmakeVersion != null

val keystoreProps = Properties().apply {
    val keystorePropsFile = rootProject.file("keystore.properties")
    if (keystorePropsFile.isFile) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
val releaseStorePath = System.getenv("FOLIO_KEYSTORE_PATH")
    ?.takeIf { it.isNotBlank() }
    ?: keystoreProps.getProperty("FOLIO_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val releaseStorePassword = System.getenv("FOLIO_KEYSTORE_PASSWORD")
    ?.takeIf { it.isNotBlank() }
    ?: keystoreProps.getProperty("FOLIO_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val releaseKeyAlias = System.getenv("FOLIO_KEY_ALIAS")
    ?.takeIf { it.isNotBlank() }
    ?: keystoreProps.getProperty("FOLIO_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val releaseKeyPassword = System.getenv("FOLIO_KEY_PASSWORD")
    ?.takeIf { it.isNotBlank() }
    ?: keystoreProps.getProperty("FOLIO_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
val hasReleaseSigning = !releaseStorePath.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() &&
    file(releaseStorePath).isFile

val appVersionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 20000
val appVersionName = (project.findProperty("versionName") as String?)?.takeIf { it.isNotBlank() } ?: "2.0.0"

android {
    namespace = "com.folioscan"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.folioscan"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        if (enableNativeBuild) {
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
            externalNativeBuild {
                cmake {
                    cppFlags += "-std=c++17"
                    arguments += "-DANDROID_STL=c++_shared"
                }
            }
        }
    }

    if (enableNativeBuild) {
        ndkVersion = "27.2.12479018"
        externalNativeBuild {
            cmake {
                path = cmakeListsFile
                version = installedCmakeVersion
            }
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
}
