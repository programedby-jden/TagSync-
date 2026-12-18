package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.TagSyncStatus
import com.example.data.local.TrackEntity
import com.example.ui.components.TrackLibraryCard
import com.example.ui.theme.LocalTagSyncColors
import com.example.ui.viewmodel.LibraryFilter
import com.example.ui.viewmodel.LibraryStats
import com.example.ui.viewmodel.LibraryUiState

@Composable
fun LibraryScreen(
  uiState: LibraryUiState,
  onRequestAudioPermission: () -> Unit,
  onPickSafFolder: () -> Unit,
  onScanLibrary: () -> Unit,
  onAuditAll: () -> Unit,
  onSyncAllMatched: () -> Unit,
  onCancelBatch: () -> Unit,
  onSelectFilter: (LibraryFilter) -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onOpenTrackDetail: (TrackEntity) -> Unit,
  onQuickTrackAction: (TrackEntity) -> Unit,
  modifier: Modifier = Modifier,
) {
  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item(key = "hero_dashboard") {
      LibraryHealthHeroCard(
        stats = uiState.stats,
        isScanning = uiState.isScanning,
        isAuditing = uiState.isBatchAuditing,
        onScanLibrary = onScanLibrary,
        onPickSafFolder = onPickSafFolder,
        onAuditAll = onAuditAll,
        onSyncAllMatched = onSyncAllMatched,
      )
    }

    if (!uiState.hasAudioPermission && uiState.preferences.safFolderUris.isEmpty()) {
      item(key = "permission_card") {
        PermissionRequestCard(
          onGrantPermission = onRequestAudioPermission,
          onPickSafFolder = onPickSafFolder,
        )
      }
    }

    if (uiState.isScanning || uiState.isBatchAuditing || uiState.isBatchSyncing) {
      item(key = "active_progress") {
        ActiveOperationBanner(
          uiState = uiState,
          onCancel = onCancelBatch,
        )
      }
    }

    if (uiState.allTracks.isNotEmpty()) {
      item(key = "search_bar") {
        OutlinedTextField(
          value = uiState.searchQuery,
          onValueChange = onSearchQueryChange,
          modifier = Modifier.fillMaxWidth().testTag("library_search_input"),
          placeholder = { Text(stringResource(R.string.search_library_placeholder)) },
          leadingIcon = {
            Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
          },
          trailingIcon = {
            if (uiState.searchQuery.isNotEmpty()) {
              IconButton(
                onClick = { onSearchQueryChange("") },
                modifier = Modifier.testTag("clear_search_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Close,
                  contentDescription = stringResource(R.string.clear_search_cd),
                )
              }
            }
          },
          singleLine = true,
          shape = MaterialTheme.shapes.medium,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
              unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
        )
      }

      item(key = "filter_chips") {
        LazyRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(LibraryFilter.entries) { filter ->
            val selected = uiState.activeFilter == filter
            val count =
              when (filter) {
                LibraryFilter.ALL -> uiState.stats.totalTracks
                LibraryFilter.INCOMPLETE -> uiState.stats.incompleteCount
                LibraryFilter.UNSCANNED ->
                  uiState.stats.unscannedCount + uiState.stats.noMatchCount
                LibraryFilter.SYNCED -> uiState.stats.syncedCount
                LibraryFilter.MISSING_ART -> uiState.stats.missingArtCount
              }
            FilterChip(
              selected = selected,
              onClick = { onSelectFilter(filter) },
              modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}"),
              label = {
                Text(
                  stringResource(
                    R.string.filter_chip_count,
                    stringResource(filter.labelRes),
                    count,
                  )
                )
              },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                  selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
          }
        }
      }
    }

    if (uiState.filteredTracks.isEmpty()) {
      item(key = "empty_state") {
        EmptyLibraryCard(
          hasAnyTracks = uiState.allTracks.isNotEmpty(),
          hasAccess = uiState.hasAudioPermission || uiState.preferences.safFolderUris.isNotEmpty(),
          isScanning = uiState.isScanning,
          onScanLibrary = onScanLibrary,
          onPickSafFolder = onPickSafFolder,
          onResetFilter = {
            onSelectFilter(LibraryFilter.ALL)
            onSearchQueryChange("")
          },
        )
      }
    } else {
      items(
        items = uiState.filteredTracks,
        key = { it.uriString },
      ) { track ->
        TrackLibraryCard(
          track = track,
          isAuditingThis = uiState.auditingTrackUri == track.uriString,
          onClick = { onOpenTrackDetail(track) },
          onQuickAction = {
            if (track.syncStatus == TagSyncStatus.INCOMPLETE && track.pendingUpgradeCount > 0) {
              onQuickTrackAction(track)
            } else {
              onOpenTrackDetail(track)
            }
          },
        )
      }
    }

    item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(72.dp)) }
  }
}

