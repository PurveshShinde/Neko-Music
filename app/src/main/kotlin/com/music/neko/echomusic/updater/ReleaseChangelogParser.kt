package neko.music.app.echomusic.updater

import neko.music.app.ui.utils.parseMarkdownToSections

/**
 * Verified contributor entry parsed from release notes or GitHub release metadata.
 */
data class ReleaseContributor(
  val username: String,
  val description: String,
  val profileUrl: String = "https://github.com/$username",
)

/**
 * Centralized, version-aware release metadata shared by:
 * - Pre-update [UpdateAvailableDialog]
 * - Post-update [WhatsNewDialog]
 * - Settings -> About -> Release History
 */
data class CategorizedReleaseNotes(
  val version: String,
  val introduction: String? = null,
  val highlights: List<String> = emptyList(),
  val playback: List<String> = emptyList(),
  val interfaceUi: List<String> = emptyList(),
  val performance: List<String> = emptyList(),
  val bugFixes: List<String> = emptyList(),
  val internalChanges: List<String> = emptyList(),
  val addedRemoved: List<String> = emptyList(),
  val otherChanges: List<String> = emptyList(),
  val contributors: List<ReleaseContributor> = emptyList(),
  val releaseUrl: String = "",
  val publishedAt: String = "",
) {
  /** Pre-update category order (empty categories omitted). */
  fun toPreUpdateSections(): List<ChangelogSection> =
    listOfNotNull(
      highlights.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Highlights", it) },
      playback.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Playback", it) },
      interfaceUi.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Interface / UI", it) },
      performance.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Performance", it) },
      bugFixes.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Bug Fixes", it) },
      internalChanges.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Internal Changes", it) },
      (addedRemoved + otherChanges).takeIf { it.isNotEmpty() }?.let {
        ChangelogSection("Other Changes", it)
      },
    )

  /** Post-update category order (empty categories omitted). */
  fun toPostUpdateSections(): List<ChangelogSection> =
    listOfNotNull(
      highlights.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Highlights", it) },
      interfaceUi.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Interface / UI", it) },
      playback.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Playback", it) },
      performance.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Performance", it) },
      bugFixes.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Bug Fixes", it) },
      internalChanges.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Internal Changes", it) },
      addedRemoved.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Added / Removed", it) },
      otherChanges.takeIf { it.isNotEmpty() }?.let { ChangelogSection("Other Improvements", it) },
    )

  fun hasContent(): Boolean =
    !introduction.isNullOrBlank() ||
      toPreUpdateSections().isNotEmpty() ||
      contributors.isNotEmpty()
}

private enum class ReleaseCategory {
  HIGHLIGHTS,
  PLAYBACK,
  INTERFACE_UI,
  PERFORMANCE,
  BUG_FIXES,
  INTERNAL,
  ADDED_REMOVED,
  OTHER,
  CONTRIBUTORS,
}

private fun classifyHeading(title: String): ReleaseCategory {
  val t = title.trim().lowercase()
  return when {
    t.contains("highlight") -> ReleaseCategory.HIGHLIGHTS
    t.contains("playback") || t.contains("audio") || t.contains("player") ->
      ReleaseCategory.PLAYBACK
    t.contains("interface") || t.contains("ui") || t.contains("design") ->
      ReleaseCategory.INTERFACE_UI
    t.contains("performance") || t.contains("speed") || t.contains("optimiz") ->
      ReleaseCategory.PERFORMANCE
    t.contains("fix") || t.contains("bug") -> ReleaseCategory.BUG_FIXES
    t.contains("internal") || t.contains("technical") || t.contains("refactor") ->
      ReleaseCategory.INTERNAL
    t.contains("added") ||
      t.contains("removed") ||
      t.contains("deprecat") ||
      t.contains("replaced") -> ReleaseCategory.ADDED_REMOVED
    t.contains("contributor") || t.contains("credit") -> ReleaseCategory.CONTRIBUTORS
    else -> ReleaseCategory.OTHER
  }
}

private val CONTRIBUTOR_REGEX =
  Regex("^@([A-Za-z0-9-]+)\\s*[:\\-–—]\\s*(.+)$")

