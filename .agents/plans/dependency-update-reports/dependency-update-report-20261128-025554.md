---
name: Dependency Update Report 2026-11-28 02:55:01
status: Completed
generated_by: dependency-updates skill
---

# Dependency Update Report

Generated on `2026-11-28T02:55:01`.

## Repository dependency surfaces

- **Gradle / Kotlin Multiplatform:** `sharedLib`, `composeApp`, `cliApp`, `androidApp`, `watchApp` share `gradle/libs.versions.toml`
- **npm:** `website`, `composeApp/src/wasmJsMain/typescript`
- **Apple native wrappers:** `iosApp` contains Xcode project/workspace files but currently no `Podfile`, `Podfile.lock`, `Package.swift`, or `Package.resolved`
- **Ignore for dependency audits:** `kotlin-js-store/*.yarn.lock` exist without nearby `package.json`, so they are not first-class source package manifests
- **CocoaPods detected now:** no

## Gradle / Kotlin dependency surface

- Modules sharing the central version catalog: `sharedLib`, `composeApp`, `cliApp`, `androidApp`, `watchApp`
- Primary audit source: `gradle/libs.versions.toml`
- Audit command: `./gradlew refreshVersions`
- This repo currently keeps dependency versions in the version catalog; `versions.properties` is effectively only refreshVersions metadata.

### Stable catalog update candidates

| Key | Current | Recommended stable | Latest seen | Notes |
| --- | --- | --- | --- | --- |
| agp | 9.2.1 | 9.5.3 | 9.6.0-alpha07 | newer pre-release available |
| androidx-activity | 1.13.0 | — | 1.14.0-alpha03 | pre-release only |
| androidx-fragment | 1.8.9 | 1.9.1 | 1.9.1 |  |
| androidx-lifecycle | 2.10.0 | 2.11.0 | 2.11.0 |  |
| androidx-navigation | 2.9.2 | 2.10.0 | 2.10.0 |  |
| biometric | 1.1.0 | — | 1.4.0-rc01 | pre-release only |
| composeMultiplatform | 1.11.0 | 1.12.2 | 1.13.0-rc01 | newer pre-release available |
| composePwa | 0.6.1 | 0.7.0 | 0.7.0 |  |
| material3 | 1.10.0-alpha05 | — | 1.13.0-rc01 | pre-release only |
| kotlin | 2.3.21 | 2.4.21 | 2.5.0-RC2 | newer pre-release available |
| ktor | 3.5.0 | 3.6.2 | 3.6.2 |  |
| kotlinx-io | 0.9.0 | 0.9.3 | 0.9.3 |  |
| kotlinStdlib | 2.3.21 | 2.4.21 | 2.5.0-RC2 | newer pre-release available |
| kotlinx-browser | 0.5.0 | 0.6.1 | 0.6.1 |  |
| kotlinx-serialization | 1.11.0 | 1.13.0 | 1.13.0 |  |
| koin-bom | 4.2.1 | 4.2.2 | 4.3.0-Beta1 | newer pre-release available |
| clikt | 5.1.0 | 5.2.1 | 5.2.1 |  |
| dokka | 2.2.0 | 2.3.0 | 2.3.0 |  |
| mordant | 3.0.2 | 3.1.1 | 3.1.1 |  |
| kover | 0.9.8 | 0.9.11 | 0.9.11 |  |
| playServicesAuth | 21.6.0 | 22.0.0 | 22.0.0 |  |
| composeBom | 2026.05.01 | 2026.11.01 | 2026.11.01 |  |
| kscan | 0.9.2 | 0.10.0 | 0.10.0 |  |
| filekit | 0.14.1 | 0.17.1 | 0.17.1 |  |
| qrose | 1.1.2 | 1.3.1 | 1.3.1 |  |
| jna | 5.18.1 | 5.19.1 | 5.19.1 |  |
| composeMaterial | 1.6.2 | 1.7.2 | 1.8.0-alpha04 | newer pre-release available |
| composeFoundation | 1.6.2 | 1.7.2 | 1.8.0-alpha04 | newer pre-release available |
| androidxWork | 2.11.2 | 2.12.0 | 2.12.0 |  |

### Hardcoded settings plugins to review manually

| Plugin | Pinned version |
| --- | --- |
| org.gradle.toolchains.foojay-resolver-convention | 1.0.0 |
| de.fayard.refreshVersions | 0.60.6 |

### Gradle wrapper suggestions from refreshVersions

- `./gradlew wrapper --gradle-version 9.9.3`

## npm dependency surface

- npm projects in this repo: `website`, `composeApp/src/wasmJsMain/typescript`
- Audit command per project: `npm outdated --json`

### Direct dependency update candidates

| Project | Package | Type | Current | Wanted | Latest |
| --- | --- | --- | --- | --- | --- |
| website | @fortawesome/fontawesome-free | dependency | 7.2.0 | 7.3.1 | 7.3.1 |
| website | @tailwindcss/typography | dependency | — | 0.5.20 | 0.5.20 |
| website | @tailwindcss/vite | dependency | 4.2.2 | 4.3.5 | 4.3.5 |
| website | @types/node | devDependency | 24.12.0 | 25.9.12 | 26.6.11 |
| website | @unhead/vue | dependency | 2.1.12 | 2.1.19 | 3.5.3 |
| website | @vitejs/plugin-vue | devDependency | 6.0.5 | 6.0.11 | 6.0.11 |
| website | marked | devDependency | 17.0.5 | 18.3.0 | 18.3.0 |
| website | mermaid | dependency | 11.13.0 | 11.17.2 | 12.4.0 |
| website | tailwindcss | dependency | 4.2.2 | 4.3.5 | 4.3.5 |
| website | typescript | devDependency | 5.9.3 | 6.0.3 | 7.0.2 |
| website | vite | devDependency | 8.0.3 | 8.4.0 | 8.4.0 |
| website | vue | dependency | 3.5.31 | 3.5.46 | 3.5.46 |
| website | vue-router | dependency | 4.6.4 | 5.5.3 | 5.5.3 |
| website | vue-tsc | devDependency | 3.2.6 | 3.3.14 | 3.3.14 |
| composeApp/src/wasmJsMain/typescript | tslib | dependency | 2.8.1 | 2.8.1 | 2.9.1 |
| composeApp/src/wasmJsMain/typescript | typescript | devDependency | 5.9.2 | 6.0.3 | 7.0.2 |

## CocoaPods dependency surface

- No `Podfile` was found in this repository.
- `iosApp` currently uses Gradle-built `TwoFacUIKit` / `TwoFacKit` frameworks instead of CocoaPods-managed dependencies.
- Keep this script so future native iOS pods can be audited with `pod outdated --no-repo-update`.

## Validation commands after any future upgrade

- Root baseline: `./gradlew check`
- Shared/core regression: `./gradlew :sharedLib:allTests :cliApp:allTests`
- Compose/Desktop/Web regression: `./gradlew :composeApp:desktopTest :composeApp:wasmJsBrowserTest :composeApp:checkXcodeProjectConfiguration`
- Android wrappers: `./gradlew :androidApp:testDebugUnitTest :watchApp:testDebugUnitTest`
- Apple framework smoke build: `./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64 :sharedLib:linkDebugFrameworkIosSimulatorArm64`
- Website build: `cd website && npm run build`
- Wasm TypeScript interop build: `cd composeApp/src/wasmJsMain/typescript && npm run build`
- Optional UI/E2E follow-up: see `.agents/skills/ui-testing/SKILL.md`
