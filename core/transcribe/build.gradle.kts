plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val osName = System.getProperty("os.name").lowercase()
val hostTestLibFile = layout.buildDirectory.file("generated/hostTestJni/libfretlogic_resampler.so")

android {
    namespace = "com.hujiayucc.fretlogic.core.transcribe"
    compileSdkVersion = "android-37.0"
    buildToolsVersion = "37.0.0"
    ndkVersion = "27.0.12077973"

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                arguments("-DANDROID_STL=c++_static")
                cFlags("-O3")
                cppFlags("-std=c++17", "-O3")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.all { test ->
            test.systemProperty("fretlogic.resampler.libPath", hostTestLibFile.get().asFile.absolutePath)
            test.systemProperty("fretlogic.transcribe.assetsDir", file("src/main/assets").absolutePath)
            System.getProperty("fretlogic.generateGoldenWavs")?.let {
                test.systemProperty("fretlogic.generateGoldenWavs", it)
            }
            System.getProperty("fretlogic.htdemucs.modelPath")?.let {
                test.systemProperty("fretlogic.htdemucs.modelPath", it)
            }
        }
    }
}

fun runCommand(cmd: List<String>) {
    val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
    val output = proc.inputStream.bufferedReader().readText()
    if (proc.waitFor() != 0) error("Command failed: ${cmd.joinToString(" ")}\n$output")
}

val buildHostTestResampler = tasks.register("buildHostTestResampler") {
    group = "verification"
    description = "Builds host shared library for testing SpeexResampler JNI in JVM unit tests."
    inputs.dir(file("src/main/cpp"))
    outputs.file(hostTestLibFile)
    onlyIf { osName.contains("linux") }
    doLast {
        val javaHome = System.getProperty("java.home")
            ?.let(::File)
            ?.let { if (it.resolve("include/jni.h").isFile) it else it.parentFile }
            ?: error("Cannot locate JDK include directory for JNI unit test build")
        val jniInclude = javaHome.resolve("include")
        val jniLinuxInclude = jniInclude.resolve("linux")
        val outFile = hostTestLibFile.get().asFile.apply { parentFile.mkdirs() }
        val cppDir = file("src/main/cpp")
        val resampleObj = layout.buildDirectory.file("intermediates/hostTestJni/resample.o").get().asFile.apply {
            parentFile.mkdirs()
        }
        val jniObj = layout.buildDirectory.file("intermediates/hostTestJni/resampler_jni.o").get().asFile

        runCommand(
            listOf(
                "clang", "-O3", "-fPIC",
                "-DOUTSIDE_SPEEX", "-DFLOATING_POINT", "-DRANDOM_PREFIX=fretlogic_speex",
                "-I${cppDir.resolve("speexdsp").absolutePath}",
                "-c", cppDir.resolve("speexdsp/resample.c").absolutePath,
                "-o", resampleObj.absolutePath
            )
        )
        runCommand(
            listOf(
                "clang++", "-std=c++17", "-O3", "-fPIC",
                "-DOUTSIDE_SPEEX", "-DFLOATING_POINT", "-DRANDOM_PREFIX=fretlogic_speex",
                "-I${cppDir.resolve("speexdsp").absolutePath}",
                "-I${jniInclude.absolutePath}",
                "-I${jniLinuxInclude.absolutePath}",
                "-c", cppDir.resolve("resampler_jni.cpp").absolutePath,
                "-o", jniObj.absolutePath
            )
        )
        runCommand(
            listOf(
                "clang++", "-shared",
                resampleObj.absolutePath, jniObj.absolutePath,
                "-lm", "-o", outFile.absolutePath
            )
        )
    }
}

tasks.withType<Test>().configureEach {
    dependsOn(buildHostTestResampler)
}

dependencies {
    implementation(project(":core:theory"))

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test:2.0.21")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.22.0")
    testImplementation(project(":core:audio"))

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
