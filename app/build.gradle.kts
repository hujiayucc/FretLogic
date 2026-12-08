import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val configuredReleaseKeystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
    ?.takeIf(String::isNotBlank)
val releaseKeystoreBase64 = providers.environmentVariable("KEYSTORE_BASE64").orNull
    ?.takeIf(String::isNotBlank)
val localReleaseKeystoreFile = releaseKeystoreBase64.takeIf { configuredReleaseKeystorePath == null }?.let { encoded ->
    val decoded = Base64.getDecoder().decode(encoded.filterNot(Char::isWhitespace))
    File.createTempFile("fretlogic-release-", ".jks").apply {
        writeBytes(decoded)
        setReadable(false, false)
        setWritable(false, false)
        check(setReadable(true, true) && setWritable(true, true)) {
            "Could not restrict access to the temporary release keystore."
        }
    }
}
@Suppress("DEPRECATION")
gradle.buildFinished {
    localReleaseKeystoreFile?.delete()
}

val releaseKeystorePath = configuredReleaseKeystorePath ?: localReleaseKeystoreFile?.absolutePath
val releaseKeystorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
    ?.takeIf(String::isNotBlank) ?: providers.environmentVariable("KEYSTORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
    ?.takeIf(String::isNotBlank) ?: providers.environmentVariable("KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
    ?.takeIf(String::isNotBlank) ?: providers.environmentVariable("KEY_PASSWORD").orNull
val releaseSigningValues = listOf(
    releaseKeystorePath,
    releaseKeystorePassword,
    releaseKeyAlias,
    releaseKeyPassword
)
val hasReleaseSigning = releaseSigningValues.all { !it.isNullOrBlank() }
require(releaseSigningValues.all { it.isNullOrBlank() } || hasReleaseSigning) {
    "Set either KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, and KEY_PASSWORD, or the corresponding ANDROID_KEYSTORE_PATH and ANDROID_* variables."
}
val releaseVersionCode = providers.gradleProperty("releaseVersionCode").orNull?.toIntOrNull() ?: 1
val releaseVersionName = providers.gradleProperty("releaseVersionName").orNull ?: "1.0.0"

android {
    namespace = "com.hujiayucc.fretlogic"
    compileSdkVersion = "android-37.0"
    buildToolsVersion = "37.0.0"

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    defaultConfig {
        applicationId = "com.hujiayucc.fretlogic"
        minSdk = 26
        targetSdk = 37
        versionCode = releaseVersionCode
        versionName = releaseVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(requireNotNull(releaseKeystorePath))
                storePassword = requireNotNull(releaseKeystorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
}

val copyReleaseAbiApks = tasks.register("copyReleaseAbiApks") {
    group = "build"
    description = "Copies Release ABI splits to stable, architecture-specific APK names."
    doLast {
        val outputDirectory = layout.buildDirectory.dir("outputs/apk/release").get().asFile
        val suffix = if (hasReleaseSigning) "release.apk" else "release-unsigned.apk"
        val architectures = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        val splits = architectures.associateWith { architecture ->
            outputDirectory.resolve("app-$architecture-$suffix").takeIf(File::isFile)
                ?: error("Missing Release APK split for $architecture in $outputDirectory")
        }
        val universal = outputDirectory.resolve("app-universal-$suffix").takeIf(File::isFile)
            ?: error("Missing universal Release APK in $outputDirectory")

        splits.forEach { (architecture, source) ->
            source.copyTo(File(outputDirectory, "app-release-$architecture.apk"), overwrite = true)
        }
        universal.copyTo(File(outputDirectory, "app-release-universal.apk"), overwrite = true)
        outputDirectory.resolve("app-release-All.apk").delete()
    }
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
    finalizedBy(copyReleaseAbiApks)
}

dependencies {
    // Project modules
    implementation(project(":core:theory"))
    implementation(project(":core:audio"))
    implementation(project(":core:score"))
    implementation(project(":core:transcribe"))

    // Background worker & dual-track playback
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")

    // Compose BOM
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")

    // AndroidX core
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")

    // DataStore + Serialization
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Debug
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test:2.0.21")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
