package neko.music.app.ui.seasonal

import androidx.compose.runtime.Stable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import neko.music.app.constants.CatCompanionVariant
import neko.music.app.ui.seasonal.companion.NekoCompanionEngine

data class SnowfallState(
  val config: SnowfallConfig = SnowfallConfig(),
  val catVariant: CatCompanionVariant = CatCompanionVariant.NONE,
  val isDarkTheme: Boolean = true,
  val isScreenActive: Boolean = false,
  val isCapsulesVisible: Boolean = true,
  val capsules: Map<String, CapsuleBounds> = emptyMap(),
) {
  val isCatEnabled: Boolean
    get() = catVariant != CatCompanionVariant.NONE

  val isAnimating: Boolean
    get() = (config.enabled || isCatEnabled) && isScreenActive
}

/**
 * Lifecycle-safe controller for seasonal snowfall, capsule snow/snowmen, and the independent
 * interactive cat companion. Holds no Activity or View references.
 */
@Stable
class SnowfallController(
  initialConfig: SnowfallConfig = SnowfallConfig(),
) {
  private val _state = MutableStateFlow(SnowfallState(config = initialConfig.normalized()))
  val state: StateFlow<SnowfallState> = _state.asStateFlow()

  val capsuleSnow: CapsuleSnowManager = CapsuleSnowManager()
  val nekoCompanion: NekoCompanionEngine = NekoCompanionEngine()

  fun enable() = setEnabled(true)

  fun disable() = setEnabled(false)

  fun setEnabled(enabled: Boolean) {
    if (!enabled) {
      capsuleSnow.clearAll()
    }
    _state.update { current ->
      if (current.config.enabled == enabled) current
      else current.copy(config = current.config.copy(enabled = enabled))
    }
  }

  fun setCatVariant(variant: CatCompanionVariant) {
    nekoCompanion.setVariant(variant)
    _state.update { current ->
      if (current.catVariant == variant) current else current.copy(catVariant = variant)
    }
  }

  fun setDarkTheme(isDark: Boolean) {
    _state.update { current ->
      if (current.isDarkTheme == isDark) current else current.copy(isDarkTheme = isDark)
    }
  }

  fun setConfig(config: SnowfallConfig) {
    val normalized = config.normalized()
    if (!normalized.enabled) {
      capsuleSnow.clearAll()
    }
    _state.update { current ->
      if (current.config == normalized) current else current.copy(config = normalized)
    }
  }

  fun updateConfig(transform: (SnowfallConfig) -> SnowfallConfig) {
    _state.update { current ->
      val updated = transform(current.config).normalized()
      if (!updated.enabled) {
        capsuleSnow.clearAll()
      }
      if (current.config == updated) current else current.copy(config = updated)
    }
  }

  fun setScreenActive(active: Boolean) {
    if (!active) {
      nekoCompanion.resetTransientState(clearPosition = false)
    }
    _state.update { current ->
      if (current.isScreenActive == active) current else current.copy(isScreenActive = active)
    }
  }

  fun setCapsulesVisible(visible: Boolean) {
    if (!visible) {
      nekoCompanion.resetTransientState(clearPosition = false)
    }
    _state.update { current ->
      if (current.isCapsulesVisible == visible) current
      else current.copy(isCapsulesVisible = visible)
    }
  }

  fun registerCapsule(bounds: CapsuleBounds) {
    _state.update { current ->
      val existing = current.capsules[bounds.id]
      if (existing == bounds) {
        current
      } else {
        val next = LinkedHashMap(current.capsules)
        next[bounds.id] = bounds
        current.copy(capsules = next)
      }
    }
  }

  fun unregisterCapsule(id: String) {
    _state.update { current ->
      if (!current.capsules.containsKey(id)) {
        current
      } else {
        val next = LinkedHashMap(current.capsules)
        next.remove(id)
        current.copy(capsules = next)
      }
    }
  }
}
