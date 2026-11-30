import com.android.build.api.dsl.ApplicationExtension

plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.androidKotlinMultiplatformLibrary) apply false
    alias(libs.plugins.kotlinAndroid) apply false
}

// Centralized app versioning — all subprojects inherit from here
// Version code layout (9-10 digits, <= 2,100,000,000): MM mm pp bb dd
//   MM = major (03..20), mm = minor (00..99), pp = patch (00..99),
//   bb = build/respin (00..99), dd = device variant:
//     10 = Android Phone, 11 = Wear OS
//     20 = iOS,           21 = watchOS
//     30 = Windows CLI,   31 = Windows Desktop
//     40 = Linux CLI,     41 = Linux Desktop
//     50 = macOS CLI,     51 = macOS Desktop
//     60 = Web PWA,       61 = Chrome Extension, 62 = Firefox Extension
//     (remaining 00..99 slots open for future targets)
extra["appVersionCode"] = 300000000 // 03 00 00 00 00 (3.0.0 base; dd=00)
extra["appVersionName"] = "3.0.0"

val appDeviceVariants = mapOf(
    "androidPhone" to 10,
    "androidWear" to 11,
    "iosPhone" to 20,
    "watchOs" to 21,
    "windowsCli" to 30,
    "windowsDesktop" to 31,
    "linuxCli" to 40,
    "linuxDesktop" to 41,
    "macosCli" to 50,
    "macosDesktop" to 51,
    "webPwa" to 60,
    "chromeExtension" to 61,
    "firefoxExtension" to 62,
)
extra["appDeviceVariants"] = appDeviceVariants

val versionCodeForDeviceVariant: (String) -> Int = { variantKey ->
    val deviceVariant = appDeviceVariants[variantKey]
        ?: error("Unknown device variant '$variantKey'. Known: ${appDeviceVariants.keys}")
    require(deviceVariant in 0..99) {
        "Device variant code must be in 0..99, got $deviceVariant"
    }
    val baseCode = rootProject.extra["appVersionCode"] as Int
    val versionCode = (baseCode / 100) * 100 + deviceVariant
    require(versionCode in 261_101_092..2_100_000_000) {
        "Version code $versionCode must stay within 261101092..2100000000"
    }
    versionCode
}
extra["versionCodeForDeviceVariant"] = versionCodeForDeviceVariant

subprojects {
    if (path !in setOf(":androidApp", ":watchApp")) {
        return@subprojects
    }

    plugins.withId("com.android.application") {
        val androidSigningStoreFile = providers.environmentVariable("ANDROID_SIGNING_STORE_FILE")
            .orNull
            ?.takeIf { it.isNotBlank() }
            ?.let(rootProject::file)
            ?: rootProject.layout.projectDirectory.file("android-keystore.jks").asFile.takeIf { it.exists() }

        val androidSigningKeyAlias = providers.environmentVariable("ANDROID_SIGNING_KEY_ALIAS")
            .orNull
            ?.takeIf { it.isNotBlank() }
        val androidSigningKeyPassword = providers.environmentVariable("ANDROID_SIGNING_KEY_PASSWORD")
            .orNull
            ?.takeIf { it.isNotBlank() }
        val androidSigningStorePassword = providers.environmentVariable("ANDROID_SIGNING_STORE_PASSWORD")
            .orNull
            ?.takeIf { it.isNotBlank() }

        val hasAndroidSigning = androidSigningStoreFile != null &&
            !androidSigningKeyAlias.isNullOrBlank() &&
            !androidSigningKeyPassword.isNullOrBlank() &&
            !androidSigningStorePassword.isNullOrBlank()

        val normalizedProjectPath = project.path.lowercase()
        val requiresAndroidReleaseSigning = gradle.startParameter.taskNames.any { taskName ->
            val normalizedTaskName = taskName.lowercase()
            normalizedTaskName == "assemblerelease" ||
                normalizedTaskName == "bundlerelease" ||
                normalizedTaskName == "$normalizedProjectPath:assemblerelease" ||
                normalizedTaskName == "$normalizedProjectPath:bundlerelease" ||
                normalizedTaskName == "$normalizedProjectPath:bundle" ||
                (normalizedTaskName.startsWith("$normalizedProjectPath:") && normalizedTaskName.contains("release"))
        }

        if (requiresAndroidReleaseSigning && !hasAndroidSigning) {
            throw GradleException(
                "Android release signing is not configured. Set ANDROID_SIGNING_KEY_ALIAS, " +
                    "ANDROID_SIGNING_KEY_PASSWORD, ANDROID_SIGNING_STORE_PASSWORD, and optionally " +
                    "ANDROID_SIGNING_STORE_FILE (defaults to android-keystore.jks at the repository root when present)."
            )
        }

        extensions.configure<ApplicationExtension> {
            val releaseSigningConfig = if (hasAndroidSigning) {
                signingConfigs.maybeCreate("release").apply {
                    storeFile = androidSigningStoreFile
                    storePassword = androidSigningStorePassword
                    keyAlias = androidSigningKeyAlias
                    keyPassword = androidSigningKeyPassword
                }
            } else {
                null
            }

            buildTypes.named("release") {
                if (releaseSigningConfig != null) {
                    signingConfig = releaseSigningConfig
                }
            }
        }
    }
}
