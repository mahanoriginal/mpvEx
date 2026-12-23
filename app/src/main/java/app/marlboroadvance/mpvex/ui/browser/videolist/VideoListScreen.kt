package app.marlboroadvance.mpvex.ui.browser.videolist

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import app.marlboroadvance.mpvex.domain.media.model.Video
import app.marlboroadvance.mpvex.domain.thumbnail.ThumbnailRepository
import app.marlboroadvance.mpvex.preferences.AppearancePreferences
import app.marlboroadvance.mpvex.preferences.BrowserPreferences
import app.marlboroadvance.mpvex.preferences.GesturePreferences
import app.marlboroadvance.mpvex.preferences.MediaLayoutMode
import app.marlboroadvance.mpvex.preferences.SortOrder
import app.marlboroadvance.mpvex.preferences.VideoSortType
import app.marlboroadvance.mpvex.preferences.preference.collectAsState
import app.marlboroadvance.mpvex.presentation.Screen
import app.marlboroadvance.mpvex.presentation.components.pullrefresh.PullRefreshBox
import app.marlboroadvance.mpvex.ui.browser.LocalNavigationBarHeight
import app.marlboroadvance.mpvex.ui.browser.cards.VideoCard
import app.marlboroadvance.mpvex.ui.browser.components.BrowserTopBar
import app.marlboroadvance.mpvex.ui.browser.dialogs.AddToPlaylistDialog
import app.marlboroadvance.mpvex.ui.browser.dialogs.GridColumnSelector
import app.marlboroadvance.mpvex.ui.browser.dialogs.SortDialog
import app.marlboroadvance.mpvex.ui.browser.dialogs.ViewModeSelector
import app.marlboroadvance.mpvex.ui.browser.dialogs.VisibilityToggle
import app.marlboroadvance.mpvex.ui.browser.fab.FabScrollHelper
import app.marlboroadvance.mpvex.ui.browser.selection.SelectionManager
import app.marlboroadvance.mpvex.ui.browser.selection.rememberSelectionManager
import app.marlboroadvance.mpvex.ui.browser.states.EmptyState
import app.marlboroadvance.mpvex.ui.mediainfo.MediaInfoActivity
import app.marlboroadvance.mpvex.ui.preferences.PreferencesScreen
import app.marlboroadvance.mpvex.ui.utils.LocalBackStack
import app.marlboroadvance.mpvex.utils.history.RecentlyPlayedOps
import app.marlboroadvance.mpvex.utils.media.MediaLibraryEvents
import app.marlboroadvance.mpvex.utils.media.MediaUtils
import app.marlboroadvance.mpvex.utils.sort.SortUtils
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import my.nanihadesuka.compose.LazyColumnScrollbar
import my.nanihadesuka.compose.LazyVerticalGridScrollbar
import my.nanihadesuka.compose.ScrollbarSettings
import org.koin.compose.koinInject
import java.io.File
import kotlin.math.roundToInt

