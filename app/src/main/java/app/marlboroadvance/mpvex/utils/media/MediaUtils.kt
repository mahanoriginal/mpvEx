package app.marlboroadvance.mpvex.utils.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import app.marlboroadvance.mpvex.BuildConfig
import app.marlboroadvance.mpvex.domain.media.model.Video
import app.marlboroadvance.mpvex.ui.player.PlayerActivity
import java.io.File

object MediaUtils {
  fun playFile(
    source: Any,
    context: Context,
    launchSource: String? = null,
  ) {
    val uri =
      when (source) {
        is Video -> {
          val intent = Intent(Intent.ACTION_VIEW, source.uri)
          intent.setClass(context, PlayerActivity::class.java)
          intent.putExtra("internal_launch", true)
          launchSource?.let { intent.putExtra("launch_source", it) }
          if (launchSource != null && launchSource.contains("playlist")) {
            intent.putExtra("title", source.displayName)
          }
          context.startActivity(intent)
          return
        }

        is String -> {
          if (source.isBlank()) return
          if (source.startsWith("/") || source.startsWith("file://")) {
            val filePath = source.removePrefix("file://")
            Uri.fromFile(File(filePath))
          } else {
            val parsedUri = source.toUri()
            parsedUri.scheme?.let { parsedUri } ?: "file://$source".toUri()
          }
        }

        is Uri -> source
        else -> {
          android.util.Log.e("MediaUtils", "Unsupported source type: ${source::class.java}")
          return
        }
      }

    val intent = Intent(Intent.ACTION_VIEW, uri)
    intent.setClass(context, PlayerActivity::class.java)
    intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    launchSource?.let { intent.putExtra("launch_source", it) }
    context.startActivity(intent)
  }

  fun shareVideos(
    context: Context,
    videos: List<Video>,
  ) {
    if (videos.isEmpty()) return

    fun toSharableUri(v: Video): Uri? =
      v.uri.takeIf { it.scheme.equals("content", true) } ?: run {
        runCatching {
          FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".provider", File(v.path))
        }.getOrNull()
      }

    val uris = videos.mapNotNull { toSharableUri(it) }
    if (uris.isEmpty()) return

    val intent =
      if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
          type = "video/*"
          putExtra(Intent.EXTRA_STREAM, uris.first())
          putExtra(Intent.EXTRA_SUBJECT, videos.first().displayName)
          putExtra(Intent.EXTRA_TITLE, videos.first().displayName)
          clipData = android.content.ClipData.newRawUri(videos.first().displayName, uris.first())
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
          type = "video/*"
          putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
          putExtra(Intent.EXTRA_SUBJECT, "Sharing ${uris.size} videos")
          val clip = android.content.ClipData.newRawUri(videos.first().displayName, uris.first())
          uris.drop(1).forEach { u -> clip.addItem(android.content.ClipData.Item(u)) }
          clipData = clip
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      }

    context.startActivity(
      Intent.createChooser(
        intent,
        if (uris.size == 1) "Share video" else "Share ${uris.size} videos",
      ),
    )
  }
}
