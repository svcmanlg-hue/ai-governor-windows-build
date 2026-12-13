import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/**
 * v0.7.0-voiceos: the Korean Vosk model ships as one zip in the repo
 * (model/vosk-model-small-ko-0.22.zip, 86,914,329 bytes) and is unpacked into
 * build/generated/voskAssets/vosk-ko at build time. The repo stays pushable
 * (the unpacked HCLr.fst is 181 MB, over GitHub's 100 MB file limit), and the
 * APK still carries the model inside assets/vosk-ko so nothing is downloaded
 * on the phone and no INTERNET permission is needed.
 */
val voskModelZip: File = rootProject.file("model/vosk-model-small-ko-0.22.zip")
val voskAssetRoot = layout.buildDirectory.dir("generated/voskAssets")
val voskAssetDir = layout.buildDirectory.dir("generated/voskAssets/vosk-ko")

/** Fixed model identity written next to the assets; also the on-device marker. */
val voskModelUuid = "vosk-ko-0.22-small-v070"

val unpackVoskModel = tasks.register("unpackVoskModel") {
    group = "build"
    description = "Unpack model/vosk-model-small-ko-0.22.zip into APK assets/vosk-ko"
    inputs.file(voskModelZip)
    outputs.dir(voskAssetDir)
    doLast {
        if (!voskModelZip.exists()) {
            throw GradleException(
                "missing ${voskModelZip.path} — run tools/fetch-vosk-model.sh first\n" +
                    "  (curl -L -o model/vosk-model-small-ko-0.22.zip " +
                    "https://alphacephei.com/vosk/models/vosk-model-small-ko-0.22.zip)" +
                    "\nsee model/README.md"
            )
        }
        val target = voskAssetDir.get().asFile
        val rootPrefix = "vosk-model-small-ko-0.22/"
        target.deleteRecursively()
        target.mkdirs()
        ZipFile(voskModelZip).use { zip ->
            for (entry in zip.entries()) {
                if (entry.isDirectory) continue
                val name = entry.name
                if (!name.startsWith(rootPrefix)) continue
                val relative = name.removePrefix(rootPrefix)
                if (relative.isEmpty()) continue
                val out = File(target, relative)
                out.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    out.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                }
            }
        }
        File(target, "uuid").writeText(voskModelUuid)
        val files = target.walkTopDown().filter { it.isFile }.count()
        val bytes = target.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        logger.lifecycle("vosk-ko assets: $files files, $bytes bytes -> ${target.absolutePath}")
    }
}

tasks.named("preBuild") { dependsOn(unpackVoskModel) }

/**
 * v0.8.0-localai: the on-device Korean LLM (HyperCLOVA X SEED Text Instruct
 * 0.5B, Q4_K_M, GGUF — NAVER's Korean-first small model).
 *
 * Same rule as the Vosk model: the 368 MB .gguf is NOT in the repository
 * (GitHub rejects >100 MB files and this environment's push is capped at
 * 50 MB); tools/fetch-llm-model.sh downloads it with a fixed SHA-256. The APK
 * carries assets/llm/model.gguf, so the phone downloads nothing and the app
 * still needs no INTERNET permission.
 *
 * The model license requires its text and attribution to travel with the
 * model, so the license is staged into assets/llm next to the weights.
 */
val llmModelFile: File = rootProject.file("model/hyperclovax-seed-0.5b-instruct-q4_k_m.gguf")
val llmLicenseFile: File = rootProject.file("model/HYPERCLOVAX-LICENSE.txt")
val llmAssetRoot = layout.buildDirectory.dir("generated/llmAssets")
val llmAssetDir = layout.buildDirectory.dir("generated/llmAssets/llm")
val llmModelUuid = "hyperclovax-seed-0.5b-instruct-q4km-v080"

fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 20)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

