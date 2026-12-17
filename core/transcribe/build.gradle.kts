import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

val osName = System.getProperty("os.name").lowercase()
val hostTestLibFile = layout.buildDirectory.file("generated/hostTestJni/libfretlogic_resampler.so")

android {
    namespace = "com.hujiayucc.fretlogic.core.transcribe"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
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
            version = libs.versions.cmake.get()
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.all { test ->
            test.systemProperty("java.library.path", hostTestLibFile.get().asFile.parentFile.absolutePath)
            System.getProperty("fretlogic.guitarset.dir")?.let {
                test.systemProperty("fretlogic.guitarset.dir", it)
            }
            test.inputs.dir(file(System.getProperty("fretlogic.guitarset.dir", "src/test/resources/guitarset")))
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

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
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

// Run separately from unit tests so JVM warmup and timing never affect CI assertions.
tasks.register<JavaExec>("benchmarkNoteCleaner") {
    group = "verification"
    description = "Compare the reference and current note cleaners on synthetic note streams."
    classpath = tasks.named<Test>("testDebugUnitTest").get().classpath
    mainClass.set("com.hujiayucc.fretlogic.core.transcribe.NoteCleanerBenchmark")
    minHeapSize = "256m"
    maxHeapSize = "1536m"
}

dependencies {
    implementation(project(":core:theory"))

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.onnxruntime.jvm)
    testImplementation(project(":core:audio"))

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
