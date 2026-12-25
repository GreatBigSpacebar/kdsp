plugins {
    alias(libs.plugins.kotlinMultiplatform)
    `maven-publish`
}

group = "dev.kdsp"
version = "0.2.0-SNAPSHOT"

kotlin {
    jvm()

    sourceSets {
        commonMain.dependencies {
            implementation(project(":kdsp:core"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
