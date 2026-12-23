package app.marlboroadvance.mpvex

import android.app.Application
import app.marlboroadvance.mpvex.database.repository.VideoMetadataCacheRepository
import app.marlboroadvance.mpvex.di.DatabaseModule
import app.marlboroadvance.mpvex.di.FileManagerModule
import app.marlboroadvance.mpvex.di.PreferencesModule
import app.marlboroadvance.mpvex.domain.enhancer.EnhancerManager
import app.marlboroadvance.mpvex.preferences.FoldersPreferences
import app.marlboroadvance.mpvex.presentation.crash.CrashActivity
import app.marlboroadvance.mpvex.presentation.crash.GlobalExceptionHandler
import app.marlboroadvance.mpvex.utils.media.MediaLibraryEvents
import app.marlboroadvance.mpvex.utils.storage.FolderWhitelistFilter
import `is`.xyz.mpv.FastThumbnails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.core.context.startKoin

@OptIn(KoinExperimentalAPI::class)
class App : Application() {
  private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val metadataCache: VideoMetadataCacheRepository by inject()
  private val enhancerManager: EnhancerManager by inject()
  private val foldersPreferences: FoldersPreferences by inject()

  override fun onCreate() {
    super.onCreate()

    startKoin {
      androidContext(this@App)
      modules(
        PreferencesModule,
        DatabaseModule,
        FileManagerModule,
        app.marlboroadvance.mpvex.di.domainModule,
      )
    }

    Thread.setDefaultUncaughtExceptionHandler(GlobalExceptionHandler(applicationContext, CrashActivity::class.java))

    FastThumbnails.initialize(this)

    // Extract bundled GLSL enhancement shaders asynchronously on startup/upgrade
    applicationScope.launch {
      runCatching {
        enhancerManager.ensureExtracted()
      }
    }

    // Perform cache maintenance on app startup (non-blocking)
    applicationScope.launch {
      runCatching {
        metadataCache.performMaintenance()
      }
    }

    // Only scan explicitly whitelisted folders on app launch (never scan full storage)
    applicationScope.launch {
      runCatching {
        triggerWhitelistedMediaScanOnLaunch()
      }
    }
  }

  private fun triggerWhitelistedMediaScanOnLaunch() {
    val whitelisted = foldersPreferences.whitelistedFolders.get()
    if (whitelisted.isEmpty()) return

    val (accessible, _) = FolderWhitelistFilter.partitionAccessible(whitelisted)
    if (accessible.isEmpty()) return

    try {
      android.media.MediaScannerConnection.scanFile(
        this,
        accessible.toTypedArray(),
        null,
      ) { path, _ ->
        android.util.Log.d("App", "Launch media scan completed for whitelisted folder: $path")
        MediaLibraryEvents.notifyChanged()
      }
    } catch (e: Exception) {
      android.util.Log.e("App", "Failed to trigger whitelisted media scan on launch", e)
    }
  }
}
