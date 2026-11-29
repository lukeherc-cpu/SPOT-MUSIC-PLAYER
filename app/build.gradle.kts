plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.gamut"
    compileSdk = 35
    ndkVersion = "28.2.13676358"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }

    defaultConfig {
        applicationId = "com.lukeherc.spotmusic"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } }
        minSdk = 26
        targetSdk = 35
        versionCode = (project.findProperty("gamut.versionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("gamut.versionName") as String?) ?: "1.0"

        val updateRepo = (project.findProperty("gamut.repo") as String?) ?: "lukeherc-cpu/SPOT-MUSIC-PLAYER"
        val updateUrl = if (updateRepo.isBlank()) "" else "https://github.com/$updateRepo/releases/latest/download/latest.json"
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateUrl\"")

        multiDexEnabled = true

        ndk {
            val abis = ((project.findProperty("gamut.abis") as String?) ?: "x86,x86_64,armeabi-v7a,arm64-v8a").split(",")
            abiFilters += abis.map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        getByName("main") {
            res.srcDir("${rootDir}/gamut-brandkit/res")
            assets.srcDir("${rootDir}/docs/licenses")
            assets.srcDir(layout.buildDirectory.dir("generated/speechAssets"))
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    val ciKeystore = System.getenv("GAMUT_KEYSTORE_FILE").orEmpty()
    signingConfigs {
        create("release") {
            if (ciKeystore.isNotBlank()) {
                storeFile = file(ciKeystore)
                storePassword = System.getenv("GAMUT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("GAMUT_KEY_ALIAS")
                keyPassword = System.getenv("GAMUT_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = if (ciKeystore.isNotBlank()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
}

val prepareSpeech by tasks.registering(Exec::class) {
    workingDir(rootDir)
    commandLine("python3", "scripts/prepare_speech.py", "--android")
    inputs.file(rootProject.file("scripts/prepare_speech.py"))
    outputs.file(layout.buildDirectory.file("generated/speechAssets/models/ggml-tiny-q5_1.bin"))
    outputs.file(rootProject.layout.buildDirectory.file("speech-bootstrap/whisper.cpp-1.9.5/include/whisper.h"))
}
tasks.configureEach { if (name == "preBuild" || name.startsWith("configureCMake")) dependsOn(prepareSpeech) }

dependencies {
    implementation(project(":core:core-model"))
    implementation(project(":core:core-common"))
    implementation(project(":core:core-database"))
    implementation(project(":core:core-network"))
    implementation(project(":core:core-player"))
    implementation(project(":core:core-designsystem"))
    implementation(project(":core:core-sync"))
    implementation(libs.androidx.security.crypto)

    implementation(project(":feature:feature-search"))
    implementation(project(":feature:feature-library"))
    implementation(project(":feature:feature-player-ui"))
    implementation(project(":feature:feature-resolver"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.multidex)
    implementation(libs.androidx.lifecycle.runtime)
    implementation("androidx.lifecycle:lifecycle-runtime-compose:${libs.versions.lifecycle.get()}")
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.icons)
    implementation(libs.androidx.palette.ktx)

    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    implementation(libs.coil.compose)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.credentials)

    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.storage)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.profileinstaller)

    implementation("com.github.hcaptcha:hcaptcha-android-sdk:5.0.1")

    implementation("androidx.browser:browser:1.8.0")

    baselineProfile(project(":baselineprofile"))
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    inputs.property("spotLiveSmoke", System.getenv("SPOT_LIVE_SMOKE").orEmpty())
}

dependencies {
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:${libs.versions.okhttp.get()}")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation(libs.androidx.room.runtime)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.uiautomator)
}
