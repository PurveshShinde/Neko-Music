# NekoMusic — Release & Signing Guide

This guide documents how NekoMusic manages its permanent Android production signing key, GitHub Actions release automation, and the one-time signing-key migration release.

---

## 1. Initial Setup

### Local Keystore Location
Keep your permanent production keystore outside the Git repository:
- **Path:** `C:\Users\Purvesh\.android\neko-release.keystore`
- **Alias:** `neko-release`
- **Expected SHA-256 Certificate Fingerprint:**
  `ea5558922b7c6abf6cda9398598d2f2f9b13239568d7c5e113cecbc4be832948`

Local Gradle builds read signing coordinates from `local.properties` (which is gitignored in `.gitignore`):
```properties
release.keystore.path=C\:/Users/Purvesh/.android/neko-release.keystore
release.store.password=<your-store-password>
release.key.alias=neko-release
release.key.password=<your-key-password>
```

### Protect and Back Up the Keystore
**GitHub Secrets must never be your only copy.** Store an encrypted offline backup of:
1. `neko-release.keystore`
2. Store password, key alias, and key password

Recommended: keep a copy inside a password manager (e.g., Bitwarden/1Password secure attachment) and/or an encrypted USB drive stored offline.

### Verify the Local Keystore Fingerprint (PowerShell)
```powershell
& "C:\Program Files\Java\jdk-21.0.12.1\bin\keytool.exe" -list -v `
  -keystore "$env:USERPROFILE\.android\neko-release.keystore" `
  -alias neko-release | Select-String "SHA256:"
```
Confirm the SHA-256 digest matches:
`EA:55:58:92:2B:7C:6A:BF:6C:DA:93:98:59:8D:2F:2F:9B:13:23:95:68:D7:C5:E1:13:CE:CB:C4:BE:83:29:48`

### Configure GitHub Actions Secrets
The release workflow (`.github/workflows/release.yml`) and CI workflow (`.github/workflows/android-build.yml`) require four repository secrets:
- `KEYSTORE_BASE64`
- `STORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

#### Option A — Using GitHub CLI (`gh secret set`) without printing secrets
```powershell
# 1. Encode keystore directly to clipboard or pipe to gh without printing it
$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\.android\neko-release.keystore"))
$b64 | gh secret set KEYSTORE_BASE64 --repo PurveshShinde/Neko-Music
Remove-Variable b64

# 2. Set alias and passwords interactively (input is masked)
gh secret set KEY_ALIAS --repo PurveshShinde/Neko-Music --body "neko-release"
gh secret set STORE_PASSWORD --repo PurveshShinde/Neko-Music
gh secret set KEY_PASSWORD --repo PurveshShinde/Neko-Music
```

#### Option B — Using GitHub Web UI
1. Copy the Base64 keystore directly to the Windows clipboard without displaying it:
   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\.android\neko-release.keystore")) | Set-Clipboard
   ```
2. Open **GitHub → PurveshShinde/Neko-Music → Settings → Secrets and variables → Actions → New repository secret**.
3. Create `KEYSTORE_BASE64` by pasting from clipboard, then clear your clipboard:
   ```powershell
   Set-Clipboard -Value ""
   ```
4. Create `KEY_ALIAS` (`neko-release`), `STORE_PASSWORD`, and `KEY_PASSWORD`.

### Verify Secrets Without Exposing Values
```powershell
gh secret list --repo PurveshShinde/Neko-Music
```
Confirm all four secret names (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) appear in the list.

### Run a Test Production Build Locally
```powershell
.\gradlew.bat :app:assembleArm64FossRelease --console=plain
```
Verify the resulting APK's signing certificate fingerprint:
```powershell
$apksigner = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools\*\apksigner.bat" | Sort-Object FullName | Select-Object -Last 1 -ExpandProperty FullName
& $apksigner verify --print-certs "app\build\outputs\apk\arm64Foss\release\app-arm64-foss-release.apk"
```

---

## 2. Publishing a Release

