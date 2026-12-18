package com.example.ui.navigation

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.data.local.AppLanguage
import com.example.ui.screens.AlbumsScreen
import com.example.ui.screens.AuditQueueScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.TrackDetailScreen
import com.example.ui.viewmodel.LibraryViewModel
import kotlinx.serialization.Serializable

@Serializable object LibraryRoute

@Serializable object AuditQueueRoute

@Serializable object AlbumsRoute

@Serializable data class TrackDetailRoute(val uriString: String)

private data class TopDestination(
  val route: Any,
  val labelRes: Int,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagSyncApp(viewModel: LibraryViewModel = viewModel()) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val navController = rememberNavController()
  val snackbarHostState = remember { SnackbarHostState() }
  var showLanguageDialog by remember { mutableStateOf(false) }

  val requiredPermissions =
    remember {
      when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
          arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
          arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else ->
          arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
          )
      }
    }

  fun checkAudioPermissionGranted(): Boolean {
    val readPerm =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
      } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
      }
    return ContextCompat.checkSelfPermission(context, readPerm) ==
      PackageManager.PERMISSION_GRANTED
  }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
      viewModel.updateAudioPermission(checkAudioPermissionGranted())
    }

  val safFolderLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
      if (treeUri != null) {
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
          )
        }.onFailure {
          runCatching {
            context.contentResolver.takePersistableUriPermission(
              treeUri,
              Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
          }
        }
        viewModel.addSafFolder(treeUri)
      }
    }

  val writeRequestLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
      viewModel.onWritePermissionResult(result.resultCode == Activity.RESULT_OK)
    }

  val createHtmlReportLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
      if (uri != null) {
        viewModel.exportLibraryHtmlReport(uri)
      }
    }

  LaunchedEffect(uiState.pendingIntentSender) {
    val sender = uiState.pendingIntentSender ?: return@LaunchedEffect
    writeRequestLauncher.launch(IntentSenderRequest.Builder(sender).build())
    viewModel.clearPendingIntentSender()
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        viewModel.updateAudioPermission(checkAudioPermissionGranted(), autoScanIfGranted = true)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(Unit) {
    viewModel.updateAudioPermission(checkAudioPermissionGranted(), autoScanIfGranted = true)
  }

  LaunchedEffect(uiState.snackbarMessage) {
    val msg = uiState.snackbarMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearSnackbar()
  }

  val topDestinations =
    remember {
      listOf(
        TopDestination(
          route = LibraryRoute,
          labelRes = R.string.nav_library,
          selectedIcon = Icons.Rounded.LibraryMusic,
          unselectedIcon = Icons.Outlined.LibraryMusic,
          testTag = "nav_library",
        ),
        TopDestination(
          route = AuditQueueRoute,
          labelRes = R.string.nav_audit,
          selectedIcon = Icons.Rounded.CloudSync,
          unselectedIcon = Icons.Outlined.CloudSync,
          testTag = "nav_audit",
        ),
        TopDestination(
          route = AlbumsRoute,
          labelRes = R.string.nav_albums,
          selectedIcon = Icons.Rounded.Album,
          unselectedIcon = Icons.Outlined.Album,
          testTag = "nav_albums",
        ),
      )
    }

  val navBackStackEntry by navController.currentBackStackEntryAsState()
  val currentDestination = navBackStackEntry?.destination
  val isDetailScreen = currentDestination?.hasRoute<TrackDetailRoute>() == true

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavigationRail = maxWidth >= 600.dp

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      topBar = {
        if (!isDetailScreen) {
          TopAppBar(
            title = {
              Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
              )
            },
            actions = {
              IconButton(
                onClick = { showLanguageDialog = true },
                modifier = Modifier.testTag("language_picker_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Language,
                  contentDescription = stringResource(R.string.language_button_cd),
                )
              }
            },
            colors =
              TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
              ),
          )
        }
      },
      bottomBar = {
        if (!isDetailScreen && !useNavigationRail) {
          NavigationBar {
            topDestinations.forEach { dest ->
              val label = stringResource(dest.labelRes)
              val selected =
                currentDestination?.hierarchy?.any {
                  when (dest.route) {
                    is LibraryRoute -> it.hasRoute<LibraryRoute>()
                    is AuditQueueRoute -> it.hasRoute<AuditQueueRoute>()
                    is AlbumsRoute -> it.hasRoute<AlbumsRoute>()
                    else -> false
                  }
                } == true
              NavigationBarItem(
                selected = selected,
                onClick = {
                  navController.navigate(dest.route) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                  }
                },
                modifier = Modifier.testTag(dest.testTag),
                icon = {
                  val badgeCount =
                    if (dest.route is AuditQueueRoute) uiState.stats.pendingUpgradeTracksCount
                    else 0
                  BadgedBox(
                    badge = {
                      if (badgeCount > 0) {
                        Badge { Text(badgeCount.toString()) }
                      }
                    }
                  ) {
                    Icon(
                      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                      contentDescription = label,
                    )
                  }
                },
                label = { Text(label) },
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (!isDetailScreen && useNavigationRail) {
          NavigationRail {
            topDestinations.forEach { dest ->
              val label = stringResource(dest.labelRes)
              val selected =
                currentDestination?.hierarchy?.any {
                  when (dest.route) {
                    is LibraryRoute -> it.hasRoute<LibraryRoute>()
                    is AuditQueueRoute -> it.hasRoute<AuditQueueRoute>()
                    is AlbumsRoute -> it.hasRoute<AlbumsRoute>()
                    else -> false
                  }
                } == true
              NavigationRailItem(
                selected = selected,
                onClick = {
                  navController.navigate(dest.route) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                  }
                },
                modifier = Modifier.testTag(dest.testTag),
                icon = {
                  val badgeCount =
                    if (dest.route is AuditQueueRoute) uiState.stats.pendingUpgradeTracksCount
                    else 0
                  BadgedBox(
                    badge = {
                      if (badgeCount > 0) {
                        Badge { Text(badgeCount.toString()) }
                      }
                    }
                  ) {
                    Icon(
                      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                      contentDescription = label,
                    )
                  }
                },
                label = { Text(label) },
              )
            }
          }
        }

        Box(modifier = Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
          NavHost(
            navController = navController,
            startDestination = LibraryRoute,
            modifier = Modifier.fillMaxSize().widthIn(max = 840.dp),
          ) {
            composable<LibraryRoute> {
              LibraryScreen(
                uiState = uiState,
                onRequestAudioPermission = { permissionLauncher.launch(requiredPermissions) },
                onPickSafFolder = { safFolderLauncher.launch(null) },
                onScanLibrary = { viewModel.scanLibrary() },
                onAuditAll = { viewModel.auditTracksBatch() },
                onSyncAllMatched = { viewModel.syncAllMatchedTracks() },
                onCancelBatch = { viewModel.cancelBatchOperation() },
                onSelectFilter = { viewModel.setFilter(it) },
                onSearchQueryChange = { viewModel.setSearchQuery(it) },
                onOpenTrackDetail = { track ->
                  viewModel.openInspector(track)
                  navController.navigate(TrackDetailRoute(track.uriString))
                },
                onQuickTrackAction = { track -> viewModel.quickSyncTrack(track) },
              )
            }

            composable<AuditQueueRoute> {
              AuditQueueScreen(
                uiState = uiState,
                onAuditAll = { viewModel.auditTracksBatch() },
                onSyncAllMatched = { viewModel.syncAllMatchedTracks() },
                onSyncSingle = { track -> viewModel.quickSyncTrack(track) },
                onOpenTrackDetail = { track ->
                  viewModel.openInspector(track)
                  navController.navigate(TrackDetailRoute(track.uriString))
                },
                onToggleEmbedArt = { viewModel.setEmbedCoverArt(it) },
                onToggleOverwriteLessDetailed = { viewModel.setOverwriteLessDetailed(it) },
                onOpenLanguagePicker = { showLanguageDialog = true },
                onExportHtmlReport = {
                  createHtmlReportLauncher.launch("TagSync_Library_Report.html")
                },
              )
            }

            composable<AlbumsRoute> {
              AlbumsScreen(
                uiState = uiState,
                onAuditAlbum = { album -> viewModel.auditTracksBatch(album.tracks) },
                onSyncAlbum = { album -> viewModel.syncAllMatchedTracks(album.tracks) },
                onOpenTrackDetail = { track ->
                  viewModel.openInspector(track)
                  navController.navigate(TrackDetailRoute(track.uriString))
                },
              )
            }

            composable<TrackDetailRoute> { backStackEntry ->
              val route = backStackEntry.toRoute<TrackDetailRoute>()
              val track = uiState.allTracks.firstOrNull { it.uriString == route.uriString }
              TrackDetailScreen(
                track = track,
                inspectorState = uiState.inspectorState,
                onBack = { navController.popBackStack() },
                onOpenInspector = { viewModel.openInspector(it) },
                onAuditTrack = { viewModel.auditSingleTrack(it) },
                onSearchCandidates = { t, query -> viewModel.searchCandidatesInInspector(t, query) },
                onSelectCandidate = { t, cand -> viewModel.applyCandidateInInspector(t, cand) },
                onToggleField = { viewModel.toggleInspectorField(it) },
                onSelectAllRecommended = { viewModel.selectAllRecommendedDiffs(it) },
                onEditFieldOverride = { field, value ->
                  viewModel.setCustomFieldOverride(field, value)
                },
                onSyncTrack = { viewModel.syncInspectorTrack(it) },
              )
            }
          }
        }
      }
    }
  }

  if (showLanguageDialog) {
    LanguagePickerDialog(
      selected = uiState.preferences.appLanguage,
      onSelect = { language ->
        viewModel.setAppLanguage(language)
        showLanguageDialog = false
      },
      onDismiss = { showLanguageDialog = false },
    )
  }
}

@Composable
private fun LanguagePickerDialog(
  selected: AppLanguage,
  onSelect: (AppLanguage) -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(text = stringResource(R.string.language_title)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = stringResource(R.string.language_description),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(bottom = 8.dp),
        )
        listOf(
          AppLanguage.SYSTEM to R.string.language_system,
          AppLanguage.ENGLISH to R.string.language_english,
          AppLanguage.PERSIAN to R.string.language_persian,
        ).forEach { (lang, labelRes) ->
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { onSelect(lang) }
                .padding(horizontal = 8.dp, vertical = 10.dp)
                .testTag("language_option_${lang.code}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            RadioButton(
              selected = selected == lang,
              onClick = { onSelect(lang) },
            )
            Text(
              text = stringResource(labelRes),
              style = MaterialTheme.typography.bodyLarge,
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text(text = stringResource(R.string.dialog_close))
      }
    },
  )
}
