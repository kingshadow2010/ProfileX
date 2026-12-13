# ProfileX Test & Verification Results

**Date:** 2026-12-07  
**Environment:** Windows 11 (8 GB host RAM), OpenJDK Temurin `21.0.12.1+1`, Gradle `9.2.1`, Fabric Loom `1.15.5`

---

## 1. Automated Core Unit Tests (`:core:test`)

**Status:** PASSED (`16 / 16` tests passed via `.\gradlew.bat :core:test --no-daemon`)

| Test Suite | Test Case | Result |
| :--- | :--- | :--- |
| `ProfileSerializationTest` | `createsUniqueIdsAndSupportsDuplicateNames` | PASSED |
| `ProfileSerializationTest` | `renameDuplicateFavoriteAndDelete` | PASSED |
| `ProfileSerializationTest` | `preservesUnknownFieldsAndAdapterPayloadsOnRoundTrip` | PASSED |
| `ProfileSerializationTest` | `migratesLegacyV0SchemaAndAliasedIds` | PASSED |
| `ProfileSerializationTest` | `rejectsMalformedJsonAndInvalidValues` | PASSED |
| `ProfileSerializationTest` | `rejectsOversizedJsonPayload` | PASSED |
| `BackupAndRecoveryTest` | `createsVerifiesAndProtectsLastBackup` | PASSED |
| `BackupAndRecoveryTest` | `detectsCorruptedBackupChecksum` | PASSED |
| `BackupAndRecoveryTest` | `recoversInterruptedFileWritesAndPendingTransaction` | PASSED |
| `ApplyEngineAndPlannerTest` | `detectsKeybindConflictsMissingPacksAndUnsupportedSettings` | PASSED |
| `ApplyEngineAndPlannerTest` | `selectiveCategoryApplyLeavesOtherCategoriesUnchanged` | PASSED |
| `ApplyEngineAndPlannerTest` | `rollsBackOnFailureAndTracksActiveMatchDrift` | PASSED |
| `ApplyEngineAndPlannerTest` | `importExportRoundTripAndRejectsPathTraversal` | PASSED |
| `ApplyEngineAndPlannerTest` | `comparesTwoProfilesByCategory` | PASSED |
| `ResourcePackAndCollisionTest` | `cancelsWhenMissingPacksNotSkippedAndAppliesOrderWhenSkipped` | PASSED |
| `ResourcePackAndCollisionTest` | `importCollisionReplaceAndCancel` | PASSED |

---

## 2. Independent Build & JAR Inspection

| Target | Command | Result | Output Artifact |
| :--- | :--- | :--- | :--- |
| **Minecraft 1.21** | `.\gradlew.bat :mc-1.21:build --no-daemon` | BUILD SUCCESSFUL | `mc-1.21/build/libs/profilex-fabric-1.21-1.0.0.jar` (255,925 bytes) |
| **Minecraft 1.21.11** | `.\gradlew.bat :mc-1.21.11:build --no-daemon` | BUILD SUCCESSFUL | `mc-1.21.11/build/libs/profilex-fabric-1.21.11-1.0.0.jar` (257,507 bytes) |

**JAR Metadata & Resource Verification (both JARs inspected):**
- `fabric.mod.json` verified:
  - `id`: `"profilex"`, `version`: `"1.0.0"`, `environment`: `"client"`
  - Entrypoints: `client` (`com.profilex.mc.ProfileXClientMod`), `modmenu` (`com.profilex.mc.compat.ProfileXModMenuIntegration`)
  - Explicit dependencies: `1.21` (`fabricloader >=0.16.0`, `minecraft: "1.21"`), `1.21.11` (`fabricloader >=0.18.1`, `minecraft: "1.21.11"`), `java >=21`, `fabric-api: "*"`
  - Optional `suggests`: `modmenu: "*"`
  - Bundled core library: `META-INF/jars/core-1.0.0.jar`
- Required assets verified: `assets/profilex/icon.png` and `assets/profilex/lang/en_us.json` present.
- Mixins: None required (`0` mixin JSONs); Options button uses Fabric Screen API (`ScreenEvents.AFTER_INIT`).
- Keybindings: Verified zero `KeyBindingHelper` / `registerKeyBinding` usages across the codebase.

---

## 3. In-Game Launch & Runtime Verification

| Target | What Was Observed | Status |
| :--- | :--- | :--- |
| **Minecraft 1.21 (`:mc-1.21:runClient`)** | Fabric Loader `0.18.4` loaded all 56 mods including `profilex 1.0.0`, `fabric-api 0.102.0+1.21`, and `modmenu 11.0.5`. Initialized LWJGL `3.3.3-snapshot`, OpenAL sound engine, and `Reloading ResourceManager` with `profilex`; created `mc-1.21/run/config/profilex/{profiles,backups,exports,imports-temp}`. Process exited during shader/atlas startup due to host native memory exhaustion (`Native memory allocation (malloc) failed` on the 8 GB host). | **Partial** (mod loaded & initialized storage; host RAM prevented interactive GUI session) |
| **Minecraft 1.21.11 (`:mc-1.21.11:runClient`)** | Not launched on this 8 GB host after 1.21 hit native commit limits. | **Not yet run in-game** |

### Remaining In-Game Interactive Checks (Recommended on a machine with ≥12–16 GB RAM or standalone launcher)
- Open **Options → Profiles...** from Title Screen and Pause Menu and verify layout across GUI scales.
- Open **Mods → ProfileX → Configure** with Mod Menu installed, and also test with Mod Menu removed.
- Verify **Options → Controls → Key Binds** shows zero entries added by ProfileX, and reflects restored keybindings after applying a profile.
- Perform end-to-end in-game save, preview, selective category apply, resource-pack reorder/missing-pack warning, export/import, and backup restore on both `1.21` and `1.21.11`.
