plugins {
    alias(libs.plugins.kotlinJvm)
    id("dev.kdsp.plugin")
}

kdsp {
    pluginName = "SidechainCompressor"
    pluginId = "com.example.compressor"
    pluginVersion = "0.1.0"
    publisher = "kdsp"
    mainClass = "examples.compressor.MainKt"
}

dependencies {
    implementation(project(":kdsp:core"))
    implementation(project(":kdsp:codegen"))
    testImplementation(libs.kotlin.test)
}
