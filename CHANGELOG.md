# Changelog

## [1.0.0] - 2026-12-04
### Added
- Independent Fabric client mod **ProfileX** for **Minecraft 1.21** and **Minecraft 1.21.11**.
- Entry points via Minecraft **Options → Profiles...** (via Fabric Screen API) and optional **Mod Menu → Configure**; zero new keybindings registered.
- Versioned UUID-keyed JSON profile storage (`schemaVersion: 1`) with atomic writes, `.bak`/`.tmp` recovery, unknown-field preservation, and schema v0→v1 migration.
- Registry-driven capture and restoration of vanilla Video, Gameplay, Audio, Accessibility, existing KeyBindings (`allKeys`), and ordered Resource Packs.
- Transactional apply engine with selective category application, change preview, keybind conflict detection, missing resource pack handling, SHA-256 verified pre-apply backups, rollback on failure, and interrupted-transaction recovery.
- Profile manager UI with search, filters, sorting, active-profile drift indicator, side-by-side profile comparison, starter templates, backup manager, and validated `.profilex.zip`/`.profilex.json` import/export.
- Optional verified `IrisShaderAdapter` using `IrisApi` v0 toggle API when Iris is installed.
