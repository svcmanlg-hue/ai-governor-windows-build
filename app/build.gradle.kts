import java.io.File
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
        versionCode = 7
        versionName = "0.7.0-voiceos"

        // The bundled OCR pipeline and the Vosk libs ship a native library per
        // ABI. Real phones (LG VELVET, Galaxy S25/S26) are arm64; 32-bit arm is
        // kept for older devices. x86/x86_64 copies would add ~19 MB for nothing.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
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

    sourceSets {
        getByName("main") {
            // v0.7: assets/vosk-ko comes from model/vosk-model-small-ko-0.22.zip
            assets.srcDir(voskAssetRoot)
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
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // v0.7 fully on-device Korean speech recognition. vosk-android carries
    // libvosk.so per ABI and needs JNA for the native bridge; the Korean model
    // itself is bundled as APK assets (see unpackVoskModel above).
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("net.java.dev.jna:jna:5.13.0@aar")

    // v0.4 JVM unit tests for the control parser / matcher / financial policy.
    testImplementation("junit:junit:4.13.2")
}
