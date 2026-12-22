package kdsp.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Placeholder Gradle plugin for kdsp (Milestone 4 will wire graph export -> codegen -> CMake/MSVC).
 */
class KdspGradlePlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val projectPath = project.path
        project.tasks.register("kdspBuild") {
            group = "kdsp"
            description = "Generates C++ and builds CLAP/VST3/standalone binaries (placeholder)."
            doLast {
                logger.lifecycle("kdspBuild placeholder for $projectPath")
            }
        }
    }
}
