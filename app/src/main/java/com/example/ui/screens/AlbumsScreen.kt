package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.TrackEntity
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalTagSyncColors
import com.example.ui.viewmodel.AlbumGroup
import com.example.ui.viewmodel.LibraryUiState
import java.io.File

@Composable
fun AlbumsScreen(
  uiState: LibraryUiState,
  onAuditAlbum: (AlbumGroup) -> Unit,
  onSyncAlbum: (AlbumGroup) -> Unit,
  onOpenTrackDetail: (TrackEntity) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (uiState.albums.isEmpty()) {
    Box(
      modifier = modifier.fillMaxSize().padding(24.dp),
      contentAlignment = Alignment.Center,
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Album,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(48.dp),
        )
        Text(
          stringResource(R.string.albums_empty_title),
          style = MaterialTheme.typography.titleLarge,
        )
        Text(
          text = stringResource(R.string.albums_empty_body),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    return
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    items(items = uiState.albums, key = { it.albumKey }) { album ->
      AlbumGroupCard(
        album = album,
        onAuditAlbum = { onAuditAlbum(album) },
        onSyncAlbum = { onSyncAlbum(album) },
        onOpenTrackDetail = onOpenTrackDetail,
      )
    }
    item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(72.dp)) }
  }
}

@Composable
private fun AlbumGroupCard(
  album: AlbumGroup,
  onAuditAlbum: () -> Unit,
  onSyncAlbum: () -> Unit,
  onOpenTrackDetail: (TrackEntity) -> Unit,
) {
  var expanded by remember(album.albumKey) { mutableStateOf(false) }
  val semantics = LocalTagSyncColors.current
  val context = LocalContext.current
  val artModel: Any? =
    album.coverArtPath?.let { File(it) }?.takeIf { it.exists() } ?: album.serverCoverArtUrl

  Card(
    onClick = { expanded = !expanded },
    modifier = Modifier.fillMaxWidth().testTag("album_card_${album.albumKey}"),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          modifier = Modifier.size(64.dp),
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            Image(
              painter = painterResource(id = R.drawable.img_default_cover),
              contentDescription = null,
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize(),
            )
            if (artModel != null) {
              AsyncImage(
                model = ImageRequest.Builder(context).data(artModel).crossfade(true).build(),
                contentDescription = stringResource(R.string.album_art_cd, album.albumTitle),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
              )
            }
          }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Text(
            text = album.albumTitle,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          val trackCountLabel = stringResource(R.string.albums_track_count, album.tracks.size)
          val meta =
            buildString {
              append(album.albumArtist)
              if (album.year.isNotBlank()) append(" • ${album.year}")
              append(" • $trackCountLabel")
            }
          Text(
            text = meta,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            LinearProgressIndicator(
              progress = { album.avgCompleteness / 100f },
              modifier = Modifier.width(72.dp).height(5.dp).clip(RoundedCornerShape(4.dp)),
              color =
                if (album.avgCompleteness >= 90) semantics.synced else semantics.incomplete,
            )
            Text(
              text = stringResource(R.string.percent_value, album.avgCompleteness),
              style = MaterialTheme.typography.labelMedium,
            )
          }
        }

        IconButton(onClick = { expanded = !expanded }) {
          Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription =
              if (expanded) stringResource(R.string.albums_collapse_cd)
              else stringResource(R.string.albums_expand_cd),
          )
        }
      }

      if (album.hasInconsistentMetadata || album.pendingUpgrades > 0) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = Icons.Rounded.WarningAmber,
              contentDescription = null,
              tint = semantics.incomplete,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text =
                if (album.pendingUpgrades > 0)
                  stringResource(R.string.albums_upgrades_ready, album.pendingUpgrades)
                else stringResource(R.string.albums_inconsistent_meta),
              style = MaterialTheme.typography.bodySmall,
              color = semantics.incomplete,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
          onClick = onAuditAlbum,
          modifier = Modifier.weight(1f),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Radar,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(stringResource(R.string.action_audit_album), maxLines = 1)
        }
        if (album.pendingUpgrades > 0) {
          Button(
            onClick = onSyncAlbum,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.CloudSync,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.action_sync_album), maxLines = 1)
          }
        }
      }

      AnimatedVisibility(visible = expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
          album.tracks.forEach { track ->
            Row(
              modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = track.localTrackNumber.ifBlank { "--" }.padStart(2, '0'),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(26.dp),
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = track.localTitle.ifBlank { track.displayName },
                  style = MaterialTheme.typography.bodyMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              StatusPill(
                status = track.syncStatus,
                pendingUpgrades = track.pendingUpgradeCount,
              )
              TextButton(onClick = { onOpenTrackDetail(track) }) {
                Text(stringResource(R.string.action_edit))
              }
            }
          }
        }
      }
    }
  }
}
