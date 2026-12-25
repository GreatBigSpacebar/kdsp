plugins {
    `kotlin-dsl`
    `maven-publish`
}

group = "dev.kdsp"
version = "0.2.0-SNAPSHOT"

gradlePlugin {
    plugins {
        create("kdspPlugin") {
            id = "dev.kdsp.plugin"
            implementationClass = "kdsp.gradle.KdspGradlePlugin"
        }
    }
}