@Composable
private fun LibraryHealthHeroCard(
  stats: LibraryStats,
  isScanning: Boolean,
  isAuditing: Boolean,
  onScanLibrary: () -> Unit,
  onPickSafFolder: () -> Unit,
  onAuditAll: () -> Unit,
  onSyncAllMatched: () -> Unit,
) {
  val semantics = LocalTagSyncColors.current
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
  ) {
    Box(modifier = Modifier.fillMaxWidth()) {
      Image(
        painter = painterResource(id = R.drawable.img_library_hero),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alpha = 0.28f,
        modifier = Modifier.matchParentSize(),
      )
      Box(
        modifier =
          Modifier.matchParentSize()
            .background(
              Brush.verticalGradient(
                colors =
                  listOf(
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
                  )
              )
            )
      )

      Column(
        modifier = Modifier.fillMaxWidth().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = stringResource(R.string.library_health_eyebrow),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text =
                if (stats.totalTracks == 0) stringResource(R.string.library_ready_to_scan)
                else stringResource(R.string.library_tracks_indexed, stats.totalTracks),
              style = MaterialTheme.typography.headlineMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }

          Box(
            modifier = Modifier.size(64.dp),
            contentAlignment = Alignment.Center,
          ) {
            CircularProgressIndicator(
              progress = { stats.avgCompleteness / 100f },
              modifier = Modifier.fillMaxSize(),
              strokeWidth = 6.dp,
              color =
                when {
                  stats.avgCompleteness >= 85 -> semantics.synced
                  stats.avgCompleteness >= 55 -> semantics.incomplete
                  else -> MaterialTheme.colorScheme.primary
                },
              trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            Text(
              text = stringResource(R.string.percent_value, stats.avgCompleteness),
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }

        if (stats.totalTracks > 0) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            StatBadge(
              label = stringResource(R.string.stat_synced),
              value = stats.syncedCount.toString(),
              color = semantics.synced,
              modifier = Modifier.weight(1f),
            )
            StatBadge(
              label = stringResource(R.string.stat_incomplete),
              value = stats.incompleteCount.toString(),
              color = semantics.incomplete,
              modifier = Modifier.weight(1f),
            )
            StatBadge(
              label = stringResource(R.string.stat_unaudited),
              value = stats.unscannedCount.toString(),
              color = semantics.unscanned,
              modifier = Modifier.weight(1f),
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = onScanLibrary,
            enabled = !isScanning,
            modifier = Modifier.weight(1f).testTag("scan_device_button"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text =
                if (isScanning) stringResource(R.string.action_scanning)
                else stringResource(R.string.action_scan_phone),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          FilledTonalButton(
            onClick = onPickSafFolder,
            modifier = Modifier.testTag("add_folder_button"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.FolderOpen,
              contentDescription = stringResource(R.string.action_add_folder_cd),
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.action_folder), maxLines = 1)
          }
        }

        if (stats.totalTracks > 0) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = onAuditAll,
              enabled = !isAuditing,
              modifier = Modifier.weight(1f).testTag("audit_all_button"),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Radar,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text =
                  if (isAuditing) stringResource(R.string.action_auditing)
                  else stringResource(R.string.action_identify_audit),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }

            AnimatedVisibility(visible = stats.pendingUpgradeTracksCount > 0) {
              Button(
                onClick = onSyncAllMatched,
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                  ),
                modifier = Modifier.testTag("sync_all_hero_button"),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.CloudSync,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  stringResource(R.string.action_sync_count, stats.pendingUpgradeTracksCount),
                  maxLines = 1,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StatBadge(
  label: String,
  value: String,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(12.dp),
    color = color.copy(alpha = 0.12f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.25f)),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = value,
        style = MaterialTheme.typography.titleLarge,
        color = color,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun PermissionRequestCard(
  onGrantPermission: () -> Unit,
  onPickSafFolder: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
      ),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
  ) {
    Column(
      modifier = Modifier.padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Security,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.tertiary,
        )
        Text(
          text = stringResource(R.string.permission_title),
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
      Text(
        text = stringResource(R.string.permission_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
          onClick = onGrantPermission,
          modifier = Modifier.testTag("grant_audio_permission_button"),
        ) {
          Text(stringResource(R.string.permission_grant_button))
        }
        OutlinedButton(
          onClick = onPickSafFolder,
          modifier = Modifier.testTag("pick_saf_folder_permission_card"),
        ) {
          Icon(
            imageVector = Icons.Rounded.AddLink,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(stringResource(R.string.permission_choose_folder))
        }
      }
    }
  }
}

@Composable
private fun ActiveOperationBanner(
  uiState: LibraryUiState,
  onCancel: () -> Unit,
) {
  val label =
    when {
      uiState.isScanning -> uiState.scanProgressText
      uiState.isBatchSyncing -> uiState.batchSyncLabel
      else -> uiState.batchAuditLabel
    }
  val progress =
    when {
      uiState.isScanning -> null
      uiState.isBatchSyncing -> uiState.batchSyncProgress
      else -> uiState.batchAuditProgress
    }

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = Icons.Rounded.AutoFixHigh,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = label.ifBlank { stringResource(R.string.operation_working) },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        if (!uiState.isScanning) {
          TextButton(onClick = onCancel, modifier = Modifier.testTag("cancel_batch_button")) {
            Text(stringResource(R.string.operation_stop))
          }
        }
      }
      if (progress == null) {
        LinearProgressIndicator(
          modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
        )
      } else {
        LinearProgressIndicator(
          progress = { progress.coerceIn(0f, 1f) },
          modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
        )
      }
    }
  }
}

