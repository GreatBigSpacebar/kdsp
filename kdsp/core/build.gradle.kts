plugins {
    alias(libs.plugins.kotlinMultiplatform)
    `maven-publish`
}

group = "dev.kdsp"
version = "0.1.0-SNAPSHOT"

kotlin {
    jvm()

    sourceSets {
        commonMain.dependencies {
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
