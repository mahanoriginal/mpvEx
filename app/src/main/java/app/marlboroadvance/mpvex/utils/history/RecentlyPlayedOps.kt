package app.marlboroadvance.mpvex.utils.history

import android.annotation.SuppressLint
import android.net.Uri
import app.marlboroadvance.mpvex.database.entities.RecentlyPlayedEntity
import app.marlboroadvance.mpvex.domain.recentlyplayed.repository.RecentlyPlayedRepository
import app.marlboroadvance.mpvex.preferences.AdvancedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import java.io.File

object RecentlyPlayedOps {
  private val repository: RecentlyPlayedRepository by inject(RecentlyPlayedRepository::class.java)
  private val preferences: AdvancedPreferences by inject(AdvancedPreferences::class.java)

  suspend fun addRecentlyPlayed(
    filePath: String,
    fileName: String,
    videoTitle: String? = null,
    duration: Long = 0,
    fileSize: Long = 0,
    width: Int = 0,
    height: Int = 0,
    launchSource: String? = null,
    playlistId: Int? = null,
  ) {
    if (!preferences.enableRecentlyPlayed.get()) return
    repository.addRecentlyPlayed(
      filePath,
      fileName,
      videoTitle,
      duration,
      fileSize,
      width,
      height,
      launchSource,
      playlistId,
    )
  }

  suspend fun clearAll() {
    repository.clearAll()
  }

  suspend fun getLastPlayed(): String? =
    withContext(Dispatchers.IO) {
      val recent = runCatching { repository.getRecentlyPlayed(limit = 50) }.getOrDefault(emptyList())
      for (entity in recent) {
        val path = entity.filePath
        if (fileExists(path)) {
          return@withContext path
        } else {
          runCatching { repository.deleteByFilePath(path) }
        }
      }
      null
    }

  suspend fun hasRecentlyPlayed(): Boolean =
    withContext(Dispatchers.IO) {
      if (!preferences.enableRecentlyPlayed.get()) return@withContext false
      getLastPlayed() != null
    }

  suspend fun getRecentlyPlayed(limit: Int = 50): List<RecentlyPlayedEntity> =
    repository.getRecentlyPlayed(limit)

  @OptIn(ExperimentalCoroutinesApi::class)
  fun observeLastPlayedPath(): Flow<String?> =
    repository
      .observeLastPlayedForHighlight()
      .mapLatest { entity ->
        val path = entity?.filePath
        if (path.isNullOrEmpty() || !fileExists(path)) null else path
      }.distinctUntilChanged()
      .flowOn(Dispatchers.IO)

  suspend fun onVideoDeleted(filePath: String) {
    if (filePath.isBlank()) return
    withContext(Dispatchers.IO) {
      runCatching { repository.deleteByFilePath(filePath) }
    }
  }

  suspend fun onVideoRenamed(oldPath: String, newPath: String) {
    if (oldPath.isBlank() || newPath.isBlank()) return
    val newFileName = File(newPath).name
    runCatching {
      repository.updateFilePath(oldPath, newPath, newFileName)
    }
  }

  @SuppressLint("UseKtx")
  private fun fileExists(path: String): Boolean =
    runCatching {
      if (path.startsWith("/") || path.startsWith("file://")) {
        File(path.removePrefix("file://")).exists()
      } else {
        val scheme = Uri.parse(path).scheme
        if (scheme == null || scheme.equals("file", ignoreCase = true)) {
          File(path).exists()
        } else {
          scheme.equals("content", ignoreCase = true)
        }
      }
    }.getOrDefault(false)
}
