package neko.music.app.ui.seasonal.companion

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import neko.music.app.R
import neko.music.app.constants.CatCompanionVariant
import neko.music.app.ui.component.DefaultDialog

@Composable
fun catCompanionVariantLabel(variant: CatCompanionVariant): String =
  when (variant) {
    CatCompanionVariant.NONE -> stringResource(R.string.cat_companion_off)
    CatCompanionVariant.ORANGE_TABBY -> stringResource(R.string.cat_variant_orange_tabby)
    CatCompanionVariant.WHITE_FLUFFY -> stringResource(R.string.cat_variant_luna)
    CatCompanionVariant.BLACK_TUXEDO -> stringResource(R.string.cat_variant_black_tuxedo)
    CatCompanionVariant.GREY_CAT -> stringResource(R.string.cat_variant_grey)
  }

@Composable
fun catCompanionVariantSubtitle(variant: CatCompanionVariant): String =
  when (variant) {
    CatCompanionVariant.NONE -> stringResource(R.string.cat_companion_off_desc)
    CatCompanionVariant.ORANGE_TABBY -> stringResource(R.string.cat_variant_orange_tabby_desc)
    CatCompanionVariant.WHITE_FLUFFY -> stringResource(R.string.cat_variant_luna_desc)
    CatCompanionVariant.BLACK_TUXEDO -> stringResource(R.string.cat_variant_black_tuxedo_desc)
    CatCompanionVariant.GREY_CAT -> stringResource(R.string.cat_variant_grey_desc)
  }

/**
 * Live interactive capsule preview strip using the exact same [NekoCompanionRenderer] and
 * [CatPose] animation pipeline shown in the main app interface.
 */
@Composable
fun CatCompanionPreviewStrip(
  variant: CatCompanionVariant,
  isDarkTheme: Boolean,
  modifier: Modifier = Modifier,
) {
  val spec = remember(variant) { CatAppearanceCatalog.forVariant(variant) }
  val personality = remember(variant) { CatPersonalityCatalog.forVariant(variant) }
  val renderer = remember { NekoCompanionRenderer() }
  val pose = remember(variant) {
    CatPose().apply {
      resetToNeutral()
      tailSpeedMultiplier = personality.tailSpeedScale
      tailAmpMultiplier = personality.tailAmpScale
      tailLiftBias = personality.tailLiftOffset
    }
  }
  val density = LocalDensity.current.density
  var frameTick by remember { mutableLongStateOf(0L) }

  LaunchedEffect(variant) {
    if (spec == null) return@LaunchedEffect
    var elapsed = 0f
    var lastNanos = 0L
    var blinkTimer = personality.blinkMinSec
    var blinkProgress = 0f
    var isBlinking = false

    while (true) {
      withFrameNanos { nanos ->
        val dt =
          if (lastNanos == 0L) 0.016f
          else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastNanos = nanos
        elapsed += dt

        val blinkOpen =
          if (!isBlinking) {
            blinkTimer -= dt
            if (blinkTimer <= 0f) {
              isBlinking = true
              blinkProgress = 0f
            }
            1f
          } else {
            blinkProgress += dt / personality.blinkDurationSec
            if (blinkProgress >= 1f) {
              isBlinking = false
              blinkTimer = personality.blinkMaxSec
              1f
            } else {
              1f - sin(blinkProgress * PI.toFloat())
            }
          }

        val cycle = (elapsed % 7.5f) / 7.5f
        when (variant) {
          CatCompanionVariant.ORANGE_TABBY -> {
            when {
              cycle < 0.34f -> CatAnimations.applyLookingAround(pose, cycle / 0.34f, elapsed, dt, blinkOpen)
              cycle < 0.56f -> CatAnimations.applyPlayfulHop(pose, (cycle - 0.34f) / 0.22f, elapsed, dt)
              else -> CatAnimations.applyIdle(pose, elapsed, dt, blinkOpen)
            }
          }
          CatCompanionVariant.WHITE_FLUFFY -> {
            when {
              cycle < 0.42f -> CatAnimations.applySitting(pose, elapsed, dt, blinkOpen)
              cycle < 0.72f -> CatAnimations.applyHeadTilt(pose, 0.16f, elapsed, dt, blinkOpen)
              else -> CatAnimations.applyPawCleaning(pose, elapsed, dt, blinkOpen)
            }
          }
          CatCompanionVariant.BLACK_TUXEDO -> {
            when {
              cycle < 0.45f -> CatAnimations.applyHeadTilt(pose, -0.18f, elapsed, dt, blinkOpen)
              cycle < 0.78f -> CatAnimations.applyLookingAround(pose, (cycle - 0.45f) / 0.33f, elapsed, dt, blinkOpen)
              else -> CatAnimations.applyIdle(pose, elapsed, dt, blinkOpen)
            }
          }
          CatCompanionVariant.GREY_CAT -> {
            when {
              cycle < 0.42f -> CatAnimations.applySitting(pose, elapsed, dt, blinkOpen)
              cycle < 0.68f -> CatAnimations.applyYawning(pose, (cycle - 0.42f) / 0.26f, elapsed, dt)
              else -> CatAnimations.applyStretching(pose, (cycle - 0.68f) / 0.32f, elapsed, dt, blinkOpen)
            }
          }
          CatCompanionVariant.NONE -> Unit
        }
        pose.stepSecondaryMotion(dt, 0f)
        frameTick++
      }
    }
  }

  val previewBg =
    if (isDarkTheme) {
      Brush.verticalGradient(listOf(Color(0xFF0E131D), Color(0xFF171E2C)))
    } else {
      Brush.verticalGradient(listOf(Color(0xFFEAF2FC), Color(0xFFF7FAFF)))
    }
  val capsuleFill = if (isDarkTheme) Color(0xFF212838) else Color(0xFFFFFFFF)
  val capsuleOutline =
    if (isDarkTheme) Color.White.copy(alpha = 0.22f) else Color(0xFF94A3B8).copy(alpha = 0.35f)
  val iconTint = if (isDarkTheme) Color.White.copy(alpha = 0.65f) else Color(0xFF475569)

  Box(
    modifier =
      modifier
        .height(82.dp)
        .clip(RoundedCornerShape(14.dp))
        .background(previewBg)
        .border(1.dp, capsuleOutline, RoundedCornerShape(14.dp))
  ) {
    val capsuleBottom = 10.dp
    val capsuleHeight = 28.dp
    Box(
      modifier =
        Modifier.align(Alignment.BottomCenter)
          .padding(horizontal = 24.dp)
          .padding(bottom = capsuleBottom)
          .fillMaxWidth()
          .height(capsuleHeight)
          .clip(CircleShape)
          .background(capsuleFill)
          .border(1.dp, capsuleOutline, CircleShape),
      contentAlignment = Alignment.Center,
    ) {
      Row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
      ) {
        repeat(4) {
          Box(
            modifier = Modifier.size(6.dp).clip(CircleShape).background(iconTint.copy(alpha = 0.45f))
          )
        }
      }
    }

    if (spec != null) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick
        val anchorX = size.width * 0.50f
        val anchorY = size.height - (capsuleBottom + capsuleHeight).toPx()
        drawIntoCanvas { canvas ->
          renderer.drawCat(
            canvas = canvas.nativeCanvas,
            spec = spec,
            pose = pose,
            anchorX = anchorX,
            anchorY = anchorY,
            unitPx = 36f * density,
            isDarkTheme = isDarkTheme,
          )
        }
      }
    } else {
      Text(
        text = stringResource(R.string.cat_companion_off_preview),
        style = MaterialTheme.typography.labelMedium,
        color = iconTint,
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp),
      )
    }
  }
}

