package app.marlboroadvance.mpvex.repository

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import app.marlboroadvance.mpvex.domain.media.model.Video
import app.marlboroadvance.mpvex.domain.media.model.VideoFolder
import app.marlboroadvance.mpvex.utils.media.MediaFormatUtils
import app.marlboroadvance.mpvex.utils.media.MediaInfoOps
import app.marlboroadvance.mpvex.utils.storage.FileFilterUtils
import app.marlboroadvance.mpvex.utils.storage.FileTypeUtils
import app.marlboroadvance.mpvex.utils.storage.FolderWhitelistFilter
import app.marlboroadvance.mpvex.utils.storage.StorageVolumeUtils
import app.marlboroadvance.mpvex.utils.storage.VideoScanUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Local-first media repository supporting explicit folder whitelisting.
 */
object MediaFileRepository {
  private const val TAG = "MediaFileRepository"

  @Volatile
  private var cachedAllFolders: List<VideoFolder>? = null
  private var cacheTimestamp: Long = 0L
  private const val CACHE_TTL_MS = 15_000L
  private val scanMutex = Mutex()

  fun clearCache() {
    Log.d(TAG, "Clearing media file caches")
    cachedAllFolders = null
    cacheTimestamp = 0L
  }

  private data class FolderAccumulator(
    val path: String,
    val name: String,
    var videoCount: Int = 0,
    var totalSize: Long = 0L,
    var totalDuration: Long = 0L,
    var lastModified: Long = 0L,
  )

