# Packaging & Testing in FL Studio

## Building a Windows Installer

Run `kdsp package` from your plugin project directory:

```powershell
kdsp package
```

This runs `kdspExport` → `kdspBuild` → `kdspPackage` and outputs an Inno Setup installer wizard in `build/kdsp/installer/`:

```text
build/kdsp/installer/<PluginName>-0.1.0-Setup.exe
```

### Default Install Locations

- **VST3:** `C:\Program Files\Common Files\VST3` (or `%LOCALAPPDATA%\Programs\Common\VST3` for per-user)
- **CLAP:** `C:\Program Files\Common Files\CLAP` (or `%LOCALAPPDATA%\Programs\Common\CLAP` for per-user)
- **Standalone:** `C:\Program Files\<Publisher>\<PluginName>`

## Loading in FL Studio

1. Run the generated `*-Setup.exe` installer.
2. Open FL Studio → **Options → Manage plugins → Find installed plugins**.
3. Enable **Rescan plugins with errors** if re-scanning after an update.
4. Load the **CLAP** or **VST3** version onto a Mixer track.

> **Note:** If you define a `ui { }` block, both CLAP and VST3 will display your custom knob window. Without `ui { }`, FL Studio draws a generic UI for CLAP and exposes VST3 parameters under **▾ → Browse parameters**.