internal fun parseContributorLine(raw: String): ReleaseContributor? {
  val cleaned = raw.replace("**", "").trim()
  val match = CONTRIBUTOR_REGEX.matchEntire(cleaned) ?: return null
  val username = match.groupValues[1].trim()
  val desc = match.groupValues[2].trim()
  if (username.isBlank() || desc.isBlank()) return null
  return ReleaseContributor(username = username, description = desc)
}

/**
 * Parses markdown or pre-parsed [ChangelogSection]s into a [CategorizedReleaseNotes] instance.
 * Never fabricates contributors or categories: empty categories are left empty so callers omit them.
 */
fun buildCategorizedReleaseNotes(
  version: String,
  description: String?,
  sections: List<ChangelogSection>,
  releaseUrl: String = "",
  publishedAt: String = "",
): CategorizedReleaseNotes {
  val highlights = mutableListOf<String>()
  val playback = mutableListOf<String>()
  val interfaceUi = mutableListOf<String>()
  val performance = mutableListOf<String>()
  val bugFixes = mutableListOf<String>()
  val internalChanges = mutableListOf<String>()
  val addedRemoved = mutableListOf<String>()
  val otherChanges = mutableListOf<String>()
  val contributors = mutableListOf<ReleaseContributor>()

  sections.forEach { section ->
    if (section.title.equals("Downloads", ignoreCase = true)) return@forEach
    val category = classifyHeading(section.title)
    section.items.forEach { rawItem ->
      val item = rawItem.trim()
      if (item.isBlank()) return@forEach
      if (category == ReleaseCategory.CONTRIBUTORS) {
        parseContributorLine(item)?.let { contributors.add(it) }
          ?: otherChanges.add(item)
      } else {
        when (category) {
          ReleaseCategory.HIGHLIGHTS -> highlights.add(item)
          ReleaseCategory.PLAYBACK -> playback.add(item)
          ReleaseCategory.INTERFACE_UI -> interfaceUi.add(item)
          ReleaseCategory.PERFORMANCE -> performance.add(item)
          ReleaseCategory.BUG_FIXES -> bugFixes.add(item)
          ReleaseCategory.INTERNAL -> internalChanges.add(item)
          ReleaseCategory.ADDED_REMOVED -> addedRemoved.add(item)
          ReleaseCategory.OTHER -> otherChanges.add(item)
          ReleaseCategory.CONTRIBUTORS -> Unit
        }
      }
    }
  }

  return CategorizedReleaseNotes(
    version = version,
    introduction = description?.trim()?.takeIf { it.isNotBlank() },
    highlights = highlights,
    playback = playback,
    interfaceUi = interfaceUi,
    performance = performance,
    bugFixes = bugFixes,
    internalChanges = internalChanges,
    addedRemoved = addedRemoved,
    otherChanges = otherChanges,
    contributors = contributors.distinctBy { it.username.lowercase() to it.description },
    releaseUrl = releaseUrl,
    publishedAt = publishedAt,
  )
}

/**
 * Splits a full `CHANGELOG.md` document into per-version [CategorizedReleaseNotes] entries
 * for Release History and offline/fallback lookup.
 */
fun parseAllChangelogVersions(markdown: String): List<CategorizedReleaseNotes> {
  val lines = markdown.lines()
  val headerRegex = Regex("^##\\s+\\[?v?([^\\]\\s]+)\\]?(?:\\s*-\\s*(.*))?$", RegexOption.IGNORE_CASE)
  val results = mutableListOf<CategorizedReleaseNotes>()

  var currentVersion: String? = null
  var currentDate = ""
  val buffer = mutableListOf<String>()

  fun flush() {
    val ver = currentVersion ?: return
    val body = buffer.joinToString("\n").trim()
    if (body.isNotBlank()) {
      val (desc, secs) = parseMarkdownToSections(body)
      results.add(
        buildCategorizedReleaseNotes(
          version = ver,
          description = desc ?: body.takeIf { secs.isEmpty() },
          sections = secs,
          publishedAt = currentDate,
        )
      )
    }
    buffer.clear()
  }

  for (line in lines) {
    val trimmed = line.trim()
    val match = headerRegex.matchEntire(trimmed)
    if (match != null) {
      flush()
      currentVersion = match.groupValues[1].trim()
      currentDate = match.groupValues[2].trim()
    } else if (currentVersion != null && trimmed != "---") {
      buffer.add(line)
    }
  }
  flush()
  return results
}
