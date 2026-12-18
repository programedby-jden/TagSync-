package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.TrackEntity
import com.example.data.remote.ServerMetadataCandidate
import com.example.domain.DiffReason
import com.example.domain.TagField
import com.example.domain.TagFieldDiff
import com.example.domain.TagSpecAnalyzer
import com.example.ui.components.StatusPill
import com.example.ui.components.TrackCoverThumbnail
import com.example.ui.components.diffReasonLabel
import com.example.ui.components.formatDuration
import com.example.ui.components.formatFileSize
import com.example.ui.components.tagFieldLabel
import com.example.ui.theme.LocalTagSyncColors
import com.example.ui.viewmodel.TrackInspectorState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackDetailScreen(
  track: TrackEntity?,
  inspectorState: TrackInspectorState,
  onBack: () -> Unit,
  onOpenInspector: (TrackEntity) -> Unit,
  onAuditTrack: (TrackEntity) -> Unit,
  onSearchCandidates: (TrackEntity, String?) -> Unit,
  onSelectCandidate: (TrackEntity, ServerMetadataCandidate) -> Unit,
  onToggleField: (TagField) -> Unit,
  onSelectAllRecommended: (TrackEntity) -> Unit,
  onEditFieldOverride: (TagField, String) -> Unit,
  onSyncTrack: (TrackEntity) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (track == null) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      CircularProgressIndicator()
    }
    return
  }

  LaunchedEffect(track.uriString) {
    if (inspectorState.uriString != track.uriString) {
      onOpenInspector(track)
    }
  }

  var showCandidateSheet by remember { mutableStateOf(false) }
  var editingDiff by remember { mutableStateOf<TagFieldDiff?>(null) }

  val diffs = remember(track) { TagSpecAnalyzer.computeDiffs(track) }
  val semantics = LocalTagSyncColors.current

  Scaffold(
    modifier = modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = track.localTitle.ifBlank { track.displayName },
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${track.formatLabel} • ${track.tagFormat} • ${formatDuration(track.durationMs)}",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.detail_back_cd),
            )
          }
        },
        actions = {
          IconButton(
            onClick = {
              showCandidateSheet = true
              onSearchCandidates(track, null)
            },
            modifier = Modifier.testTag("detail_search_servers_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.ManageSearch,
              contentDescription = stringResource(R.string.detail_search_servers_cd),
            )
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
          ),
      )
    },
    bottomBar = {
      Surface(
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .navigationBarsPadding()
              .padding(horizontal = 16.dp, vertical = 12.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedButton(
            onClick = { onAuditTrack(track) },
            enabled = !inspectorState.isSearchingServers && !inspectorState.isSaving,
            modifier = Modifier.testTag("detail_reidentify_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Radar,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.detail_identify))
          }

          Button(
            onClick = { onSyncTrack(track) },
            enabled = !inspectorState.isSaving,
            modifier = Modifier.weight(1f).testTag("detail_sync_tags_button"),
          ) {
            if (inspectorState.isSaving) {
              CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(stringResource(R.string.detail_writing_tags))
            } else {
              Icon(
                imageVector = Icons.Rounded.CloudSync,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              val count = inspectorState.selectedFields.size
              Text(
                text =
                  if (count > 0) stringResource(R.string.detail_replace_and_sync_count, count)
                  else stringResource(R.string.detail_save_current_tags),
              )
            }
          }
        }
      }
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item(key = "header_card") {
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              TrackCoverThumbnail(track = track, size = 84.dp)
              if (!track.serverCoverArtUrl.isNullOrBlank() && !track.hasEmbeddedArt) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                )
                TrackCoverThumbnail(track = track, size = 84.dp, preferServerArt = true)
              }
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(status = track.syncStatus, pendingUpgrades = track.pendingUpgradeCount)
                Text(
                  text = stringResource(R.string.detail_completeness, track.completenessScore),
                  style = MaterialTheme.typography.titleMedium,
                )
                val techLine =
                  buildString {
                    append(formatFileSize(track.fileSizeBytes))
                    if (track.bitrateKbps > 0) append(" • ${track.bitrateKbps} kbps")
                    if (track.sampleRateHz > 0) append(" • ${track.sampleRateHz / 1000.0} kHz")
                  }
                Text(
                  text = techLine,
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = track.displayName,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }

            if (track.serverMatchSource != null) {
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text =
                        stringResource(
                          R.string.detail_matched_source,
                          track.serverMatchSource,
                          track.serverConfidence,
                        ),
                      style = MaterialTheme.typography.titleSmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (!track.serverRecordingMbid.isNullOrBlank()) {
                      Text(
                        text = stringResource(R.string.detail_mbid, track.serverRecordingMbid.take(18)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                      )
                    }
                  }
                  TextButton(
                    onClick = {
                      showCandidateSheet = true
                      onSearchCandidates(track, null)
                    },
                  ) {
                    Text(stringResource(R.string.action_switch))
                  }
                }
              }
            } else {
              FilledTonalButton(
                onClick = {
                  showCandidateSheet = true
                  onSearchCandidates(track, null)
                },
                modifier = Modifier.fillMaxWidth().testTag("detail_match_servers_cta"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Search,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.detail_find_spec_cta))
              }
            }
          }
        }
      }

      item(key = "spec_header") {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = stringResource(R.string.detail_spec_header),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (diffs.any { it.reason != DiffReason.MATCHES && it.serverValue.isNotBlank() }) {
            TextButton(onClick = { onSelectAllRecommended(track) }) {
              Text(stringResource(R.string.action_select_all_upgrades))
            }
          }
        }
      }

      items(items = diffs, key = { it.field.name }) { diff ->
        val customValue = inspectorState.customOverrides[diff.field]
        val isChecked = diff.field in inspectorState.selectedFields
        val fieldLabel = tagFieldLabel(diff.field)
        val badgeColor =
          when (diff.reason) {
            DiffReason.MISSING -> semantics.noMatch
            DiffReason.LESS_DETAILED -> semantics.incomplete
            DiffReason.DIFFERENT -> MaterialTheme.colorScheme.tertiary
            DiffReason.MATCHES -> semantics.synced
          }

        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border =
            BorderStroke(
              1.dp,
              if (isChecked) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
              else MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (diff.serverValue.isNotBlank() || customValue != null) {
              Checkbox(
                checked = isChecked,
                onCheckedChange = { onToggleField(diff.field) },
                modifier = Modifier.testTag("diff_checkbox_${diff.field.name.lowercase()}"),
              )
            } else {
              Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.CheckCircle,
                  contentDescription = null,
                  tint = badgeColor,
                  modifier = Modifier.size(18.dp),
                )
              }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(
                  text = fieldLabel,
                  style = MaterialTheme.typography.titleSmall,
                )
                Surface(
                  shape = RoundedCornerShape(6.dp),
                  color = badgeColor.copy(alpha = 0.14f),
                ) {
                  Text(
                    text = diffReasonLabel(diff.reason),
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                  )
                }
              }

              val localizedLocal =
                when {
                  diff.field == TagField.COVER_ART && diff.localValue == "Embedded Cover" ->
                    stringResource(R.string.detail_embedded_cover)
                  diff.field == TagField.COVER_ART && diff.localValue == "None" ->
                    stringResource(R.string.none_value)
                  diff.localValue.isBlank() -> stringResource(R.string.missing_value)
                  else -> diff.localValue
                }

              Text(
                text = stringResource(R.string.detail_local_prefix, localizedLocal),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )

              val localizedServer =
                when {
                  diff.field == TagField.COVER_ART && diff.serverValue == "Server Artwork Ready" ->
                    stringResource(R.string.detail_server_artwork_ready)
                  else -> diff.serverValue
                }
              val targetDisplay = customValue ?: localizedServer
              if (targetDisplay.isNotBlank()) {
                Text(
                  text =
                    if (customValue != null) stringResource(R.string.detail_custom_prefix, customValue)
                    else stringResource(R.string.detail_server_prefix, targetDisplay),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.primary,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }

            if (diff.field != TagField.COVER_ART) {
              IconButton(
                onClick = { editingDiff = diff },
                modifier = Modifier.testTag("edit_field_${diff.field.name.lowercase()}"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Edit,
                  contentDescription = stringResource(R.string.detail_edit_field_cd, fieldLabel),
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }
      }
    }
  }

  editingDiff?.let { target ->
    val targetLabel = tagFieldLabel(target.field)
    var draft by remember(target.field) {
      mutableStateOf(
        inspectorState.customOverrides[target.field]
          ?: target.serverValue.ifBlank { target.localValue }
      )
    }
    AlertDialog(
      onDismissRequest = { editingDiff = null },
      title = { Text(stringResource(R.string.detail_edit_dialog_title, targetLabel)) },
      text = {
        OutlinedTextField(
          value = draft,
          onValueChange = { draft = it },
          singleLine = true,
          label = { Text(targetLabel) },
          modifier = Modifier.fillMaxWidth().testTag("edit_dialog_input"),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onEditFieldOverride(target.field, draft)
            editingDiff = null
          },
          modifier = Modifier.testTag("edit_dialog_save"),
        ) {
          Text(stringResource(R.string.dialog_apply))
        }
      },
      dismissButton = {
        TextButton(onClick = { editingDiff = null }) {
          Text(stringResource(R.string.dialog_cancel))
        }
      },
    )
  }

  if (showCandidateSheet) {
    ModalBottomSheet(onDismissRequest = { showCandidateSheet = false }) {
      var customQuery by remember(track.uriString) {
        mutableStateOf(
          listOf(track.localArtist, track.localTitle)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { track.displayName.substringBeforeLast('.') }
        )
      }

      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = stringResource(R.string.detail_sheet_title),
          style = MaterialTheme.typography.headlineSmall,
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = customQuery,
            onValueChange = { customQuery = it },
            modifier = Modifier.weight(1f).testTag("server_query_input"),
            label = { Text(stringResource(R.string.detail_query_label)) },
            singleLine = true,
          )
          Button(
            onClick = { onSearchCandidates(track, customQuery) },
            enabled = !inspectorState.isSearchingServers,
            modifier = Modifier.testTag("server_query_submit"),
          ) {
            Text(stringResource(R.string.action_search))
          }
        }

        if (inspectorState.isSearchingServers) {
          Box(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            contentAlignment = Alignment.Center,
          ) {
            CircularProgressIndicator()
          }
        } else if (inspectorState.searchError != null) {
          Text(
            text = inspectorState.searchError,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
          )
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxWidth().height(340.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(inspectorState.candidates) { candidate ->
              Card(
                onClick = {
                  onSelectCandidate(track, candidate)
                  showCandidateSheet = false
                },
                modifier = Modifier.fillMaxWidth(),
                colors =
                  CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                  ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              ) {
                Column(
                  modifier = Modifier.padding(12.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = "${candidate.title} — ${candidate.artist}",
                      style = MaterialTheme.typography.titleSmall,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f),
                    )
                    Surface(
                      shape = RoundedCornerShape(8.dp),
                      color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                      Text(
                        text = "${candidate.source} ${candidate.confidence}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                      )
                    }
                  }
                  val trackNumLabel =
                    if (candidate.trackNumber.isNotBlank()) {
                      val pair =
                        if (candidate.totalTracks.isNotBlank())
                          "${candidate.trackNumber}/${candidate.totalTracks}"
                        else candidate.trackNumber
                      stringResource(R.string.detail_track_info, pair)
                    } else ""
                  val detail =
                    buildString {
                      if (candidate.album.isNotBlank()) append(candidate.album)
                      if (candidate.year.isNotBlank()) append(" (${candidate.year})")
                      if (trackNumLabel.isNotBlank()) append(" • $trackNumLabel")
                      if (candidate.genre.isNotBlank()) append(" • ${candidate.genre}")
                    }
                  if (detail.isNotBlank()) {
                    Text(
                      text = detail,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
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
}