@Serializable
data class VideoListScreen(
  private val bucketId: String,
  private val folderName: String,
) : Screen {
  @OptIn(ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  override fun Content() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val backstack = LocalBackStack.current
    val browserPreferences = koinInject<BrowserPreferences>()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val navigationBarHeight = LocalNavigationBarHeight.current

    val viewModel: VideoListViewModel =
      viewModel(
        key = "VideoListViewModel_$bucketId",
        factory = VideoListViewModel.factory(context.applicationContext as android.app.Application, bucketId),
      )
    val videos by viewModel.videos.collectAsState()
    val videosWithPlaybackInfo by viewModel.videosWithPlaybackInfo.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val hasCompletedInitialLoad by viewModel.hasCompletedInitialLoad.collectAsState()
    val recentlyPlayedFilePath by viewModel.recentlyPlayedFilePath.collectAsState()
    val lastPlayedInFolderPath by viewModel.lastPlayedInFolderPath.collectAsState()

    val videoSortType by browserPreferences.videoSortType.collectAsState()
    val videoSortOrder by browserPreferences.videoSortOrder.collectAsState()
    val sortedVideosWithInfo =
      remember(videos, videosWithPlaybackInfo, videoSortType, videoSortOrder) {
        if (videos.isEmpty() && videosWithPlaybackInfo.isEmpty()) {
          emptyList()
        } else {
          val infoById = videosWithPlaybackInfo.associateBy { it.video.id }
          val baseVideos = if (videosWithPlaybackInfo.isNotEmpty()) {
            videosWithPlaybackInfo.map { it.video }
          } else {
            videos
          }
          SortUtils.sortVideos(baseVideos, videoSortType, videoSortOrder).map { video ->
            infoById[video.id] ?: VideoWithPlaybackInfo(video)
          }
        }
      }

    val selectionManager =
      rememberSelectionManager(
        items = sortedVideosWithInfo.map { it.video },
        getId = { it.id },
        onDeleteItems = { _, _ -> Pair(0, 0) },
        onOperationComplete = { viewModel.refresh() },
      )

    val isRefreshing = remember { mutableStateOf(false) }
    val sortDialogOpen = rememberSaveable { mutableStateOf(false) }
    val addToPlaylistDialogOpen = rememberSaveable { mutableStateOf(false) }
    val displayFolderName = videos.firstOrNull()?.bucketDisplayName ?: folderName
    val isFabVisible = remember { mutableStateOf(true) }

    BackHandler(enabled = selectionManager.isInSelectionMode) {
      selectionManager.clear()
    }

    DisposableEffect(lifecycleOwner) {
      var isFirstResume = true
      val observer =
        LifecycleEventObserver { _, event ->
          if (event == Lifecycle.Event.ON_RESUME) {
            if (isFirstResume) isFirstResume = false else viewModel.refreshPlaybackInfo()
          }
        }
      lifecycleOwner.lifecycle.addObserver(observer)
      onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
      topBar = {
        BrowserTopBar(
          title = displayFolderName,
          isInSelectionMode = selectionManager.isInSelectionMode,
          selectedCount = selectionManager.selectedCount,
          totalCount = sortedVideosWithInfo.size,
          onBackClick = {
            if (selectionManager.isInSelectionMode) selectionManager.clear() else backstack.removeLastOrNull()
          },
          onCancelSelection = { selectionManager.clear() },
          onSortClick = { sortDialogOpen.value = true },
          onSettingsClick = { backstack.add(PreferencesScreen) },
          isSingleSelection = selectionManager.isSingleSelection,
          onInfoClick = {
            if (selectionManager.isSingleSelection) {
              val video = selectionManager.getSelectedItems().firstOrNull()
              if (video != null) {
                val intent = Intent(context, MediaInfoActivity::class.java).apply {
                  action = Intent.ACTION_VIEW
                  data = video.uri
                }
                context.startActivity(intent)
                selectionManager.clear()
              }
            }
          },
          onShareClick = { selectionManager.shareSelected() },
          onPlayClick = { selectionManager.playSelected() },
          onSelectAll = { selectionManager.selectAll() },
          onInvertSelection = { selectionManager.invertSelection() },
          onDeselectAll = { selectionManager.clear() },
          onAddToPlaylistClick = { addToPlaylistDialogOpen.value = true },
        )
      },
      floatingActionButton = {
        if (sortedVideosWithInfo.isNotEmpty()) {
          TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { PlainTooltip { Text("Play recently played or first video") } },
            state = rememberTooltipState(),
          ) {
            FloatingActionButton(
              modifier = Modifier
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(bottom = navigationBarHeight)
                .animateFloatingActionButton(
                  visible = !selectionManager.isInSelectionMode && isFabVisible.value,
                  alignment = Alignment.BottomEnd,
                ),
              onClick = {
                coroutineScope.launch {
                  val folderPath = sortedVideosWithInfo.firstOrNull()?.video?.path?.let { File(it).parent } ?: ""
                  val lastPlayedInFolder = RecentlyPlayedOps.getRecentlyPlayed(limit = 100)
                    .firstOrNull { File(it.filePath).parent == folderPath }
                  if (lastPlayedInFolder != null) {
                    MediaUtils.playFile(lastPlayedInFolder.filePath, context, "recently_played_button")
                  } else {
                    MediaUtils.playFile(sortedVideosWithInfo.first().video, context, "first_video_button")
                  }
                }
              },
            ) {
              Icon(Icons.Filled.PlayArrow, contentDescription = "Play recently played or first video")
            }
          }
        }
      },
    ) { padding ->
      val autoScrollToLastPlayed by browserPreferences.autoScrollToLastPlayed.collectAsState()

      Box(modifier = Modifier.fillMaxSize()) {
        VideoListContent(
          folderId = bucketId,
          videosWithInfo = sortedVideosWithInfo,
          isLoading = isLoading,
          hasCompletedInitialLoad = hasCompletedInitialLoad,
          isRefreshing = isRefreshing,
          recentlyPlayedFilePath = lastPlayedInFolderPath ?: recentlyPlayedFilePath,
          autoScrollToLastPlayed = autoScrollToLastPlayed,
          onRefresh = { viewModel.refresh() },
          selectionManager = selectionManager,
          onVideoClick = { video ->
            if (selectionManager.isInSelectionMode) {
              selectionManager.toggle(video)
            } else {
              MediaUtils.playFile(video, context, "video_list")
            }
          },
          onVideoLongClick = { video -> selectionManager.toggle(video) },
          isFabVisible = isFabVisible,
          modifier = Modifier.padding(padding),
        )
      }

      VideoSortDialog(
        isOpen = sortDialogOpen.value,
        onDismiss = { sortDialogOpen.value = false },
        sortType = videoSortType,
        sortOrder = videoSortOrder,
        onSortTypeChange = { browserPreferences.videoSortType.set(it) },
        onSortOrderChange = { browserPreferences.videoSortOrder.set(it) },
        onRefresh = { viewModel.refresh() },
      )

      AddToPlaylistDialog(
        isOpen = addToPlaylistDialogOpen.value,
        videos = selectionManager.getSelectedItems(),
        onDismiss = { addToPlaylistDialogOpen.value = false },
        onSuccess = {
          selectionManager.clear()
          viewModel.refresh()
        },
      )
    }
  }
}

