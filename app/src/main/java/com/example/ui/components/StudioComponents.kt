package com.example.ui.components

import android.content.ContentUris
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.TagSyncStatus
import com.example.data.local.TrackEntity
import com.example.domain.DiffReason
import com.example.domain.TagField
import com.example.ui.theme.LocalTagSyncColors
import java.io.File
import java.util.Locale

@Composable
fun tagFieldLabel(field: TagField): String =
  stringResource(
    when (field) {
      TagField.TITLE -> R.string.field_title
      TagField.ARTIST -> R.string.field_artist
      TagField.ALBUM -> R.string.field_album
      TagField.ALBUM_ARTIST -> R.string.field_album_artist
      TagField.YEAR -> R.string.field_year
      TagField.TRACK_NUMBER -> R.string.field_track_number
      TagField.TOTAL_TRACKS -> R.string.field_total_tracks
      TagField.DISC_NUMBER -> R.string.field_disc_number
      TagField.TOTAL_DISCS -> R.string.field_total_discs
      TagField.GENRE -> R.string.field_genre
      TagField.COMPOSER -> R.string.field_composer
      TagField.PUBLISHER -> R.string.field_publisher
      TagField.ISRC -> R.string.field_isrc
      TagField.COVER_ART -> R.string.field_cover_art
    }
  )

@Composable
fun diffReasonLabel(reason: DiffReason): String =
  stringResource(
    when (reason) {
      DiffReason.MISSING -> R.string.diff_missing
      DiffReason.LESS_DETAILED -> R.string.diff_less_detailed
      DiffReason.DIFFERENT -> R.string.diff_different
      DiffReason.MATCHES -> R.string.diff_matches
    }
  )

@Composable
fun TrackCoverThumbnail(
  track: TrackEntity,
  size: Dp = 56.dp,
  preferServerArt: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val localArtFile = track.localArtCachePath?.let { File(it) }?.takeIf { it.exists() }
  val mediaAlbumArtUri =
    track.mediaStoreAlbumId?.takeIf { it > 0 }?.let {
      ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), it)
    }

  val model: Any? =
    if (preferServerArt && !track.serverCoverArtUrl.isNullOrBlank()) {
      track.serverCoverArtUrl
    } else {
      localArtFile ?: mediaAlbumArtUri ?: track.serverCoverArtUrl
    }

  Surface(
    modifier = modifier.size(size),
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
      Image(
        painter = painterResource(id = R.drawable.img_default_cover),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
      )
      if (model != null) {
        AsyncImage(
          model = ImageRequest.Builder(context).data(model).crossfade(true).build(),
          contentDescription = stringResource(R.string.cover_art_cd, track.localTitle),
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
      }
      if (!track.hasEmbeddedArt && track.serverCoverArtUrl.isNullOrBlank()) {
        Box(
          modifier =
            Modifier.align(Alignment.BottomEnd)
              .padding(3.dp)
              .clip(CircleShape)
              .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
              .padding(2.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = stringResource(R.string.no_embedded_artwork_cd),
            tint = LocalTagSyncColors.current.incomplete,
            modifier = Modifier.size(11.dp),
          )
        }
      }
    }
  }
}

@Composable
fun StatusPill(
  status: TagSyncStatus,
  pendingUpgrades: Int = 0,
  modifier: Modifier = Modifier,
) {
  val semantics = LocalTagSyncColors.current
  val (label, color, icon) =
    when (status) {
      TagSyncStatus.SYNCED ->
        Triple(stringResource(R.string.status_synced), semantics.synced, Icons.Rounded.CheckCircle)
      TagSyncStatus.INCOMPLETE ->
        Triple(
          if (pendingUpgrades > 0) stringResource(R.string.status_upgrades_count, pendingUpgrades)
          else stringResource(R.string.status_incomplete),
          semantics.incomplete,
          Icons.Rounded.WarningAmber,
        )
      TagSyncStatus.UNSCANNED ->
        Triple(stringResource(R.string.status_unaudited), semantics.unscanned, Icons.Rounded.Radar)
      TagSyncStatus.NO_MATCH ->
        Triple(stringResource(R.string.status_no_match), semantics.noMatch, Icons.Rounded.HelpOutline)
      TagSyncStatus.ERROR ->
        Triple(stringResource(R.string.status_error), semantics.noMatch, Icons.Rounded.ErrorOutline)
    }

  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(999.dp),
    color = color.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = color,
        modifier = Modifier.size(12.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
      )
    }
  }
}