  /**
   * Scans ONLY videos inside explicitly whitelisted folders (and optionally their subfolders).
   * Returns an empty list immediately when [whitelistedFolders] is empty so fresh installs
   * never scan full device storage.
   */
  suspend fun getWhitelistedVideoFolders(
    context: Context,
    whitelistedFolders: Set<String>,
    includeSubfolders: Boolean,
  ): List<VideoFolder> =
    withContext(Dispatchers.IO) {
      if (whitelistedFolders.isEmpty()) {
        return@withContext emptyList()
      }

      val (accessibleRoots, inaccessibleRoots) = FolderWhitelistFilter.partitionAccessible(whitelistedFolders)
      if (inaccessibleRoots.isNotEmpty()) {
        Log.w(TAG, "Skipping ${inaccessibleRoots.size} inaccessible whitelisted folder(s): $inaccessibleRoots")
      }
      if (accessibleRoots.isEmpty()) {
        return@withContext emptyList()
      }

      val foldersMap = mutableMapOf<String, FolderAccumulator>()

      // 1. Query MediaStore and strictly keep only rows inside accessible whitelisted folders
      try {
        val projection = arrayOf(
          MediaStore.Video.Media.DATA,
          MediaStore.Video.Media.SIZE,
          MediaStore.Video.Media.DURATION,
          MediaStore.Video.Media.DATE_MODIFIED,
        )

        context.contentResolver.query(
          MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
          projection,
          null,
          null,
          null,
        )?.use { cursor ->
          val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
          val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
          val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
          val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)

          while (cursor.moveToNext()) {
            val path = cursor.getString(dataCol) ?: continue
            val file = File(path)
            if (!file.exists()) continue

            val folderPath = FolderWhitelistFilter.normalizePath(file.parent ?: continue)
            if (!FolderWhitelistFilter.isFolderAllowed(folderPath, accessibleRoots, includeSubfolders)) {
              continue
            }

            val folderFile = File(folderPath)
            val size = cursor.getLong(sizeCol)
            val duration = cursor.getLong(durationCol)
            val dateModified = cursor.getLong(dateCol)

            val acc = foldersMap.getOrPut(folderPath) {
              FolderAccumulator(path = folderPath, name = folderFile.name)
            }
            acc.videoCount++
            acc.totalSize += size
            acc.totalDuration += duration
            if (dateModified > acc.lastModified) {
              acc.lastModified = dateModified
            }
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Error querying MediaStore for whitelisted folders", e)
      }

      // 2. Direct filesystem pass over whitelisted roots to catch unindexed / SD / OTG files
      for (rootPath in accessibleRoots) {
        val rootDir = File(rootPath)
        if (rootDir.exists() && rootDir.isDirectory && rootDir.canRead()) {
          scanWhitelistedDirectory(
            dir = rootDir,
            foldersMap = foldersMap,
            includeSubfolders = includeSubfolders,
            maxDepth = if (includeSubfolders) 6 else 0,
            currentDepth = 0,
          )
        }
      }

      foldersMap.values.map { acc ->
        VideoFolder(
          bucketId = acc.path,
          name = acc.name,
          path = acc.path,
          videoCount = acc.videoCount,
          totalSize = acc.totalSize,
          totalDuration = acc.totalDuration,
          lastModified = acc.lastModified,
        )
      }.sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

  private fun scanWhitelistedDirectory(
    dir: File,
    foldersMap: MutableMap<String, FolderAccumulator>,
    includeSubfolders: Boolean,
    maxDepth: Int,
    currentDepth: Int,
  ) {
    if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return
    if (currentDepth > 0 && FileFilterUtils.shouldSkipFolder(dir)) return

    val normalizedDir = FolderWhitelistFilter.normalizePath(dir.absolutePath)
    val children = dir.listFiles() ?: return
    val subdirs = mutableListOf<File>()
    var videoCount = 0
    var totalSize = 0L
    var lastModified = 0L

    for (child in children) {
      if (child.isDirectory) {
        if (includeSubfolders && currentDepth < maxDepth && !FileFilterUtils.shouldSkipFolder(child)) {
          subdirs.add(child)
        }
      } else if (child.isFile && !FileFilterUtils.shouldSkipFile(child) && FileTypeUtils.isVideoFile(child)) {
        videoCount++
        totalSize += child.length()
        val mod = child.lastModified() / 1000
        if (mod > lastModified) lastModified = mod
      }
    }

    if (videoCount > 0 && !foldersMap.containsKey(normalizedDir)) {
      foldersMap[normalizedDir] = FolderAccumulator(
        path = normalizedDir,
        name = dir.name,
        videoCount = videoCount,
        totalSize = totalSize,
        totalDuration = 0L,
        lastModified = lastModified,
      )
    }

    if (includeSubfolders && currentDepth < maxDepth) {
      for (subdir in subdirs) {
        scanWhitelistedDirectory(subdir, foldersMap, includeSubfolders, maxDepth, currentDepth + 1)
      }
    }
  }

  /**
   * Discovers device folders containing videos for the on-demand "Add Whitelisted Folders" picker UI.
   */
  suspend fun getAllVideoFolders(context: Context): List<VideoFolder> =
    withContext(Dispatchers.IO) {
      val now = System.currentTimeMillis()
      cachedAllFolders?.let { cached ->
        if (now - cacheTimestamp < CACHE_TTL_MS) {
          return@withContext cached
        }
      }

      scanMutex.withLock {
        cachedAllFolders?.let { cached ->
          if (System.currentTimeMillis() - cacheTimestamp < CACHE_TTL_MS) {
            return@withContext cached
          }
        }

        val foldersMap = mutableMapOf<String, FolderAccumulator>()

        try {
          val projection = arrayOf(
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_MODIFIED,
          )

          context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            null,
          )?.use { cursor ->
            val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)

            val folderSkipCache = mutableMapOf<String, Boolean>()

            while (cursor.moveToNext()) {
              val path = cursor.getString(dataCol) ?: continue
              val file = File(path)
              if (!file.exists()) continue

              val folderPath = FolderWhitelistFilter.normalizePath(file.parent ?: continue)
              val shouldSkip = folderSkipCache.getOrPut(folderPath) {
                FileFilterUtils.shouldSkipFolder(File(folderPath))
              }
              if (shouldSkip) continue

              val folderFile = File(folderPath)
              val size = cursor.getLong(sizeCol)
              val duration = cursor.getLong(durationCol)
              val dateModified = cursor.getLong(dateCol)

              val acc = foldersMap.getOrPut(folderPath) {
                FolderAccumulator(path = folderPath, name = folderFile.name)
              }
              acc.videoCount++
              acc.totalSize += size
              acc.totalDuration += duration
              if (dateModified > acc.lastModified) acc.lastModified = dateModified
            }
          }
        } catch (e: Exception) {
          Log.e(TAG, "Error querying MediaStore for folders", e)
        }

        try {
          val externalVolumes = StorageVolumeUtils.getExternalStorageVolumes(context)
          for (volume in externalVolumes) {
            val volumePath = StorageVolumeUtils.getVolumePath(volume) ?: continue
            val volumeDir = File(volumePath)
            if (volumeDir.exists() && volumeDir.canRead()) {
              scanWhitelistedDirectory(volumeDir, foldersMap, includeSubfolders = true, maxDepth = 4, currentDepth = 0)
            }
          }
        } catch (e: Exception) {
          Log.e(TAG, "Error scanning external volumes", e)
        }

        val result = foldersMap.values.map { acc ->
          VideoFolder(
            bucketId = acc.path,
            name = acc.name,
            path = acc.path,
            videoCount = acc.videoCount,
            totalSize = acc.totalSize,
            totalDuration = acc.totalDuration,
            lastModified = acc.lastModified,
          )
        }.sortedBy { it.name.lowercase(Locale.getDefault()) }

        cachedAllFolders = result
        cacheTimestamp = now
        result
      }
    }

