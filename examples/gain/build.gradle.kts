plugins {
    alias(libs.plugins.kotlinJvm)
    id("dev.kdsp.plugin")
}

kdsp {
    pluginName = "Gain"
    pluginId = "com.example.gain"
    pluginVersion = "0.1.0"
    publisher = "kdsp"
    mainClass = "examples.gain.MainKt"
}

dependencies {
    implementation(project(":kdsp:core"))
    implementation(project(":kdsp:codegen"))
    testImplementation(libs.kotlin.test)
}