@Composable
private fun EmptyLibraryCard(
  hasAnyTracks: Boolean,
  hasAccess: Boolean,
  isScanning: Boolean,
  onScanLibrary: () -> Unit,
  onPickSafFolder: () -> Unit,
  onResetFilter: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(28.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.LibraryMusic,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(44.dp),
      )
      Text(
        text =
          when {
            hasAnyTracks -> stringResource(R.string.empty_filtered_title)
            isScanning -> stringResource(R.string.empty_scanning_title)
            else -> stringResource(R.string.empty_no_tracks_title)
          },
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text =
          when {
            hasAnyTracks -> stringResource(R.string.empty_filtered_body)
            hasAccess -> stringResource(R.string.empty_has_access_body)
            else -> stringResource(R.string.empty_no_access_body)
          },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (hasAnyTracks) {
        OutlinedButton(onClick = onResetFilter, modifier = Modifier.testTag("reset_filter_button")) {
          Text(stringResource(R.string.action_show_all_tracks))
        }
      } else if (hasAccess && !isScanning) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(onClick = onScanLibrary) { Text(stringResource(R.string.action_scan_phone)) }
          OutlinedButton(onClick = onPickSafFolder) {
            Text(stringResource(R.string.action_add_folder))
          }
        }
      }
    }
  }
}
