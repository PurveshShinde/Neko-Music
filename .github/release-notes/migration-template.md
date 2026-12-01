<!-- NEKO_MANUAL_MIGRATION_REQUIRED -->
## Important: One-Time Manual Update Required

Due to an unexpected technical issue involving our previous application signing key, this release cannot be installed as a normal update over existing NekoMusic installations.

Before installing this release:

1. Open your currently installed NekoMusic application.
2. Go to Settings → Backup & Restore.
3. Create a backup and save the `.backup` file somewhere safe.
4. Uninstall your existing NekoMusic installation.
5. Download and install the latest APK from this GitHub Release.
6. Open NekoMusic and restore your backup.

Important:
- Do not uninstall the existing application before creating your backup.
- Keep your backup safe until restoration has been completed successfully.
- This is a one-time migration. Future updates should install normally.

We sincerely apologize for the inconvenience and appreciate your continued support.

---

### What's Changed
- Replaced Music Recognition with a dedicated **Podcasts** tab combining your followed shows, Continue Listening progress, new episodes, and personalized podcast recommendations.
- Added one-time signing key migration notice and automated GitHub Release workflow.

### Downloads
- `nekomusic-{{TAG}}-arm64.apk` — Recommended for most modern Android devices (`arm64-v8a`).
- `nekomusic-{{TAG}}-universal.apk` — Universal APK for all supported architectures.
