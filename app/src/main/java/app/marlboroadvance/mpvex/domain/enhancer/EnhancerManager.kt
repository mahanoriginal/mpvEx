package app.marlboroadvance.mpvex.domain.enhancer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import app.marlboroadvance.mpvex.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

enum class EnhancerCategory(val displayTitle: String) {
  ANIME("Anime"),
  MOVIES("Movies & Live-Action"),
}

data class EnhancerPreset(
  val id: String,
  val title: String,
  val description: String,
  val category: EnhancerCategory,
  val shaderFiles: List<String>,
  val isExternalOptional: Boolean = false,
  val supportsSplitWipe: Boolean = true,
)

sealed interface ShaderResolutionResult {
  data class Ready(
    val shaderChain: String,
    val supportsSplitWipe: Boolean,
  ) : ShaderResolutionResult

  data class MissingFiles(
    val missingNames: List<String>,
    val isExternal: Boolean,
  ) : ShaderResolutionResult
}

/**
 * Manages bundled and imported GLSL shaders in app-private storage (`filesDir/shaders/`),
 * performing atomic extraction on first launch or app version upgrade without blocking the main thread.
 */
class EnhancerManager(
  private val context: Context?,
  private val shadersDirProvider: () -> File = {
    File(requireNotNull(context) { "Context required when default shadersDirProvider is used" }.filesDir, SHADER_DIR)
  },
  private val assetListProvider: () -> Array<String> = {
    requireNotNull(context) { "Context required when default assetListProvider is used" }
      .assets.list(SHADER_DIR) ?: emptyArray()
  },
  private val assetOpener: (String) -> InputStream = { name ->
    requireNotNull(context) { "Context required when default assetOpener is used" }
      .assets.open("$SHADER_DIR/$name")
  },
  private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
) {
  companion object {
    private const val TAG = "EnhancerManager"
    const val SHADER_DIR = "shaders"
    const val VERSION_MARKER = ".extracted_version"
    const val SPLIT_WIPE_SHADER = "Compare_SplitWipe.glsl"
    const val DEFAULT_PRESET_ID = "anime_balanced"

    val ALL_PRESETS: List<EnhancerPreset> = listOf(
      // --- ANIME ---
      EnhancerPreset(
        id = "anime_fast",
        title = "Anime4K Fast (Mode A · S)",
        description = "Lightweight restoration + 2x upscale tuned for battery-friendly playback.",
        category = EnhancerCategory.ANIME,
        shaderFiles = listOf(
          "Anime4K_Clamp_Highlights.glsl",
          "Anime4K_Restore_CNN_S.glsl",
          "Anime4K_Upscale_CNN_x2_S.glsl",
          "Anime4K_AutoDownscalePre_x2.glsl",
          "Anime4K_Upscale_CNN_x2_S.glsl",
        ),
      ),
      EnhancerPreset(
        id = "anime_balanced",
        title = "Anime4K Balanced (Mode B · M)",
        description = "Debanding + soft CNN restoration + 2x upscale for modern anime encodes.",
        category = EnhancerCategory.ANIME,
        shaderFiles = listOf(
          "Movie_Deband.glsl",
          "Anime4K_Clamp_Highlights.glsl",
          "Anime4K_Restore_CNN_Soft_M.glsl",
          "Anime4K_Upscale_CNN_x2_M.glsl",
          "Anime4K_AutoDownscalePre_x2.glsl",
          "Anime4K_Upscale_CNN_x2_M.glsl",
        ),
      ),
      EnhancerPreset(
        id = "anime_high",
        title = "Anime4K High (Mode A+ · L)",
        description = "Maximum line sharpening, debanding, and dual restoration for flagship GPUs.",
        category = EnhancerCategory.ANIME,
        shaderFiles = listOf(
          "Movie_Deband.glsl",
          "Anime4K_Clamp_Highlights.glsl",
          "Anime4K_Restore_CNN_L.glsl",
          "Anime4K_Upscale_CNN_x2_L.glsl",
          "Anime4K_AutoDownscalePre_x2.glsl",
          "Anime4K_Restore_CNN_L.glsl",
          "Anime4K_Upscale_CNN_x2_L.glsl",
        ),
      ),
      EnhancerPreset(
        id = "anime_denoise",
        title = "Anime4K Denoise (Mode C · M)",
        description = "Upscale + denoise chain for older or heavily compressed anime releases.",
        category = EnhancerCategory.ANIME,
        shaderFiles = listOf(
          "Anime4K_Clamp_Highlights.glsl",
          "Anime4K_Upscale_Denoise_CNN_x2_M.glsl",
          "Anime4K_AutoDownscalePre_x2.glsl",
          "Anime4K_Upscale_CNN_x2_M.glsl",
        ),
      ),
      // --- MOVIES / LIVE-ACTION ---
      EnhancerPreset(
        id = "movie_crisp",
        title = "Cinema Adaptive Sharpen",
        description = "Contrast-adaptive detail enhancement for live-action movies without halo ringing.",
        category = EnhancerCategory.MOVIES,
        shaderFiles = listOf("Movie_AdaptiveSharpen.glsl"),
      ),
      EnhancerPreset(
        id = "movie_clean_cinema",
        title = "Cinema Deband + Sharpen",
        description = "Smooths dark-scene compression banding and restores crisp film texture.",
        category = EnhancerCategory.MOVIES,
        shaderFiles = listOf("Movie_Deband.glsl", "Movie_AdaptiveSharpen.glsl"),
      ),
      EnhancerPreset(
        id = "movie_fsrcnnx_krig",
        title = "Cinema SuperRes (FSRCNNX + KrigBilateral)",
        description = "Neural luma + chroma upscaling (import FSRCNNX & KrigBilateral via SHADERS.md).",
        category = EnhancerCategory.MOVIES,
        shaderFiles = listOf(
          "FSRCNNX_x2_8-0-4-1.glsl",
          "KrigBilateral.glsl",
          "Movie_AdaptiveSharpen.glsl",
        ),
        isExternalOptional = true,
      ),
      EnhancerPreset(
        id = "movie_ssim_superres",
        title = "Cinema SSimSuperRes + Deband",
        description = "Perceptual structural-similarity upscaler (import SSimSuperRes.glsl via SHADERS.md).",
        category = EnhancerCategory.MOVIES,
        shaderFiles = listOf(
          "Movie_Deband.glsl",
          "SSimSuperRes.glsl",
          "Movie_AdaptiveSharpen.glsl",
        ),
        isExternalOptional = true,
      ),
    )

    fun presetById(id: String): EnhancerPreset =
      ALL_PRESETS.firstOrNull { it.id == id } ?: ALL_PRESETS.first { it.id == DEFAULT_PRESET_ID }

    fun presetsForCategory(category: EnhancerCategory): List<EnhancerPreset> =
      ALL_PRESETS.filter { it.category == category }
  }

  private val extractionMutex = Mutex()

  @Volatile
  private var extractedForVersion: Int = -1

  fun getShadersDirectory(): File = shadersDirProvider()

  /**
   * Atomically extracts all bundled `.glsl` shaders from assets to `filesDir/shaders/`
   * on first launch or app version upgrade. Safe to call repeatedly (idempotent).
   */
  suspend fun ensureExtracted(force: Boolean = false): Boolean =
    withContext(Dispatchers.IO) {
      extractionMutex.withLock {
        val dir = shadersDirProvider()
        val marker = File(dir, VERSION_MARKER)
        val recordedVersion = runCatching { marker.readText().trim().toIntOrNull() }.getOrNull()

        if (!force && extractedForVersion == currentVersionCode && recordedVersion == currentVersionCode && dir.exists()) {
          return@withLock true
        }

        runCatching {
          if (!dir.exists() && !dir.mkdirs()) {
            return@withLock false
          }

          val assets = assetListProvider().filter { it.endsWith(".glsl") }
          for (fileName in assets) {
            val dest = File(dir, fileName)
            if (!force && dest.exists() && dest.length() > 0L && recordedVersion == currentVersionCode) {
              continue
            }
            val tmp = File(dir, "$fileName.tmp")
            assetOpener(fileName).use { input ->
              FileOutputStream(tmp).use { output ->
                input.copyTo(output)
                output.fd.sync()
              }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
              tmp.copyTo(dest, overwrite = true)
              tmp.delete()
            }
          }

          val tmpMarker = File(dir, "$VERSION_MARKER.tmp")
          tmpMarker.writeText(currentVersionCode.toString())
          if (marker.exists()) marker.delete()
          if (!tmpMarker.renameTo(marker)) {
            tmpMarker.copyTo(marker, overwrite = true)
            tmpMarker.delete()
          }

          extractedForVersion = currentVersionCode
          true
        }.onFailure {
          Log.e(TAG, "Failed to extract bundled shaders", it)
        }.getOrDefault(false)
      }
    }

  /**
   * Checks which shader files for a preset are currently missing on disk.
   */
  suspend fun findMissingShaders(preset: EnhancerPreset): List<String> =
    withContext(Dispatchers.IO) {
      ensureExtracted(force = false)
      val dir = shadersDirProvider()
      preset.shaderFiles.filter { name ->
        val f = File(dir, name)
        !f.exists() || f.length() == 0L
      }
    }

  /**
   * Resolves a preset into a colon-separated `glsl-shaders` path chain.
   * Re-extracts bundled shaders once if any expected file is missing or zero-length.
   */
  suspend fun resolvePresetChain(
    preset: EnhancerPreset,
    includeSplitWipe: Boolean = false,
  ): ShaderResolutionResult =
    withContext(Dispatchers.IO) {
      ensureExtracted(force = false)
      val dir = shadersDirProvider()

      val requestedFiles = buildList {
        if (includeSplitWipe && preset.supportsSplitWipe) {
          add(SPLIT_WIPE_SHADER)
        }
        addAll(preset.shaderFiles)
      }

      var missing = requestedFiles.filter { name ->
        val f = File(dir, name)
        !f.exists() || f.length() == 0L
      }

      // If any bundled asset is missing/corrupted, re-extract from APK assets once
      if (missing.isNotEmpty()) {
        val bundledNames = runCatching { assetListProvider().toSet() }.getOrDefault(emptySet())
        if (missing.any { it in bundledNames }) {
          ensureExtracted(force = true)
          missing = requestedFiles.filter { name ->
            val f = File(dir, name)
            !f.exists() || f.length() == 0L
          }
        }
      }

      if (missing.isNotEmpty()) {
        return@withContext ShaderResolutionResult.MissingFiles(
          missingNames = missing,
          isExternal = preset.isExternalOptional,
        )
      }

      val chain = requestedFiles.joinToString(":") { File(dir, it).absolutePath }
      ShaderResolutionResult.Ready(
        shaderChain = chain,
        supportsSplitWipe = preset.supportsSplitWipe && File(dir, SPLIT_WIPE_SHADER).let { it.exists() && it.length() > 0L },
      )
    }

  /**
   * Imports a user-selected `.glsl` shader file into `filesDir/shaders/` atomically.
   */
  suspend fun importExternalShader(uri: Uri): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val appContext = requireNotNull(context) { "Context required to import external shader" }
        val fileName = resolveFileName(appContext, uri)
          ?: throw IllegalArgumentException("Could not resolve shader filename")
        if (!fileName.endsWith(".glsl", ignoreCase = true)) {
          throw IllegalArgumentException("File must have a .glsl extension: $fileName")
        }

        val dir = shadersDirProvider()
        if (!dir.exists()) dir.mkdirs()

        val dest = File(dir, fileName)
        val tmp = File(dir, "$fileName.tmp")
        appContext.contentResolver.openInputStream(uri)?.use { input ->
          FileOutputStream(tmp).use { output ->
            input.copyTo(output)
          }
        } ?: throw IllegalStateException("Unable to open selected file")

        if (tmp.length() == 0L) {
          tmp.delete()
          throw IllegalArgumentException("Selected shader file is empty")
        }

        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) {
          tmp.copyTo(dest, overwrite = true)
          tmp.delete()
        }
        fileName
      }
    }

  private fun resolveFileName(ctx: Context, uri: Uri): String? {
    if (uri.scheme == "content") {
      ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
          val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0) return cursor.getString(idx)
        }
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
  }
}
