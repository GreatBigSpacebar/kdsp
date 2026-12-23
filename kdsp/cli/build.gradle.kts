import java.io.File

plugins {
    alias(libs.plugins.kotlinJvm)
    application
}

group = "dev.kdsp"
version = "0.1.0-SNAPSHOT"

application {
    applicationName = "kdsp"
    mainClass.set("kdsp.cli.MainKt")
}

dependencies {
    testImplementation(libs.kotlin.test)
}

tasks.named<ProcessResources>("processResources") {
    from(rootProject.file("gradlew")) { into("kdsp-wrapper") }
    from(rootProject.file("gradlew.bat")) { into("kdsp-wrapper") }
    from(rootProject.file("gradle/wrapper")) { into("kdsp-wrapper/gradle/wrapper") }
}

tasks.register("packageCli") {
    group = "distribution"
    description = "Packages the kdsp CLI into a Windows Inno Setup installer wizard."
    dependsOn("installDist")

    val distDir = layout.buildDirectory.dir("install/kdsp")
    val issFile = layout.buildDirectory.file("installer/kdsp-cli.iss")
    val outDir = layout.buildDirectory.dir("installer")

    doLast {
        val dist = distDir.get().asFile
        val out = outDir.get().asFile
        out.mkdirs()

        val iss = issFile.get().asFile
        iss.parentFile.mkdirs()
        iss.writeText(
            """
            |[Setup]
            |AppId={{dev.kdsp.cli}
            |AppName=kdsp CLI
            |AppVersion=0.1.0
            |AppPublisher=kdsp
            |DefaultDirName={localappdata}\Programs\kdsp
            |OutputDir=${out.absolutePath}
            |OutputBaseFilename=kdsp-0.1.0-Setup
            |Compression=lzma
            |SolidCompression=yes
            |WizardStyle=modern
            |ArchitecturesAllowed=x64compatible
            |ArchitecturesInstallIn64BitMode=x64compatible
            |PrivilegesRequired=lowest
            |ChangesEnvironment=yes
            |
            |[Tasks]
            |Name: "addtopath"; Description: "Add kdsp to your user PATH"; GroupDescription: "Environment:"
            |
            |[Files]
            |Source: "${dist.absolutePath}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
            |
            |[Registry]
            |Root: HKCU; Subkey: "Environment"; ValueType: expandsz; ValueName: "Path"; ValueData: "{olddata};{app}\bin"; Tasks: addtopath; Check: NeedsAddPath(ExpandConstant('{app}\bin'))
            |
            |[Code]
            |function NeedsAddPath(Param: string): boolean;
            |var
            |  OrigPath: string;
            |begin
            |  if not RegQueryStringValue(HKEY_CURRENT_USER, 'Environment', 'Path', OrigPath) then
            |  begin
            |    Result := True;
            |    exit;
            |  end;
            |  Result := Pos(';' + Param + ';', ';' + OrigPath + ';') = 0;
            |end;
            """.trimMargin() + "\n"
        )

        val localAppData = System.getenv("LOCALAPPDATA")
        val iscc = listOfNotNull(
            localAppData?.let { File("$it\\Programs\\Inno Setup 6\\ISCC.exe") },
            File("C:\\Program Files (x86)\\Inno Setup 6\\ISCC.exe"),
            File("C:\\Program Files\\Inno Setup 6\\ISCC.exe"),
        ).firstOrNull { it.isFile }
            ?: error("ISCC.exe not found. Install Inno Setup: winget install --id JRSoftware.InnoSetup -e")

        val rc = ProcessBuilder(iscc.absolutePath, iss.absolutePath).inheritIO().start().waitFor()
        if (rc != 0) error("ISCC.exe failed with exit code $rc")
        logger.lifecycle("kdsp CLI installer written to: ${out.absolutePath}")
    }
}
