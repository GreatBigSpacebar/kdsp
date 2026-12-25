# kdsp CLI & Gradle Tasks

## `kdsp` CLI

The `kdsp` CLI is a developer-facing tool built with Kotlin JVM. It delegates build execution to `gradlew.bat` and manages native environment dependencies.

| Command | Description |
| --- | --- |
| `kdsp doctor` | Checks JDK, CMake, MSVC C++ Build Tools, Inno Setup 6, `clap-validator`, and `pluginval` |
| `kdsp init` | Automatically installs missing toolchain dependencies (`CMake`, `MSVC C++`, `Inno Setup`) via `winget` |
| `kdsp create <name>` | Scaffolds a new plugin project with Gradle wrapper, `.gitignore`, `git init`, and initial `kdspExport` |
| `kdsp build` | Runs `gradlew.bat kdspBuild` to compile native binaries |
| `kdsp package` | Runs `gradlew.bat kdspPackage` to build binaries and generate a Windows Inno Setup installer wizard |
| `kdsp run` | Compiles binaries and launches the standalone `.exe` application |
| `kdsp validate` | Executes `clap-validator` and `pluginval` on output binaries in `build/kdsp/out/` |

---

## Gradle Plugin (`dev.kdsp.plugin`)

Apply `id("dev.kdsp.plugin") version "0.2.0-SNAPSHOT"` in your plugin's `build.gradle.kts`:

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("dev.kdsp.plugin") version "0.2.0-SNAPSHOT"
}

kdsp {
    pluginName = "Echo"
    pluginId = "com.example.echo"
    pluginVersion = "0.1.0"
    publisher = "kdsp"
    perUser = false // false = Program Files / Common Files (admin); true = LocalAppData
    mainClass = "examples.echo.MainKt"
}

dependencies {
    implementation("dev.kdsp:core:0.2.0-SNAPSHOT")
    implementation("dev.kdsp:codegen:0.2.0-SNAPSHOT")
}
```

### Gradle Tasks

- **`kdspExport`**: Runs `mainClass` on the JVM to emit `build/kdsp/src/plugin.cpp` and `CMakeLists.txt`.
- **`kdspBuild`**: Configures CMake (MSVC x64, static CRT `/MT`) and collects `.clap`, `.vst3`, and `.exe` into `build/kdsp/out/`.
- **`kdspPackage`**: Generates `build/kdsp/package/<name>.iss` and compiles `build/kdsp/installer/<name>-<version>-Setup.exe` using `ISCC.exe`.
- **`:kdsp:cli:packageCli`**: Packages the `kdsp` CLI executable distribution into a Windows installer (`kdsp-0.1.0-Setup.exe`).
