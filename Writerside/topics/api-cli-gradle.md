# kdsp CLI & Gradle Tasks

## `kdsp` CLI

| Command | Description |
| --- | --- |
| `kdsp doctor` | Checks JDK, CMake, MSVC C++ Build Tools, Inno Setup, `clap-validator`, and `pluginval` |
| `kdsp init` | Installs missing toolchain dependencies (`CMake`, `MSVC C++`, `Inno Setup`) via `winget` |
| `kdsp create <name>` | Scaffolds a new project with Gradle wrapper, `.gitignore`, `git init`, and initial `kdspExport` |
| `kdsp build` | Runs `gradlew.bat kdspBuild` |
| `kdsp package` | Runs `gradlew.bat kdspPackage` |
| `kdsp run` | Builds and launches the standalone `.exe` |
| `kdsp validate` | Runs `clap-validator` and `pluginval` on `build/kdsp/out/` |

## Gradle Plugin (`dev.kdsp.plugin`)

Configure your plugin in `build.gradle.kts`:

```kotlin
kdsp {
    pluginName = "Echo"
    pluginId = "com.example.echo"
    pluginVersion = "0.1.0"
    publisher = "kdsp"
    perUser = false // false = Program Files / Common Files (admin); true = LocalAppData
    mainClass = "examples.echo.MainKt"
}
```

### Tasks

- `kdspExport`: Runs `mainClass` to emit `build/kdsp/src/plugin.cpp` and `CMakeLists.txt`.
- `kdspBuild`: Configures CMake (MSVC x64, static CRT) and collects `.clap`, `.vst3`, and `.exe` into `build/kdsp/out/`.
- `kdspPackage`: Generates `build/kdsp/package/<name>.iss` and compiles `build/kdsp/installer/<name>-<version>-Setup.exe` via `ISCC.exe`.