@Composable
private fun VideoListContent(
  folderId: String,
  videosWithInfo: List<VideoWithPlaybackInfo>,
  isLoading: Boolean,
  hasCompletedInitialLoad: Boolean,
  isRefreshing: androidx.compose.runtime.MutableState<Boolean>,
  recentlyPlayedFilePath: String?,
  autoScrollToLastPlayed: Boolean,
  onRefresh: suspend () -> Unit,
  selectionManager: SelectionManager<Video, Long>,
  onVideoClick: (Video) -> Unit,
  onVideoLongClick: (Video) -> Unit,
  isFabVisible: androidx.compose.runtime.MutableState<Boolean>,
  modifier: Modifier = Modifier,
) {
  val thumbnailRepository = koinInject<ThumbnailRepository>()
  val gesturePreferences = koinInject<GesturePreferences>()
  val browserPreferences = koinInject<BrowserPreferences>()
  val mediaLayoutMode by browserPreferences.mediaLayoutMode.collectAsState()
  val videoGridColumnsPortrait by browserPreferences.videoGridColumnsPortrait.collectAsState()
  val videoGridColumnsLandscape by browserPreferences.videoGridColumnsLandscape.collectAsState()
  val configuration = androidx.compose.ui.platform.LocalConfiguration.current
  val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
  val videoGridColumns = if (isLandscape) videoGridColumnsLandscape else videoGridColumnsPortrait
  val tapThumbnailToSelect by gesturePreferences.tapThumbnailToSelect.collectAsState()
  val showSubtitleIndicator by browserPreferences.showSubtitleIndicator.collectAsState()
  val showVideoThumbnails by browserPreferences.showVideoThumbnails.collectAsState()
  val density = LocalDensity.current
  val navigationBarHeight = LocalNavigationBarHeight.current
  val thumbWidthDp = if (mediaLayoutMode == MediaLayoutMode.GRID) 160.dp else 128.dp
  val aspect = 16f / 9f
  val thumbWidthPx = with(density) { thumbWidthDp.roundToPx() }
  val thumbHeightPx = (thumbWidthPx / aspect).roundToInt()

  LaunchedEffect(folderId, showVideoThumbnails, videosWithInfo.size, thumbWidthPx, thumbHeightPx) {
    if (showVideoThumbnails && videosWithInfo.isNotEmpty()) {
      kotlinx.coroutines.delay(350)
      thumbnailRepository.startFolderThumbnailGeneration(
        folderId = folderId,
        videos = videosWithInfo.map { it.video },
        widthPx = thumbWidthPx,
        heightPx = thumbHeightPx,
      )
    }
  }

  val showLoading = isLoading && videosWithInfo.isEmpty()
  val showEmpty = videosWithInfo.isEmpty() && !isLoading && hasCompletedInitialLoad

  when {
    showLoading -> {
      Box(
        modifier = modifier
          .fillMaxSize()
          .padding(bottom = 80.dp),
        contentAlignment = Alignment.Center,
      ) {
        CircularProgressIndicator(
          modifier = Modifier.size(48.dp),
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }

    showEmpty -> {
      Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(
          icon = Icons.Filled.VideoLibrary,
          title = "No videos in this folder",
          message = "Videos you add to this folder will appear here",
        )
      }
    }

    else -> {
      val rememberedListIndex = rememberSaveable { mutableIntStateOf(0) }
      val rememberedListOffset = rememberSaveable { mutableIntStateOf(0) }
      val rememberedGridIndex = rememberSaveable { mutableIntStateOf(0) }
      val rememberedGridOffset = rememberSaveable { mutableIntStateOf(0) }

      val initialListIndex = if (rememberedListIndex.intValue > 0) {
        rememberedListIndex.intValue
      } else if (autoScrollToLastPlayed && recentlyPlayedFilePath != null) {
        videosWithInfo.indexOfFirst { it.video.path == recentlyPlayedFilePath }.coerceAtLeast(0)
      } else 0

      val initialGridIndex = if (rememberedGridIndex.intValue > 0) {
        rememberedGridIndex.intValue
      } else if (autoScrollToLastPlayed && recentlyPlayedFilePath != null) {
        videosWithInfo.indexOfFirst { it.video.path == recentlyPlayedFilePath }.coerceAtLeast(0)
      } else 0

      val listState = rememberLazyListState(initialListIndex, rememberedListOffset.intValue)
      val gridState = rememberLazyGridState(initialGridIndex, rememberedGridOffset.intValue)

      LaunchedEffect(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) {
        rememberedListIndex.intValue = listState.firstVisibleItemIndex
        rememberedListOffset.intValue = listState.firstVisibleItemScrollOffset
      }
      LaunchedEffect(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) {
        rememberedGridIndex.intValue = gridState.firstVisibleItemIndex
        rememberedGridOffset.intValue = gridState.firstVisibleItemScrollOffset
      }

      FabScrollHelper.trackScrollForFabVisibility(
        listState = listState,
        gridState = if (mediaLayoutMode == MediaLayoutMode.GRID) gridState else null,
        isFabVisible = isFabVisible,
        expanded = false,
        onExpandedChange = {},
      )

      val isAtTop by remember {
        derivedStateOf {
          if (mediaLayoutMode == MediaLayoutMode.GRID) {
            gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
          } else {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
          }
        }
      }

      val scrollbarAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isAtTop || videosWithInfo.size <= 20) 0f else 1f,
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 200),
        label = "scrollbarAlpha",
      )

      PullRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        listState = listState,
        modifier = modifier.fillMaxSize(),
      ) {
        if (mediaLayoutMode == MediaLayoutMode.GRID) {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .padding(bottom = navigationBarHeight),
          ) {
            LazyVerticalGridScrollbar(
              state = gridState,
              settings = ScrollbarSettings(
                thumbUnselectedColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f * scrollbarAlpha),
                thumbSelectedColor = MaterialTheme.colorScheme.primary.copy(alpha = scrollbarAlpha),
              ),
            ) {
              LazyVerticalGrid(
                columns = GridCells.Fixed(videoGridColumns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                items(
                  count = videosWithInfo.size,
                  key = { index -> "${videosWithInfo[index].video.id}_${videosWithInfo[index].video.path}" },
                ) { index ->
                  val videoWithInfo = videosWithInfo[index]
                  val isRecentlyPlayed = recentlyPlayedFilePath?.let { videoWithInfo.video.path == it } ?: false
                  VideoCard(
                    video = videoWithInfo.video,
                    progressPercentage = videoWithInfo.progressPercentage,
                    isRecentlyPlayed = isRecentlyPlayed,
                    isSelected = selectionManager.isSelected(videoWithInfo.video),
                    isOldAndUnplayed = videoWithInfo.isOldAndUnplayed,
                    isWatched = videoWithInfo.isWatched,
                    onClick = { onVideoClick(videoWithInfo.video) },
                    onLongClick = { onVideoLongClick(videoWithInfo.video) },
                    onThumbClick = if (tapThumbnailToSelect) {
                      { onVideoLongClick(videoWithInfo.video) }
                    } else {
                      { onVideoClick(videoWithInfo.video) }
                    },
                    isGridMode = true,
                    gridColumns = videoGridColumns,
                    showSubtitleIndicator = showSubtitleIndicator,
                    allowThumbnailGeneration = false,
                  )
                }
              }
            }
          }
        } else {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .padding(bottom = navigationBarHeight),
          ) {
            LazyColumnScrollbar(
              state = listState,
              settings = ScrollbarSettings(
                thumbUnselectedColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f * scrollbarAlpha),
                thumbSelectedColor = MaterialTheme.colorScheme.primary.copy(alpha = scrollbarAlpha),
              ),
            ) {
              LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 16.dp),
              ) {
                items(
                  count = videosWithInfo.size,
                  key = { index -> "${videosWithInfo[index].video.id}_${videosWithInfo[index].video.path}" },
                ) { index ->
                  val videoWithInfo = videosWithInfo[index]
                  val isRecentlyPlayed = recentlyPlayedFilePath?.let { videoWithInfo.video.path == it } ?: false
                  VideoCard(
                    video = videoWithInfo.video,
                    progressPercentage = videoWithInfo.progressPercentage,
                    isRecentlyPlayed = isRecentlyPlayed,
                    isSelected = selectionManager.isSelected(videoWithInfo.video),
                    isOldAndUnplayed = videoWithInfo.isOldAndUnplayed,
                    isWatched = videoWithInfo.isWatched,
                    onClick = { onVideoClick(videoWithInfo.video) },
                    onLongClick = { onVideoLongClick(videoWithInfo.video) },
                    onThumbClick = if (tapThumbnailToSelect) {
                      { onVideoLongClick(videoWithInfo.video) }
                    } else {
                      { onVideoClick(videoWithInfo.video) }
                    },
                    isGridMode = false,
                    showSubtitleIndicator = showSubtitleIndicator,
                    allowThumbnailGeneration = false,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun VideoSortDialog(
  isOpen: Boolean,
  onDismiss: () -> Unit,
  sortType: VideoSortType,
  sortOrder: SortOrder,
  onSortTypeChange: (VideoSortType) -> Unit,
  onSortOrderChange: (SortOrder) -> Unit,
  onRefresh: () -> Unit = {},
) {
  val browserPreferences = koinInject<BrowserPreferences>()
  val videoGridColumnsPortrait by browserPreferences.videoGridColumnsPortrait.collectAsState()
  val videoGridColumnsLandscape by browserPreferences.videoGridColumnsLandscape.collectAsState()
  val folderGridColumnsPortrait by browserPreferences.folderGridColumnsPortrait.collectAsState()
  val folderGridColumnsLandscape by browserPreferences.folderGridColumnsLandscape.collectAsState()

  val configuration = androidx.compose.ui.platform.LocalConfiguration.current
  val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

  val videoGridColumns = if (isLandscape) videoGridColumnsLandscape else videoGridColumnsPortrait
  val folderGridColumns = if (isLandscape) folderGridColumnsLandscape else folderGridColumnsPortrait
  val appearancePreferences = koinInject<AppearancePreferences>()
  val showThumbnails by browserPreferences.showVideoThumbnails.collectAsState()
  val showSizeChip by browserPreferences.showSizeChip.collectAsState()
  val showResolutionChip by browserPreferences.showResolutionChip.collectAsState()
  val showFramerateInResolution by browserPreferences.showFramerateInResolution.collectAsState()
  val showDateChip by browserPreferences.showDateChip.collectAsState()
  val showSubtitleIndicator by browserPreferences.showSubtitleIndicator.collectAsState()
  val unlimitedNameLines by appearancePreferences.unlimitedNameLines.collectAsState()
  val mediaLayoutMode by browserPreferences.mediaLayoutMode.collectAsState()

  val folderGridColumnSelector = if (mediaLayoutMode == MediaLayoutMode.GRID) {
    GridColumnSelector(
      label = "Folder Grid Columns (${if (isLandscape) "Landscape" else "Portrait"})",
      currentValue = folderGridColumns,
      onValueChange = {
        if (isLandscape) browserPreferences.folderGridColumnsLandscape.set(it)
        else browserPreferences.folderGridColumnsPortrait.set(it)
      },
      valueRange = if (isLandscape) 3f..5f else 2f..4f,
      steps = 1,
    )
  } else null

  val videoGridColumnSelector = if (mediaLayoutMode == MediaLayoutMode.GRID) {
    GridColumnSelector(
      label = "Grid Columns (${if (isLandscape) "Landscape" else "Portrait"})",
      currentValue = videoGridColumns,
      onValueChange = {
        if (isLandscape) browserPreferences.videoGridColumnsLandscape.set(it)
        else browserPreferences.videoGridColumnsPortrait.set(it)
      },
      valueRange = if (isLandscape) 3f..5f else 1f..3f,
      steps = 1,
    )
  } else null

  SortDialog(
    isOpen = isOpen,
    onDismiss = onDismiss,
    title = "Sort & View Options",
    sortType = sortType.displayName,
    onSortTypeChange = { typeName ->
      VideoSortType.entries.find { it.displayName == typeName }?.let(onSortTypeChange)
    },
    sortOrderAsc = sortOrder.isAscending,
    onSortOrderChange = { isAsc ->
      onSortOrderChange(if (isAsc) SortOrder.Ascending else SortOrder.Descending)
    },
    types = listOf(
      VideoSortType.Title.displayName,
      VideoSortType.Duration.displayName,
      VideoSortType.Date.displayName,
      VideoSortType.Size.displayName,
    ),
    icons = listOf(
      Icons.Filled.Title,
      Icons.Filled.AccessTime,
      Icons.Filled.CalendarToday,
      Icons.Filled.SwapVert,
    ),
    getLabelForType = { type, _ ->
      when (type) {
        VideoSortType.Title.displayName -> Pair("A-Z", "Z-A")
        VideoSortType.Duration.displayName -> Pair("Shortest", "Longest")
        VideoSortType.Date.displayName -> Pair("Oldest", "Newest")
        VideoSortType.Size.displayName -> Pair("Smallest", "Biggest")
        else -> Pair("Asc", "Desc")
      }
    },
    viewModeSelector = null,
    layoutModeSelector = ViewModeSelector(
      label = "Layout",
      firstOptionLabel = "List",
      secondOptionLabel = "Grid",
      firstOptionIcon = Icons.AutoMirrored.Filled.ViewList,
      secondOptionIcon = Icons.Filled.GridView,
      isFirstOptionSelected = mediaLayoutMode == MediaLayoutMode.LIST,
      onViewModeChange = { isFirstOption ->
        browserPreferences.mediaLayoutMode.set(
          if (isFirstOption) MediaLayoutMode.LIST else MediaLayoutMode.GRID,
        )
      },
    ),
    visibilityToggles = listOf(
      VisibilityToggle("Thumbnails", showThumbnails) { browserPreferences.showVideoThumbnails.set(it) },
      VisibilityToggle("Subtitle Indicator", showSubtitleIndicator) {
        browserPreferences.showSubtitleIndicator.set(it)
        MediaLibraryEvents.notifyChanged()
        onRefresh()
      },
      VisibilityToggle("Full Name", unlimitedNameLines) { appearancePreferences.unlimitedNameLines.set(it) },
      VisibilityToggle("Size", showSizeChip) { browserPreferences.showSizeChip.set(it) },
      VisibilityToggle("Resolution", showResolutionChip) { browserPreferences.showResolutionChip.set(it) },
      VisibilityToggle("Framerate", showFramerateInResolution) {
        browserPreferences.showFramerateInResolution.set(it)
        MediaLibraryEvents.notifyChanged()
        onRefresh()
      },
      VisibilityToggle("Date", showDateChip) { browserPreferences.showDateChip.set(it) },
    ),
    folderGridColumnSelector = folderGridColumnSelector,
    videoGridColumnSelector = videoGridColumnSelector,
  )
}
