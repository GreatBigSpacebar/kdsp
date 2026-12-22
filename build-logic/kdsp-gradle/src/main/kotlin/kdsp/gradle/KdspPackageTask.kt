package kdsp.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Generates an Inno Setup installer script (.iss) for built plugin binaries
 * and compiles it into a Windows installer wizard (.exe) when ISCC.exe is available.
 */
abstract class KdspPackageTask : DefaultTask() {

    @get:Input
    abstract val pluginName: Property<String>

    @get:Input
    abstract val pluginId: Property<String>

    @get:Input
    abstract val pluginVersion: Property<String>

    @get:Input
    abstract val publisher: Property<String>

    @get:Input
    abstract val perUser: Property<Boolean>

    @get:Internal
    abstract val inputDir: DirectoryProperty

    @get:OutputFile
    abstract val issScriptFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun packageInstaller() {
        val name = pluginName.get()
        val id = pluginId.get()
        val version = pluginVersion.get()
        val pub = publisher.get()
        val isPerUser = perUser.get()
        val outDir = outputDir.get().asFile
        outDir.mkdirs()

        val sourceDir = inputDir.orNull?.asFile
        val hasVst3 = sourceDir?.listFiles()?.any { it.extension.equals("vst3", ignoreCase = true) } == true
        val hasClap = sourceDir?.listFiles()?.any { it.extension.equals("clap", ignoreCase = true) } == true
        val hasExe = sourceDir?.listFiles()?.any { it.extension.equals("exe", ignoreCase = true) } == true

        val safeName = name.replace(Regex("[^A-Za-z0-9._-]+"), "_")
        val privileges = if (isPerUser) "lowest" else "admin"
        val vst3Dest = if (isPerUser) "{localappdata}\\Programs\\Common\\VST3" else "{commoncf64}\\VST3"
        val clapDest = if (isPerUser) "{localappdata}\\Programs\\Common\\CLAP" else "{commoncf64}\\CLAP"
        val appDest = if (isPerUser) "{localappdata}\\Programs\\$pub\\$name" else "{autopf}\\$pub\\$name"

        val filesSection = buildString {
            if (sourceDir != null && hasVst3) {
                appendLine("""Source: "${sourceDir.absolutePath}\*.vst3"; DestDir: "$vst3Dest"; Flags: ignoreversion; Components: vst3""")
            }
            if (sourceDir != null && hasClap) {
                appendLine("""Source: "${sourceDir.absolutePath}\*.clap"; DestDir: "$clapDest"; Flags: ignoreversion; Components: clap""")
            }
            if (sourceDir != null && hasExe) {
                appendLine("""Source: "${sourceDir.absolutePath}\*.exe"; DestDir: "$appDest"; Flags: ignoreversion; Components: standalone""")
            }
            if (isEmpty()) {
                appendLine("""; No built .vst3, .clap, or .exe files found in ${sourceDir?.absolutePath ?: "<unset>"}""")
            }
        }

        val typesSection = """
            |Name: "full"; Description: "Full installation"
            |Name: "plugins"; Description: "Plugins only (VST3 & CLAP)"
            |Name: "custom"; Description: "Custom installation"; Flags: iscustom
        """.trimMargin()

        val componentsSection = buildString {
            if (hasVst3) appendLine("""Name: "vst3"; Description: "VST3 plugin (64-bit)"; Types: full plugins""")
            if (hasClap) appendLine("""Name: "clap"; Description: "CLAP plugin (64-bit)"; Types: full plugins""")
            if (hasExe) appendLine("""Name: "standalone"; Description: "Standalone application"; Types: full""")
        }

        val iconsSection = if (hasExe) {
            """
            |[Icons]
            |Name: "{autoprograms}\$pub\$name"; Filename: "$appDest\$name.exe"; Components: standalone
            """.trimMargin()
        } else {
            ""
        }

        val issContent = """
            |[Setup]
            |AppId={{$id}
            |AppName=$name
            |AppVersion=$version
            |AppPublisher=$pub
            |DefaultDirName=$appDest
            |DefaultGroupName=$pub
            |DisableProgramGroupPage=auto
            |UsePreviousAppDir=yes
            |OutputDir=${outDir.absolutePath}
            |OutputBaseFilename=${safeName}-${version}-Setup
            |Compression=lzma
            |SolidCompression=yes
            |WizardStyle=modern
            |ArchitecturesAllowed=x64compatible
            |ArchitecturesInstallIn64BitMode=x64compatible
            |PrivilegesRequired=$privileges
            |PrivilegesRequiredOverridesAllowed=dialog
            |
            |[Types]
            |$typesSection
            |
            |[Components]
            |${componentsSection.trimEnd()}
            |
            |[Files]
            |${filesSection.trimEnd()}
            |
            |$iconsSection
        """.trimMargin() + "\n"

        val issFile = issScriptFile.get().asFile
        issFile.parentFile.mkdirs()
        issFile.writeText(issContent)
        logger.lifecycle("Generated Inno Setup script: ${issFile.absolutePath}")

        val iscc = findIscc()
        if (iscc == null) {
            logger.warn(
                "Inno Setup (ISCC.exe) not found. Install it with:\n" +
                    "  winget install --id JRSoftware.InnoSetup -e\n" +
                    "Then re-run this task to compile ${issFile.name} into an installer .exe."
            )
            return
        }

        logger.lifecycle("Compiling installer wizard with: ${iscc.absolutePath}")
        val proc = ProcessBuilder(iscc.absolutePath, issFile.absolutePath)
            .inheritIO()
            .start()
        val exitCode = proc.waitFor()
        if (exitCode != 0) {
            error("ISCC.exe failed with exit code $exitCode")
        }
        logger.lifecycle("Installer wizard written to: ${outDir.absolutePath}")
    }

    private fun findIscc(): File? {
        val localAppData = System.getenv("LOCALAPPDATA")
        val candidates = listOfNotNull(
            localAppData?.let { "$it\\Programs\\Inno Setup 6\\ISCC.exe" },
            "C:\\Program Files (x86)\\Inno Setup 6\\ISCC.exe",
            "C:\\Program Files\\Inno Setup 6\\ISCC.exe",
        )
        for (path in candidates) {
            val f = File(path)
            if (f.isFile) return f
        }
        val pathEnv = System.getenv("PATH") ?: return null
        for (dir in pathEnv.split(File.pathSeparator)) {
            val f = File(dir, "ISCC.exe")
            if (f.isFile) return f
        }
        return null
    }
}
