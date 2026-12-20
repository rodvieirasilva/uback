import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    jacoco
}

// Keep artifact names stable (app-debug.apk, app-release.apk) even though the
// project directory is `android/` and the root project is the app module.
base {
    archivesName.set("app")
}

repositories {
    google()
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
}

// Modular application ID: override with -Puback.appId=com.example.uback if needed later.
val appPackageId: String =
    (project.findProperty("uback.appId") as String?) ?: "uback.rodvieirasilva.github.io"

val appVersionName: String = (project.findProperty("UBACK_VERSION") as String?) ?: "1.0.0"
// Escape hatch when an installed build carries a higher code (e.g. a legacy
// profile): -PUBACK_VERSION_CODE=12500. Never changes the version name.
val appVersionCode: Int = (project.findProperty("UBACK_VERSION_CODE") as String?)?.toIntOrNull()
    ?: computeVersionCode(appVersionName)

fun computeVersionCode(versionName: String): Int {
    val parts = versionName.substringBefore('+').substringBefore('-').split('.')
    val major = parts.getOrNull(0)?.toIntOrNull() ?: 1
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
    return (major * 10000) + (minor * 100) + patch
}

android {
    namespace = "uback.rodvieirasilva.github.io"
    compileSdk = 36

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    defaultConfig {
        applicationId = appPackageId
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        aidl = true
        buildConfig = true
        compose = true
    }

    lint {
        // Third-party dependencies are audited separately (scripts/audit_dependencies.py).
        checkDependencies = false
        abortOnError = true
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
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

jacoco {
    toolVersion = "0.8.13"
}

tasks.withType<Test>().configureEach {
    extensions.configure<org.gradle.testing.jacoco.plugins.JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
}

tasks.register<org.gradle.testing.jacoco.tasks.JacocoReport>("jacocoTestReport") {
    dependsOn("testDebugUnitTest")
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
    val buildDir = layout.buildDirectory.get().asFile
    classDirectories.setFrom(fileTree("$buildDir/tmp/kotlin-classes/debug"))
    sourceDirectories.setFrom(files("src/main/kotlin"))
    executionData.setFrom(fileTree(buildDir) { include("jacoco/testDebugUnitTest.exec") })
}
