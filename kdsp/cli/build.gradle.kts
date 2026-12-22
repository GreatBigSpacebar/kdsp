plugins {
    alias(libs.plugins.kotlinJvm)
    application
}

application {
    mainClass.set("kdsp.cli.MainKt")
}

dependencies {
    testImplementation(libs.kotlin.test)
}
