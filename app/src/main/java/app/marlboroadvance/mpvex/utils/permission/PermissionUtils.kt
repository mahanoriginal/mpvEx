package app.marlboroadvance.mpvex.utils.permission

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.marlboroadvance.mpvex.BuildConfig
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.PermissionState
import com.google.accompanist.permissions.PermissionStatus
import com.google.accompanist.permissions.rememberPermissionState

object PermissionUtils {
  fun getStoragePermission(): String =
    when {
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
        android.Manifest.permission.READ_MEDIA_VIDEO
      }
      else -> android.Manifest.permission.READ_EXTERNAL_STORAGE
    }

  fun hasStoragePermission(context: Context): Boolean {
    if (!BuildConfig.SCOPED_STORAGE_ONLY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      if (Environment.isExternalStorageManager()) {
        return true
      }
    }
    return ContextCompat.checkSelfPermission(
      context,
      getStoragePermission(),
    ) == PackageManager.PERMISSION_GRANTED
  }

  @OptIn(ExperimentalPermissionsApi::class)
  @Composable
  fun rememberStoragePermissionState(): PermissionState = rememberPermissionState(getStoragePermission())

  @OptIn(ExperimentalPermissionsApi::class)
  @Composable
  fun handleStoragePermission(onPermissionGranted: () -> Unit): PermissionState {
    val permissionState = rememberStoragePermissionState()
    val context = LocalContext.current
    var lifecycleTrigger by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
      val lifecycleOwner = context as? LifecycleOwner
      val observer =
        LifecycleEventObserver { _, event ->
          if (event == Lifecycle.Event.ON_RESUME) {
            lifecycleTrigger++
          }
        }
      lifecycleOwner?.lifecycle?.addObserver(observer)
      onDispose {
        lifecycleOwner?.lifecycle?.removeObserver(observer)
      }
    }

    val effectivePermissionState =
      remember(permissionState.status, lifecycleTrigger) {
        if (!BuildConfig.SCOPED_STORAGE_ONLY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          if (Environment.isExternalStorageManager()) {
            object : PermissionState {
              override val permission = permissionState.permission
              override val status = PermissionStatus.Granted
              override fun launchPermissionRequest() = permissionState.launchPermissionRequest()
            }
          } else {
            object : PermissionState {
              override val permission = permissionState.permission
              override val status = PermissionStatus.Denied(false)
              override fun launchPermissionRequest() = permissionState.launchPermissionRequest()
            }
          }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
          object : PermissionState {
            override val permission = permissionState.permission
            override val status = PermissionStatus.Granted
            override fun launchPermissionRequest() = permissionState.launchPermissionRequest()
          }
        } else {
          permissionState
        }
      }

    LaunchedEffect(effectivePermissionState.status) {
      if (effectivePermissionState.status == PermissionStatus.Granted) {
        onPermissionGranted()
      }
    }

    return effectivePermissionState
  }
}