/**
 * Selector modal styled like [neko.music.app.ui.component.MiniPlayerBackgroundStyleModal], letting
 * users preview all four cats + Off locally with zero network dependencies.
 */
@Composable
fun CatCompanionSelectorModal(
  current: CatCompanionVariant,
  onSelect: (CatCompanionVariant) -> Unit,
  onDismiss: () -> Unit,
) {
  val listState = rememberLazyListState()
  val primaryColor = MaterialTheme.colorScheme.primary
  val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
  val configuration = LocalConfiguration.current
  val maxModalHeight = (configuration.screenHeightDp.dp - 220.dp).coerceIn(440.dp, 540.dp)

  val options = remember {
    listOf(
      CatCompanionVariant.ORANGE_TABBY,
      CatCompanionVariant.WHITE_FLUFFY,
      CatCompanionVariant.BLACK_TUXEDO,
      CatCompanionVariant.GREY_CAT,
      CatCompanionVariant.NONE,
    )
  }

  DefaultDialog(
    onDismiss = onDismiss,
    title = {
      Column {
        Text(
          text = stringResource(R.string.cat_companion),
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = stringResource(R.string.cat_companion_modal_subtitle),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    buttons = {
      TextButton(onClick = onDismiss, shape = CircleShape) {
        Text(stringResource(android.R.string.cancel))
      }
    },
  ) {
    Box(modifier = Modifier.fillMaxWidth().heightIn(max = maxModalHeight).padding(top = 4.dp)) {
      LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 18.dp, start = 2.dp, end = 4.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        items(options, key = { it.storageValue }) { variant ->
          val isSelected = variant == current
          Card(
            shape = RoundedCornerShape(20.dp),
            border =
              BorderStroke(
                width = if (isSelected) 2.dp else 1.dp,
                color =
                  if (isSelected) primaryColor
                  else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
              ),
            colors =
              CardDefaults.cardColors(
                containerColor =
                  if (isSelected) primaryColor.copy(alpha = 0.14f)
                  else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)
              ),
            modifier =
              Modifier.fillMaxWidth().clickable {
                onSelect(variant)
                onDismiss()
              },
          ) {
            Column(modifier = Modifier.padding(10.dp)) {
              CatCompanionPreviewStrip(
                variant = variant,
                isDarkTheme = isDarkTheme,
                modifier = Modifier.fillMaxWidth(),
              )

              Spacer(modifier = Modifier.height(8.dp))

              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
              ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                  Text(
                    text = catCompanionVariantLabel(variant),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) primaryColor else MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = catCompanionVariantSubtitle(variant),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }

                Surface(
                  shape = CircleShape,
                  color =
                    if (isSelected) primaryColor
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                  contentColor =
                    if (isSelected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                  ) {
                    if (isSelected) {
                      Icon(
                        painter = painterResource(R.drawable.check),
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                      )
                      Spacer(Modifier.width(4.dp))
                    }
                    Text(
                      text = if (isSelected) "Selected" else "Select",
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}