@Composable
fun TrackLibraryCard(
  track: TrackEntity,
  isAuditingThis: Boolean,
  onClick: () -> Unit,
  onQuickAction: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val semantics = LocalTagSyncColors.current
  val scoreColor =
    when {
      track.completenessScore >= 90 -> semantics.synced
      track.completenessScore >= 60 -> semantics.incomplete
      else -> semantics.noMatch
    }

  Card(
    onClick = onClick,
    modifier = modifier.fillMaxWidth().testTag("track_card_${track.displayName}"),
    shape = MaterialTheme.shapes.medium,
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
      ),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      TrackCoverThumbnail(track = track, size = 58.dp)

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = track.localTitle.ifBlank { track.displayName },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
          ) {
            Text(
              text = track.formatLabel,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            )
          }
        }

        val unknownArtist = stringResource(R.string.unknown_artist)
        val subtitle =
          buildString {
            append(track.localArtist.ifBlank { unknownArtist })
            if (track.localAlbum.isNotBlank()) {
              append(" • ")
              append(track.localAlbum)
            }
          }
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          LinearProgressIndicator(
            progress = { track.completenessScore / 100f },
            modifier = Modifier.width(64.dp).height(5.dp).clip(RoundedCornerShape(4.dp)),
            color = scoreColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
          )
          Text(
            text = stringResource(R.string.percent_value, track.completenessScore),
            style = MaterialTheme.typography.labelMedium,
            color = scoreColor,
          )
          StatusPill(status = track.syncStatus, pendingUpgrades = track.pendingUpgradeCount)
        }

        if (track.syncStatus != TagSyncStatus.SYNCED || track.completenessScore < 100) {
          Text(
            text =
              track.statusMessage?.takeIf { track.syncStatus == TagSyncStatus.INCOMPLETE }
                ?: track.missingFieldsSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      if (isAuditingThis) {
        Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
          CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
        }
      } else {
        IconButton(
          onClick = onQuickAction,
          modifier = Modifier.testTag("track_action_${track.displayName}"),
        ) {
          val (icon, desc, tint) =
            when {
              track.syncStatus == TagSyncStatus.INCOMPLETE && track.pendingUpgradeCount > 0 ->
                Triple(
                  Icons.Rounded.CloudSync,
                  stringResource(R.string.action_sync_upgraded_cd),
                  MaterialTheme.colorScheme.primary,
                )
              track.syncStatus == TagSyncStatus.SYNCED ->
                Triple(
                  Icons.Rounded.CheckCircle,
                  stringResource(R.string.action_inspect_synced_cd),
                  semantics.synced,
                )
              else ->
                Triple(
                  Icons.Rounded.Radar,
                  stringResource(R.string.action_identify_server_cd),
                  MaterialTheme.colorScheme.secondary,
                )
            }
          Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = tint,
            modifier = Modifier.size(22.dp),
          )
        }
      }
    }
  }
}

fun formatDuration(durationMs: Long): String {
  if (durationMs <= 0L) return "--:--"
  val totalSec = durationMs / 1000L
  val min = totalSec / 60L
  val sec = totalSec % 60L
  return String.format(Locale.US, "%d:%02d", min, sec)
}

fun formatFileSize(bytes: Long): String {
  if (bytes <= 0L) return "0 MB"
  val mb = bytes / (1024.0 * 1024.0)
  return String.format(Locale.US, "%.1f MB", mb)
}
