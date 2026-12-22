plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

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
