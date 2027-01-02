import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Firebase configuration is supplied locally after project registration.
// Keep CI and contributors' builds working until app/google-services.json exists.
if (file("google-services.json").isFile) {
    apply(plugin = "com.google.gms.google-services")
}


val onnxRuntimeArchive = layout.buildDirectory.file("onnxruntime/onnxruntime-android-1.28.2.zip")
val onnxRuntimeOutput = layout.buildDirectory.dir("generated/onnxruntime-android")
val prepareOnnxRuntimeAndroid = tasks.register("prepareOnnxRuntimeAndroid") {
    outputs.file(onnxRuntimeArchive)
    outputs.dir(onnxRuntimeOutput)
    doLast {
        val archive = onnxRuntimeArchive.get().asFile
        val output = onnxRuntimeOutput.get().asFile
        val expectedSha256 = "01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d"
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        archive.parentFile.mkdirs()
        if (!archive.isFile || sha256(archive) != expectedSha256) {
            val temporary = File(archive.parentFile, archive.name + ".download")
            temporary.delete()
            URL("https://github.com/csukuangfj/onnxruntime-libs/releases/download/v1.28.2/onnxruntime-android-1.28.2.zip")
                .openConnection().apply {
                    connectTimeout = 20_000
                    readTimeout = 180_000
                }.getInputStream().buffered().use { input ->
                    temporary.outputStream().buffered().use { outputStream -> input.copyTo(outputStream) }
                }
            check(sha256(temporary) == expectedSha256) {
                "Downloaded ONNX Runtime 1.28.2 archive failed SHA-256 verification."
            }
            archive.delete()
            check(temporary.renameTo(archive)) { "Could not finalize ONNX Runtime archive." }
        }
        output.deleteRecursively()
        val classesDirectory = File(output, "libs")
        val jniDirectory = File(output, "jniLibs")
        check(classesDirectory.mkdirs() && jniDirectory.mkdirs()) {
            "Could not prepare ONNX Runtime Android Java API directories."
        }
        ZipFile(archive).use { zip ->
            val classes = zip.getEntry("classes.jar") ?: error("ONNX Runtime archive is missing classes.jar.")
            zip.getInputStream(classes).use { input ->
                File(classesDirectory, "onnxruntime-android.jar").outputStream().use { outputStream ->
                    input.copyTo(outputStream)
                }
            }
            listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64").forEach { abi ->
                val entry = zip.getEntry("jni/$abi/libonnxruntime4j_jni.so")
                    ?: error("ONNX Runtime archive is missing the JNI bridge for $abi.")
                val destination = File(jniDirectory, abi)
                check(destination.mkdirs() || destination.isDirectory)
                zip.getInputStream(entry).use { input ->
                    File(destination, "libonnxruntime4j_jni.so").outputStream().use { outputStream ->
                        input.copyTo(outputStream)
                    }
                }
            }
        }
    }
}

android {
    namespace = "com.akki.dubplayer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.akki.dubplayer"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        val translationEndpoint = providers.gradleProperty("AKKI_TRANSLATION_ENDPOINT").orElse("").get()
        buildConfigField("String", "TRANSLATION_ENDPOINT", "\"${translationEndpoint}\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets.getByName("main").jniLibs.srcDir(onnxRuntimeOutput.get().dir("jniLibs").asFile)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("com.google.code.gson:gson:2.11.0")

    // Offline speech recognition; model files are downloaded separately at runtime.
    implementation("com.github.k2-fsa:sherpa-onnx:v2.0.4")

    // Matching ONNX Runtime 1.28.2 Java API/JNI bridge; native libonnxruntime.so comes from Sherpa.
    implementation(files(layout.buildDirectory.file("generated/onnxruntime-android/libs/onnxruntime-android.jar")))


    val firebaseBom = platform("com.google.firebase:firebase-bom:35.3.0")
    implementation(firebaseBom)
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-appcheck")
    debugImplementation("com.google.firebase:firebase-appcheck-debug")
    releaseImplementation("com.google.firebase:firebase-appcheck-playintegrity")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.15.2")
}


tasks.named("preBuild") { dependsOn(prepareOnnxRuntimeAndroid) }
tasks.configureEach {
    if (name.startsWith("compile") || name.startsWith("merge") || name.startsWith("package")) {
        dependsOn(prepareOnnxRuntimeAndroid)
    }
}
