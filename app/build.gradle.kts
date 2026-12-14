import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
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
abstract class TempKeystoreCleanupService :
    org.gradle.api.services.BuildService<TempKeystoreCleanupService.Params>, AutoCloseable {
    interface Params : org.gradle.api.services.BuildServiceParameters {
        val keystorePath: org.gradle.api.provider.Property<String>
    }

    override fun close() {
        parameters.keystorePath.orNull?.let(::File)?.delete()
    }
}

localReleaseKeystoreFile?.let { tempKeystore ->
    tempKeystore.deleteOnExit()
    gradle.sharedServices.registerIfAbsent(
        "cleanupReleaseKeystore",
        TempKeystoreCleanupService::class.java
    ) {
        parameters.keystorePath.set(tempKeystore.absolutePath)
    }.get()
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
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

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
        buildConfigField("String", "ONNXRUNTIME_VERSION", "\"${libs.versions.onnxruntime.get()}\"")
        buildConfigField("String", "JUMP3R_VERSION", "\"${libs.versions.jump3r.get()}\"")
        buildConfigField("String", "LIBUSB_VERSION", "\"${libs.versions.libusb.get()}\"")
        buildConfigField("String", "LIBFLAC_VERSION", "\"${libs.versions.libflac.get()}\"")
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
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
        create("profile") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".profile"
            signingConfig = signingConfigs.getByName("debug")
            isProfileable = true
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
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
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
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)

    // Compose BOM
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)

    // AndroidX core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)

    // DataStore + Serialization
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.google.mlkit.text.recognition)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Debug
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(composeBom)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
