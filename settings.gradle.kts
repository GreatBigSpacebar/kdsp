rootProject.name = "VSTBuilder"

pluginManagement {
    includeBuild("build-logic/kdsp-gradle")
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

include(":desktopApp")
include(":shared")
include(":kdsp:core")
include(":kdsp:codegen")
include(":kdsp:ui")
include(":kdsp:preview")
include(":kdsp:cli")
include(":examples:gain")
include(":examples:echo")
include(":examples:compressor")
include(":examples:meter")
