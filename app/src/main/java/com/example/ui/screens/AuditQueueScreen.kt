package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AppLanguage
import com.example.data.local.TagSyncStatus
import com.example.data.local.TrackEntity
import com.example.domain.DiffReason
import com.example.domain.TagSpecAnalyzer
import com.example.ui.components.TrackCoverThumbnail
import com.example.ui.components.tagFieldLabel
import com.example.ui.theme.LocalTagSyncColors
import com.example.ui.viewmodel.LibraryUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuditQueueScreen(
  uiState: LibraryUiState,
  onAuditAll: () -> Unit,
  onSyncAllMatched: () -> Unit,
  onSyncSingle: (TrackEntity) -> Unit,
  onOpenTrackDetail: (TrackEntity) -> Unit,
  onToggleEmbedArt: (Boolean) -> Unit,
  onToggleOverwriteLessDetailed: (Boolean) -> Unit,
  onOpenLanguagePicker: () -> Unit,
  onExportHtmlReport: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val readyToSync =
    uiState.allTracks.filter {
      it.serverMatchSource != null && it.pendingUpgradeCount > 0
    }
  val needsAttention =
    uiState.allTracks.filter {
      it.syncStatus == TagSyncStatus.NO_MATCH ||
        it.syncStatus == TagSyncStatus.ERROR ||
        it.syncStatus == TagSyncStatus.UNSCANNED
    }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item(key = "workbench_header") {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = stringResource(R.string.audit_eyebrow),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text =
              if (readyToSync.isNotEmpty()) {
                stringResource(
                  R.string.audit_header_upgrades,
                  uiState.stats.pendingUpgradeFieldsTotal,
                  readyToSync.size,
                )
              } else {
                stringResource(R.string.audit_header_default)
              },
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.audit_header_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
          ) {
            Text(
              text = stringResource(R.string.audit_supported_formats),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = onAuditAll,
              enabled = !uiState.isBatchAuditing && uiState.allTracks.isNotEmpty(),
              modifier = Modifier.weight(1f).testTag("queue_audit_all_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Radar,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text =
                  if (uiState.isBatchAuditing) stringResource(R.string.action_auditing)
                  else stringResource(R.string.action_identify_songs),
                maxLines = 1,
              )
            }

            Button(
              onClick = onSyncAllMatched,
              enabled = readyToSync.isNotEmpty() && !uiState.isBatchSyncing,
              modifier = Modifier.weight(1f).testTag("queue_sync_all_button"),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.primary,
                  contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
              Icon(
                imageVector = Icons.Rounded.CloudSync,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                stringResource(R.string.action_sync_all_count, readyToSync.size),
                maxLines = 1,
              )
            }
          }
        }
      }
    }

    item(key = "sync_preferences") {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = stringResource(R.string.pref_embed_art_title),
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = stringResource(R.string.pref_embed_art_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = uiState.preferences.embedCoverArtOnSync,
              onCheckedChange = onToggleEmbedArt,
              modifier = Modifier.testTag("switch_embed_art"),
            )
          }

          Spacer(modifier = Modifier.height(6.dp))

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = stringResource(R.string.pref_overwrite_title),
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = stringResource(R.string.pref_overwrite_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = uiState.preferences.overwriteLessDetailedTags,
              onCheckedChange = onToggleOverwriteLessDetailed,
              modifier = Modifier.testTag("switch_overwrite_less_detailed"),
            )
          }

          HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
          )

          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenLanguagePicker)
                .padding(vertical = 6.dp)
                .testTag("queue_language_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Rounded.Language,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Column {
                Text(
                  text = stringResource(R.string.language_title),
                  style = MaterialTheme.typography.titleSmall,
                )
                Text(
                  text =
                    stringResource(
                      when (uiState.preferences.appLanguage) {
                        AppLanguage.SYSTEM -> R.string.language_system
                        AppLanguage.ENGLISH -> R.string.language_english
                        AppLanguage.PERSIAN -> R.string.language_persian
                      }
                    ),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Text(
              text = stringResource(R.string.action_switch),
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
          }

          HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
          )

          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onExportHtmlReport)
                .padding(vertical = 10.dp)
                .testTag("queue_export_html_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              modifier = Modifier.weight(1f).padding(end = 12.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Column {
                Text(
                  text = stringResource(R.string.pref_export_html_title),
                  style = MaterialTheme.typography.titleSmall,
                )
                Text(
                  text = stringResource(R.string.pref_export_html_subtitle),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Text(
              text = stringResource(R.string.action_export),
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }
    }

    if (readyToSync.isNotEmpty()) {
      item(key = "header_ready") {
        Text(
          text = stringResource(R.string.section_ready_to_sync, readyToSync.size),
          style = MaterialTheme.typography.labelMedium,
          color = LocalTagSyncColors.current.incomplete,
          modifier = Modifier.padding(top = 4.dp),
        )
      }

      items(items = readyToSync, key = { "ready_${it.uriString}" }) { track ->
        val diffs =
          TagSpecAnalyzer.computeDiffs(track).filter {
            it.reason == DiffReason.MISSING || it.reason == DiffReason.LESS_DETAILED
          }
        Card(
          onClick = { onOpenTrackDetail(track) },
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              TrackCoverThumbnail(track = track, size = 50.dp, preferServerArt = true)
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = track.serverTitle ?: track.localTitle,
                  style = MaterialTheme.typography.titleMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "${track.serverArtist ?: track.localArtist} • ${track.serverMatchSource} (${track.serverConfidence}%)",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.primary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Button(
                onClick = { onSyncSingle(track) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Text(stringResource(R.string.action_sync))
              }
            }

            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              diffs.forEach { diff ->
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                  Text(
                    text = "+ ${tagFieldLabel(diff.field)}: ${diff.serverValue}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  )
                }
              }
            }
          }
        }
      }
    }

    if (needsAttention.isNotEmpty()) {
      item(key = "header_attention") {
        Text(
          text = stringResource(R.string.section_needs_attention, needsAttention.size),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(top = 6.dp),
        )
      }

      items(items = needsAttention, key = { "attn_${it.uriString}" }) { track ->
        Card(
          onClick = { onOpenTrackDetail(track) },
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            TrackCoverThumbnail(track = track, size = 48.dp)
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = track.localTitle.ifBlank { track.displayName },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = track.statusMessage ?: track.missingFieldsSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            TextButton(onClick = { onOpenTrackDetail(track) }) {
              Icon(
                imageVector = Icons.Rounded.ManageSearch,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text(stringResource(R.string.action_inspect))
            }
          }
        }
      }
    }

    if (readyToSync.isEmpty() && needsAttention.isEmpty()) {
      item(key = "all_clean") {
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector =
                if (uiState.allTracks.isEmpty()) Icons.Rounded.AutoAwesome
                else Icons.Rounded.CheckCircle,
              contentDescription = null,
              tint = LocalTagSyncColors.current.synced,
              modifier = Modifier.size(40.dp),
            )
            Text(
              text =
                if (uiState.allTracks.isEmpty()) stringResource(R.string.audit_empty_no_tracks_title)
                else stringResource(R.string.audit_empty_all_synced_title),
              style = MaterialTheme.typography.titleLarge,
            )
            Text(
              text =
                if (uiState.allTracks.isEmpty()) stringResource(R.string.audit_empty_no_tracks_body)
                else stringResource(R.string.audit_empty_all_synced_body),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(72.dp)) }
  }
}
