plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinxSerialization)
}

group = "tech.arnav.twofac"
version = rootProject.extra["appVersionName"] as String

kotlin {
    val macos = macosArm64()
    val linux = linuxX64()
    val windows = mingwX64()

    listOf(macos, linux).forEach { target ->
        target.compilations.getByName("main").cinterops {
            create("unixHost") {
                packageName("tech.arnav.twofac.host.unix")
                definitionFile.set(project.file("src/nativeInterop/cinterop/unixHost.def"))
            }
        }
    }
    listOf(macos, linux, windows).forEach { target ->
        target.binaries.executable {
            baseName = "twofac-native-host"
            entryPoint = "tech.arnav.twofac.host.main"
        }
    }

    applyDefaultHierarchyTemplate()

    sourceSets {
        val posixMain = create("posixMain") {
            dependsOn(commonMain.get())
        }
        linuxX64Main.get().dependsOn(posixMain)
        macosArm64Main.get().dependsOn(posixMain)

        commonMain.dependencies {
            implementation(project(":sharedLib"))
            implementation(libs.kotlin.multiplatform.appdirs)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
