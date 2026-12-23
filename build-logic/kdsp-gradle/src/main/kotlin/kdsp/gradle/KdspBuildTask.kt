package kdsp.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Configures and builds the generated CMake project (CLAP + VST3) using MSVC x64,
 * and collects built binaries into [outputDir].
 */
abstract class KdspBuildTask : DefaultTask() {

    @get:InputDirectory
    abstract val srcDir: DirectoryProperty

    @get:Internal
    abstract val cmakeBuildDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun buildNative() {
        val src = srcDir.get().asFile
        val buildDir = cmakeBuildDir.get().asFile
        val outDir = outputDir.get().asFile
        outDir.mkdirs()

        val cmake = findCmake()
            ?: error("CMake not found. Install it with: winget install --id Kitware.CMake -e")

        logger.lifecycle("Configuring CMake project in ${src.absolutePath}")
        runCommand(
            listOf(
                cmake.absolutePath,
                "-S", src.absolutePath,
                "-B", buildDir.absolutePath,
                "-G", "Visual Studio 17 2022",
                "-A", "x64",
                "-DCLAP_WRAPPER_DOWNLOAD_DEPENDENCIES=TRUE",
            ),
            "CMake configure"
        )

        logger.lifecycle("Building Release binaries...")
        runCommand(
            listOf(
                cmake.absolutePath,
                "--build", buildDir.absolutePath,
                "--config", "Release",
            ),
            "CMake build"
        )

        val releaseDir = File(buildDir, "Release")
        val artifacts = releaseDir.listFiles()?.filter {
            it.isFile && (it.extension.equals("clap", true) || it.extension.equals("vst3", true) || it.extension.equals("exe", true))
        }.orEmpty()

        if (artifacts.isEmpty()) {
            error("No .clap, .vst3, or .exe artifacts found in ${releaseDir.absolutePath}")
        }

        for (file in artifacts) {
            val dest = File(outDir, file.name)
            file.copyTo(dest, overwrite = true)
            logger.lifecycle("Collected: ${dest.absolutePath}")
        }
    }

    private fun runCommand(cmd: List<String>, label: String) {
        val proc = ProcessBuilder(cmd)
            .redirectErrorStream(true)
            .start()
        proc.outputStream.close()
        proc.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { logger.lifecycle(it) }
        }
        val code = proc.waitFor()
        if (code != 0) {
            error("$label failed with exit code $code")
        }
    }

    private fun findCmake(): File? {
        val defaultPath = File("C:\\Program Files\\CMake\\bin\\cmake.exe")
        if (defaultPath.isFile) return defaultPath
        val pathEnv = System.getenv("PATH") ?: return null
        for (dir in pathEnv.split(File.pathSeparator)) {
            val f = File(dir, "cmake.exe")
            if (f.isFile) return f
        }
        return null
    }
}
