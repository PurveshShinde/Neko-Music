package neko.music.app.ui.seasonal.companion

import neko.music.app.constants.CatCompanionVariant

/**
 * Pure appearance specification shared by a single unified cat rig and renderer.
 * Every selectable cat uses identical skeletal proportions; only colors, fur fluffiness,
 * and pattern markings vary.
 */
data class CatAppearanceSpec(
  val variant: CatCompanionVariant,
  val displayName: String,
  val coatColor: Int,
  val coatShadeColor: Int,
  val secondaryCoatColor: Int,
  val markingColor: Int,
  val outlineDarkThemeColor: Int,
  val outlineLightThemeColor: Int,
  val earInnerColor: Int,
  val eyeIrisColor: Int,
  val noseColor: Int,
  val pawPadColor: Int,
  val hasTabbyStripes: Boolean = false,
  val hasTuxedoBibAndSocks: Boolean = false,
  val hasWhiteTailTip: Boolean = false,
  val fluffiness: Float = 1.0f,
)

object CatAppearanceCatalog {

  val ORANGE_TABBY =
    CatAppearanceSpec(
      variant = CatCompanionVariant.ORANGE_TABBY,
      displayName = "Orange Tabby",
      coatColor = 0xFFEA8C3A.toInt(),
      coatShadeColor = 0xFFD67322.toInt(),
      secondaryCoatColor = 0xFFFDF0DD.toInt(),
      markingColor = 0xFFAE4D15.toInt(),
      outlineDarkThemeColor = 0xFF8A3B0E.toInt(),
      outlineLightThemeColor = 0xFF7D360C.toInt(),
      earInnerColor = 0xFFF7AE9E.toInt(),
      eyeIrisColor = 0xFF42A868.toInt(),
      noseColor = 0xFFF28B93.toInt(),
      pawPadColor = 0xFFF49AA2.toInt(),
      hasTabbyStripes = true,
      fluffiness = 1.06f,
    )

  val WHITE_FLUFFY =
    CatAppearanceSpec(
      variant = CatCompanionVariant.WHITE_FLUFFY,
      displayName = "Luna",
      coatColor = 0xFFFAFCFF.toInt(),
      coatShadeColor = 0xFFD9E4F2.toInt(),
      secondaryCoatColor = 0xFFFFFFFF.toInt(),
      markingColor = 0xFFC8D6EA.toInt(),
      outlineDarkThemeColor = 0xFF9EB4CE.toInt(),
      outlineLightThemeColor = 0xFF7E95B3.toInt(),
      earInnerColor = 0xFFF7B5C2.toInt(),
      eyeIrisColor = 0xFF39B5E8.toInt(),
      noseColor = 0xFFF49CA8.toInt(),
      pawPadColor = 0xFFF7AAB5.toInt(),
      fluffiness = 1.34f,
    )

  val BLACK_TUXEDO =
    CatAppearanceSpec(
      variant = CatCompanionVariant.BLACK_TUXEDO,
      displayName = "Black Tuxedo",
      coatColor = 0xFF20242E.toInt(),
      coatShadeColor = 0xFF14171F.toInt(),
      secondaryCoatColor = 0xFFF5F8FC.toInt(),
      markingColor = 0xFF353D4D.toInt(),
      // Cool slate rim ensures crisp visibility against Pure Black AMOLED mode.
      outlineDarkThemeColor = 0xFF6B7991.toInt(),
      outlineLightThemeColor = 0xFF14171F.toInt(),
      earInnerColor = 0xFF786878.toInt(),
      eyeIrisColor = 0xFFF2B438.toInt(),
      noseColor = 0xFF363C4A.toInt(),
      pawPadColor = 0xFFE69FA9.toInt(),
      hasTuxedoBibAndSocks = true,
      hasWhiteTailTip = true,
      fluffiness = 1.0f,
    )

  val GREY_CAT =
    CatAppearanceSpec(
      variant = CatCompanionVariant.GREY_CAT,
      displayName = "Grey Cat",
      coatColor = 0xFF8C97A8.toInt(),
      coatShadeColor = 0xFF748092.toInt(),
      secondaryCoatColor = 0xFFDCE3EC.toInt(),
      markingColor = 0xFF5D687A.toInt(),
      outlineDarkThemeColor = 0xFF4D5666.toInt(),
      outlineLightThemeColor = 0xFF4D5666.toInt(),
      earInnerColor = 0xFFE5A4AE.toInt(),
      eyeIrisColor = 0xFF79B873.toInt(),
      noseColor = 0xFF565E6E.toInt(),
      pawPadColor = 0xFFE3A1AB.toInt(),
      hasTabbyStripes = true,
      fluffiness = 1.08f,
    )

  val selectableVariants: List<CatAppearanceSpec> =
    listOf(ORANGE_TABBY, WHITE_FLUFFY, BLACK_TUXEDO, GREY_CAT)

  fun forVariant(variant: CatCompanionVariant): CatAppearanceSpec? =
    when (variant) {
      CatCompanionVariant.NONE -> null
      CatCompanionVariant.ORANGE_TABBY -> ORANGE_TABBY
      CatCompanionVariant.WHITE_FLUFFY -> WHITE_FLUFFY
      CatCompanionVariant.BLACK_TUXEDO -> BLACK_TUXEDO
      CatCompanionVariant.GREY_CAT -> GREY_CAT
    }
}
