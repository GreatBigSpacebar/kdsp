package kdsp.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property

/**
 * Configuration DSL extension for kdsp plugins.
 */
interface KdspExtension {
    val pluginName: Property<String>
    val pluginId: Property<String>
    val pluginVersion: Property<String>
    val publisher: Property<String>
    val perUser: Property<Boolean>
}

/**
 * Gradle plugin for kdsp:
 * - `kdspBuild`: generates C++ and builds CLAP/VST3/standalone binaries (placeholder until Milestone 4).
 * - `kdspPackage`: generates an Inno Setup (.iss) script and compiles a Windows installer wizard (.exe).
 */
class KdspGradlePlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val ext = project.extensions.create("kdsp", KdspExtension::class.java)
        ext.pluginName.convention(project.name)
        ext.pluginId.convention("com.example.${project.name}")
        ext.pluginVersion.convention("0.1.0")
        ext.publisher.convention("kdsp")
        ext.perUser.convention(false)

        val projectPath = project.path
        project.tasks.register("kdspBuild") {
            group = "kdsp"
            description = "Generates C++ and builds CLAP/VST3/standalone binaries (placeholder)."
            doLast {
                logger.lifecycle("kdspBuild placeholder for $projectPath")
            }
        }

        project.tasks.register("kdspPackage", KdspPackageTask::class.java) {
            group = "kdsp"
            description = "Packages built plugin binaries into a Windows Inno Setup installer wizard."
            pluginName.set(ext.pluginName)
            pluginId.set(ext.pluginId)
            pluginVersion.set(ext.pluginVersion)
            publisher.set(ext.publisher)
            perUser.set(ext.perUser)
            inputDir.set(project.layout.buildDirectory.dir("kdsp/out"))
            issScriptFile.set(
                ext.pluginName.flatMap { name ->
                    val safe = name.replace(Regex("[^A-Za-z0-9._-]+"), "_")
                    project.layout.buildDirectory.file("kdsp/package/$safe.iss")
                }
            )
            outputDir.set(project.layout.buildDirectory.dir("kdsp/installer"))
        }
    }
}
