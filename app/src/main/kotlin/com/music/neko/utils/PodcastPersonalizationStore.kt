package neko.music.app.utils

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight SharedPreferences-backed store for podcast feed customization and recommendation
 * feedback (separate from Continue Listening's dismiss state in [PodcastProgress]).
 */
object PodcastPersonalizationStore {
  private const val PREFS_NAME = "podcast_personalization"
  private const val KEY_LIKED_IDS = "liked_ids"
  private const val KEY_LIKED_CREATORS = "liked_creators"
  private const val KEY_NOT_INTERESTED_IDS = "not_interested_ids"
  private const val KEY_BLOCKED_CREATORS = "blocked_creators"
  private const val KEY_PINNED_CATEGORIES = "pinned_categories"
  private const val KEY_HIDDEN_SECTIONS = "hidden_sections"
  private const val KEY_SECTION_ORDER = "section_order"

  const val SECTION_CONTINUE_LISTENING = "continue_listening"
  const val SECTION_MADE_FOR_YOU = "made_for_you"
  const val SECTION_BECAUSE_YOU_LISTEN = "because_you_listen"
  const val SECTION_TOP_CATEGORIES = "top_categories"
  const val SECTION_NEW_EPISODES = "new_episodes"
  const val SECTION_YOUR_PODCASTS = "your_podcasts"
  const val SECTION_CATEGORIES = "categories"

  val DEFAULT_SECTION_ORDER =
    listOf(
      SECTION_CONTINUE_LISTENING,
      SECTION_MADE_FOR_YOU,
      SECTION_BECAUSE_YOU_LISTEN,
      SECTION_TOP_CATEGORIES,
      SECTION_NEW_EPISODES,
      SECTION_YOUR_PODCASTS,
      SECTION_CATEGORIES,
    )

  private val prefs by lazy {
    AppContextHolder.appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  }

  private val _likedIds = MutableStateFlow(prefs.getStringSet(KEY_LIKED_IDS, null).orEmpty().toSet())
  val likedIds: StateFlow<Set<String>> = _likedIds.asStateFlow()

  private val _likedCreatorIds =
    MutableStateFlow(prefs.getStringSet(KEY_LIKED_CREATORS, null).orEmpty().toSet())
  val likedCreatorIds: StateFlow<Set<String>> = _likedCreatorIds.asStateFlow()

  private val _notInterestedIds =
    MutableStateFlow(prefs.getStringSet(KEY_NOT_INTERESTED_IDS, null).orEmpty().toSet())
  val notInterestedIds: StateFlow<Set<String>> = _notInterestedIds.asStateFlow()

  private val _blockedCreatorIds =
    MutableStateFlow(prefs.getStringSet(KEY_BLOCKED_CREATORS, null).orEmpty().toSet())
  val blockedCreatorIds: StateFlow<Set<String>> = _blockedCreatorIds.asStateFlow()

  private val _pinnedCategories =
    MutableStateFlow(prefs.getStringSet(KEY_PINNED_CATEGORIES, null).orEmpty().toSet())
  val pinnedCategories: StateFlow<Set<String>> = _pinnedCategories.asStateFlow()

  private val _hiddenSections =
    MutableStateFlow(prefs.getStringSet(KEY_HIDDEN_SECTIONS, null).orEmpty().toSet())
  val hiddenSections: StateFlow<Set<String>> = _hiddenSections.asStateFlow()

  private val _sectionOrder = MutableStateFlow(loadSectionOrder())
  val sectionOrder: StateFlow<List<String>> = _sectionOrder.asStateFlow()

  private fun loadSectionOrder(): List<String> {
    val raw = prefs.getString(KEY_SECTION_ORDER, null) ?: return DEFAULT_SECTION_ORDER
    val saved = raw.split(",").filter { it.isNotBlank() }
    val missing = DEFAULT_SECTION_ORDER.filterNot { it in saved }
    return (saved.filter { it in DEFAULT_SECTION_ORDER } + missing)
  }

  fun toggleLike(id: String) {
    val updated =
      if (id in _likedIds.value) _likedIds.value - id else _likedIds.value + id
    _likedIds.value = updated
    prefs.edit { putStringSet(KEY_LIKED_IDS, updated) }
    if (id in updated && id in _notInterestedIds.value) {
      val cleaned = _notInterestedIds.value - id
      _notInterestedIds.value = cleaned
      prefs.edit { putStringSet(KEY_NOT_INTERESTED_IDS, cleaned) }
    }
  }

  fun markNotInterested(id: String) {
    val updated = _notInterestedIds.value + id
    _notInterestedIds.value = updated
    prefs.edit { putStringSet(KEY_NOT_INTERESTED_IDS, updated) }
    if (id in _likedIds.value) {
      val cleaned = _likedIds.value - id
      _likedIds.value = cleaned
      prefs.edit { putStringSet(KEY_LIKED_IDS, cleaned) }
    }
  }

  fun removeNotInterested(id: String) {
    val updated = _notInterestedIds.value - id
    _notInterestedIds.value = updated
    prefs.edit { putStringSet(KEY_NOT_INTERESTED_IDS, updated) }
  }

  fun blockCreator(creatorIdOrName: String) {
    if (creatorIdOrName.isBlank()) return
    val updated = _blockedCreatorIds.value + creatorIdOrName
    _blockedCreatorIds.value = updated
    prefs.edit { putStringSet(KEY_BLOCKED_CREATORS, updated) }
  }

  fun likeCreator(creatorIdOrName: String) {
    if (creatorIdOrName.isBlank()) return
    val updated = _likedCreatorIds.value + creatorIdOrName
    _likedCreatorIds.value = updated
    prefs.edit { putStringSet(KEY_LIKED_CREATORS, updated) }
  }

  fun unlikeCreator(creatorIdOrName: String) {
    val updated = _likedCreatorIds.value - creatorIdOrName
    _likedCreatorIds.value = updated
    prefs.edit { putStringSet(KEY_LIKED_CREATORS, updated) }
  }

  fun unblockCreator(creatorIdOrName: String) {
    val updated = _blockedCreatorIds.value - creatorIdOrName
    _blockedCreatorIds.value = updated
    prefs.edit { putStringSet(KEY_BLOCKED_CREATORS, updated) }
  }

  fun togglePinCategory(category: String) {
    val updated =
      if (category in _pinnedCategories.value) _pinnedCategories.value - category
      else _pinnedCategories.value + category
    _pinnedCategories.value = updated
    prefs.edit { putStringSet(KEY_PINNED_CATEGORIES, updated) }
  }

  fun toggleSectionVisibility(sectionKey: String) {
    val updated =
      if (sectionKey in _hiddenSections.value) _hiddenSections.value - sectionKey
      else _hiddenSections.value + sectionKey
    _hiddenSections.value = updated
    prefs.edit { putStringSet(KEY_HIDDEN_SECTIONS, updated) }
  }

  fun moveSection(sectionKey: String, delta: Int) {
    val current = _sectionOrder.value.toMutableList()
    val index = current.indexOf(sectionKey)
    if (index == -1) return
    val target = (index + delta).coerceIn(0, current.lastIndex)
    if (target == index) return
    current.removeAt(index)
    current.add(target, sectionKey)
    _sectionOrder.value = current
    prefs.edit { putString(KEY_SECTION_ORDER, current.joinToString(",")) }
  }

  fun resetToDefaults() {
    _hiddenSections.value = emptySet()
    _sectionOrder.value = DEFAULT_SECTION_ORDER
    _pinnedCategories.value = emptySet()
    prefs.edit {
      remove(KEY_HIDDEN_SECTIONS)
      remove(KEY_SECTION_ORDER)
      remove(KEY_PINNED_CATEGORIES)
    }
  }
}
