# ProfileX Features

## Core Profile Management
- **Save Current Settings as Profile:** Captures supported Video, Controls, Gameplay, Audio, Accessibility, Resource Packs, and active Mod Integrations.
- **Blank Profiles & Starter Templates:** Create profiles from scratch or from labeled suggested starter templates (`PvP Clarity`, `Low-End Performance`, `Building & Scenic`, `Recording & Streaming`).
- **Full Metadata:** Name, description, category, comma-separated tags, notes, favorite toggle, creation/modification/last-applied timestamps.
- **Duplicate Name Support:** Profiles are identified by UUID (`profiles/<uuid>.json`); duplicate names never overwrite each other.
- **Search, Filter & Sort:** Search by name/description/category/tag; filter by All, Favorites, Recent, or Category; sort by Favorites First, Name A–Z, Recently Modified, or Recently Used.
- **Active Profile Indicator:** Distinguishes **Exact Match** vs **Modified since apply** by comparing live game settings against the last-applied profile.

## Safe Preview, Apply & Rollback
- **Change Preview:** Displays `Current -> Target`, category, and operational requirement (`Immediate`, `Screen Transition`, `Resource Reload`, `Display Reinit`, `Restart Required`).
- **Selective Category Application:** Apply any subset of categories (e.g., Audio only, Controls only, Resource Packs only) while leaving other categories untouched.
- **Keybinding Conflict Detection:** Detects overlapping bindings in the target profile + current bindings without silently unbinding keys.
- **Resource Pack Safety:** Preserves pack priority order, detects missing packs before applying, protects required/vanilla/server packs, and runs asynchronous resource reloads via Minecraft's `reloadResources()`.
- **Pre-Apply Backups & Rollback:** Automatically captures a SHA-256 verified backup before applying; attempts rollback on critical failure; provides a 1-click **Restore Pre-Apply Backup** / **Undo Apply** button.
- **Crash Recovery:** Writes a `pending-apply.json` transaction journal during apply and prompts to recover on startup if an apply was interrupted.

## Comparison, Import/Export & Backups
- **Side-by-Side Comparison:** Compare any two profiles across all categories or differences only.
- **Portable Import/Export:** Export `.profilex.zip` (manifest + SHA-256 + profile) and `.profilex.json`; validated import with size limits, path-traversal/zip-slip rejection, executable extension blocking, collision resolution (`Import as New`, `Replace Existing`, `Cancel`), and compatibility reports.
- **Backup Manager:** View all backups with SHA-256 integrity verification (`VERIFIED` vs `CORRUPT`), create manual backups, restore any verified backup, and enforce bounded retention while never deleting the only valid backup.