val stageLlmModel = tasks.register("stageLlmModel") {
    group = "build"
    description = "Stage model/hyperclovax-seed-0.5b-instruct-q4_k_m.gguf into APK assets/llm (stored, not deflated)"
    inputs.file(llmModelFile)
    inputs.file(llmLicenseFile)
    outputs.dir(llmAssetDir)
    doLast {
        if (!llmModelFile.exists()) {
            throw GradleException(
                "missing ${llmModelFile.path} — run tools/fetch-llm-model.sh first\n" +
                    "  (curl -L -o model/hyperclovax-seed-0.5b-instruct-q4_k_m.gguf " +
                    "https://huggingface.co/mradermacher/HyperCLOVAX-SEED-Text-Instruct-0.5B-GGUF/resolve/main/" +
                    "HyperCLOVAX-SEED-Text-Instruct-0.5B.Q4_K_M.gguf)"
            )
        }
        val target = llmAssetDir.get().asFile
        target.deleteRecursively()
        target.mkdirs()
        llmModelFile.copyTo(File(target, "model.gguf"), overwrite = true)
        File(target, "uuid").writeText(llmModelUuid)
        val sha = sha256Of(File(target, "model.gguf"))
        File(target, "model.sha256").writeText("$sha  model.gguf\n")
        if (llmLicenseFile.exists()) {
            llmLicenseFile.copyTo(File(target, "LICENSE-hyperclovax.txt"), overwrite = true)
        }
        File(target, "NOTICE.txt").writeText(
            "HyperCLOVA X SEED Model is licensed under the HyperCLOVA X SEED Model License Agreement, " +
                "Copyright (c) NAVER Corp. All Rights Reserved.\n" +
                "Model: HyperCLOVA X SEED Text Instruct 0.5B (Q4_K_M GGUF), quantized by mradermacher.\n" +
                "Powered by HyperCLOVA X.\n" +
                "Runtime: llama.cpp v1.1.1 (MIT). Speech: Vosk + vosk-model-small-ko-0.22 (Apache-2.0).\n"
        )
        logger.lifecycle("llm assets: model.gguf ${llmModelFile.length()} bytes, sha256=$sha")
    }
}

tasks.named("preBuild") { dependsOn(stageLlmModel) }

android {
    namespace = "com.technote.governor.step01"
    compileSdk = 34

    /**
     * Debug signing must stay the v0.2~v0.6 debug key so an overwrite install
     * keeps assistant.db / evidence.db / lifeos.db. AGP normally finds
     * ~/.android/debug.keystore itself; some sandboxed build daemons resolve
     * user.home to a path that does not exist, so the same file is pointed at
     * explicitly when HOME has one.
     */
    val debugKeystore: File? = (System.getenv("HOME") ?: System.getProperty("user.home"))
        ?.let { File(it, ".android/debug.keystore") }
        ?.takeIf { it.exists() }
    if (debugKeystore != null) {
        signingConfigs {
            getByName("debug") {
                storeFile = debugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    defaultConfig {
        applicationId = "com.technote.governor.step01"
        minSdk = 26
        targetSdk = 34
        versionCode = 10
        versionName = "1.0.0-integrated"

        // v0.8 ships llama.cpp v1.1.1 built for arm64-v8a only (S26, S25,
        // LG VELVET are all 64-bit). Building 32-bit copies of ggml for a
        // 0.6B model would add ~7 MB and no device in use needs it.
        ndkVersion = "27.1.12297006"
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static")
                cppFlags += listOf("-O3", "-fno-exceptions", "-fno-rtti")
            }
        }

        // The bundled OCR pipeline and the Vosk libs ship a native library per
        // ABI. Real phones (LG VELVET, Galaxy S25/S26) are arm64; 32-bit arm is
        // kept for older devices. x86/x86_64 copies would add ~19 MB for nothing.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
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
        // Reproducible APK: Kotlin's default SAM conversion emits invokedynamic,
        // which D8 then desugars into synthetic lambda classes whose bytes vary
        // between builds (D8 global-synthetics checksum map). Class-based SAM
        // conversion keeps the dex byte-identical across clean builds.
        freeCompilerArgs = freeCompilerArgs + "-Xsam-conversions=class"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.30.5"
        }
    }

    androidResources {
        // The GGUF is already dense: deflating it would only slow the build.
        noCompress += listOf("gguf")
    }

    sourceSets {
        getByName("main") {
            // v0.7: assets/vosk-ko comes from model/vosk-model-small-ko-0.22.zip
            assets.srcDir(voskAssetRoot)
            // v0.8: assets/llm/model.gguf comes from model/qwen3-0.6b-q4_k_m.gguf
            assets.srcDir(llmAssetRoot)
        }
    }

    /**
     * The model assets stay deflated inside the APK (~87 MB instead of 264 MB);
     * VoskModelInstaller streams them into the app's private files dir on the
     * first launch, so the 264 MB never has to be stored twice on the phone.
     */
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // v0.3 offline Korean OCR. The *bundled* artifact carries the recognition
    // models as APK assets (verified inside text-recognition-korean-16.0.1.aar),
    // so it works with no network and needs no INTERNET permission.
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    // v1.0 offline Latin/English OCR. Also a bundled artifact: its assets carry
    // Latn_ctc (verified inside text-recognition-16.0.1.aar), so an English or
    // European document is read on the phone with no model download. The Korean
    // model already reads Latin letters; running both and merging (OcrMerge)
    // is what makes a foreign document readable.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // v0.7 fully on-device Korean speech recognition. vosk-android carries
    // libvosk.so per ABI and needs JNA for the native bridge; the Korean model
    // itself is bundled as APK assets (see unpackVoskModel above).
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("net.java.dev.jna:jna:5.13.0@aar")

    // v0.4 JVM unit tests for the control parser / matcher / financial policy.
    testImplementation("junit:junit:4.13.2")
}
