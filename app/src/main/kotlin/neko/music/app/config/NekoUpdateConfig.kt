package neko.music.app.config

/**
 * Central update and repository configuration for Neko Music.
 *
 * To connect your own update releases:
 * 1. Replace [GITHUB_OWNER] with your GitHub username or organization.
 * 2. Replace [GITHUB_REPO] with your GitHub repository name.
 * 3. Ensure your releases publish an APK asset named "nekomusic.apk" (or matching [releaseApkName])
 *    and optionally a "changelog.json".
 */
object NekoUpdateConfig {
  const val GITHUB_OWNER = "PurveshShinde"
  const val GITHUB_REPO = "Neko-Music"

  const val DEVELOPER_GITHUB_PROFILE_URL = "https://github.com/PurveshShinde"
  const val DEVELOPER_WEBSITE_URL = "https://purveshshinde.vercel.app/"

  /**
   * Evaluates true only when valid user/repo coordinates are provided.
   * While false:
   * - Startup auto-update checking is completely disabled.
   * - No background network requests are sent to GitHub or Echo Music.
   * - No false update dialogs or update notifications will appear.
   * - Manual update checking screens gracefully report that the update repository is not yet configured.
   */
  val isConfigured: Boolean
    get() = GITHUB_OWNER != "NEKO_USERNAME" &&
            GITHUB_REPO != "NEKO_REPOSITORY" &&
            GITHUB_OWNER.isNotBlank() &&
            GITHUB_REPO.isNotBlank()

  val REPOSITORY_URL: String
    get() = if (isConfigured) "https://github.com/$GITHUB_OWNER/$GITHUB_REPO" else ""

  val LATEST_RELEASE_API_URL: String
    get() = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

  val ALL_RELEASES_API_URL: String
    get() = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases"

  val COMMITS_API_URL: String
    get() = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/commits?branch=main&per_page=50"

  val SERVER_JSON_URL: String
    get() = "https://raw.githubusercontent.com/$GITHUB_OWNER/$GITHUB_REPO/refs/heads/main/app/server.json"

  const val MANUAL_MIGRATION_MARKER = "<!-- NEKO_MANUAL_MIGRATION_REQUIRED -->"
  const val MANUAL_MIGRATION_ALT_MARKER = "[NEKO_MANUAL_MIGRATION]"

  fun releaseApkUrl(version: String): String =
    "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/download/$version/nekomusic.apk"

  fun releasePageUrl(tag: String): String =
    if (isConfigured && tag.isNotBlank()) "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/tag/$tag"
    else if (isConfigured) "$REPOSITORY_URL/releases"
    else ""

  fun changelogUrl(tag: String): String =
    "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/download/$tag/changelog.json"

  /**
   * Determines whether a GitHub Release requires a one-time manual migration (uninstall + reinstall)
   * due to a signing key rotation rather than an in-place APK update.
   *
   * Detection is explicit and not tied to hardcoded version numbers:
   * - `manualMigrationFromChangelog` (`"manual_migration": true` in changelog.json), or
   * - Explicit marker `<!-- NEKO_MANUAL_MIGRATION_REQUIRED -->` or `[NEKO_MANUAL_MIGRATION]` in release body.
   */
  fun requiresManualMigration(
    releaseBody: String?,
    manualMigrationFromChangelog: Boolean = false,
  ): Boolean {
    if (manualMigrationFromChangelog) return true
    if (releaseBody.isNullOrBlank()) return false
    return releaseBody.contains(MANUAL_MIGRATION_MARKER, ignoreCase = true) ||
      releaseBody.contains(MANUAL_MIGRATION_ALT_MARKER, ignoreCase = true)
  }

  /**
   * Evaluates whether an update dialog should be automatically surfaced on startup for [latestVersion],
   * taking into account version comparison and previously dismissed versions.
   */
  fun shouldShowUpdatePrompt(
    currentVersion: String,
    latestVersion: String,
    dismissedVersion: String,
  ): Boolean {
    if (!isNewerVersion(currentVersion, latestVersion)) return false
    val cleanLatest = latestVersion.removePrefix("v").removePrefix("b").trim()
    val cleanDismissed = dismissedVersion.removePrefix("v").removePrefix("b").trim()
    return cleanLatest != cleanDismissed
  }

  /**
   * Correctly compares versions (semantic or dotted integers).
   * Returns true only if [remoteVersion] is strictly newer than [currentVersion].
   */
  fun isNewerVersion(currentVersion: String, remoteVersion: String): Boolean {
    val cleanCurrent = currentVersion.removePrefix("v").removePrefix("b").trim()
    val cleanRemote = remoteVersion.removePrefix("v").removePrefix("b").trim()
    if (cleanCurrent == cleanRemote) return false

    val currentParts = cleanCurrent.split(".", "-").mapNotNull { it.toIntOrNull() }
    val remoteParts = cleanRemote.split(".", "-").mapNotNull { it.toIntOrNull() }

    val length = maxOf(currentParts.size, remoteParts.size)
    for (i in 0 until length) {
      val c = currentParts.getOrElse(i) { 0 }
      val r = remoteParts.getOrElse(i) { 0 }
      if (r > c) return true
      if (r < c) return false
    }
    return false
  }
}

