package kdsp.cli

import java.io.File
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.isEmpty()) {
        printUsage()
        return
    }
    when (args[0]) {
        "doctor" -> runDoctor()
        "init" -> runInit()
        "create" -> {
            val name = args.getOrNull(1)
            if (name.isNullOrBlank()) {
                System.err.println("Usage: kdsp create <name>")
                exitProcess(1)
            }
            runCreate(name)
        }
        "build" -> exitProcess(runGradlew("kdspBuild"))
        "package" -> exitProcess(runGradlew("kdspPackage"))
        "run" -> runStandalone()
        "validate" -> runValidate()
        "-h", "--help", "help" -> printUsage()
        else -> {
            System.err.println("Unknown command: ${args[0]}")
            printUsage()
            exitProcess(1)
        }
    }
}

private fun printUsage() {
    println(
        """
        |kdsp - Kotlin DSP plugin manager
        |
        |Commands:
        |  kdsp doctor          Check JDK, CMake, VS C++ Build Tools, Inno Setup, and validators
        |  kdsp init            Install missing toolchain dependencies via winget
        |  kdsp create <name>   Create a new plugin project from template
        |  kdsp build           Build CLAP, VST3, and standalone binaries
        |  kdsp package         Build and package into a Windows installer wizard
        |  kdsp run             Build and launch the standalone executable
        |  kdsp validate        Run clap-validator and pluginval on built plugins
        """.trimMargin()
    )
}

private data class ToolchainStatus(
    val cmake: File?,
    val vsCpp: String?,
    val innoSetup: File?,
) {
    fun missingRequired(): List<String> = buildList {
        if (cmake == null) add("CMake")
        if (vsCpp == null) add("MSVC C++ Build Tools")
    }

    fun missingOptional(): List<String> = buildList {
        if (innoSetup == null) add("Inno Setup")
    }
}

private fun checkToolchain(): ToolchainStatus {
    val cmake = findExecutable("cmake.exe", listOf("C:\\Program Files\\CMake\\bin\\cmake.exe"))

    val vswhere = File("C:\\Program Files (x86)\\Microsoft Visual Studio\\Installer\\vswhere.exe")
    val vsOk = if (vswhere.isFile) {
        val out = ProcessBuilder(
            vswhere.absolutePath,
            "-latest", "-products", "*",
            "-requires", "Microsoft.VisualStudio.Component.VC.Tools.x86.x64",
            "-property", "installationPath"
        ).start().inputStream.bufferedReader().readText().trim()
        out.ifEmpty { null }
    } else null

    val localAppData = System.getenv("LOCALAPPDATA")
    val iscc = findExecutable(
        "ISCC.exe",
        listOfNotNull(
            localAppData?.let { "$it\\Programs\\Inno Setup 6\\ISCC.exe" },
            "C:\\Program Files (x86)\\Inno Setup 6\\ISCC.exe",
            "C:\\Program Files\\Inno Setup 6\\ISCC.exe",
        )
    )
    return ToolchainStatus(cmake = cmake, vsCpp = vsOk, innoSetup = iscc)
}

private fun runDoctor() {
    val javaHome = System.getProperty("java.home")
    println("JDK:        OK ($javaHome)")

    val status = checkToolchain()
    println("CMake:      ${status.cmake?.let { "OK ($it)" } ?: "MISSING (winget install --id Kitware.CMake -e)"}")
    println("MSVC C++:   ${status.vsCpp?.let { "OK ($it)" } ?: "MISSING (winget install --id Microsoft.VisualStudio.2022.BuildTools -e)"}")
    println("Inno Setup: ${status.innoSetup?.let { "OK ($it)" } ?: "MISSING (winget install --id JRSoftware.InnoSetup -e)"}")

    val clapVal = findExecutable("clap-validator.exe")
    println("clap-validator: ${clapVal?.let { "OK ($it)" } ?: "MISSING (optional for validate)"}")

    val pluginVal = findExecutable("pluginval.exe")
    println("pluginval:      ${pluginVal?.let { "OK ($it)" } ?: "MISSING (optional for validate)"}")
}

