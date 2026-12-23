package app.marlboroadvance.mpvex.domain.enhancer

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class EnhancerManagerTest {
  @get:Rule
  val tempDir = TemporaryFolder()

  @Test
  fun extractionIsIdempotent_andReExtractsOnVersionUpgrade() = runTest {
    val outDir = tempDir.newFolder("shaders")
    var assetReads = 0
    val fakeAssets = mapOf(
      "Movie_AdaptiveSharpen.glsl" to "// sharpen v1",
      "Movie_Deband.glsl" to "// deband v1",
      "Compare_SplitWipe.glsl" to "// wipe v1",
    )

    val managerV1 = EnhancerManager(
      context = null,
      shadersDirProvider = { outDir },
      assetListProvider = { fakeAssets.keys.toTypedArray() },
      assetOpener = { name ->
        assetReads++
        ByteArrayInputStream(fakeAssets.getValue(name).toByteArray())
      },
      currentVersionCode = 132,
    )

    assertTrue(managerV1.ensureExtracted())
    val firstReadCount = assetReads
    assertEquals(3, firstReadCount)

    // Second call with same version must be idempotent (zero redundant reads)
    assertTrue(managerV1.ensureExtracted())
    assertEquals(firstReadCount, assetReads)

    // Version upgrade must refresh bundled files cleanly
    val managerV2 = EnhancerManager(
      context = null,
      shadersDirProvider = { outDir },
      assetListProvider = { fakeAssets.keys.toTypedArray() },
      assetOpener = { name ->
        assetReads++
        ByteArrayInputStream("// upgraded $name".toByteArray())
      },
      currentVersionCode = 133,
    )
    assertTrue(managerV2.ensureExtracted())
    assertEquals(firstReadCount + 3, assetReads)
    assertTrue(File(outDir, "Movie_AdaptiveSharpen.glsl").readText().contains("upgraded"))
  }

  @Test
  fun resolvePresetChain_buildsColonSeparatedPathsAndReExtractsMissingBundledFile() = runTest {
    val outDir = tempDir.newFolder("shaders_resolve")
    val fakeAssets = mapOf(
      "Movie_AdaptiveSharpen.glsl" to "// sharpen",
      "Movie_Deband.glsl" to "// deband",
      "Compare_SplitWipe.glsl" to "// wipe",
    )

    val manager = EnhancerManager(
      context = null,
      shadersDirProvider = { outDir },
      assetListProvider = { fakeAssets.keys.toTypedArray() },
      assetOpener = { name -> ByteArrayInputStream(fakeAssets.getValue(name).toByteArray()) },
      currentVersionCode = 132,
    )

    assertTrue(manager.ensureExtracted())
    // Simulate corrupted / deleted bundled shader
    File(outDir, "Movie_AdaptiveSharpen.glsl").delete()

    val preset = EnhancerManager.presetById("movie_clean_cinema")
    val result = manager.resolvePresetChain(preset, includeSplitWipe = true)
    assertTrue(result is ShaderResolutionResult.Ready)
    val ready = result as ShaderResolutionResult.Ready
    val parts = ready.shaderChain.split(":")
    assertEquals(3, parts.size)
    assertTrue(parts[0].endsWith("Compare_SplitWipe.glsl"))
    assertTrue(parts[1].endsWith("Movie_Deband.glsl"))
    assertTrue(parts[2].endsWith("Movie_AdaptiveSharpen.glsl"))
  }

  @Test
  fun resolvePresetChain_reportsMissingExternalShaderGracefully() = runTest {
    val outDir = tempDir.newFolder("shaders_missing")
    val fakeAssets = mapOf("Movie_AdaptiveSharpen.glsl" to "// sharpen")

    val manager = EnhancerManager(
      context = null,
      shadersDirProvider = { outDir },
      assetListProvider = { fakeAssets.keys.toTypedArray() },
      assetOpener = { name -> ByteArrayInputStream(fakeAssets.getValue(name).toByteArray()) },
      currentVersionCode = 132,
    )

    val externalPreset = EnhancerManager.presetById("movie_fsrcnnx_krig")
    val result = manager.resolvePresetChain(externalPreset, includeSplitWipe = false)
    assertTrue(result is ShaderResolutionResult.MissingFiles)
    val missing = result as ShaderResolutionResult.MissingFiles
    assertTrue(missing.isExternal)
    assertTrue("FSRCNNX_x2_8-0-4-1.glsl" in missing.missingNames)
    assertTrue("KrigBilateral.glsl" in missing.missingNames)
  }
}
