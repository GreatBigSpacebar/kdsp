# Sanitary Versioning & Contribution Policy

This repository enforces a **Sanitary Versioning Policy** to ensure every plan, task, and code change remains strictly aligned with the active target version in [`ROADMAP.md`](ROADMAP.md), preventing scope creep, orphaned commits, and unversioned features.

---

## 1. Policy Rules

### Rule 1: Semantic Versioning (`MAJOR.MINOR.PATCH`)
All modules, libraries, and binaries in the `kdsp` framework follow Semantic Versioning:
- **`MAJOR`**: Breaking API/ABI changes, graph binary state format changes, or fundamental architecture rewrites.
- **`MINOR`**: Backward-compatible new DSP primitives, features, CLI commands, platform targets, or module capabilities.
- **`PATCH`**: Bug fixes, performance optimizations, non-breaking refactors, or documentation polish.

*Note:* During pre-`1.0.0` incubation, minor releases (`0.x.0`) represent significant milestone increments, and patch releases (`0.x.y`) address refinements within a milestone.

---

### Rule 2: `ROADMAP.md` Requirements
Every target version listed in [`ROADMAP.md`](ROADMAP.md) must adhere to the following structure:
1. **Specified**: Explicit version number (`MAJOR.MINOR.PATCH` or `MAJOR.MINOR.PATCH-SNAPSHOT`) and defined scope boundaries (what is explicitly IN and OUT of scope).
2. **Described**: Concrete, unambiguous list of deliverables and architectural goals.
3. **Argued**: Technical justification for why this version comes next, including upstream/downstream dependencies and architectural trade-offs.
4. **Sprint-Ordered**: Features and sub-features broken into **chronologically ordered sprints** where each sprint directly unblocks subsequent sprints.
5. **Strict Boundary Control**: Any proposed work outside the current active version **must** be deferred to a later version in [`ROADMAP.md`](ROADMAP.md) rather than added ad-hoc to the active sprint.

---

### Rule 3: Version-Bump-First Workflow
To guarantee strict traceability:
1. Once a version cycle is completed and finalized, the **very first edit** of the next development cycle **must** bump all repository version configurations to the next target version (`X.Y.Z-SNAPSHOT`).
2. All subsequent code edits, tasks, commits, PRs, and documentation in that cycle must be explicitly associated with that active target version.
3. Developers and AI agents are responsible for keeping all version configuration files synchronized across the workspace.

---

## 2. Version Configuration Registry

When executing a version bump under the **Version-Bump-First** workflow, the following files must be updated in sync:

| Component / Layer | File Location | Property / Constant |
| :--- | :--- | :--- |
| **Gradle Included Plugin** | [`build-logic/kdsp-gradle/build.gradle.kts`](build-logic/kdsp-gradle/build.gradle.kts) | `version = "X.Y.Z-SNAPSHOT"` |
| **Gradle Default Param** | [`build-logic/kdsp-gradle/src/main/kotlin/kdsp/gradle/KdspGradlePlugin.kt`](build-logic/kdsp-gradle/src/main/kotlin/kdsp/gradle/KdspGradlePlugin.kt) | `ext.pluginVersion.convention("X.Y.Z")` |
| **Core Module Build** | [`kdsp/core/build.gradle.kts`](kdsp/core/build.gradle.kts) | `version = "X.Y.Z-SNAPSHOT"` |
| **Core Version Constant** | [`kdsp/core/src/commonMain/kotlin/kdsp/core/KdspCore.kt`](kdsp/core/src/commonMain/kotlin/kdsp/core/KdspCore.kt) | `const val KDSP_CORE_VERSION = "X.Y.Z-SNAPSHOT"` |
| **Codegen Module Build** | [`kdsp/codegen/build.gradle.kts`](kdsp/codegen/build.gradle.kts) | `version = "X.Y.Z-SNAPSHOT"` |
| **Codegen Version Constant** | [`kdsp/codegen/src/commonMain/kotlin/kdsp/codegen/KdspCodegen.kt`](kdsp/codegen/src/commonMain/kotlin/kdsp/codegen/KdspCodegen.kt) | `const val KDSP_CODEGEN_VERSION = "X.Y.Z-SNAPSHOT"` |
| **CLI Module Build** | [`kdsp/cli/build.gradle.kts`](kdsp/cli/build.gradle.kts) | `version = "X.Y.Z-SNAPSHOT"` and Inno Setup `AppVersion` |
| **CLI Main Generator** | [`kdsp/cli/src/main/kotlin/kdsp/cli/Main.kt`](kdsp/cli/src/main/kotlin/kdsp/cli/Main.kt) | Generated build template version strings |
| **Example Builds** | [`examples/gain/build.gradle.kts`](examples/gain/build.gradle.kts), [`examples/echo/build.gradle.kts`](examples/echo/build.gradle.kts) | `pluginVersion = "X.Y.Z"` |
| **Writerside Wiki** | [`Writerside/writerside.cfg`](Writerside/writerside.cfg) | `<instance src="wiki.tree" version="X.Y.Z"/>` |
| **Documentation & Roadmap**| [`README.md`](README.md), [`ROADMAP.md`](ROADMAP.md), [`Writerside/topics/changelog.md`](Writerside/topics/changelog.md) | Header version tags and changelog headers |
