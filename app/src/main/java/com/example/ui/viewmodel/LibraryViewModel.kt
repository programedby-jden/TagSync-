package com.example.ui.viewmodel

import android.app.Application
import android.app.PendingIntent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.local.AppLanguage
import com.example.data.local.TagSyncDatabase
import com.example.data.local.TagSyncPreferences
import com.example.data.local.TagSyncStatus
import com.example.data.local.TrackEntity
import com.example.data.local.UserPreferences
import com.example.data.remote.MetadataServerRepository
import com.example.data.remote.ServerMetadataCandidate
import com.example.data.tags.AudioFileTagManager
import com.example.data.tags.TagWriteResult
import com.example.domain.DeviceMusicScanner
import com.example.domain.DiffReason
import com.example.domain.HtmlReportExporter
import com.example.domain.TagField
import com.example.domain.TagSpecAnalyzer
import com.example.domain.TagSyncRepository
import com.example.ui.theme.applySystemAppLocaleIfSupported
import com.example.ui.theme.createLocalizedContext
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryFilter(val labelRes: Int) {
  ALL(R.string.filter_all),
  INCOMPLETE(R.string.filter_incomplete),
  UNSCANNED(R.string.filter_unscanned),
  SYNCED(R.string.filter_synced),
  MISSING_ART(R.string.filter_missing_art),
}

data class LibraryStats(
  val totalTracks: Int = 0,
  val avgCompleteness: Int = 0,
  val syncedCount: Int = 0,
  val incompleteCount: Int = 0,
  val unscannedCount: Int = 0,
  val noMatchCount: Int = 0,
  val missingArtCount: Int = 0,
  val pendingUpgradeTracksCount: Int = 0,
  val pendingUpgradeFieldsTotal: Int = 0,
)

data class AlbumGroup(
  val albumKey: String,
  val albumTitle: String,
  val albumArtist: String,
  val year: String,
  val tracks: List<TrackEntity>,
  val avgCompleteness: Int,
  val pendingUpgrades: Int,
  val hasInconsistentMetadata: Boolean,
  val coverArtPath: String?,
  val serverCoverArtUrl: String?,
)

data class PendingWriteBatch(
  val items: List<PendingTrackWrite>,
)

data class PendingTrackWrite(
  val track: TrackEntity,
  val selectedFields: Set<TagField>,
  val customOverrides: Map<TagField, String> = emptyMap(),
)

data class TrackInspectorState(
  val uriString: String = "",
  val isSearchingServers: Boolean = false,
  val candidates: List<ServerMetadataCandidate> = emptyList(),
  val searchError: String? = null,
  val isSaving: Boolean = false,
  val selectedFields: Set<TagField> = emptySet(),
  val customOverrides: Map<TagField, String> = emptyMap(),
)

