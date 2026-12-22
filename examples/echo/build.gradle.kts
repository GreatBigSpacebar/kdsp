plugins {
    alias(libs.plugins.kotlinJvm)
    id("dev.kdsp.plugin")
}

dependencies {
    implementation(project(":kdsp:core"))
    testImplementation(libs.kotlin.test)
}
