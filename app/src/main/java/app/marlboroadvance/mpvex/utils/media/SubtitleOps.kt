package app.marlboroadvance.mpvex.utils.media

import android.util.Log
import `is`.xyz.mpv.MPVLib
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Automatically loads local subtitle files matching the video filename in the same folder.
 */
object SubtitleOps {
  private const val TAG = "SubtitleOps"

  suspend fun autoloadSubtitles(
    videoFilePath: String,
    videoFileName: String,
  ) = withContext(Dispatchers.IO) {
    try {
      if (videoFilePath.startsWith("fd://") || videoFilePath.startsWith("content://")) {
        return@withContext
      }
      autoloadLocalSubtitles(videoFilePath, videoFileName)
    } catch (e: Exception) {
      Log.e(TAG, "Error loading subtitles", e)
    }
  }

  private suspend fun autoloadLocalSubtitles(
    videoFilePath: String,
    videoFileName: String,
  ) {
    val videoFile = File(videoFilePath)
    val videoDirectory = videoFile.parentFile ?: return
    val baseName = videoFileName.substringBeforeLast('.')

    val subtitles =
      videoDirectory.listFiles()?.filter { file ->
        file.isFile &&
          isSubtitleFile(file.name) &&
          file.nameWithoutExtension.startsWith(baseName, ignoreCase = true)
      } ?: emptyList()

    if (subtitles.isNotEmpty()) {
      withContext(Dispatchers.Main) {
        subtitles.forEachIndexed { index, subtitle ->
          val flag = if (index == 0) "select" else "auto"
          MPVLib.command("sub-add", subtitle.absolutePath, flag, subtitle.name)
          Log.d(TAG, "Loaded local subtitle: ${subtitle.name} (flag=$flag)")
        }
      }
    }
  }

  private fun isSubtitleFile(fileName: String): Boolean {
    val extension = fileName.substringAfterLast('.', "").lowercase(Locale.getDefault())
    return extension in setOf(
      "srt", "vtt", "ass", "ssa",
      "sub", "idx", "sup",
      "xml", "ttml", "dfxp", "itt", "ebu", "imsc", "usf",
      "sbv", "srv1", "srv2", "srv3", "json",
      "sami", "smi", "mpl", "pjs", "stl", "rt", "psb", "cap",
      "scc", "vttx",
      "lrc", "krc",
      "txt", "pgs",
    )
  }
}