private fun runInit() {
    val status = checkToolchain()
    if (status.cmake != null && status.vsCpp != null && status.innoSetup != null) {
        println("All toolchain dependencies are already installed.")
        return
    }

    val winget = findExecutable("winget.exe")
    if (winget == null) {
        System.err.println("winget.exe not found. Please install missing tools manually:")
        runDoctor()
        exitProcess(1)
    }

    fun installWinget(label: String, args: List<String>) {
        println("Installing $label...")
        val cmd = listOf(winget.absolutePath, "install") + args + listOf(
            "--accept-package-agreements",
            "--accept-source-agreements",
        )
        val rc = ProcessBuilder(cmd).inheritIO().start().waitFor()
        if (rc != 0) {
            System.err.println("Failed to install $label (exit code $rc).")
            exitProcess(rc)
        }
    }

    if (status.cmake == null) {
        installWinget("CMake", listOf("--id", "Kitware.CMake", "-e"))
    }
    if (status.vsCpp == null) {
        installWinget(
            "Visual Studio 2022 Build Tools (C++)",
            listOf(
                "--id", "Microsoft.VisualStudio.2022.BuildTools", "-e",
                "--override", "--wait --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended",
            ),
        )
    }
    if (status.innoSetup == null) {
        installWinget("Inno Setup 6", listOf("--id", "JRSoftware.InnoSetup", "-e"))
    }

    println("Toolchain initialization complete. Restart your terminal if PATH was updated.")
}

private fun runCreate(name: String) {
    val status = checkToolchain()
    val missingReq = status.missingRequired()
    val missingOpt = status.missingOptional()
    if (missingReq.isNotEmpty() || missingOpt.isNotEmpty()) {
        val allMissing = (missingReq + missingOpt).joinToString(", ")
        System.err.println("WARNING: Missing toolchain dependencies: $allMissing")
        System.err.println("         Run 'kdsp init' to install them automatically before building/packaging.")
    }
    val dir = File(name)
    if (dir.exists()) {
        System.err.println("Directory already exists: ${dir.absolutePath}")
        exitProcess(1)
    }
    val safePkg = name.lowercase().replace(Regex("[^a-z0-9]+"), "")
    dir.mkdirs()

    File(dir, "settings.gradle.kts").writeText(
        """
        |rootProject.name = "$name"
        |
        |pluginManagement {
        |    repositories {
        |        mavenLocal()
        |        mavenCentral()
        |        gradlePluginPortal()
        |    }
        |}
        |
        |dependencyResolutionManagement {
        |    repositories {
        |        mavenLocal()
        |        mavenCentral()
        |    }
        |}
        """.trimMargin() + "\n"
    )

    File(dir, "build.gradle.kts").writeText(
        """
        |plugins {
        |    kotlin("jvm") version "2.5.0"
        |    id("dev.kdsp.plugin") version "0.2.0-SNAPSHOT"
        |}
        |
        |kdsp {
        |    pluginName = "$name"
        |    pluginId = "com.example.$safePkg"
        |    pluginVersion = "0.1.0"
        |    publisher = "kdsp"
        |    mainClass = "$safePkg.MainKt"
        |}
        |
        |dependencies {
        |    implementation("dev.kdsp:core:0.2.0-SNAPSHOT")
        |    implementation("dev.kdsp:codegen:0.2.0-SNAPSHOT")
        |}
        """.trimMargin() + "\n"
    )

    val srcDir = File(dir, "src/main/kotlin/$safePkg")
    srcDir.mkdirs()
    File(srcDir, "Main.kt").writeText(
        """
        |package $safePkg
        |
        |import kdsp.codegen.CppGenerator
        |import kdsp.core.plugin
        |import java.io.File
        |
        |fun main(args: Array<String>) {
        |    val graph = plugin(
        |        id = "com.example.$safePkg",
        |        name = "$name",
        |    ) {
        |        val gain = param("gain", 0f..2f, default = 1f)
        |        output(input.gain(gain))
        |    }
        |
        |    val outDir = File(args.firstOrNull() ?: "build/kdsp/src")
        |    outDir.mkdirs()
        |    File(outDir, "plugin.cpp").writeText(CppGenerator.generatePluginCpp(graph))
        |    File(outDir, "CMakeLists.txt").writeText(CppGenerator.generateCMakeLists(graph))
        |}
        """.trimMargin() + "\n"
    )

    val cl = object {}.javaClass.classLoader
    for (wrapperFile in listOf("gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties")) {
        val stream = cl.getResourceAsStream("kdsp-wrapper/$wrapperFile")
        if (stream != null) {
            val dest = File(dir, wrapperFile)
            dest.parentFile.mkdirs()
            stream.use { input -> dest.outputStream().use { output -> input.copyTo(output) } }
        }
    }

    File(dir, ".gitignore").writeText(
        """
        |.gradle/
        |.idea/
        |build/
        |*.iml
        """.trimMargin() + "\n"
    )

    println("Initializing git repository...")
    runCatching {
        ProcessBuilder("git", "init").directory(dir).inheritIO().start().waitFor()
    }

    println("Initializing Gradle & exporting initial C++ project...")
    val gradlew = File(dir, "gradlew.bat")
    val initCode = ProcessBuilder(gradlew.absolutePath, "kdspExport")
        .directory(dir)
        .inheritIO()
        .start()
        .waitFor()
    if (initCode != 0) {
        System.err.println("Project created, but initial kdspExport failed (exit code $initCode).")
        exitProcess(initCode)
    }

    println("Created and initialized kdsp project in ${dir.absolutePath}")
    println("Next: cd $name && kdsp build")
}

