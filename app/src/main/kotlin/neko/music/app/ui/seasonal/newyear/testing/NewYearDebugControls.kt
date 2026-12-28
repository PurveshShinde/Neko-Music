package neko.music.app.ui.seasonal.newyear.testing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import neko.music.app.BuildConfig
import neko.music.app.ui.component.DefaultDialog
import neko.music.app.ui.seasonal.newyear.NewYearCelebrationController
import neko.music.app.ui.seasonal.newyear.NewYearPreviewMode

/**
 * Debug-only controls for exercising live wall-clock countdowns (5-minute timer, 5s/10s timers),
 * immediate celebration previews (Full / Fireworks-only / Snowfall-only), seeded bursts, and
 * particle density. Completely compiled out of release functionality.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewYearDebugDialog(
  controller: NewYearCelebrationController,
  onPersistDebugTarget: ((Long?) -> Unit)? = null,
  onDismiss: () -> Unit,
) {
  if (!BuildConfig.DEBUG) return

  val state by controller.state.collectAsState()

  DefaultDialog(
    onDismiss = onDismiss,
    title = {
      Text(
        text = "New Year 2027 Test Controls",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
      )
    },
    buttons = {
      TextButton(onClick = onDismiss) {
        Text("Close")
      }
    },
  ) {
    Column(
      verticalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text(
        text = "Live Wall-Clock Timers",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        OutlinedButton(
          onClick = {
            controller.startDebugCountdownSeconds(300L, onPersistDebugTarget)
            onDismiss()
          }
        ) {
          Text("5 Min Clock")
        }
        OutlinedButton(
          onClick = {
            controller.startDebugCountdownSeconds(10L, onPersistDebugTarget)
            onDismiss()
          }
        ) {
          Text("10 Sec")
        }
        OutlinedButton(
          onClick = {
            controller.startDebugCountdownSeconds(5L, onPersistDebugTarget)
            onDismiss()
          }
        ) {
          Text("5 Sec")
        }
        OutlinedButton(
          onClick = {
            controller.useRealMidnightTarget(onPersistDebugTarget)
            onDismiss()
          }
        ) {
          Text("Real Jan 1, 2027")
        }
      }

      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = "Celebration Previews",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Button(
          onClick = {
            onDismiss()
            controller.triggerDebugCelebration(NewYearPreviewMode.FULL)
          }
        ) {
          Text("Full Celebration")
        }
        OutlinedButton(
          onClick = {
            onDismiss()
            controller.triggerDebugCelebration(NewYearPreviewMode.FIREWORKS_ONLY)
          }
        ) {
          Text("Fireworks Only")
        }
        OutlinedButton(
          onClick = {
            onDismiss()
            controller.triggerDebugCelebration(NewYearPreviewMode.SNOWFALL_ONLY)
          }
        ) {
          Text("Snowfall Only")
        }
      }

      RowSeedAndDensity(
        stateSeed = state.seededRandomSeed,
        densityMultiplier = state.particleDensityMultiplier,
        onToggleSeed = {
          controller.setDebugRandomSeed(if (state.seededRandomSeed == null) 2027L else null)
        },
        onDensityChange = { controller.setDebugDensityMultiplier(it) },
      )

      TextButton(
        onClick = {
          controller.resetCelebrationForTesting(onPersistDebugTarget)
          onDismiss()
        }
      ) {
        Text("Reset Celebrated State & Restart 5m Timer")
      }
    }
  }
}

@Composable
private fun RowSeedAndDensity(
  stateSeed: Long?,
  densityMultiplier: Float,
  onToggleSeed: () -> Unit,
  onDensityChange: (Float) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
    FilterChip(
      selected = stateSeed != null,
      onClick = onToggleSeed,
      label = {
        Text(if (stateSeed != null) "Seeded Fireworks: #$stateSeed" else "Random Seeded Test: Off")
      },
    )
    Text(
      text = "Particle Density: ${"%.2f".format(densityMultiplier)}x",
      style = MaterialTheme.typography.bodySmall,
    )
    Slider(
      value = densityMultiplier,
      onValueChange = onDensityChange,
      valueRange = 0.25f..1.75f,
    )
  }
}
