plugins {
    alias(libs.plugins.kotlinJvm)
    id("dev.kdsp.plugin")
}

kdsp {
    pluginName = "SpectralMeter"
    pluginId = "com.example.spectralmeter"
    pluginVersion = "0.1.0"
    publisher = "kdsp"
    mainClass = "examples.meter.MainKt"
}

dependencies {
    implementation(project(":kdsp:core"))
    implementation(project(":kdsp:ui"))
    implementation(project(":kdsp:codegen"))
    testImplementation(libs.kotlin.test)
}
