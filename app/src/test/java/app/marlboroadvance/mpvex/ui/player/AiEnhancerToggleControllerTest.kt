package app.marlboroadvance.mpvex.ui.player

import app.marlboroadvance.mpvex.domain.enhancer.EnhancerManager
import app.marlboroadvance.mpvex.domain.enhancer.ShaderResolutionResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiEnhancerToggleControllerTest {
  private class FakeMpvBridge(
    private val gpuNext: Boolean = true,
    private val acceptShaders: Boolean = true,
  ) : MpvShaderBridge {
    var currentShaders: String = ""
    var hwdecCheckedCount: Int = 0
    val splitValues = mutableListOf<Float>()

    override fun isGpuNextActive(): Boolean = gpuNext
    override fun ensureShaderCompatibleHwdec() { hwdecCheckedCount++ }
    override fun setShaders(chain: String): Boolean {
      if (!acceptShaders && chain.isNotEmpty()) return false
      currentShaders = chain
      return true
    }
    override fun setShaderSplitX(splitX: Float): Boolean {
      splitValues += splitX
      return true
    }
    override fun clearShaderOpts() {}
  }

  @Test
  fun toggleOn_runsPerPixelWipeAndSettlesToSteadyChain() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val bridge = FakeMpvBridge(gpuNext = true)
    val controller = AiEnhancerToggleController(
      scope = this,
      resolvePreset = { _, includeWipe ->
        ShaderResolutionResult.Ready(
          shaderChain = if (includeWipe) "Compare_SplitWipe.glsl:Movie_AdaptiveSharpen.glsl" else "Movie_AdaptiveSharpen.glsl",
          supportsSplitWipe = true,
        )
      },
      mpvBridge = bridge,
      ioDispatcher = dispatcher,
      wipeDurationMs = 600L,
      wipeSteps = 10,
    )

    val preset = EnhancerManager.presetById("movie_crisp")
    controller.toggle(preset)
    advanceUntilIdle()

    val state = controller.state.value
    assertTrue(state.isEnabled)
    assertFalse(state.isWiping)
    assertTrue(state.isPerPixelWipe)
    assertEquals("Movie_AdaptiveSharpen.glsl", bridge.currentShaders)
    assertEquals(1, bridge.hwdecCheckedCount)
    assertTrue(bridge.splitValues.first() == 0f)
    assertTrue(bridge.splitValues.last() == 1f)
  }

  @Test
  fun rapidRepeatedTaps_cancelInFlightWipeWithoutDesync() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val bridge = FakeMpvBridge(gpuNext = true)
    val controller = AiEnhancerToggleController(
      scope = this,
      resolvePreset = { _, includeWipe ->
        ShaderResolutionResult.Ready(
          shaderChain = if (includeWipe) "wipe.glsl:sharpen.glsl" else "sharpen.glsl",
          supportsSplitWipe = true,
        )
      },
      mpvBridge = bridge,
      ioDispatcher = dispatcher,
      wipeDurationMs = 800L,
      wipeSteps = 20,
    )

    val preset = EnhancerManager.presetById("movie_crisp")
    controller.toggle(preset) // ON
    advanceTimeBy(150L)
    controller.toggle(preset) // OFF mid-wipe
    advanceTimeBy(50L)
    controller.toggle(preset) // ON again
    advanceTimeBy(100L)
    controller.toggle(preset) // OFF final
    advanceUntilIdle()

    assertFalse(controller.state.value.isEnabled)
    assertFalse(controller.state.value.isWiping)
    assertEquals("", bridge.currentShaders)
  }

  @Test
  fun missingShader_disablesToggleAndExposesError() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val bridge = FakeMpvBridge(gpuNext = false)
    val controller = AiEnhancerToggleController(
      scope = this,
      resolvePreset = { _, _ ->
        ShaderResolutionResult.MissingFiles(
          missingNames = listOf("FSRCNNX_x2_8-0-4-1.glsl"),
          isExternal = true,
        )
      },
      mpvBridge = bridge,
      ioDispatcher = dispatcher,
    )

    val preset = EnhancerManager.presetById("movie_fsrcnnx_krig")
    controller.toggle(preset)
    advanceUntilIdle()

    assertFalse(controller.state.value.isEnabled)
    assertEquals("", bridge.currentShaders)
    assertNotNull(controller.state.value.errorMessage)
    assertTrue(controller.state.value.errorMessage!!.contains("FSRCNNX_x2_8-0-4-1.glsl"))
  }

  @Test
  fun cancelWipeKeepState_preservesEnabledAcrossRotationOrPiP() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val bridge = FakeMpvBridge(gpuNext = true)
    val controller = AiEnhancerToggleController(
      scope = this,
      resolvePreset = { _, includeWipe ->
        ShaderResolutionResult.Ready(
          shaderChain = if (includeWipe) "wipe.glsl:sharpen.glsl" else "sharpen.glsl",
          supportsSplitWipe = true,
        )
      },
      mpvBridge = bridge,
      ioDispatcher = dispatcher,
      wipeDurationMs = 800L,
      wipeSteps = 20,
    )

    val preset = EnhancerManager.presetById("movie_crisp")
    controller.toggle(preset)
    advanceTimeBy(200L)
    assertTrue(controller.state.value.isWiping)

    controller.cancelWipeKeepState(preset)
    advanceUntilIdle()

    assertTrue(controller.state.value.isEnabled)
    assertFalse(controller.state.value.isWiping)
    assertEquals("sharpen.glsl", bridge.currentShaders)
  }
}