private fun runGradlew(vararg tasks: String): Int {
    val gradlew = File("gradlew.bat")
    val cmd = if (gradlew.isFile) listOf(gradlew.absolutePath) + tasks else listOf("gradlew.bat") + tasks
    return ProcessBuilder(cmd).inheritIO().start().waitFor()
}

private fun runStandalone() {
    val code = runGradlew("kdspBuild")
    if (code != 0) exitProcess(code)
    val exe = File("build/kdsp/out").listFiles()?.firstOrNull { it.extension.equals("exe", ignoreCase = true) }
    if (exe == null) {
        System.err.println("No standalone .exe found in build/kdsp/out")
        exitProcess(1)
    }
    println("Launching ${exe.name}...")
    ProcessBuilder(exe.absolutePath).inheritIO().start().waitFor()
}

private fun runValidate() {
    val outDir = File("build/kdsp/out")
    val claps = outDir.listFiles()?.filter { it.extension.equals("clap", true) }.orEmpty()
    val vst3s = outDir.listFiles()?.filter { it.extension.equals("vst3", true) }.orEmpty()

    val clapVal = findExecutable("clap-validator.exe")
    if (clapVal != null && claps.isNotEmpty()) {
        for (c in claps) {
            val rc = ProcessBuilder(clapVal.absolutePath, "validate", c.absolutePath).inheritIO().start().waitFor()
            if (rc != 0) exitProcess(rc)
        }
    } else if (claps.isNotEmpty()) {
        println("Skipping clap-validator (not found on PATH)")
    }

    val pluginVal = findExecutable("pluginval.exe")
    if (pluginVal != null && vst3s.isNotEmpty()) {
        for (v in vst3s) {
            val rc = ProcessBuilder(pluginVal.absolutePath, "--validate", v.absolutePath).inheritIO().start().waitFor()
            if (rc != 0) exitProcess(rc)
        }
    } else if (vst3s.isNotEmpty()) {
        println("Skipping pluginval (not found on PATH)")
    }
}

private fun findExecutable(name: String, extraPaths: List<String> = emptyList()): File? {
    for (p in extraPaths) {
        val f = File(p)
        if (f.isFile) return f
    }
    val pathEnv = System.getenv("PATH") ?: return null
    for (dir in pathEnv.split(File.pathSeparator)) {
        val f = File(dir, name)
        if (f.isFile) return f
    }
    return null
}
