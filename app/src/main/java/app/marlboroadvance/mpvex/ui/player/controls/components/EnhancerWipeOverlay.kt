package app.marlboroadvance.mpvex.ui.player.controls.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.marlboroadvance.mpvex.ui.player.AiEnhancerUiState

/**
 * Renders the synchronized left-to-right comparison wipe divider line and preset pill indicator
 * while the AI enhancer comparison animation is active.
 */
@Composable
fun EnhancerWipeOverlay(
  state: AiEnhancerUiState,
  modifier: Modifier = Modifier,
) {
  if (!state.isWiping) return

  Box(modifier = modifier.fillMaxSize()) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val progress = state.wipeProgress.coerceIn(0f, 1f)
      val x = size.width * progress
      val glowWidth = 36.dp.toPx()
      val glowStart = (x - glowWidth).coerceAtLeast(0f)

      if (x > 1f) {
        drawRect(
          brush = Brush.horizontalGradient(
            colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.24f)),
            startX = glowStart,
            endX = x,
          ),
          topLeft = Offset(glowStart, 0f),
          size = Size((x - glowStart).coerceAtLeast(0f), size.height),
        )
      }

      drawLine(
        color = Color.White.copy(alpha = 0.92f),
        start = Offset(x, 0f),
        end = Offset(x, size.height),
        strokeWidth = 2.dp.toPx(),
      )
    }

    Surface(
      modifier = Modifier
        .align(Alignment.TopCenter)
        .padding(top = 24.dp),
      shape = RoundedCornerShape(50),
      color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
    ) {
      val label = if (state.isPerPixelWipe) {
        "AI Enhanced · ${state.activePresetTitle}"
      } else {
        "AI Applied · ${state.activePresetTitle}"
      }
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
      )
    }
  }
}