### Step 1: Update Application Version
Edit `app/build.gradle.kts` (`defaultConfig`):
- Increment `versionCode` (e.g. `5` → `6`).
- Update `versionName` (e.g. `"0.0.5"` → `"0.0.6"`).
- Update `CHANGELOG.md` if applicable.

### Step 2: Configure Release Notes Template
The workflow `.github/workflows/release.yml` reads `.github/release-notes/release.config`:
- If `MANUAL_MIGRATION=true`, it uses `.github/release-notes/migration-template.md` (which includes `<!-- NEKO_MANUAL_MIGRATION_REQUIRED -->` and the one-time migration instructions).
- If `MANUAL_MIGRATION=false`, it uses `.github/release-notes/standard-template.md`.

### Step 3: Commit, Tag, and Push
```powershell
git add app/build.gradle.kts CHANGELOG.md .github/release-notes/
git commit -m "chore: bump version to v0.0.6"
git push origin main

git tag v0.0.6
git push origin v0.0.6
```

### Step 4: Monitor GitHub Actions
When a `v*.*.*` tag is pushed, `.github/workflows/release.yml` (`Release Build and Publish`):
1. Validates all four signing secrets exist (aborts immediately if any is missing).
2. Runs unit tests (`:core:testDebugUnitTest`, `:lyrics:testDebugUnitTest`, `:app:testArm64FossDebugUnitTest`).
3. Decodes `KEYSTORE_BASE64` into `$RUNNER_TEMP/keystore/neko-release.keystore`.
4. Builds `:app:assembleArm64FossRelease` and `:app:assembleUniversalFossRelease`.
5. Verifies both APKs with `apksigner` against `ea5558922b7c6abf6cda9398598d2f2f9b13239568d7c5e113cecbc4be832948` (blocks publication on mismatch).
6. Deletes `$RUNNER_TEMP/keystore` (`if: always()`).
7. Creates the GitHub Release and attaches `nekomusic-<tag>-arm64.apk` and `nekomusic-<tag>-universal.apk`.

Check status in the browser under **Actions → Release Build and Publish**, or via CLI:
```powershell
gh run list --workflow=release.yml --repo PurveshShinde/Neko-Music
gh release view v0.0.6 --repo PurveshShinde/Neko-Music
```

---

## 3. One-Time Migration Release (v0.0.6)

1. Ensure `.github/release-notes/release.config` contains:
   ```ini
   MANUAL_MIGRATION=true
   ```
2. Update `app/build.gradle.kts` (`versionCode = 6`, `versionName = "0.0.6"`), commit, tag `v0.0.6`, and push.
3. Verify on GitHub Releases that the `v0.0.6` release body contains `<!-- NEKO_MANUAL_MIGRATION_REQUIRED -->` and the **Important: One-Time Manual Update Required** notice.
4. **Verify migration behavior on a device running v0.0.5:**
   - Open v0.0.5 (or a build with `versionCode < 6`): the app detects `<!-- NEKO_MANUAL_MIGRATION_REQUIRED -->` and displays the **One-Time Manual Update Required** dialog without starting in-app APK download/install.
   - Tapping **Dismiss** closes it; it can be reopened anytime from **Settings → App Updates**.
   - Tapping **Backup & Restore** opens the backup screen to export a `.backup` file.
   - Tapping **Open Release** opens the GitHub Release page in the browser.
   - Uninstall v0.0.5, install `nekomusic-v0.0.6-arm64.apk`, open NekoMusic, and restore the `.backup` file via **Settings → Backup & Restore**.

---

## 4. Future Releases (v0.0.7 and Later)

1. Set `.github/release-notes/release.config` to:
   ```ini
   MANUAL_MIGRATION=false
   ```
2. Commit that change before (or with) the next version bump (`versionCode = 7`, `versionName = "0.0.7"`).
3. Push the new tag (e.g. `git tag v0.0.7 && git push origin v0.0.7`).
4. Because the new release notes use `.github/release-notes/standard-template.md` (without `<!-- NEKO_MANUAL_MIGRATION_REQUIRED -->`), existing users on `v0.0.6+` will automatically receive the normal in-app APK download and installation flow.
