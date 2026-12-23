package app.marlboroadvance.mpvex.ui.browser.folderlist

import android.app.Application
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.marlboroadvance.mpvex.domain.media.model.VideoFolder
import app.marlboroadvance.mpvex.domain.playbackstate.repository.PlaybackStateRepository
import app.marlboroadvance.mpvex.preferences.AppearancePreferences
import app.marlboroadvance.mpvex.preferences.BrowserPreferences
import app.marlboroadvance.mpvex.preferences.FoldersPreferences
import app.marlboroadvance.mpvex.repository.MediaFileRepository
import app.marlboroadvance.mpvex.repository.VideoStatCache
import app.marlboroadvance.mpvex.ui.browser.base.BaseBrowserViewModel
import app.marlboroadvance.mpvex.utils.media.MediaIdentifier
import app.marlboroadvance.mpvex.utils.media.MediaLibraryEvents
import app.marlboroadvance.mpvex.utils.media.MetadataRetrieval
import app.marlboroadvance.mpvex.utils.permission.PermissionUtils
import app.marlboroadvance.mpvex.utils.storage.FolderWhitelistFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

data class FolderWithNewCount(
  val folder: VideoFolder,
  val newVideoCount: Int = 0,
)

class FolderListViewModel(
  application: Application,
) : BaseBrowserViewModel(application),
  KoinComponent {
  private val foldersPreferences: FoldersPreferences by inject()
  private val appearancePreferences: AppearancePreferences by inject()
  private val browserPreferences: BrowserPreferences by inject()
  private val playbackStateRepository: PlaybackStateRepository by inject()

  private val _videoFolders = MutableStateFlow<List<VideoFolder>>(emptyList())
  val videoFolders: StateFlow<List<VideoFolder>> = _videoFolders.asStateFlow()

  private val _foldersWithNewCount = MutableStateFlow<List<FolderWithNewCount>>(emptyList())
  val foldersWithNewCount: StateFlow<List<FolderWithNewCount>> = _foldersWithNewCount.asStateFlow()

  private val _isWhitelistEmpty = MutableStateFlow(foldersPreferences.whitelistedFolders.get().isEmpty())
  val isWhitelistEmpty: StateFlow<Boolean> = _isWhitelistEmpty.asStateFlow()

  private val _isLoading = MutableStateFlow(false)
  val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

  private val _hasCompletedInitialLoad = MutableStateFlow(false)
  val hasCompletedInitialLoad: StateFlow<Boolean> = _hasCompletedInitialLoad.asStateFlow()

  private val _scanStatus = MutableStateFlow<String?>(null)
  val scanStatus: StateFlow<String?> = _scanStatus.asStateFlow()

  private var currentScanJob: Job? = null

  companion object {
    private const val TAG = "FolderListViewModel"

    fun factory(application: Application) =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = FolderListViewModel(application) as T
      }
  }

  init {
    // React immediately to whitelist or subfolder-inclusion preference updates
    viewModelScope.launch {
      combine(
        foldersPreferences.whitelistedFolders.changes(),
        foldersPreferences.includeSubfolders.changes(),
      ) { whitelist, includeSubfolders ->
        whitelist to includeSubfolders
      }.collectLatest { (whitelist, includeSubfolders) ->
        _isWhitelistEmpty.value = whitelist.isEmpty()
        MediaFileRepository.clearCache()
        if (whitelist.isEmpty()) {
          currentScanJob?.cancel()
          _videoFolders.value = emptyList()
          _foldersWithNewCount.value = emptyList()
          _isLoading.value = false
          _hasCompletedInitialLoad.value = true
          _scanStatus.value = null
        } else {
          loadWhitelistedFolders(whitelist, includeSubfolders)
        }
      }
    }

    // Refresh on global media library events
    viewModelScope.launch(Dispatchers.IO) {
      MediaLibraryEvents.changes.collectLatest {
        val whitelist = foldersPreferences.whitelistedFolders.get()
        if (whitelist.isNotEmpty()) {
          MediaFileRepository.clearCache()
          loadWhitelistedFolders(whitelist, foldersPreferences.includeSubfolders.get())
        }
      }
    }
  }

  override fun refresh() {
    val whitelist = foldersPreferences.whitelistedFolders.get()
    val includeSubfolders = foldersPreferences.includeSubfolders.get()
    _isWhitelistEmpty.value = whitelist.isEmpty()
    if (whitelist.isEmpty()) {
      _videoFolders.value = emptyList()
      _foldersWithNewCount.value = emptyList()
      _isLoading.value = false
      _hasCompletedInitialLoad.value = true
      return
    }
    _isLoading.value = true
    MediaFileRepository.clearCache()
    viewModelScope.launch(Dispatchers.IO) {
      triggerWhitelistedMediaScan(whitelist)
      loadWhitelistedFolders(whitelist, includeSubfolders)
    }
  }

  private suspend fun triggerWhitelistedMediaScan(whitelist: Set<String>) =
    withContext(Dispatchers.IO) {
      try {
        val (accessible, _) = FolderWhitelistFilter.partitionAccessible(whitelist)
        if (accessible.isEmpty()) return@withContext
        android.media.MediaScannerConnection.scanFile(
          getApplication(),
          accessible.toTypedArray(),
          null,
        ) { path, uri ->
          Log.d(TAG, "Whitelisted media scan completed for: $path -> $uri")
        }
      } catch (e: Exception) {
        Log.e(TAG, "Failed to trigger whitelisted media scan", e)
      }
    }

  fun recalculateNewVideoCounts() {
    calculateNewVideoCounts(_videoFolders.value)
  }

  private fun calculateNewVideoCounts(folders: List<VideoFolder>) {
    viewModelScope.launch(Dispatchers.IO) {
      try {
        if (!appearancePreferences.showUnplayedOldVideoLabel.get()) {
          _foldersWithNewCount.value = folders.map { FolderWithNewCount(it, 0) }
          return@launch
        }

        val thresholdDays = appearancePreferences.unplayedOldVideoDays.get()
        val thresholdMillis = thresholdDays * 24 * 60 * 60 * 1000L
        val currentTime = System.currentTimeMillis()

        val foldersWithCounts = folders.map { folder ->
          try {
            val videos = MediaFileRepository.getVideosInFolder(getApplication(), folder.bucketId)
            val newCount = videos.count { video ->
              val isRecent = (currentTime - video.dateModified * 1000) <= thresholdMillis
              val playbackState = playbackStateRepository.getVideoDataByTitle(MediaIdentifier.forLocalPath(video.path))
              isRecent && playbackState == null
            }
            FolderWithNewCount(folder, newCount)
          } catch (e: Exception) {
            Log.e(TAG, "Error counting new videos for folder ${folder.name}", e)
            FolderWithNewCount(folder, 0)
          }
        }
        _foldersWithNewCount.value = foldersWithCounts
      } catch (e: Exception) {
        Log.e(TAG, "Error calculating new video counts", e)
        _foldersWithNewCount.value = folders.map { FolderWithNewCount(it, 0) }
      }
    }
  }

  private fun loadWhitelistedFolders(
    whitelist: Set<String>,
    includeSubfolders: Boolean,
  ) {
    currentScanJob?.cancel()
    currentScanJob = viewModelScope.launch(Dispatchers.IO) {
      try {
        val hasExistingData = _videoFolders.value.isNotEmpty()
        if (!hasExistingData) {
          _isLoading.value = true
          _scanStatus.value = "Scanning whitelisted folders..."
        }

        val scanned = MediaFileRepository.getWhitelistedVideoFolders(
          context = getApplication(),
          whitelistedFolders = whitelist,
          includeSubfolders = includeSubfolders,
        )

        val hasPermission = PermissionUtils.hasStoragePermission(getApplication<Application>())
        if (scanned.isEmpty() && hasExistingData && !hasPermission) {
          Log.w(TAG, "Storage permission revoked; preserving previous folder list")
          return@launch
        }

        _videoFolders.value = scanned
        _isLoading.value = false
        _hasCompletedInitialLoad.value = true

        calculateNewVideoCounts(scanned)

        for (folder in scanned) {
          VideoStatCache.preload(getApplication(), folder.bucketId)
        }

        if (scanned.isNotEmpty() && MetadataRetrieval.isFolderMetadataNeeded(browserPreferences)) {
          _scanStatus.value = "Processing metadata..."
          val enriched = MetadataRetrieval.enrichFoldersIfNeeded(
            context = getApplication(),
            folders = scanned,
            browserPreferences = browserPreferences,
            metadataCache = metadataCache,
            onProgress = { processed, total ->
              _scanStatus.value = "Processing metadata $processed/$total"
            },
          )
          _videoFolders.value = enriched
        }
      } catch (ce: kotlinx.coroutines.CancellationException) {
        throw ce
      } catch (e: Exception) {
        Log.e(TAG, "Error loading whitelisted folders", e)
        _hasCompletedInitialLoad.value = true
      } finally {
        _isLoading.value = false
        _scanStatus.value = null
      }
    }
  }
}
