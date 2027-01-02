plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.aitris"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // The old name of the project, kept for good: to Android another id is another app, which would
        // not get the scores, settings and saved game. CI checks it in tools/check_phone_apk.sh.
        applicationId = "dev.stackfall"
        minSdk = 26
        targetSdk = 36
        // Stays 1, so that an older release can be installed over a newer one (ADR 0014).
        versionCode = 1
        // In CI the number of the release, build-<run number>. The menu shows it.
        versionName = providers.environmentVariable("GITHUB_RUN_NUMBER").map { "0.1.$it" }.getOrElse("0.1.0-local")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Tests that play in the real app would otherwise leave a saved game to the tests after them.
        testInstrumentationRunnerArguments["listener"] = "dev.aitris.ClearSavedGameListener"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        // Committed debug key so every APK (CI and local, both build types) carries the same certificate.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        // The APK for the phone (ADR 0021): not debuggable, not minified, and signed like the debug
        // build, so that it installs over it and keeps the saved data.
        release {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":engine"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

// Device tasks act on every attached device unless ANDROID_SERIAL is set, and a connected run
// uninstalls the app afterwards. Refuse to run them unless the target is an emulator.
// `./gradlew :app:guardedDeviceTasks` lists what this covers; tools/device_guard_test.gradle tests it.
fun isDeviceTask(name: String): Boolean =
    listOf("connected", "device", "install", "uninstall").any { name.startsWith(it) }

tasks.matching { isDeviceTask(it.name) }.configureEach {
    val serial = providers.environmentVariable("ANDROID_SERIAL").orElse("")
    val allowed = providers.gradleProperty("aitris.allowDevice").map { it == "true" }.orElse(false)
    // AGP's --serial option on connected tasks takes precedence over ANDROID_SERIAL.
    val serialOption = gradle.startParameter.taskRequests.any { request ->
        request.args.any { it.startsWith("--serial") }
    }
    doFirst("aitrisDeviceGuard") {
        if (!allowed.get() && (serialOption || !Regex("emulator-\\d+").matches(serial.get()))) {
            throw GradleException(
                "Set ANDROID_SERIAL=emulator-NNNN (tools/emulator_slot.sh prints it). " +
                    "Device tasks never run unpinned, so the owner's phone is never touched." +
                    if (serialOption) " The --serial option is not allowed." else "",
            )
        }
    }
}

tasks.register("guardedDeviceTasks") {
    description = "Lists the device tasks that only run against an emulator."
    group = "help"
    val names = tasks.names.filter(::isDeviceTask).sorted()
    doLast { names.forEach(::println) }
}
