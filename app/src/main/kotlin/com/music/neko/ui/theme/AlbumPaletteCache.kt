package neko.music.app.ui.theme

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette

data class AlbumPaletteColors(
  val gradientColors: List<Color>,
  val glowColors: List<Color>,
)

object AlbumPaletteCache {
  internal const val MAX_ENTRIES = 64

  private val cache = LruCache<String, AlbumPaletteColors>(MAX_ENTRIES)

  fun get(artworkUrl: String): AlbumPaletteColors? = cache.get(artworkUrl)

  fun put(artworkUrl: String, colors: AlbumPaletteColors) {
    cache.put(artworkUrl, colors)
  }

  fun clear() {
    cache.evictAll()
  }

  suspend fun getOrExtract(
    artworkUrl: String,
    bitmap: Bitmap,
    fallbackColor: Int,
  ): AlbumPaletteColors {
    cache.get(artworkUrl)?.let { return it }

    val palette =
      Palette.from(bitmap).maximumColorCount(8).resizeBitmapArea(100 * 100).generate()
    val gradientColors =
      PlayerColorExtractor.extractGradientColors(
        palette = palette,
        fallbackColor = fallbackColor,
      )
    val glowColors =
      listOf(
        Color(palette.getVibrantColor(fallbackColor)),
        Color(palette.getLightVibrantColor(fallbackColor)),
        Color(palette.getDarkVibrantColor(fallbackColor)),
        Color(palette.getMutedColor(fallbackColor)),
        Color(palette.getLightMutedColor(fallbackColor)),
        Color(palette.getDarkMutedColor(fallbackColor)),
      ).distinct()

    return AlbumPaletteColors(
      gradientColors = gradientColors,
      glowColors = glowColors,
    ).also { cache.put(artworkUrl, it) }
  }
}
