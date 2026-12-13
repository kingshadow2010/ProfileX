# Build Instructions

## Prerequisites
- **Java Development Kit (JDK) 21** (Temurin / OpenJDK 21)
- Internet access on first build to resolve Gradle/Fabric Loom dependencies

## Project Structure
- `:core` — Pure Java 21 profile engine, schema serialization, validation, migrations, diff/planning, backups, import/export, and JUnit 5 unit tests.
- `:mc-1.21` — Fabric mod target for Minecraft 1.21 (Yarn `1.21+build.9`).
- `:mc-1.21.11` — Fabric mod target for Minecraft 1.21.11 (Yarn `1.21.11+build.6`).
- `shared-mc/` — Shared Minecraft client bridge base, Mod Menu / Iris adapters, and UI screens compiled into both targets.

## Commands

Run core automated unit tests:
```powershell
.\gradlew.bat :core:test --no-daemon
```

Build Minecraft 1.21 JAR:
```powershell
.\gradlew.bat :mc-1.21:build --no-daemon
```
Output: `mc-1.21/build/libs/profilex-fabric-1.21-1.0.0.jar`

Build Minecraft 1.21.11 JAR:
```powershell
.\gradlew.bat :mc-1.21.11:build --no-daemon
```
Output: `mc-1.21.11/build/libs/profilex-fabric-1.21.11-1.0.0.jar`

Launch development clients:
```powershell
.\gradlew.bat :mc-1.21:runClient --no-daemon
.\gradlew.bat :mc-1.21.11:runClient --no-daemon
```

> **Note for 8 GB RAM systems:** `gradle.properties` configures `-Xmx1024m`, `org.gradle.parallel=false`, `org.gradle.workers.max=1`, and `org.gradle.configureondemand=true` so each target builds reliably without exhausting Windows commit memory. Build `:mc-1.21:build` and `:mc-1.21.11:build` as separate invocations rather than in one combined invocation.
