plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
}

val armAbiCodes = mapOf("armeabi-v7a" to 1, "arm64-v8a" to 2)
val splitRelease = providers.gradleProperty("APP_ABI_SPLITS").orNull == "true"

android {
    namespace = "com.gamecaption.phone"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.gamecaption.phone"
        minSdk = 24
        targetSdk = 35
        versionCode = providers.gradleProperty("APP_VERSION_CODE").get().toInt()
        versionName = providers.gradleProperty("APP_VERSION_NAME").get()
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"${providers.gradleProperty("UPDATE_MANIFEST_URL").get()}\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets["main"].java.srcDir("../shared/src/android/kotlin")
    buildTypes["release"].apply {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
    }
    if (splitRelease) {
        splits.abi {
            isEnable = true
            reset()
            include(*armAbiCodes.keys.toTypedArray())
            isUniversalApk = false
        }
        packaging.jniLibs.useLegacyPackaging = true
    }
    val releaseStore = System.getenv("GAME_CAPTION_KEYSTORE")
    if (releaseStore != null) {
        signingConfigs.create("stableRelease") {
            storeFile = file(releaseStore)
            storePassword = System.getenv("GAME_CAPTION_KEY_PASSWORD")
            keyAlias = "game-caption"
            keyPassword = storePassword
        }
        buildTypes["release"].signingConfig = signingConfigs.getByName("stableRelease")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    variant.outputs.forEach { output ->
        val abi = output.filters.singleOrNull()?.identifier
        if (abi != null) {
            output.versionCode.set(providers.gradleProperty("APP_VERSION_CODE")
                .map { it.toInt() * 10 + armAbiCodes.getValue(abi) })
        }
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":shared"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
