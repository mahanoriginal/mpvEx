package app.marlboroadvance.mpvex.ui.player

import android.util.Log
import app.marlboroadvance.mpvex.domain.enhancer.EnhancerPreset
import app.marlboroadvance.mpvex.domain.enhancer.ShaderResolutionResult
import app.marlboroadvance.mpvex.preferences.DecoderPreferences
import `is`.xyz.mpv.MPVLib
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

data class AiEnhancerUiState(
  val isEnabled: Boolean = false,
  val activePresetId: String = "",
  val activePresetTitle: String = "",
  val isWiping: Boolean = false,
  val wipeProgress: Float = 0f,
  val isPerPixelWipe: Boolean = true,
  val errorMessage: String? = null,
)

interface MpvShaderBridge {
  fun isGpuNextActive(): Boolean
  fun ensureShaderCompatibleHwdec()
  fun setShaders(chain: String): Boolean
  fun setShaderSplitX(splitX: Float): Boolean
  fun clearShaderOpts()
}

class LiveMpvShaderBridge(
  private val decoderPreferences: DecoderPreferences,
) : MpvShaderBridge {
  companion object {
    private const val TAG = "LiveMpvShaderBridge"
  }

  override fun isGpuNextActive(): Boolean {
    val currentVo = runCatching { MPVLib.getPropertyString("current-vo") }.getOrNull()
    if (!currentVo.isNullOrBlank()) {
      return currentVo.equals("gpu-next", ignoreCase = true)
    }
    return decoderPreferences.gpuNext.get()
  }

  override fun ensureShaderCompatibleHwdec() {
    runCatching {
      val hwdecCurrent = MPVLib.getPropertyString("hwdec-current")
      // Direct zero-copy mediacodec surfaces can fail custom multi-pass shader bindings on some GPUs;
      // fall back safely to auto-copy (mediacodec-copy) when needed without restarting playback.
      if (decoderPreferences.tryHWDecoding.get() && hwdecCurrent.equals("mediacodec", ignoreCase = true)) {
        MPVLib.setPropertyString("hwdec", "auto-copy")
      }
    }.onFailure { e ->
      Log.w(TAG, "hwdec compatibility check failed; continuing with current decoder", e)
    }
  }

  override fun setShaders(chain: String): Boolean =
    runCatching {
      MPVLib.setPropertyString("glsl-shaders", chain)
      true
    }.onFailure { e ->
      Log.e(TAG, "Failed to update glsl-shaders", e)
    }.getOrDefault(false)

  override fun setShaderSplitX(splitX: Float): Boolean =
    runCatching {
      val clamped = splitX.coerceIn(0f, 1f)
      MPVLib.setPropertyString("glsl-shader-opts", String.format(Locale.US, "split_x=%.4f", clamped))
      true
    }.onFailure { e ->
      Log.w(TAG, "glsl-shader-opts split_x update failed", e)
    }.getOrDefault(false)

  override fun clearShaderOpts() {
    runCatching {
      MPVLib.setPropertyString("glsl-shader-opts", "")
    }
  }
}

/**
 * Coordinates live in-player AI enhancer toggles, left-to-right comparison wipes,
 * rapid-tap cancellation, and graceful error/fallback handling without desyncing
 * Compose UI state from libmpv's actual `glsl-shaders` state.
 */
