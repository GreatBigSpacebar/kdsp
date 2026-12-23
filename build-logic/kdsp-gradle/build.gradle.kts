plugins {
    `kotlin-dsl`
    `maven-publish`
}

group = "dev.kdsp"
version = "0.1.0-SNAPSHOT"

gradlePlugin {
    plugins {
        create("kdspPlugin") {
            id = "dev.kdsp.plugin"
            implementationClass = "kdsp.gradle.KdspGradlePlugin"
        }
    }
}
