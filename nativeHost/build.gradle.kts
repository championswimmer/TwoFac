plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

group = "tech.arnav.twofac"
version = rootProject.extra["appVersionName"] as String

kotlin {
    listOf(
        macosArm64(),
        linuxX64(),
        mingwX64(),
    ).forEach { target ->
        target.binaries.executable {
            baseName = "twofac-native-host"
            entryPoint = "tech.arnav.twofac.host.main"
        }
    }

    applyDefaultHierarchyTemplate()

    sourceSets {
        val posixMain by creating {
            dependsOn(commonMain.get())
        }
        linuxX64Main.get().dependsOn(posixMain)
        macosArm64Main.get().dependsOn(posixMain)

        commonMain.dependencies {
            implementation(project(":sharedLib"))
            implementation(libs.kotlin.multiplatform.appdirs)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