class AiEnhancerToggleController(
  private val scope: CoroutineScope,
  private val resolvePreset: suspend (EnhancerPreset, Boolean) -> ShaderResolutionResult,
  private val mpvBridge: MpvShaderBridge,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val wipeDurationMs: Long = 750L,
  private val wipeSteps: Int = 45,
) {
  private val _state = MutableStateFlow(AiEnhancerUiState())
  val state: StateFlow<AiEnhancerUiState> = _state.asStateFlow()

  private var activeJob: Job? = null

  fun toggle(preset: EnhancerPreset) {
    val targetEnabled = !_state.value.isEnabled
    setEnabled(enabled = targetEnabled, preset = preset, animateWipe = targetEnabled)
  }

  fun setEnabled(
    enabled: Boolean,
    preset: EnhancerPreset,
    animateWipe: Boolean = enabled,
  ) {
    activeJob?.cancel()
    activeJob = scope.launch(ioDispatcher) {
      if (!enabled) {
        mpvBridge.clearShaderOpts()
        mpvBridge.setShaders("")
        _state.value = AiEnhancerUiState(
          isEnabled = false,
          activePresetId = preset.id,
          activePresetTitle = preset.title,
          isWiping = false,
          wipeProgress = 0f,
        )
        return@launch
      }

      // Per-pixel `glsl-shader-opts` parameter animation (`split_x`) requires libplacebo (`vo=gpu-next`).
      // On legacy `vo=gpu`, mpv does not support dynamic //!PARAM updates via glsl-shader-opts,
      // so we fail gracefully to an instant shader swap paired with a brief Compose wipe indicator.
      val canPerPixelWipe = animateWipe && preset.supportsSplitWipe && mpvBridge.isGpuNextActive()
      val resolution = resolvePreset(preset, canPerPixelWipe)

      when (resolution) {
        is ShaderResolutionResult.MissingFiles -> {
          mpvBridge.clearShaderOpts()
          mpvBridge.setShaders("")
          val missingList = resolution.missingNames.joinToString(", ")
          _state.value = AiEnhancerUiState(
            isEnabled = false,
            activePresetId = preset.id,
            activePresetTitle = preset.title,
            isWiping = false,
            wipeProgress = 0f,
            errorMessage = if (resolution.isExternal) {
              "Missing external shader(s): $missingList. Import in Settings → Enhancer Presets."
            } else {
              "Missing shader file(s): $missingList"
            },
          )
          return@launch
        }

        is ShaderResolutionResult.Ready -> {
          mpvBridge.ensureShaderCompatibleHwdec()
          val usePerPixel = canPerPixelWipe && resolution.supportsSplitWipe

          if (usePerPixel) {
            mpvBridge.setShaderSplitX(0f)
          }

          val applied = mpvBridge.setShaders(resolution.shaderChain)
          if (!applied) {
            mpvBridge.clearShaderOpts()
            mpvBridge.setShaders("")
            _state.value = AiEnhancerUiState(
              isEnabled = false,
              activePresetId = preset.id,
              activePresetTitle = preset.title,
              errorMessage = "GPU renderer could not load ${preset.title}.",
            )
            return@launch
          }

          if (!animateWipe) {
            _state.value = AiEnhancerUiState(
              isEnabled = true,
              activePresetId = preset.id,
              activePresetTitle = preset.title,
              isWiping = false,
              wipeProgress = 1f,
              isPerPixelWipe = usePerPixel,
            )
            return@launch
          }

          val steps = wipeSteps.coerceAtLeast(1)
          val stepDelay = (wipeDurationMs / steps).coerceAtLeast(1L)

          try {
            for (step in 0..steps) {
              val t = step.toFloat() / steps.toFloat()
              val eased = 1f - (1f - t) * (1f - t) * (1f - t)
              if (usePerPixel) {
                mpvBridge.setShaderSplitX(eased)
              }
              _state.value = AiEnhancerUiState(
                isEnabled = true,
                activePresetId = preset.id,
                activePresetTitle = preset.title,
                isWiping = true,
                wipeProgress = eased,
                isPerPixelWipe = usePerPixel,
              )
              if (step < steps) delay(stepDelay)
            }

            // Strip Compare_SplitWipe.glsl after animation finishes so steady-state playback has zero overhead
            if (usePerPixel) {
              val steadyRes = resolvePreset(preset, false)
              if (steadyRes is ShaderResolutionResult.Ready) {
                mpvBridge.clearShaderOpts()
                mpvBridge.setShaders(steadyRes.shaderChain)
              }
            }

            _state.value = AiEnhancerUiState(
              isEnabled = true,
              activePresetId = preset.id,
              activePresetTitle = preset.title,
              isWiping = false,
              wipeProgress = 1f,
              isPerPixelWipe = usePerPixel,
            )
          } catch (ce: CancellationException) {
            throw ce
          }
        }
      }
    }
  }

  /**
   * Cancels any active wipe cleanly while preserving the current enabled/disabled state
   * across rotation, PiP transitions, or lifecycle pauses.
   */
  fun cancelWipeKeepState(preset: EnhancerPreset) {
    val current = _state.value
    if (current.isWiping) {
      setEnabled(enabled = current.isEnabled, preset = preset, animateWipe = false)
    }
  }

  fun clearError() {
    _state.value = _state.value.copy(errorMessage = null)
  }
}
