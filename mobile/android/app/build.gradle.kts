import java.util.Properties

plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

// Modular application ID: override with -Puback.appId=com.example.uback if needed later.
val appPackageId: String =
    (project.findProperty("uback.appId") as String?) ?: "uback.rodvieirasilva.github.io"

fun computeVersionCode(versionName: String): Int {
    val parts = versionName.substringBefore('+').substringBefore('-').split('.')
    val major = parts.getOrNull(0)?.toIntOrNull() ?: 1
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
    return (major * 10000) + (minor * 100) + patch
}

android {
    namespace = "uback.rodvieirasilva.github.io"
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    defaultConfig {
        applicationId = appPackageId
        minSdk = 26
        targetSdk = flutter.targetSdkVersion
        versionCode = computeVersionCode(flutter.versionName)
        versionName = flutter.versionName.substringBefore('+')
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Optional rclone engine: -PubackEnableRclone=true packages the binary and
        // enables the code path; off by default, like the Telegram build gate.
        buildConfigField(
            "boolean",
            "ENABLE_RCLONE",
            "${project.findProperty("ubackEnableRclone") ?: false}",
        )
        // Optional root-service engine: needs a rooted device at runtime.
        buildConfigField(
            "boolean",
            "ENABLE_ROOT_SERVICE",
            "${project.findProperty("ubackEnableRootService") ?: false}",
        )
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    signingConfigs {
        val ksPropsPath = System.getenv("UBACK_KEYSTORE_PROPERTIES")
            ?: "${System.getProperty("user.home")}/.uback-signing/keystore.properties"
        val ksPropsFile = file(ksPropsPath)
        if (ksPropsFile.exists()) {
            val props = Properties().apply {
                ksPropsFile.inputStream().use { load(it) }
            }
            create("release") {
                storeFile = file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            // The rclone binary only ships when -PubackEnableRclone=true.
            if (project.findProperty("ubackEnableRclone") != "true") {
                excludes += "**/librclone.so"
            }
        }
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/LICENSE.md",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/NOTICE.md",
                "META-INF/INDEX.LIST",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
    }
}

dependencies {
    implementation(libs.smbj)
    implementation(libs.libsu.core)
    implementation(libs.libsu.service)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.slf4j.nop)
    implementation(libs.tdlib)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

flutter {
    source = "../.."
}
