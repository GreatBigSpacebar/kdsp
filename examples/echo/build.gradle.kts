plugins {
    alias(libs.plugins.kotlinJvm)
    id("dev.kdsp.plugin")
}

kdsp {
    pluginName = "Echo"
    pluginId = "com.example.echo"
    pluginVersion = "0.1.0"
    publisher = "kdsp"
    mainClass = "examples.echo.MainKt"
}

dependencies {
    implementation(project(":kdsp:core"))
    implementation(project(":kdsp:codegen"))
    testImplementation(libs.kotlin.test)
}
