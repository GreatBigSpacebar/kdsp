package kdsp.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.tasks.JavaExec

/**
 * Configuration DSL extension for kdsp plugins.
 */
interface KdspExtension {
    val pluginName: Property<String>
    val pluginId: Property<String>
    val pluginVersion: Property<String>
    val publisher: Property<String>
    val perUser: Property<Boolean>
    val mainClass: Property<String>
}

/**
 * Gradle plugin for kdsp:
 * - `kdspExport`: runs the plugin Kotlin main class to emit `plugin.cpp` and `CMakeLists.txt`.
 * - `kdspBuild`: builds CLAP/VST3 binaries with CMake + MSVC x64 and collects them in `build/kdsp/out/`.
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
        ext.mainClass.convention("")

        val srcDir = project.layout.buildDirectory.dir("kdsp/src")
        val cmakeDir = project.layout.buildDirectory.dir("kdsp/cmake")
        val outDir = project.layout.buildDirectory.dir("kdsp/out")

        val exportTask = project.tasks.register("kdspExport", JavaExec::class.java) {
            group = "kdsp"
            description = "Runs the plugin graph definition to emit C++ and CMakeLists.txt."
            dependsOn("classes")
            mainClass.set(ext.mainClass)
            args(srcDir.get().asFile.absolutePath)
            classpath = project.extensions.getByType(org.gradle.api.tasks.SourceSetContainer::class.java)
                .getByName("main").runtimeClasspath
        }

        val buildTask = project.tasks.register("kdspBuild", KdspBuildTask::class.java) {
            group = "kdsp"
            description = "Builds CLAP/VST3 binaries with CMake + MSVC x64."
            dependsOn(exportTask)
            this.srcDir.set(srcDir)
            this.cmakeBuildDir.set(cmakeDir)
            this.outputDir.set(outDir)
        }

        project.tasks.register("kdspPackage", KdspPackageTask::class.java) {
            group = "kdsp"
            description = "Packages built plugin binaries into a Windows Inno Setup installer wizard."
            dependsOn(buildTask)
            pluginName.set(ext.pluginName)
            pluginId.set(ext.pluginId)
            pluginVersion.set(ext.pluginVersion)
            publisher.set(ext.publisher)
            perUser.set(ext.perUser)
            inputDir.set(outDir)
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