data class LibraryUiState(
  val hasAudioPermission: Boolean = false,
  val preferences: UserPreferences = UserPreferences(),
  val allTracks: List<TrackEntity> = emptyList(),
  val filteredTracks: List<TrackEntity> = emptyList(),
  val albums: List<AlbumGroup> = emptyList(),
  val stats: LibraryStats = LibraryStats(),
  val activeFilter: LibraryFilter = LibraryFilter.ALL,
  val searchQuery: String = "",
  val isScanning: Boolean = false,
  val scanProgressText: String = "",
  val isBatchAuditing: Boolean = false,
  val batchAuditProgress: Float = 0f,
  val batchAuditLabel: String = "",
  val auditingTrackUri: String? = null,
  val isBatchSyncing: Boolean = false,
  val batchSyncProgress: Float = 0f,
  val batchSyncLabel: String = "",
  val pendingIntentSender: IntentSender? = null,
  val snackbarMessage: String? = null,
  val inspectorState: TrackInspectorState = TrackInspectorState(),
)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

  private val database = TagSyncDatabase.getInstance(application)
  private val preferences = TagSyncPreferences(application)
  private val tagManager = AudioFileTagManager(application)
  private val scanner = DeviceMusicScanner(application, tagManager)
  private val serverRepo = MetadataServerRepository()
  private val repository =
    TagSyncRepository(
      trackDao = database.trackDao(),
      scanner = scanner,
      serverRepo = serverRepo,
      tagManager = tagManager,
      preferences = preferences,
    )

  private fun localizedString(resId: Int, vararg args: Any): String {
    val ctx = createLocalizedContext(getApplication(), uiState.value.preferences.appLanguage)
    return if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
  }

  private data class InternalState(
    val hasAudioPermission: Boolean = false,
    val activeFilter: LibraryFilter = LibraryFilter.ALL,
    val searchQuery: String = "",
    val isScanning: Boolean = false,
    val scanProgressText: String = "",
    val isBatchAuditing: Boolean = false,
    val batchAuditProgress: Float = 0f,
    val batchAuditLabel: String = "",
    val auditingTrackUri: String? = null,
    val isBatchSyncing: Boolean = false,
    val batchSyncProgress: Float = 0f,
    val batchSyncLabel: String = "",
    val pendingIntentSender: IntentSender? = null,
    val snackbarMessage: String? = null,
  )

  private val internalState = MutableStateFlow(InternalState())
  private val inspectorState = MutableStateFlow(TrackInspectorState())
  private var pendingWriteBatch: PendingWriteBatch? = null
  private var batchJob: Job? = null

  val uiState: StateFlow<LibraryUiState> =
    combine(
        repository.tracksFlow,
        preferences.preferencesFlow,
        internalState,
        inspectorState,
      ) { tracks, prefs, internal, inspector ->
        val filtered = filterTracks(tracks, internal.activeFilter, internal.searchQuery)
        val stats = computeStats(tracks)
        val albums = groupAlbums(tracks)
        LibraryUiState(
          hasAudioPermission = internal.hasAudioPermission,
          preferences = prefs,
          allTracks = tracks,
          filteredTracks = filtered,
          albums = albums,
          stats = stats,
          activeFilter = internal.activeFilter,
          searchQuery = internal.searchQuery,
          isScanning = internal.isScanning,
          scanProgressText = internal.scanProgressText,
          isBatchAuditing = internal.isBatchAuditing,
          batchAuditProgress = internal.batchAuditProgress,
          batchAuditLabel = internal.batchAuditLabel,
          auditingTrackUri = internal.auditingTrackUri,
          isBatchSyncing = internal.isBatchSyncing,
          batchSyncProgress = internal.batchSyncProgress,
          batchSyncLabel = internal.batchSyncLabel,
          pendingIntentSender = internal.pendingIntentSender,
          snackbarMessage = internal.snackbarMessage,
          inspectorState = inspector,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(),
      )

  fun updateAudioPermission(granted: Boolean, autoScanIfGranted: Boolean = true) {
    val previous = internalState.value.hasAudioPermission
    internalState.update { it.copy(hasAudioPermission = granted) }
    if (granted && !previous && autoScanIfGranted) {
      scanLibrary()
    }
  }

  fun setFilter(filter: LibraryFilter) {
    internalState.update { it.copy(activeFilter = filter) }
  }

  fun setSearchQuery(query: String) {
    internalState.update { it.copy(searchQuery = query) }
  }

  fun clearSnackbar() {
    internalState.update { it.copy(snackbarMessage = null) }
  }

  fun clearPendingIntentSender() {
    internalState.update { it.copy(pendingIntentSender = null) }
  }

  fun addSafFolder(uri: Uri) {
    viewModelScope.launch {
      preferences.addSafFolderUri(uri.toString())
      scanLibrary()
    }
  }

  fun removeSafFolder(uriString: String) {
    viewModelScope.launch {
      preferences.removeSafFolderUri(uriString)
      scanLibrary()
    }
  }

  fun setEmbedCoverArt(enabled: Boolean) {
    viewModelScope.launch { preferences.setEmbedCoverArt(enabled) }
  }

  fun setOverwriteLessDetailed(enabled: Boolean) {
    viewModelScope.launch { preferences.setOverwriteLessDetailed(enabled) }
  }

  fun setAppLanguage(language: AppLanguage) {
    viewModelScope.launch {
      preferences.setAppLanguage(language)
      applySystemAppLocaleIfSupported(getApplication(), language)
    }
  }

  fun exportLibraryHtmlReport(targetUri: Uri) {
    val tracks = uiState.value.allTracks
    if (tracks.isEmpty()) {
      internalState.update {
        it.copy(snackbarMessage = localizedString(R.string.msg_export_html_empty))
      }
      return
    }
    val language = uiState.value.preferences.appLanguage
    val isPersian =
      language == AppLanguage.PERSIAN ||
        (language == AppLanguage.SYSTEM && Locale.getDefault().language == "fa")

    viewModelScope.launch {
      val saved =
        withContext(Dispatchers.IO) {
          runCatching {
            val html = HtmlReportExporter.buildHtmlReport(tracks = tracks, isPersian = isPersian)
            getApplication<Application>()
              .contentResolver
              .openOutputStream(targetUri, "wt")
              ?.use { stream -> stream.write(html.toByteArray(StandardCharsets.UTF_8)) }
              ?: error("Output stream unavailable")
          }.isSuccess
        }
      internalState.update {
        it.copy(
          snackbarMessage =
            if (saved) localizedString(R.string.msg_export_html_success, tracks.size)
            else localizedString(R.string.msg_export_html_failed)
        )
      }
    }
  }

  fun scanLibrary() {
    val state = uiState.value
    if (state.isScanning) return
    if (!state.hasAudioPermission && state.preferences.safFolderUris.isEmpty()) {
      internalState.update {
        it.copy(snackbarMessage = localizedString(R.string.msg_grant_permission_first))
      }
      return
    }

    viewModelScope.launch {
      internalState.update {
        it.copy(isScanning = true, scanProgressText = localizedString(R.string.msg_discovering_audio))
      }
      val count =
        runCatching {
            repository.scanDeviceLibrary(
              hasMediaPermission = internalState.value.hasAudioPermission,
              safFolderUris = uiState.value.preferences.safFolderUris,
            ) { current, total ->
              internalState.update {
                it.copy(
                  scanProgressText = localizedString(R.string.msg_reading_tags_progress, current, total)
                )
              }
            }
          }
          .getOrElse { err ->
            internalState.update {
              it.copy(
                isScanning = false,
                scanProgressText = "",
                snackbarMessage = err.message ?: localizedString(R.string.msg_scan_failed),
              )
            }
            return@launch
          }

      internalState.update {
        it.copy(
          isScanning = false,
          scanProgressText = "",
          snackbarMessage =
            if (count == 0) localizedString(R.string.msg_no_music_found)
            else localizedString(R.string.msg_indexed_count, count),
        )
      }
    }
  }

  fun auditSingleTrack(track: TrackEntity) {
    viewModelScope.launch {
      internalState.update { it.copy(auditingTrackUri = track.uriString) }
      val updated = repository.auditTrackAgainstServers(track)
      internalState.update {
        it.copy(
          auditingTrackUri = null,
          snackbarMessage =
            when (updated.syncStatus) {
              TagSyncStatus.INCOMPLETE ->
                localizedString(
                  R.string.msg_matched_upgrades,
                  updated.serverMatchSource.orEmpty(),
                  updated.pendingUpgradeCount,
                )
              TagSyncStatus.SYNCED ->
                localizedString(R.string.msg_verified_up_to_date, updated.serverMatchSource.orEmpty())
              TagSyncStatus.NO_MATCH ->
                localizedString(R.string.msg_no_confident_match, track.localTitle)
              else -> updated.statusMessage
            },
        )
      }
    }
  }

  fun auditTracksBatch(tracksToAudit: List<TrackEntity>? = null) {
    if (internalState.value.isBatchAuditing) return
    val targets =
      tracksToAudit
        ?: uiState.value.allTracks.filter {
          it.syncStatus == TagSyncStatus.UNSCANNED ||
            it.syncStatus == TagSyncStatus.ERROR ||
            (it.serverMatchSource == null && it.completenessScore < 95)
        }

    if (targets.isEmpty()) {
      internalState.update {
        it.copy(snackbarMessage = localizedString(R.string.msg_all_already_audited))
      }
      return
    }

    batchJob?.cancel()
    batchJob =
      viewModelScope.launch {
        internalState.update {
          it.copy(
            isBatchAuditing = true,
            batchAuditProgress = 0f,
            batchAuditLabel = localizedString(R.string.msg_connecting_servers),
          )
        }
        var matchedUpgrades = 0
        targets.forEachIndexed { idx, track ->
          internalState.update {
            it.copy(
              batchAuditProgress = idx.toFloat() / targets.size,
              batchAuditLabel =
                localizedString(
                  R.string.msg_auditing_progress,
                  idx + 1,
                  targets.size,
                  track.localTitle.ifBlank { track.displayName },
                ),
            )
          }
          val result = repository.auditTrackAgainstServers(track)
          if (result.syncStatus == TagSyncStatus.INCOMPLETE) matchedUpgrades++
        }
        internalState.update {
          it.copy(
            isBatchAuditing = false,
            batchAuditProgress = 1f,
            batchAuditLabel = "",
            snackbarMessage = localizedString(R.string.msg_audit_complete, matchedUpgrades),
          )
        }
      }
  }

  fun cancelBatchOperation() {
    batchJob?.cancel()
    batchJob = null
    internalState.update {
      it.copy(
        isBatchAuditing = false,
        isBatchSyncing = false,
        batchAuditLabel = "",
        batchSyncLabel = "",
      )
    }
  }

  fun syncAllMatchedTracks(tracksOverride: List<TrackEntity>? = null) {
    val targets =
      (tracksOverride ?: uiState.value.allTracks).filter {
        it.serverMatchSource != null && it.pendingUpgradeCount > 0
      }

    if (targets.isEmpty()) {
      internalState.update {
        it.copy(snackbarMessage = localizedString(R.string.msg_no_matched_upgrades))
      }
      return
    }

    val batchItems =
      targets.map { track ->
        val diffs = TagSpecAnalyzer.computeDiffs(track)
        val embedArt = uiState.value.preferences.embedCoverArtOnSync
        val selected =
          diffs
            .filter {
              it.selectedForSync && (embedArt || it.field != TagField.COVER_ART)
            }
            .map { it.field }
            .toSet()
        PendingTrackWrite(track = track, selectedFields = selected)
      }

    executeWriteBatch(PendingWriteBatch(batchItems))
  }

  fun quickSyncTrack(track: TrackEntity) {
    val diffs = TagSpecAnalyzer.computeDiffs(track)
    val embedArt = uiState.value.preferences.embedCoverArtOnSync
    val selected =
      diffs
        .filter { it.selectedForSync && (embedArt || it.field != TagField.COVER_ART) }
        .map { it.field }
        .toSet()

    executeWriteBatch(PendingWriteBatch(listOf(PendingTrackWrite(track, selected))))
  }

  fun syncInspectorTrack(track: TrackEntity) {
    val state = inspectorState.value
    executeWriteBatch(
      PendingWriteBatch(
        listOf(
          PendingTrackWrite(
            track = track,
            selectedFields = state.selectedFields,
            customOverrides = state.customOverrides,
          )
        )
      )
    )
  }

  fun onWritePermissionResult(granted: Boolean) {
    internalState.update { it.copy(pendingIntentSender = null) }
    val batch = pendingWriteBatch
    if (granted && batch != null) {
      pendingWriteBatch = null
      performBatchWriteInternal(batch, alreadyRequestedPermission = true)
    } else {
      pendingWriteBatch = null
      internalState.update {
        it.copy(snackbarMessage = localizedString(R.string.msg_write_permission_declined))
      }
    }
  }

  private fun executeWriteBatch(batch: PendingWriteBatch) {
    if (batch.items.isEmpty()) return

    val mediaStoreUris =
      batch.items
        .map { it.track }
        .filter { !it.isSafUri && it.uriString.startsWith("content://media/") }
        .map { Uri.parse(it.uriString) }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mediaStoreUris.isNotEmpty()) {
      // Pre-request batch write permission via MediaStore.createWriteRequest for seamless multi-file sync
      val pendingIntent: PendingIntent? =
        runCatching {
            MediaStore.createWriteRequest(
              getApplication<Application>().contentResolver,
              mediaStoreUris,
            )
          }
          .getOrNull()

      if (pendingIntent != null) {
        pendingWriteBatch = batch
        internalState.update { it.copy(pendingIntentSender = pendingIntent.intentSender) }
        return
      }
    }

    performBatchWriteInternal(batch, alreadyRequestedPermission = false)
  }

  private fun performBatchWriteInternal(
    batch: PendingWriteBatch,
    alreadyRequestedPermission: Boolean,
  ) {
    batchJob?.cancel()
    batchJob =
      viewModelScope.launch {
        internalState.update {
          it.copy(
            isBatchSyncing = true,
            batchSyncProgress = 0f,
            batchSyncLabel = localizedString(R.string.msg_writing_artwork),
          )
        }
        inspectorState.update { it.copy(isSaving = true) }

        var successCount = 0
        var failCount = 0
        var needsPermission = false

        batch.items.forEachIndexed { idx, item ->
          internalState.update {
            it.copy(
              batchSyncProgress = idx.toFloat() / batch.items.size,
              batchSyncLabel =
                localizedString(
                  R.string.msg_syncing_progress,
                  idx + 1,
                  batch.items.size,
                  item.track.localTitle.ifBlank { item.track.displayName },
                ),
            )
          }

          val merged =
            TagSpecAnalyzer.buildMergedTags(
              track = item.track,
              selectedFields = item.selectedFields,
              customOverrides = item.customOverrides,
            )
          val artUrl =
            if (TagField.COVER_ART in item.selectedFields) item.track.serverCoverArtUrl else null

          val (result, _) = repository.writeAndSyncTags(item.track, merged, artUrl)
          when (result) {
            is TagWriteResult.Success -> successCount++
            is TagWriteResult.RequiresPermission -> needsPermission = true
            is TagWriteResult.Failure -> failCount++
          }
        }

        inspectorState.update { it.copy(isSaving = false) }
        internalState.update {
          it.copy(
            isBatchSyncing = false,
            batchSyncProgress = 1f,
            batchSyncLabel = "",
            snackbarMessage =
              when {
                needsPermission && !alreadyRequestedPermission ->
                  localizedString(R.string.msg_permission_required_overwrite)
                failCount == 0 && successCount > 0 ->
                  localizedString(R.string.msg_synced_success, successCount)
                successCount > 0 ->
                  localizedString(R.string.msg_synced_partial, successCount, failCount)
                else -> localizedString(R.string.msg_write_failed)
              },
          )
        }
      }
  }

  // --- Inspector / Track Detail actions ---

  fun openInspector(track: TrackEntity) {
    val diffs = TagSpecAnalyzer.computeDiffs(track)
    val defaultSelected = diffs.filter { it.selectedForSync }.map { it.field }.toSet()
    inspectorState.value =
      TrackInspectorState(
        uriString = track.uriString,
        selectedFields = defaultSelected,
        customOverrides = emptyMap(),
      )
  }

  fun toggleInspectorField(field: TagField) {
    inspectorState.update { state ->
      val next =
        if (field in state.selectedFields) state.selectedFields - field
        else state.selectedFields + field
      state.copy(selectedFields = next)
    }
  }

  fun selectAllRecommendedDiffs(track: TrackEntity) {
    val diffs = TagSpecAnalyzer.computeDiffs(track)
    val allUpgradeable =
      diffs
        .filter { it.reason != DiffReason.MATCHES && it.serverValue.isNotBlank() }
        .map { it.field }
        .toSet()
    inspectorState.update { it.copy(selectedFields = allUpgradeable) }
  }

  fun setCustomFieldOverride(field: TagField, value: String) {
    inspectorState.update { state ->
      val nextOverrides = state.customOverrides.toMutableMap()
      nextOverrides[field] = value
      state.copy(
        customOverrides = nextOverrides,
        selectedFields = state.selectedFields + field,
      )
    }
  }

  fun searchCandidatesInInspector(track: TrackEntity, customQuery: String? = null) {
    viewModelScope.launch {
      inspectorState.update { it.copy(isSearchingServers = true, searchError = null) }
      val result = repository.searchServerCandidates(track, customQuery)
      result.fold(
        onSuccess = { list ->
          inspectorState.update {
            it.copy(
              isSearchingServers = false,
              candidates = list,
              searchError =
                if (list.isEmpty()) localizedString(R.string.msg_no_recordings_found) else null,
            )
          }
        },
        onFailure = { err ->
          inspectorState.update {
            it.copy(
              isSearchingServers = false,
              searchError = err.message ?: localizedString(R.string.msg_server_reach_failed),
            )
          }
        },
      )
    }
  }

  fun applyCandidateInInspector(track: TrackEntity, candidate: ServerMetadataCandidate) {
    viewModelScope.launch {
      inspectorState.update { it.copy(isSearchingServers = true) }
      val updated = repository.selectCandidateForTrack(track, candidate)
      val diffs = TagSpecAnalyzer.computeDiffs(updated)
      val recommended = diffs.filter { it.selectedForSync }.map { it.field }.toSet()
      inspectorState.update {
        it.copy(
          isSearchingServers = false,
          selectedFields = recommended,
          customOverrides = emptyMap(),
        )
      }
      internalState.update {
        it.copy(snackbarMessage = localizedString(R.string.msg_loaded_spec_from, candidate.source))
      }
    }
  }

  private fun filterTracks(
    tracks: List<TrackEntity>,
    filter: LibraryFilter,
    query: String,
  ): List<TrackEntity> {
    val q = query.trim().lowercase()
    return tracks.filter { track ->
      val matchesFilter =
        when (filter) {
          LibraryFilter.ALL -> true
          LibraryFilter.INCOMPLETE ->
            track.syncStatus == TagSyncStatus.INCOMPLETE || track.completenessScore < 90
          LibraryFilter.UNSCANNED ->
            track.syncStatus == TagSyncStatus.UNSCANNED || track.syncStatus == TagSyncStatus.NO_MATCH
          LibraryFilter.SYNCED -> track.syncStatus == TagSyncStatus.SYNCED
          LibraryFilter.MISSING_ART -> !track.hasEmbeddedArt
        }
      val matchesQuery =
        q.isBlank() ||
          track.localTitle.lowercase().contains(q) ||
          track.localArtist.lowercase().contains(q) ||
          track.localAlbum.lowercase().contains(q) ||
          track.displayName.lowercase().contains(q)
      matchesFilter && matchesQuery
    }
  }

  private fun computeStats(tracks: List<TrackEntity>): LibraryStats {
    if (tracks.isEmpty()) return LibraryStats()
    val avg = tracks.map { it.completenessScore }.average().toInt()
    val synced = tracks.count { it.syncStatus == TagSyncStatus.SYNCED }
    val incomplete = tracks.count { it.syncStatus == TagSyncStatus.INCOMPLETE }
    val unscanned = tracks.count { it.syncStatus == TagSyncStatus.UNSCANNED }
    val noMatch = tracks.count { it.syncStatus == TagSyncStatus.NO_MATCH }
    val missingArt = tracks.count { !it.hasEmbeddedArt }
    val pendingTracks = tracks.count { it.pendingUpgradeCount > 0 }
    val pendingFields = tracks.sumOf { it.pendingUpgradeCount }

    return LibraryStats(
      totalTracks = tracks.size,
      avgCompleteness = avg,
      syncedCount = synced,
      incompleteCount = incomplete,
      unscannedCount = unscanned,
      noMatchCount = noMatch,
      missingArtCount = missingArt,
      pendingUpgradeTracksCount = pendingTracks,
      pendingUpgradeFieldsTotal = pendingFields,
    )
  }

  private fun groupAlbums(tracks: List<TrackEntity>): List<AlbumGroup> {
    if (tracks.isEmpty()) return emptyList()
    return tracks
      .groupBy { track ->
        track.localAlbum.ifBlank { "Single / Unsorted (${track.folderName})" }.trim().lowercase()
      }
      .map { (key, groupTracks) ->
        val sorted =
          groupTracks.sortedWith(
            compareBy<TrackEntity> { it.localDiscNumber.toIntOrNull() ?: 1 }
              .thenBy { it.localTrackNumber.toIntOrNull() ?: Int.MAX_VALUE }
              .thenBy { it.localTitle }
          )
        val displayTitle =
          sorted.firstOrNull { it.localAlbum.isNotBlank() }?.localAlbum
            ?: localizedString(R.string.albums_unsorted, sorted.first().folderName)
        val albumArtists =
          sorted
            .map { it.localAlbumArtist.ifBlank { it.localArtist } }
            .filter { it.isNotBlank() }
            .distinct()
        val years = sorted.map { it.localYear.take(4) }.filter { it.isNotBlank() }.distinct()
        val inconsistent =
          albumArtists.size > 1 ||
            years.size > 1 ||
            sorted.any { it.localAlbumArtist.isBlank() || it.localTrackNumber.isBlank() }

        AlbumGroup(
          albumKey = key,
          albumTitle = displayTitle,
          albumArtist = albumArtists.firstOrNull() ?: localizedString(R.string.unknown_artist),
          year = years.firstOrNull().orEmpty(),
          tracks = sorted,
          avgCompleteness = sorted.map { it.completenessScore }.average().toInt(),
          pendingUpgrades = sorted.sumOf { it.pendingUpgradeCount },
          hasInconsistentMetadata = inconsistent,
          coverArtPath = sorted.firstNotNullOfOrNull { it.localArtCachePath },
          serverCoverArtUrl = sorted.firstNotNullOfOrNull { it.serverCoverArtUrl },
        )
      }
      .sortedBy { it.albumTitle.lowercase() }
  }
}
