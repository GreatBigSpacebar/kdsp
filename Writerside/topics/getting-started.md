# Getting Started

This guide walks through installing the Windows C++ toolchain required by KDsp.

## Prerequisites

- **OS:** 64-bit Windows 10/11
- **JDK:** Java 18+ (managed automatically by Gradle toolchains or installed locally)
- **CMake** (3.21+)
- **Visual Studio 2022 Build Tools** (Desktop development with C++ / MSVC x64)
- **Inno Setup 6** (optional, required for `kdsp package`)

## Checking Your Environment

Run `kdsp doctor` to inspect what is installed:

```powershell
kdsp doctor
```

Example output:

```text
JDK:        OK (C:\Users\you\.jdks\temurin-21.0.10)
CMake:      OK (C:\Program Files\CMake\bin\cmake.exe)
MSVC C++:   OK (C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools)
Inno Setup: OK (C:\Users\you\AppData\Local\Programs\Inno Setup 6\ISCC.exe)
clap-validator: MISSING (optional for validate)
pluginval:      MISSING (optional for validate)
```

## Installing Missing Tools

You can install missing dependencies automatically with:

```powershell
kdsp init
```

Or install them manually via `winget`:

```powershell
winget install --id Kitware.CMake -e
winget install --id Microsoft.VisualStudio.2022.BuildTools -e --override "--wait --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended"
winget install --id JRSoftware.InnoSetup -e
```