  suspend fun getAllVideoFoldersFast(
    context: Context,
    onProgress: ((Int) -> Unit)? = null,
  ): List<VideoFolder> = getAllVideoFolders(context)

  suspend fun getVideosInFolder(
    context: Context,
    bucketId: String,
  ): List<Video> =
    withContext(Dispatchers.IO) {
      try {
        VideoScanUtils.getVideosInFolder(context, bucketId)
      } catch (e: Exception) {
        Log.e(TAG, "Error getting videos for folder $bucketId", e)
        emptyList()
      }
    }

  suspend fun getVideosForBuckets(
    context: Context,
    bucketIds: Set<String>,
  ): List<Video> =
    withContext(Dispatchers.IO) {
      val result = mutableListOf<Video>()
      for (id in bucketIds) {
        runCatching { result += getVideosInFolder(context, id) }
      }
      result
    }

  suspend fun getVideosFromFiles(
    context: Context,
    files: List<File>,
  ): List<Video> =
    withContext(Dispatchers.IO) {
      files.mapNotNull { file ->
        try {
          val folderPath = file.parent ?: ""
          val folderName = file.parentFile?.name ?: ""
          createVideoFromFile(context, file, folderPath, folderName)
        } catch (e: Exception) {
          Log.w(TAG, "Error creating video from file: ${file.absolutePath}", e)
          null
        }
      }
    }

  private suspend fun createVideoFromFile(
    context: Context,
    file: File,
    bucketId: String,
    bucketDisplayName: String,
  ): Video {
    val path = file.absolutePath
    val displayName = file.name
    val title = file.nameWithoutExtension
    val dateModified = file.lastModified() / 1000
    val extension = file.extension.lowercase(Locale.getDefault())
    val mimeType = FileTypeUtils.getMimeTypeFromExtension(extension)
    val uri = Uri.fromFile(file)

    var size = file.length()
    var duration = 0L
    var width = 0
    var height = 0
    var fps = 0f
    var hasEmbeddedSubtitles = false
    var subtitleCodec = ""

    MediaInfoOps.extractBasicMetadata(context, uri, displayName).onSuccess { metadata ->
      if (metadata.sizeBytes > 0) size = metadata.sizeBytes
      duration = metadata.durationMs
      width = metadata.width
      height = metadata.height
      fps = metadata.fps
      hasEmbeddedSubtitles = metadata.hasEmbeddedSubtitles
      subtitleCodec = metadata.subtitleCodec
    }

    return Video(
      id = path.hashCode().toLong(),
      title = title,
      displayName = displayName,
      path = path,
      uri = uri,
      duration = duration,
      durationFormatted = MediaFormatUtils.formatDuration(duration),
      size = size,
      sizeFormatted = MediaFormatUtils.formatFileSize(size),
      dateModified = dateModified,
      dateAdded = dateModified,
      mimeType = mimeType,
      bucketId = bucketId,
      bucketDisplayName = bucketDisplayName,
      width = width,
      height = height,
      fps = fps,
      resolution = MediaFormatUtils.formatResolutionWithFps(width, height, fps),
      hasEmbeddedSubtitles = hasEmbeddedSubtitles,
      subtitleCodec = subtitleCodec,
    )
  }
}
