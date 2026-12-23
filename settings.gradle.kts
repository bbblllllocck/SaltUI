rootProject.name = "SaltUI"

pluginManagement {
    repositories {
        mavenCentral()
        google()
        gradlePluginPortal()
        maven("https://redirector.kotlinlang.org/maven/compose-dev")
        maven("https://jitpack.io")
        maven("https://packages.jetbrains.team/maven/p/kpm/public/")
        maven("https://maven.pkg.jetbrains.space/kotlin/p/wasm/experimental")
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://redirector.kotlinlang.org/maven/compose-dev")
        maven("https://jitpack.io")
        maven("https://packages.jetbrains.team/maven/p/kpm/public/")
        maven("https://maven.pkg.jetbrains.space/kotlin/p/wasm/experimental")
    }
}

// A composite only needs the toolkit, not the sample apps or their platform targets.
if (gradle.parent == null) {
    enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
    include(":shared", ":androidApp", ":desktopApp", ":ui-navigation")
}
include(":core", ":salt-adaptive-window", ":ui2")
