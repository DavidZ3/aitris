import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }

android {
    namespace = "dev.stackfall"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.stackfall"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        // Committed debug key so every debug APK (CI and local) carries the same certificate.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            val storePath = signingValue("storeFile", "SIGNING_STORE_FILE")
            if (storePath != null) {
                storeFile = rootProject.file(storePath)
                storePassword = signingValue("storePassword", "SIGNING_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "SIGNING_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (signingValue("storeFile", "SIGNING_STORE_FILE") != null)
                signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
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
// `./gradlew :app:guardedDeviceTasks` lists what this covers.
fun isDeviceTask(name: String): Boolean =
    listOf("connected", "device", "install", "uninstall").any { name.startsWith(it) }

tasks.matching { isDeviceTask(it.name) }.configureEach {
    val serial = providers.environmentVariable("ANDROID_SERIAL").orElse("")
    val allowed = providers.gradleProperty("airis.allowDevice").map { it == "true" }.orElse(false)
    // AGP's --serial option on connected tasks takes precedence over ANDROID_SERIAL.
    val serialOption = gradle.startParameter.taskRequests.any { request ->
        request.args.any { it.startsWith("--serial") }
    }
    doFirst {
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
