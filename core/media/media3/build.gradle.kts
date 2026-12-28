import java.net.URI
import java.security.MessageDigest

val isFullBuild: Boolean =
    try {
        extra["isFullBuild"] == "true"
    } catch (e: Exception) {
        false
    }

plugins {
    alias(libs.plugins.android.library)
}

// The sound classifier that tells where a guitar plays. Fetched at build time and checked, not committed.
val guitarModel = layout.projectDirectory.file("src/main/assets/yamnet.tflite").asFile
val fetchGuitarModel =
    tasks.register("fetchGuitarModel") {
        val target = guitarModel
        outputs.file(target)
        doLast {
            val expected = "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf"

            fun good() =
                target.isFile &&
                    MessageDigest
                        .getInstance("SHA-256")
                        .digest(target.readBytes())
                        .joinToString("") { "%02x".format(it) } == expected
            if (good()) return@doLast
            target.parentFile.mkdirs()
            val sources =
                listOf(
                    "https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/latest/yamnet.tflite",
                    "https://huggingface.co/litert-community/MediaPipe-AudioClassifier-YAMNet/resolve/main/yamnet.tflite",
                )
            for (source in sources) {
                runCatching {
                    URI(source).toURL().openStream().use { input -> target.outputStream().use { input.copyTo(it) } }
                }
                if (good()) return@doLast
            }
            target.delete()
            error("Model pendeteksi gitar (yamnet.tflite) gagal diunduh atau tidak cocok")
        }
    }

tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(fetchGuitarModel) }

kotlin {
    jvmToolchain(21)
    compilerOptions {
        freeCompilerArgs.add("-Xmulti-dollar-interpolation")
        freeCompilerArgs.add("-Xwhen-guards")
    }
}

android {
    namespace = "com.maxrave.media3"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 26

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {

    implementation(libs.core.ktx)
    implementation(libs.appcompat)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.espresso.core)

    implementation(projects.common)
    implementation(projects.domain)

    // Koin
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(libs.koin.android)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Media3
    implementation(libs.media3.exoplayer)
    api(libs.media3.session)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.rtsp)
    implementation(libs.media3.exoplayer.smoothstreaming)
    implementation(libs.media3.exoplayer.workmanager)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.okhttp3.logging.interceptor)
    implementation(libs.coroutines.guava)

    // Runs the guitar detector (YAMNet) on the phone
    implementation("org.tensorflow:tensorflow-lite:2.16.1")

    // Android Auto (Car App Library media templates)
    implementation(libs.car.app.core)
    implementation(libs.car.app.projected)
    // registerMediaPlaybackToken only accepts MediaSessionCompat.Token; both car-app
    // and media3-session ship androidx.media at runtime scope only
    implementation(libs.androidx.media)

    // Google Cast (gated: real SDK for full builds, no-op stub for FOSS builds)
    if (isFullBuild) {
        implementation(projects.cast)
    } else {
        implementation(projects.castEmpty)
    }
}