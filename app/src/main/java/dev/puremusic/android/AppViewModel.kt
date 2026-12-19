package dev.puremusic.android

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import dev.puremusic.android.analysis.AudioAnalysis
import dev.puremusic.android.analysis.AudioAnalyzer
import dev.puremusic.android.analysis.AutoEqParser
import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.AudioFileDownloader
import dev.puremusic.android.data.UpdateChecker
import dev.puremusic.android.domain.UpdateCheck
import dev.puremusic.android.domain.UpdateCheck.updateApkFileName
import dev.puremusic.android.domain.UpdateInfo
import dev.puremusic.android.data.CoverFetcher
import dev.puremusic.android.data.LibraryRepository
import dev.puremusic.android.data.MusicDatabase
import dev.puremusic.android.data.PlaybackProgressEntity
import dev.puremusic.android.data.PlaylistEntity
import dev.puremusic.android.data.QueuePersistence
import dev.puremusic.android.data.ShareCardGenerator
import dev.puremusic.android.data.TrackEntity
import dev.puremusic.android.data.TrackExporter
import dev.puremusic.android.domain.ListeningStats
import dev.puremusic.android.domain.NormalizationMode
import dev.puremusic.android.domain.formatSleepRemaining
import dev.puremusic.android.domain.nextSleepTimerMinutes
import dev.puremusic.android.domain.sleepTimerLabel
import dev.puremusic.android.domain.beatAlignedFadeMs
import dev.puremusic.android.domain.gridAlignedFadeMs
import dev.puremusic.android.domain.computeListeningStats
import dev.puremusic.android.domain.isAutoAnalyzable
import dev.puremusic.android.domain.nextUnanalyzedTrack
import dev.puremusic.android.audio.MashupRenderer
import dev.puremusic.android.audio.StyleRenderer
import dev.puremusic.android.audio.StemStyleRenderer
import dev.puremusic.android.domain.StemKeys
import dev.puremusic.android.domain.LibraryTrackRef
import dev.puremusic.android.domain.TrackDedupe
import dev.puremusic.android.separation.StemModelStore
import dev.puremusic.android.separation.StemSeparator
import dev.puremusic.android.domain.DailyWave
import dev.puremusic.android.domain.DailyWaveUiState
import dev.puremusic.android.domain.MashupConstants
import dev.puremusic.android.domain.MashupPlan
import dev.puremusic.android.domain.MashupPlanner
import dev.puremusic.android.domain.MashupPreviewUiState
import dev.puremusic.android.domain.MashupProjectCodec
import dev.puremusic.android.domain.MashupRenderUiState
import dev.puremusic.android.domain.SavedMashupProject
import dev.puremusic.android.domain.StyleGrid
import dev.puremusic.android.domain.WaveMood
import dev.puremusic.android.domain.WaveSignals
import dev.puremusic.android.domain.WAVE_HISTORY_KEEP_MS
import dev.puremusic.android.domain.artistSkipKey
import dev.puremusic.android.domain.buildWaveSignals
import dev.puremusic.android.domain.isWaveSkip
import dev.puremusic.android.domain.decodeWaveMood
import dev.puremusic.android.domain.encodeWaveMood
import dev.puremusic.android.domain.StyleRenderUiState
import dev.puremusic.android.domain.TrackStyle
import dev.puremusic.android.domain.decodeSearchHistory
import dev.puremusic.android.domain.encodeSearchHistory
import dev.puremusic.android.domain.nextCrossfadeSeconds
import dev.puremusic.android.domain.filterPlaylistTracks
import dev.puremusic.android.domain.localQueueUris
import dev.puremusic.android.domain.myWave
import dev.puremusic.android.domain.pruneWaveHistory
import dev.puremusic.android.domain.decodeWaveHistory
import dev.puremusic.android.domain.encodeWaveHistory
import dev.puremusic.android.domain.nextWaveBatch
import dev.puremusic.android.domain.normalizationVolume
import dev.puremusic.android.domain.nextPodcastThreshold
import dev.puremusic.android.domain.podcastThresholdLabel
import dev.puremusic.android.domain.resumePositionMs
import dev.puremusic.android.domain.shouldAutoMarkPodcast
import dev.puremusic.android.domain.updateSearchHistory
import dev.puremusic.android.playback.DEFAULT_EQ_PROFILES
import dev.puremusic.android.playback.DspEqState
import dev.puremusic.android.playback.DspEqualizer
import dev.puremusic.android.playback.EQ_BAND_COUNT
import dev.puremusic.android.playback.EQ_TASTE_COUNT
import dev.puremusic.android.playback.EqProfile
import dev.puremusic.android.playback.PlaybackConnection
import dev.puremusic.android.playback.PlayerUiState
import dev.puremusic.android.playback.StreamCache
import dev.puremusic.android.playback.VolumeCoordinator
import dev.puremusic.android.playback.autoProfileId
import dev.puremusic.android.source.ArchiveItem
import dev.puremusic.android.source.ArchiveSearchState
import dev.puremusic.android.source.AutoEqCatalog
import dev.puremusic.android.source.AutoEqEntry
import dev.puremusic.android.source.deviceAutoEqQuery
import dev.puremusic.android.source.InternetArchiveSource
import dev.puremusic.android.source.JamendoSource
import dev.puremusic.android.source.LyricsSource
import dev.puremusic.android.source.LyricsUiState
import dev.puremusic.android.source.OnlineSearchState
import dev.puremusic.android.source.YandexSearchKind
import dev.puremusic.android.source.OnlineAlbum
import dev.puremusic.android.source.OnlineArtist
import dev.puremusic.android.source.OnlineSource
import dev.puremusic.android.source.OnlineTrack
import dev.puremusic.android.source.SoundCloudSource
import dev.puremusic.android.source.YandexMusicSource
import dev.puremusic.android.source.YandexTabState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val database = MusicDatabase.create(application)
    private val repository = LibraryRepository(application, database)
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val playback = PlaybackConnection(
        context = application,
        onTrackStarted = { uri, title, artist ->
            viewModelScope.launch { repository.recordPlay(uri, title, artist) }
            onWaveTrackStarted(uri, artist)
        },
        onError = { error -> _message.value = "Ошибка воспроизведения: $error" },
    )

    val tracks: StateFlow<List<TrackEntity>> = repository.tracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playlists: StateFlow<List<PlaylistEntity>> = repository.playlists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val player: StateFlow<PlayerUiState> = playback.state
    // Eagerly: сигналы «Моей волны» читают playHistory.value даже без открытого экрана статистики.
    val playHistory = repository.playHistory.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val listeningStats: StateFlow<ListeningStats> = playHistory
        .map { events -> computeListeningStats(events, System.currentTimeMillis()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListeningStats())
    val playbackProgress: StateFlow<Map<String, PlaybackProgressEntity>> = repository.playbackProgress
        .map { list -> list.associateBy { it.uri } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _selectedPlaylistId = MutableStateFlow<Long?>(null)
    val selectedPlaylistId: StateFlow<Long?> = _selectedPlaylistId.asStateFlow()

    val playlistTracks: StateFlow<List<TrackEntity>> = _selectedPlaylistId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.playlistUris(id) }
        .combine(tracks) { uris, all -> filterPlaylistTracks(all, uris) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val eqState: StateFlow<DspEqState> = DspEqualizer.state
    private val _connectedDeviceName = MutableStateFlow<String?>(null)
    val connectedDeviceName: StateFlow<String?> = _connectedDeviceName.asStateFlow()

    private val archive = InternetArchiveSource()

    private fun libraryTrackRefs(): List<LibraryTrackRef> =
        tracks.value.map { LibraryTrackRef(it.uri, it.title, it.artist, it.durationMs) }
    private val _archiveState = MutableStateFlow(ArchiveSearchState())
    val archiveState: StateFlow<ArchiveSearchState> = _archiveState.asStateFlow()
    private var archiveJob: Job? = null

    private val _lyricsState = MutableStateFlow<LyricsUiState?>(null)
    val lyricsState: StateFlow<LyricsUiState?> = _lyricsState.asStateFlow()
    private var lyricsJob: Job? = null
    private val lyricsCache = dev.puremusic.android.data.LyricsCache(java.io.File(application.filesDir, "lyrics"))

    private val prefs = application.getSharedPreferences("puremusic_settings", Context.MODE_PRIVATE)

    private companion object {
        const val KEY_DAILY_CURRENT = "daily_wave_current"
        const val KEY_WAVE_HISTORY = "wave_history"
        const val KEY_WAVE_SKIPS = "wave_skips"
        const val KEY_UPDATE_CHECK = "update_check_ms"
        const val KEY_DAILY_PREVIOUS = "daily_wave_previous"
        const val PREVIEW_DURATION_MS = 20_000L
    }
    private val jamendo = JamendoSource { prefs.getString("jamendo_client_id", "").orEmpty() }
    private val soundcloud = SoundCloudSource { prefs.getString("soundcloud_client_id", "").orEmpty() }
    private val yandex = YandexMusicSource { prefs.getString("yandex_token", "").orEmpty() }
    private val onlineSources: Map<String, OnlineSource> = listOf(jamendo, soundcloud, yandex).associateBy { it.id }
    val onlineSourceList: List<OnlineSource> = listOf(jamendo, soundcloud, yandex)
    private val _onlineState = MutableStateFlow(OnlineSearchState())
    val onlineState: StateFlow<OnlineSearchState> = _onlineState.asStateFlow()
    private var onlineJob: Job? = null
    private val _dailyState = MutableStateFlow(DailyWaveUiState())
    val dailyState: StateFlow<DailyWaveUiState> = _dailyState.asStateFlow()
    private var dailyJob: Job? = null
    private val _styleRender = MutableStateFlow(StyleRenderUiState())
    val styleRender: StateFlow<StyleRenderUiState> = _styleRender.asStateFlow()

    private val stemModelStore = StemModelStore(application)
    private val stemSeparator = StemSeparator(application, stemModelStore)
    private val _stemModel = MutableStateFlow(
        StemModelUiState(installed = stemModelStore.isInstalled(), sizeBytes = stemModelStore.sizeBytes()),
    )
    val stemModel: StateFlow<StemModelUiState> = _stemModel.asStateFlow()
    private var stemModelJob: Job? = null
    private val _stemSeparation = MutableStateFlow(StemSeparationUiState())
    val stemSeparation: StateFlow<StemSeparationUiState> = _stemSeparation.asStateFlow()
    private var stemSeparationJob: Job? = null
    private val _folderImport = MutableStateFlow(FolderImportUiState())
    val folderImport: StateFlow<FolderImportUiState> = _folderImport.asStateFlow()
    private var folderImportJob: Job? = null
    private val updateChecker = UpdateChecker(application)
    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateInfo?> = _updateInfo.asStateFlow()
    private val _updateDownload = MutableStateFlow(UpdateDownloadUiState())
    val updateDownload: StateFlow<UpdateDownloadUiState> = _updateDownload.asStateFlow()
    private var updateDownloadJob: Job? = null
    private val _updateChecking = MutableStateFlow(false)
    val updateChecking: StateFlow<Boolean> = _updateChecking.asStateFlow()
    private val _waveMood = MutableStateFlow(decodeWaveMood(prefs.getString("wave_mood", null)))
    val waveMood: StateFlow<WaveMood> = _waveMood.asStateFlow()
    // Бесконечная «Моя волна»: активная сессия и история проигрывания для отсева повторов на сутки.
    private var waveSessionActive = false
    private var waveSessionSeed = 0L
    private val waveSessionPlayed = LinkedHashSet<String>()
    /** Всё, что уже стоит в очереди этой волны (включая ещё не прослушанное). */
    private val waveQueued = LinkedHashSet<String>()
    private var waveCurrentUri: String? = null
    private var waveLastPositionMs = 0L
    private val waveHistory: MutableMap<String, Long> =
        decodeWaveHistory(prefs.getString(KEY_WAVE_HISTORY, null)).toMutableMap()
    private val waveSkipped: MutableMap<String, Long> =
        decodeWaveHistory(prefs.getString(KEY_WAVE_SKIPS, null)).toMutableMap()
    private val _mashupRender = MutableStateFlow(MashupRenderUiState())
    val mashupRender: StateFlow<MashupRenderUiState> = _mashupRender.asStateFlow()
    private val _mashupPreview = MutableStateFlow(MashupPreviewUiState())
    val mashupPreview: StateFlow<MashupPreviewUiState> = _mashupPreview.asStateFlow()
    private var mashupPreviewJob: Job? = null
    private var mashupPreviewPlayer: MediaPlayer? = null
    private val _mashupProjects = MutableStateFlow(
        MashupProjectCodec.decodeList(prefs.getString("mashup_projects", null)),
    )
    val mashupProjects: StateFlow<List<SavedMashupProject>> = _mashupProjects.asStateFlow()
    private val _yandexState = MutableStateFlow(YandexTabState())
    val yandexState: StateFlow<YandexTabState> = _yandexState.asStateFlow()
    private var yandexLikesJob: Job? = null
    private var yandexSearchJob: Job? = null
    private val _providerSettings = MutableStateFlow(
        ProviderSettings(
            jamendoClientId = prefs.getString("jamendo_client_id", "").orEmpty(),
            soundcloudClientId = prefs.getString("soundcloud_client_id", "").orEmpty(),
            yandexToken = prefs.getString("yandex_token", "").orEmpty(),
        ),
    )
    val providerSettings: StateFlow<ProviderSettings> = _providerSettings.asStateFlow()
    private val _searchHistory = MutableStateFlow(decodeSearchHistory(prefs.getString("search_history", null)))
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()
    private val _podcastThresholdMinutes = MutableStateFlow(prefs.getInt("podcast_threshold_minutes", 20))
    val podcastThresholdMinutes: StateFlow<Int> = _podcastThresholdMinutes.asStateFlow()
    private val _normalizationMode = MutableStateFlow(
        runCatching {
            NormalizationMode.valueOf(prefs.getString("normalization_mode", NormalizationMode.OFF.name) ?: NormalizationMode.OFF.name)
        }.getOrDefault(NormalizationMode.OFF),
    )
    val normalizationMode: StateFlow<NormalizationMode> = _normalizationMode.asStateFlow()
    private val _crossfadeSeconds = MutableStateFlow(prefs.getInt("crossfade_seconds", 4))
    val crossfadeSeconds: StateFlow<Int> = _crossfadeSeconds.asStateFlow()
    private val _sleepTimerMinutes = MutableStateFlow(0)
    val sleepTimerMinutes: StateFlow<Int> = _sleepTimerMinutes.asStateFlow()
    private val _sleepRemainingMs = MutableStateFlow(0L)
    val sleepRemainingMs: StateFlow<Long> = _sleepRemainingMs.asStateFlow()
    private var sleepTimerJob: Job? = null
    private val downloader = AudioFileDownloader(application)
    private val exporter = TrackExporter(application)
    private val shareCardGenerator = ShareCardGenerator(application)
    private val coverFetcher = CoverFetcher(application)
    private val _autoCoversEnabled = MutableStateFlow(prefs.getBoolean("auto_covers", true))
    val autoCoversEnabled: StateFlow<Boolean> = _autoCoversEnabled.asStateFlow()
    private val _coverStatus = MutableStateFlow(CoverFetchStatus())
    val coverStatus: StateFlow<CoverFetchStatus> = _coverStatus.asStateFlow()
    private val _streamCacheSize = MutableStateFlow(0L)
    val streamCacheSize: StateFlow<Long> = _streamCacheSize.asStateFlow()
    private var coverJob: Job? = null
    private val coverFailed = mutableSetOf<String>()

    private fun needsCover(track: TrackEntity): Boolean {
        val path = track.artworkPath
        return path.isNullOrBlank() || !File(path).exists()
    }

    fun setAutoCovers(enabled: Boolean) {
        _autoCoversEnabled.value = enabled
        prefs.edit().putBoolean("auto_covers", enabled).apply()
        _message.value = if (enabled) "Автозагрузка обложек включена" else "Автозагрузка обложек выключена"
    }

    fun fetchMissingCovers() {
        val missing = tracks.value.filter(::needsCover)
        if (missing.isEmpty()) {
            _message.value = "У всех треков есть обложки"
            return
        }
        coverJob?.cancel()
        coverJob = viewModelScope.launch {
            coverFailed.clear()
            _coverStatus.value = CoverFetchStatus(total = missing.size, remaining = missing.size)
            var fetched = 0
            var failed = 0
            missing.forEachIndexed { index, track ->
                val path = runCatching { coverFetcher.fetch(track) }.getOrNull()
                if (path != null) {
                    repository.updateArtwork(track.uri, path)
                    fetched++
                } else {
                    coverFailed.add(track.uri)
                    failed++
                }
                _coverStatus.value = CoverFetchStatus(total = missing.size, remaining = missing.size - index - 1)
                delay(400)
            }
            _coverStatus.value = CoverFetchStatus()
            _message.value = if (failed == 0) {
                "Обложки загружены: $fetched из ${missing.size}"
            } else {
                "Обложки: загружено $fetched из ${missing.size}, не найдено: $failed"
            }
        }
    }
    private val autoEqCatalog = AutoEqCatalog(application)
    private val _autoEqState = MutableStateFlow(AutoEqUiState())
    val autoEqState: StateFlow<AutoEqUiState> = _autoEqState.asStateFlow()
    private var autoEqJob: Job? = null
    private val _downloadState = MutableStateFlow(DownloadUiState())
    val downloadState: StateFlow<DownloadUiState> = _downloadState.asStateFlow()
    private val analyzer = AudioAnalyzer(application)
    private val _analyzingUri = MutableStateFlow<String?>(null)
    val analyzingUri: StateFlow<String?> = _analyzingUri.asStateFlow()
    private val _analysisProgress = MutableStateFlow<Float?>(null)
    val analysisProgress: StateFlow<Float?> = _analysisProgress.asStateFlow()
    private val _autoAnalysisEnabled = MutableStateFlow(prefs.getBoolean("auto_analysis", true))
    val autoAnalysisEnabled: StateFlow<Boolean> = _autoAnalysisEnabled.asStateFlow()
    private val autoAnalysisFailed = mutableSetOf<String>()
    private val analysisMutex = Mutex()
    private var reanalysisJob: Job? = null
    private val _reanalysisStatus = MutableStateFlow(ReanalysisStatus())
    val reanalysisStatus: StateFlow<ReanalysisStatus> = _reanalysisStatus.asStateFlow()
    val analyses: StateFlow<Map<String, AnalysisEntity>> = repository.analyses
        .map { list -> list.associateBy { it.uri } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val audioManager = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { maybeAutoSwitchProfile() }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { maybeAutoSwitchProfile() }
    }

    init {
        loadEqProfiles()
        refreshStemCacheState()
        viewModelScope.launch {
            tracks.collect { refreshStemCacheState() }
        }
        _streamCacheSize.value = StreamCache.sizeBytes(application)
        QueuePersistence.decode(prefs.getString("saved_queue", null))?.let { saved ->
            playback.restoreQueue(saved.tracks, saved.index, saved.positionMs)
        }
        viewModelScope.launch {
            playback.state.map { Triple(it.queue, it.currentIndex, it.isPlaying) }
                .distinctUntilChanged()
                .collect { saveQueueSnapshot() }
        }
        viewModelScope.launch {
            playback.state
                .map { Triple(it.queue.size, it.currentIndex, it.mediaId) }
                .distinctUntilChanged()
                .collect { (size, index, _) -> maybeExtendWave(size, index) }
        }
        viewModelScope.launch {
            var ticks = 0
            while (isActive) {
                delay(500)
                val maxSystemVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val currentSystemVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                DspEqualizer.setSystemVolumeRatio(currentSystemVolume.toFloat() / maxSystemVolume)
                val state = playback.state.value
                if (state.isPlaying) {
                    playback.refreshProgress()
                    val refreshed = playback.state.value
                    if (waveSessionActive && refreshed.mediaId != null && refreshed.mediaId == waveCurrentUri) {
                        waveLastPositionMs = refreshed.positionMs
                    }
                    ticks++
                    if (ticks % 6 == 0) {
                        val current = playback.state.value
                        val id = current.mediaId
                        if (id != null && current.durationMs > 0L) {
                            repository.saveProgress(id, current.positionMs, current.durationMs)
                        }
                        saveQueueSnapshot()
                        _streamCacheSize.value = StreamCache.sizeBytes(getApplication())
                    }
                } else {
                    ticks = 0
                }
            }
        }
        runCatching { audioManager.registerAudioDeviceCallback(audioDeviceCallback, null) }
        maybeAutoSwitchProfile()
        viewModelScope.launch {
            combine(
                playback.state.map { it.mediaId }.distinctUntilChanged(),
                analyses,
                _normalizationMode,
            ) { mediaId, analysisMap, mode ->
                val analysis = analysisMap[mediaId]
                val level = analysis?.lufs?.takeIf { it > -100f } ?: analysis?.loudnessDb
                normalizationVolume(level, mode.targetDb)
            }.distinctUntilChanged().collect { volume -> playback.setVolume(volume) }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(100)
                applyTransitionFade()
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(1_800)
                if (!_autoCoversEnabled.value || _coverStatus.value.remaining > 0) continue
                val pending = tracks.value.firstOrNull { track -> needsCover(track) && track.uri !in coverFailed } ?: continue
                val path = runCatching { coverFetcher.fetch(pending) }.getOrNull()
                if (path != null) {
                    repository.updateArtwork(pending.uri, path)
                } else {
                    coverFailed.add(pending.uri)
                }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(1_500)
                if (!_autoAnalysisEnabled.value || _analyzingUri.value != null) continue
                if (_reanalysisStatus.value.remaining > 0) continue
                val pending = nextUnanalyzedTrack(tracks.value, analyses.value.keys + autoAnalysisFailed) ?: continue
                if (!analyzeInternal(pending, announce = false)) autoAnalysisFailed.add(pending.uri)
            }
        }
        checkForUpdatesIfDue()
    }

    /** Проверка выхода новой версии на GitHub: не чаще раза в 24 часа, диалог — только если версия новее. */
    private fun checkForUpdatesIfDue() {
        val now = System.currentTimeMillis()
        val last = prefs.getLong(KEY_UPDATE_CHECK, 0L)
        if (!UpdateCheck.shouldCheck(now, last)) return
        prefs.edit().putLong(KEY_UPDATE_CHECK, now).apply()
        viewModelScope.launch {
            val info = runCatching { updateChecker.fetchLatest(BuildConfig.VERSION_NAME) }.getOrNull()
            if (info != null) _updateInfo.value = info
        }
    }

    /** Ручная проверка обновлений из настроек (без суточного ограничения). */
    fun checkForUpdatesNow() {
        if (_updateChecking.value) return
        _updateChecking.value = true
        viewModelScope.launch {
            val result = runCatching { updateChecker.fetchLatest(BuildConfig.VERSION_NAME) }
            _updateChecking.value = false
            result.fold(
                onSuccess = { info ->
                    if (info != null) {
                        prefs.edit().putLong(KEY_UPDATE_CHECK, System.currentTimeMillis()).apply()
                        _updateDownload.value = UpdateDownloadUiState()
                        _updateInfo.value = info
                        _message.value = "Доступна новая версия ${info.version}"
                    } else {
                        _message.value = "Установлена последняя версия"
                    }
                },
                onFailure = { error ->
                    _message.value = "Не удалось проверить обновления: ${error.message ?: "ошибка сети"}"
                },
            )
        }
    }

    fun dismissUpdate() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _updateDownload.value = UpdateDownloadUiState()
        _updateInfo.value = null
    }

    /** Скачать APK обновления внутри приложения (прогресс в диалоге, затем — установщик). */
    fun downloadUpdateApk() {
        val info = _updateInfo.value ?: return
        if (_updateDownload.value.downloading) return
        val url = info.downloadUrl
        if (url.isNullOrBlank()) {
            _updateDownload.value = UpdateDownloadUiState(error = "В этом релизе нет APK для скачивания")
            return
        }
        _updateDownload.value = UpdateDownloadUiState(downloading = true, progress = 0)
        updateDownloadJob = viewModelScope.launch {
            val result = runCatching {
                updateChecker.downloadApk(
                    url = url,
                    fileName = updateApkFileName(info.version),
                    onProgress = { percent ->
                        _updateDownload.value = _updateDownload.value.copy(downloading = true, progress = percent)
                    },
                    isCancelled = { !isActive },
                )
            }
            result.fold(
                onSuccess = { file ->
                    updateDownloadJob = null
                    _updateDownload.value = UpdateDownloadUiState(filePath = file.absolutePath)
                },
                onFailure = { error ->
                    updateDownloadJob = null
                    val cancelled = error is kotlinx.coroutines.CancellationException
                    _updateDownload.value = UpdateDownloadUiState(
                        error = if (cancelled) null else "Не удалось скачать обновление: ${error.message ?: "ошибка сети"}",
                    )
                    if (cancelled) _message.value = "Загрузка обновления отменена"
                },
            )
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
    }

    fun clearUpdateDownload() {
        _updateDownload.value = UpdateDownloadUiState()
    }

    private fun saveQueueSnapshot() {
        val state = playback.state.value
        if (state.queue.isEmpty()) return
        val tracks = state.queue.map { item ->
            TrackEntity(
                uri = item.uri.ifBlank { item.mediaId },
                title = item.title.ifBlank { "Без названия" },
                artist = item.artist.ifBlank { "Неизвестный исполнитель" },
                album = item.album.ifBlank { "Онлайн-источник" },
                artworkPath = item.artworkPath,
                isPodcast = item.isPodcast,
            )
        }
        val json = QueuePersistence.encode(tracks, state.currentIndex, state.positionMs)
        prefs.edit().putString("saved_queue", json).apply()
    }

    private fun applyPodcastRule(track: TrackEntity): TrackEntity =
        if (!track.isPodcast && shouldAutoMarkPodcast(track.durationMs, _podcastThresholdMinutes.value)) {
            track.copy(isPodcast = true)
        } else {
            track
        }

    fun cyclePodcastThreshold() {
        val next = nextPodcastThreshold(_podcastThresholdMinutes.value)
        _podcastThresholdMinutes.value = next
        prefs.edit().putInt("podcast_threshold_minutes", next).apply()
        _message.value = "Порог авто-подкаста: ${podcastThresholdLabel(next)}"
    }

    fun applyPodcastRuleToLibrary() {
        val minutes = _podcastThresholdMinutes.value
        if (minutes <= 0) {
            _message.value = "Сначала включите порог подкаста"
            return
        }
        viewModelScope.launch {
            val count = runCatching { repository.markLongTracksAsPodcasts(minutes) }.getOrDefault(0)
            _message.value = if (count == 0) "Новых подкастов не найдено" else "Отмечено как подкасты: $count"
        }
    }

    fun clearStreamCache() {
        viewModelScope.launch {
            val remaining = runCatching {
                withContext(Dispatchers.IO) { StreamCache.clear(getApplication()) }
            }
            _streamCacheSize.value = remaining.getOrElse { StreamCache.sizeBytes(getApplication()) }
            _message.value = if (remaining.isSuccess) "Кэш потока очищен" else "Не удалось очистить кэш полностью"
        }
    }

    fun setAutoAnalysis(enabled: Boolean) {
        _autoAnalysisEnabled.value = enabled
        prefs.edit().putBoolean("auto_analysis", enabled).apply()
        _message.value = if (enabled) "Автоанализ включён" else "Автоанализ выключен"
    }

    fun reanalyzeAllTracks() {
        val local = tracks.value.filter(::isAutoAnalyzable)
        if (local.isEmpty()) {
            _message.value = "Нет локальных треков для повторного анализа"
            return
        }
        reanalysisJob?.cancel()
        reanalysisJob = viewModelScope.launch {
            autoAnalysisFailed.clear()
            _reanalysisStatus.value = ReanalysisStatus(total = local.size, remaining = local.size)
            var failed = 0
            local.forEachIndexed { index, track ->
                val ok = analyzeInternal(track, announce = false)
                if (!ok) {
                    autoAnalysisFailed.add(track.uri)
                    failed++
                }
                _reanalysisStatus.value = ReanalysisStatus(total = local.size, remaining = local.size - index - 1)
            }
            _reanalysisStatus.value = ReanalysisStatus()
            _message.value = if (failed == 0) {
                "Повторный анализ завершён: ${local.size} треков"
            } else {
                "Повторный анализ завершён: ${local.size - failed} из ${local.size}, ошибок: $failed"
            }
        }
    }

    fun cycleNormalizationMode() {
        val modes = NormalizationMode.entries
        val next = modes[(_normalizationMode.value.ordinal + 1) % modes.size]
        _normalizationMode.value = next
        prefs.edit().putString("normalization_mode", next.name).apply()
        _message.value = "Нормализация громкости: ${next.label}"
    }

    fun cycleCrossfade() {
        val next = nextCrossfadeSeconds(_crossfadeSeconds.value)
        _crossfadeSeconds.value = next
        prefs.edit().putInt("crossfade_seconds", next).apply()
        if (next <= 0) VolumeCoordinator.transitionFadeMs = 0L
        _message.value = "Переходы между треками: ${dev.puremusic.android.domain.crossfadeLabel(next)}"
    }

    fun cycleSleepTimer() {
        val next = nextSleepTimerMinutes(_sleepTimerMinutes.value)
        sleepTimerJob?.cancel()
        _sleepTimerMinutes.value = next
        if (next <= 0) {
            _sleepRemainingMs.value = 0L
            _message.value = "Таймер сна выключен"
            return
        }
        val totalMs = next * 60_000L
        _sleepRemainingMs.value = totalMs
        _message.value = "Таймер сна: ${sleepTimerLabel(next)}"
        sleepTimerJob = viewModelScope.launch {
            val deadline = SystemClock.elapsedRealtime() + totalMs
            while (isActive) {
                val remaining = deadline - SystemClock.elapsedRealtime()
                _sleepRemainingMs.value = remaining.coerceAtLeast(0L)
                if (remaining <= 0L) break
                delay(250)
            }
            playback.pause()
            _sleepTimerMinutes.value = 0
            _sleepRemainingMs.value = 0L
            _message.value = "Таймер сна: воспроизведение остановлено"
        }
    }

    fun shareLibraryCard() {
        viewModelScope.launch {
            val snapshot = tracks.value.toList()
            val playlistsCount = playlists.value.size
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    shareCardGenerator.generateCollection("Моя библиотека", snapshot, playlistsCount)
                }
            }
            result.onSuccess { file ->
                runCatching { exporter.shareImage(file, "Моя библиотека") }.onFailure { error ->
                    _message.value = "Не удалось поделиться карточкой: ${error.message ?: "нет приложения для отправки"}"
                }
            }.onFailure { error ->
                _message.value = "Не удалось создать карточку: ${error.message ?: "неизвестная ошибка"}"
            }
        }
    }

    private fun applyTransitionFade() {
        val seconds = _crossfadeSeconds.value
        if (seconds <= 0) {
            VolumeCoordinator.transitionFadeMs = 0L
            return
        }
        val state = playback.state.value
        val analysis = state.mediaId?.let { analyses.value[it] }
        val beatTimes = analysis?.beatTimesMs?.let(AudioAnalysis::decodeBeatTimes).orEmpty()
        VolumeCoordinator.transitionFadeMs = gridAlignedFadeMs(
            baseMs = seconds * 1000L,
            trackDurationMs = state.durationMs,
            beatTimesMs = beatTimes,
            downbeatPhase = analysis?.downbeatPhase ?: 0,
            meter = analysis?.meter ?: 4,
            downbeatConfidence = analysis?.downbeatConfidence ?: 0f,
            beatPeriodMs = analysis?.beatPeriodMs,
        )
    }

    private fun loadEqProfiles() {
        val profiles = DEFAULT_EQ_PROFILES.map { profile ->
            val prefix = "eq_profile_${profile.id}_"
            if (!prefs.contains(prefix + "enabled")) {
                profile
            } else {
                val gains = prefs.getString(prefix + "gains", null)
                    ?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }
                    ?.takeIf { it.size == EQ_BAND_COUNT }
                    ?: List(EQ_BAND_COUNT) { 0f }
                EqProfile(
                    id = profile.id,
                    name = profile.name,
                    enabled = prefs.getBoolean(prefix + "enabled", false),
                    preampDb = prefs.getFloat(prefix + "preamp", 0f),
                    gainsDb = gains,
                    presetIndex = prefs.getInt(prefix + "preset", 0),
                    limiterEnabled = prefs.getBoolean(prefix + "limiter", true),
                    crossfeedEnabled = prefs.getBoolean(prefix + "crossfeed", false),
                    maximizerEnabled = prefs.getBoolean(prefix + "maximizer", false),
                    loudnessCompEnabled = prefs.getBoolean(prefix + "loudness_comp", false),
                    taste = prefs.getString(prefix + "taste", null)
                        ?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }
                        ?.takeIf { it.size == EQ_TASTE_COUNT }
                        ?: List(EQ_TASTE_COUNT) { 0f },
                )
            }
        }
        DspEqualizer.restoreAll(
            profiles = profiles,
            activeProfileId = prefs.getString("eq_active_profile", DEFAULT_EQ_PROFILES.first().id)
                ?: DEFAULT_EQ_PROFILES.first().id,
            autoSwitch = prefs.getBoolean("eq_auto_switch", true),
        )
    }

    private fun saveEqSettings() {
        val state = DspEqualizer.state.value
        val editor = prefs.edit()
            .putString("eq_active_profile", state.activeProfileId)
            .putBoolean("eq_auto_switch", state.autoSwitch)
        state.profiles.forEach { profile ->
            val prefix = "eq_profile_${profile.id}_"
            editor.putBoolean(prefix + "enabled", profile.enabled)
                .putFloat(prefix + "preamp", profile.preampDb)
                .putString(prefix + "gains", profile.gainsDb.joinToString(","))
                .putInt(prefix + "preset", profile.presetIndex)
                .putBoolean(prefix + "limiter", profile.limiterEnabled)
                .putBoolean(prefix + "crossfeed", profile.crossfeedEnabled)
                .putBoolean(prefix + "maximizer", profile.maximizerEnabled)
                .putBoolean(prefix + "loudness_comp", profile.loudnessCompEnabled)
                .putString(prefix + "taste", profile.taste.joinToString(","))
        }
        editor.apply()
    }

    private fun maybeAutoSwitchProfile() {
        val state = DspEqualizer.state.value
        val devices = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrDefault(emptyArray())
        var wired = false
        var bluetooth = false
        var usb = false
        var bluetoothName = ""
        var detectedName: String? = null
        for (device in devices) {
            when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_LINE_ANALOG,
                -> {
                    wired = true
                    val candidate = deviceAutoEqQuery(runCatching { device.productName?.toString() }.getOrNull())
                    if (detectedName == null && candidate != null) detectedName = candidate
                }
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                -> {
                    usb = true
                    val candidate = deviceAutoEqQuery(runCatching { device.productName?.toString() }.getOrNull())
                    if (detectedName == null && candidate != null) detectedName = candidate
                }
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                -> {
                    bluetooth = true
                    val product = runCatching { device.productName?.toString().orEmpty() }.getOrDefault("")
                    bluetoothName += " " + product
                    val candidate = deviceAutoEqQuery(product)
                    if (detectedName == null && candidate != null) detectedName = candidate
                }
            }
        }
        _connectedDeviceName.value = detectedName
        if (!state.autoSwitch) return
        val targetId = autoProfileId(wired, bluetooth, usb, bluetoothName)
        if (targetId != state.activeProfileId && state.profiles.any { it.id == targetId }) {
            DspEqualizer.selectProfile(targetId)
            saveEqSettings()
            val name = DspEqualizer.state.value.profiles.firstOrNull { it.id == targetId }?.name.orEmpty()
            _message.value = "Профиль эквалайзера: $name"
        }
    }

    fun setEqEnabled(enabled: Boolean) {
        DspEqualizer.setEnabled(enabled)
        saveEqSettings()
    }

    fun setEqPreset(index: Int) {
        DspEqualizer.setPreset(index)
        saveEqSettings()
    }

    fun setEqBand(index: Int, db: Float) {
        DspEqualizer.setBand(index, db)
        saveEqSettings()
    }

    fun setEqPreamp(db: Float) {
        DspEqualizer.setPreamp(db)
        saveEqSettings()
    }

    fun setEqLimiter(enabled: Boolean) {
        DspEqualizer.setLimiterEnabled(enabled)
        saveEqSettings()
    }

    fun setEqCrossfeed(enabled: Boolean) {
        DspEqualizer.setCrossfeedEnabled(enabled)
        saveEqSettings()
    }

    fun setEqMaximizer(enabled: Boolean) {
        DspEqualizer.setMaximizerEnabled(enabled)
        saveEqSettings()
    }

    fun setEqLoudnessComp(enabled: Boolean) {
        DspEqualizer.setLoudnessCompEnabled(enabled)
        saveEqSettings()
    }

    fun setEqTaste(index: Int, db: Float) {
        DspEqualizer.setTaste(index, db)
        saveEqSettings()
    }

    fun previewEqTaste(taste: List<Float>) {
        DspEqualizer.setTasteAll(taste)
    }

    fun applyEqTaste(taste: List<Float>) {
        DspEqualizer.setTasteAll(taste)
        saveEqSettings()
        _message.value = "Вкусовая калибровка сохранена"
    }

    fun resetEqProfile() {
        DspEqualizer.resetProfile()
        saveEqSettings()
        _message.value = "Профиль эквалайзера сброшен"
    }

    fun autoEqPreamp() {
        DspEqualizer.autoPreamp()
        saveEqSettings()
        _message.value = "Предусиление подобрано автоматически"
    }

    fun copyEqToCustom() {
        DspEqualizer.copyActiveToCustom()
        saveEqSettings()
        _message.value = "Настройки скопированы в «Пользовательский»"
    }

    fun setEqProfile(id: String) {
        DspEqualizer.selectProfile(id)
        saveEqSettings()
    }

    fun setEqAutoSwitch(enabled: Boolean) {
        DspEqualizer.setAutoSwitch(enabled)
        saveEqSettings()
        if (enabled) maybeAutoSwitchProfile()
    }

    fun importAutoEq(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                val text = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() } ?: error("Не удалось открыть файл")
                val profile = AutoEqParser.parse(text)
                val gains = profile.bandGainsDb()
                DspEqualizer.applyCurve(gains, profile.preampDb)
                saveEqSettings()
                profile
            }
            _message.value = result.fold(
                onSuccess = { profile ->
                    val name = DspEqualizer.state.value.profiles
                        .firstOrNull { it.id == DspEqualizer.state.value.activeProfileId }?.name.orEmpty()
                    "AutoEQ применён к профилю «$name»: ${profile.filters.size} фильтров"
                },
                onFailure = { error -> "Ошибка импорта AutoEQ: ${error.message ?: "неизвестная"}" },
            )
        }
    }

    fun searchAutoEq(query: String) {
        autoEqJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _autoEqState.value = AutoEqUiState(query = query)
            return
        }
        autoEqJob = viewModelScope.launch {
            _autoEqState.value = AutoEqUiState(query = query, loading = true)
            val result = runCatching { autoEqCatalog.search(trimmed) }
            _autoEqState.value = result.fold(
                onSuccess = { entries ->
                    AutoEqUiState(
                        query = query,
                        entries = entries,
                        error = if (entries.isEmpty()) "Модель не найдена в каталоге AutoEq" else null,
                    )
                },
                onFailure = { error ->
                    AutoEqUiState(query = query, error = "Каталог AutoEQ: ${error.message ?: "ошибка сети"}")
                },
            )
        }
    }

    fun applyOnlineAutoEq(entry: AutoEqEntry) {
        if (_autoEqState.value.downloadingName != null) return
        viewModelScope.launch {
            _autoEqState.value = _autoEqState.value.copy(downloadingName = entry.name, error = null)
            val result = runCatching {
                val text = autoEqCatalog.fetchProfileText(entry)
                val profile = AutoEqParser.parse(text)
                val gains = profile.bandGainsDb()
                DspEqualizer.applyCurve(gains, profile.preampDb)
                saveEqSettings()
                profile
            }
            result.fold(
                onSuccess = { profile ->
                    _autoEqState.value = _autoEqState.value.copy(downloadingName = null)
                    _message.value = "AutoEQ применён: ${entry.name} (${profile.filters.size} фильтров)"
                },
                onFailure = { error ->
                    _autoEqState.value = _autoEqState.value.copy(
                        downloadingName = null,
                        error = "Не удалось загрузить AutoEQ: ${error.message ?: "ошибка сети"}",
                    )
                },
            )
        }
    }

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            val result = runCatching { repository.importUris(uris, _podcastThresholdMinutes.value) }
            _busy.value = false
            _message.value = result.fold(
                onSuccess = { summary -> summary.message() },
                onFailure = { "Ошибка импорта: ${it.message ?: "неизвестная"}" },
            )
        }
    }

    fun clearMessage() { _message.value = null }

    /** Импорт всей папки, выбранной через системный SAF-пикер: прогресс, пропуск дубликатов, отмена. */
    fun importFolder(treeUri: Uri) {
        if (_folderImport.value.running) {
            _message.value = "Импорт папки уже идёт"
            return
        }
        _folderImport.value = FolderImportUiState(running = true)
        folderImportJob = viewModelScope.launch {
            val result = runCatching {
                repository.importFolder(
                    treeUri = treeUri,
                    existingUris = tracks.value.map { it.uri }.toSet(),
                    podcastThresholdMinutes = _podcastThresholdMinutes.value,
                    onProgress = { done, total, name ->
                        _folderImport.value = _folderImport.value.copy(
                            running = true,
                            done = done,
                            total = total,
                            currentName = name,
                        )
                    },
                    isCancelled = { !isActive },
                )
            }
            result.fold(
                onSuccess = { summary ->
                    _folderImport.value = FolderImportUiState(
                        running = false,
                        done = summary.total,
                        total = summary.total,
                        added = summary.added,
                        skipped = summary.skipped,
                        failed = summary.failed,
                        skippedShort = summary.skippedShort,
                    )
                    _message.value = summary.message()
                },
                onFailure = { error ->
                    val cancelled = error is kotlinx.coroutines.CancellationException
                    val text = if (cancelled) null else "Не удалось импортировать папку: ${error.message ?: "ошибка"}"
                    _folderImport.value = FolderImportUiState(error = text)
                    _message.value = if (cancelled) "Импорт папки отменён" else text
                },
            )
        }
    }

    fun cancelFolderImport() {
        folderImportJob?.cancel()
        folderImportJob = null
    }

    fun playTrack(track: TrackEntity, list: List<TrackEntity> = tracks.value) {
        disableWaveSession()
        val target = if (list.isEmpty()) listOf(track) else list
        val index = target.indexOfFirst { it.uri == track.uri }.coerceAtLeast(0)
        viewModelScope.launch {
            val saved = runCatching { repository.getProgress(track.uri) }.getOrNull()
            val startPosition = saved?.let { resumePositionMs(it.positionMs, it.durationMs) } ?: 0L
            playback.playQueue(target, index, startPosition)
        }
    }

    fun addSearchQuery(query: String) {
        val updated = updateSearchHistory(_searchHistory.value, query)
        if (updated == _searchHistory.value) return
        _searchHistory.value = updated
        prefs.edit().putString("search_history", encodeSearchHistory(updated)).apply()
    }

    fun clearSearchHistory() {
        _searchHistory.value = emptyList()
        prefs.edit().putString("search_history", "").apply()
    }

    fun playAll(list: List<TrackEntity> = tracks.value) {
        disableWaveSession()
        if (list.isNotEmpty()) playback.playQueue(list, 0)
    }

    fun playNext(track: TrackEntity) = playback.playNext(track)
    fun addToQueue(track: TrackEntity) = playback.addToQueue(track)

    fun playPlaylist() = playAll(playlistTracks.value)

    fun setWaveMood(mood: WaveMood) {
        val clean = mood.sanitized()
        _waveMood.value = clean
        prefs.edit().putString("wave_mood", encodeWaveMood(clean)).apply()
        _message.value = "Настройка «Моей волны» сохранена"
    }

    fun playMyWave() {
        val all = tracks.value
        if (all.isEmpty()) return
        val now = System.currentTimeMillis()
        val seed = now
        val artist = player.value.artist.takeIf { it.isNotBlank() }
        val wave = nextWaveBatch(
            tracks = all,
            sessionPlayed = emptySet(),
            history = waveHistory,
            nowMs = now,
            nowPlayingUri = player.value.mediaId,
            seedArtist = artist,
            seed = seed,
            analyses = analyses.value,
            mood = _waveMood.value,
            limit = 25,
            signals = currentWaveSignals(now),
        )
        if (wave.isEmpty()) return
        waveSessionSeed = seed
        waveSessionPlayed.clear()
        waveQueued.clear()
        waveQueued += wave.map { it.uri }
        waveCurrentUri = null
        waveLastPositionMs = 0L
        waveSessionActive = true
        playback.playQueue(wave, 0)
    }

    /** Сигналы волны: прослушивания в любом месте приложения, вкус и пропуски. */
    private fun currentWaveSignals(nowMs: Long): WaveSignals =
        buildWaveSignals(playHistory.value, waveSkipped, nowMs)

    /**
     * Трек реально стартовал (onMediaItemTransition). Для активной волны: если
     * предыдущий трек переключили, не дослушав, — это пропуск; новый трек честно
     * попадает в историю проигрывания (только теперь, а не при сборке очереди).
     */
    private fun onWaveTrackStarted(uri: String, artist: String) {
        if (!waveSessionActive || uri.isBlank()) return
        val now = System.currentTimeMillis()
        val previousUri = waveCurrentUri
        if (previousUri != null && previousUri != uri) {
            val previous = tracks.value.firstOrNull { it.uri == previousUri }
            val previousArtist = previous?.artist?.takeIf { it.isNotBlank() }
                ?: player.value.queue.firstOrNull { it.mediaId == previousUri }?.artist.orEmpty()
            if (isWaveSkip(waveLastPositionMs, previous?.durationMs ?: 0L)) {
                recordWaveSkip(previousUri, previousArtist, now)
            }
        }
        waveCurrentUri = uri
        waveLastPositionMs = 0L
        markWaveStarted(uri, now)
    }

    /** Запоминаем по-настоящему проигранный в «Моей волне» трек (сессия + сутки/неделя). */
    private fun markWaveStarted(uri: String, nowMs: Long) {
        waveSessionPlayed += uri
        waveHistory[uri] = nowMs
        val pruned = pruneWaveHistory(waveHistory, nowMs)
        waveHistory.clear()
        waveHistory.putAll(pruned)
        prefs.edit().putString(KEY_WAVE_HISTORY, encodeWaveHistory(waveHistory)).apply()
    }

    /** Пропуск в волне: трек и его исполнитель временно не рекомендуются. */
    private fun recordWaveSkip(uri: String, artist: String, nowMs: Long) {
        waveSkipped[uri] = nowMs
        if (artist.isNotBlank()) waveSkipped[artistSkipKey(artist)] = nowMs
        val pruned = pruneWaveHistory(waveSkipped, nowMs, WAVE_HISTORY_KEEP_MS)
        waveSkipped.clear()
        waveSkipped.putAll(pruned)
        prefs.edit().putString(KEY_WAVE_SKIPS, encodeWaveHistory(waveSkipped)).apply()
    }

    private fun disableWaveSession() {
        waveSessionActive = false
        waveSessionPlayed.clear()
        waveQueued.clear()
        waveCurrentUri = null
        waveLastPositionMs = 0L
    }

    /** Когда «Моя волна» подходит к концу очереди — досыпаем следующую порцию треков. */
    private fun maybeExtendWave(queueSize: Int, currentIndex: Int) {
        if (!waveSessionActive) return
        if (queueSize <= 0 || currentIndex < 0) return
        if (playback.state.value.repeatMode == Player.REPEAT_MODE_ONE) return
        if (queueSize - 1 - currentIndex > 2) return
        extendWaveQueue()
    }

    private fun extendWaveQueue() {
        val all = tracks.value
        if (all.isEmpty()) return
        val state = playback.state.value
        val now = System.currentTimeMillis()
        val currentTrack = all.firstOrNull { it.uri == state.mediaId }
        val batch = nextWaveBatch(
            tracks = all,
            sessionPlayed = waveQueued,
            history = waveHistory,
            nowMs = now,
            nowPlayingUri = state.mediaId,
            seedArtist = currentTrack?.artist?.takeIf { it.isNotBlank() }
                ?: state.artist.takeIf { it.isNotBlank() },
            seed = waveSessionSeed + waveSessionPlayed.size * 7919L + now % 1000L,
            analyses = analyses.value,
            mood = _waveMood.value,
            limit = 15,
            signals = currentWaveSignals(now),
        )
        if (batch.isEmpty()) return
        waveQueued += batch.map { it.uri }
        playback.appendToQueue(batch)
    }

    fun playDaily(startAt: Int = 0, shuffled: Boolean = false) {
        disableWaveSession()
        val state = _dailyState.value
        val byUri = tracks.value.associateBy { it.uri }
        val queue = state.entries.mapNotNull { byUri[it.uri] }
        if (queue.isEmpty()) return
        if (shuffled) playback.playQueue(queue.shuffled(), 0) else playback.playQueue(queue, startAt.coerceIn(0, queue.lastIndex))
    }

    /** Сегодняшний «На каждый день»: из prefs, иначе собрать заново. */
    fun ensureDailyWave() {
        val today = LocalDate.now().toString()
        val state = _dailyState.value
        if (state.day == today && state.entries.isNotEmpty()) return
        if (dailyJob?.isActive == true) return
        val saved = DailyWave.decode(prefs.getString(KEY_DAILY_CURRENT, null))
        if (saved != null && saved.day == today && saved.entries.isNotEmpty()) {
            _dailyState.value = DailyWaveUiState(day = saved.day, entries = saved.entries)
            return
        }
        rebuildDailyWave(replaced = emptySet())
    }

    /** «Обновить»: сегодняшний собирается заново, заменённые треки уходят в конец. */
    fun refreshDailyWave() {
        if (dailyJob?.isActive == true) return
        rebuildDailyWave(replaced = _dailyState.value.entries.map { it.uri }.toSet())
    }

    private fun rebuildDailyWave(replaced: Set<String>) {
        dailyJob?.cancel()
        dailyJob = viewModelScope.launch {
            _dailyState.value = _dailyState.value.copy(loading = true, error = null)
            val today = LocalDate.now()
            val dayKey = DailyWave.dayKey(today)
            if (tracks.value.isEmpty()) {
                _dailyState.value = DailyWaveUiState(day = "", loading = false, error = "Библиотека пуста — импортируйте музыку")
                return@launch
            }
            val current = DailyWave.decode(prefs.getString(KEY_DAILY_CURRENT, null))
            val previous = DailyWave.decode(prefs.getString(KEY_DAILY_PREVIOUS, null))
            val yesterday = if (previous != null && previous.day != dayKey) {
                previous.entries.map { it.uri }.toSet()
            } else {
                emptySet()
            }
            val events = runCatching { repository.playHistory.first() }.getOrDefault(emptyList())
            val lastPlayedAt = events.groupBy { it.uri }.mapValues { (_, list) -> list.maxOf { it.playedAt } }
            val plan = DailyWave.build(
                day = today,
                tracks = tracks.value,
                analyses = analyses.value,
                lastPlayedAt = lastPlayedAt,
                yesterday = yesterday,
                replaced = replaced,
            )
            if (plan.entries.isEmpty()) {
                _dailyState.value = DailyWaveUiState(day = "", loading = false, error = "Недостаточно треков для подборки")
                return@launch
            }
            prefs.edit().apply {
                if (current != null && current.day != dayKey) {
                    putString(KEY_DAILY_PREVIOUS, DailyWave.encode(current))
                }
                putString(KEY_DAILY_CURRENT, DailyWave.encode(plan))
            }.apply()
            _dailyState.value = DailyWaveUiState(
                day = plan.day,
                loading = false,
                entries = plan.entries,
                error = if (plan.isShort) {
                    "Найдено только ${plan.entries.size} треков — для плейлиста дня нужно минимум ${DailyWave.MIN_COUNT}."
                } else {
                    null
                },
            )
        }
    }

    fun notify(text: String) {
        _message.value = text
    }

    fun clearStyleRender() {
        if (!_styleRender.value.running) _styleRender.value = StyleRenderUiState()
    }

    /** «Сделать версию»: рендер стиля (Nightcore / Slowed + reverb / 8D …) в файл и в библиотеку. */
    fun renderTrackStyle(track: TrackEntity, style: TrackStyle, intensity: Float) {
        if (_styleRender.value.running) return
        if (!style.supported) {
            _styleRender.value = StyleRenderUiState(error = "${style.title}: ${style.hint ?: "стиль пока не поддерживается"}")
            return
        }
        val grid = if (style.needsGrid) styleGridFor(analyses.value[track.uri]) else null
        if (style.needsGrid && grid == null) {
            _styleRender.value = StyleRenderUiState(
                error = "${style.title} рубит по тактам — сначала выполните анализ трека, чтобы получить свежую сетку долей",
            )
            return
        }
        if (track.uri.startsWith("http://") || track.uri.startsWith("https://")) {
            _styleRender.value = StyleRenderUiState(error = "Стили доступны для локальных треков из библиотеки")
            return
        }
        val stems = if (style.needsStems) {
            stemSeparator.cached(StemKeys.forTrack(track.uri, track.sizeBytes, track.durationMs)) ?: run {
                _styleRender.value = StyleRenderUiState(
                    error = "${style.title}: сначала разделите трек на стемы (кнопка «Разделить на стемы» в этом окне)",
                )
                return
            }
        } else {
            null
        }
        _styleRender.value = StyleRenderUiState(running = true, trackUri = track.uri, styleId = style.id, progress = 0f)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val outputDir = java.io.File(getApplication<Application>().filesDir, "renders")
                    if (stems != null) {
                        val rendered = StemStyleRenderer.render(stems, style, intensity, outputDir) { p ->
                            _styleRender.value = _styleRender.value.copy(progress = p)
                        }
                        StyleRenderer.Rendered(rendered.file, rendered.durationMs)
                    } else {
                        StyleRenderer.render(
                            context = getApplication(),
                            sourceUri = Uri.parse(track.uri),
                            style = style,
                            intensity = intensity,
                            outputDir = outputDir,
                            grid = grid,
                            onProgress = { p -> _styleRender.value = _styleRender.value.copy(progress = p) },
                        )
                    }
                }
            }
            result.fold(
                onSuccess = { rendered ->
                    val title = TrackStyle.titleOf(track.title, style)
                    val entity = applyPodcastRule(
                        TrackEntity(
                            uri = Uri.fromFile(rendered.file).toString(),
                            title = title,
                            artist = track.artist,
                            album = track.album,
                            durationMs = rendered.durationMs,
                            sizeBytes = rendered.file.length(),
                            filename = rendered.file.name,
                            artworkPath = track.artworkPath,
                        ),
                    )
                    repository.saveTrack(entity)
                    _styleRender.value = StyleRenderUiState(doneTitle = title)
                    _message.value = "Готово: $title"
                },
                onFailure = { error ->
                    _styleRender.value = StyleRenderUiState(error = "Не удалось сделать версию: ${error.message ?: "ошибка"}")
                },
            )
        }
    }

    // --- Стемы (HTDemucs) ---

    fun hasStems(track: TrackEntity): Boolean =
        stemSeparator.cached(StemKeys.forTrack(track.uri, track.sizeBytes, track.durationMs)) != null

    fun refreshStemCacheState() {
        val ready = runCatching {
            tracks.value
                .filter { stemSeparator.cached(StemKeys.forTrack(it.uri, it.sizeBytes, it.durationMs)) != null }
                .map { it.uri }
                .toSet()
        }.getOrDefault(emptySet())
        val entries = runCatching { stemSeparator.entries() }.getOrDefault(emptyList())
        val cacheBytes = entries.sumOf { it.sizeBytes }
        val current = _stemSeparation.value
        _stemSeparation.value = if (current.busy) {
            current.copy(readyUris = ready, cacheBytes = cacheBytes, cachedCount = entries.size)
        } else {
            StemSeparationUiState(
                readyUris = ready,
                cacheBytes = cacheBytes,
                cachedCount = entries.size,
                error = current.error,
                trackUri = current.trackUri,
            )
        }
    }

    fun downloadStemModel() {
        if (_stemModel.value.downloading) return
        _stemModel.value = _stemModel.value.copy(downloading = true, progress = 0, error = null)
        stemModelJob = viewModelScope.launch {
            val result = runCatching {
                stemModelStore.download(
                    onProgress = { p -> _stemModel.value = _stemModel.value.copy(progress = p) },
                    isCancelled = { !isActive },
                )
            }
            result.fold(
                onSuccess = { file ->
                    _stemModel.value = StemModelUiState(installed = true, sizeBytes = file.length())
                    _message.value = "Модель HTDemucs скачана"
                },
                onFailure = { error ->
                    val cancelled = error is kotlinx.coroutines.CancellationException
                    _stemModel.value = StemModelUiState(
                        installed = stemModelStore.isInstalled(),
                        sizeBytes = stemModelStore.sizeBytes(),
                        error = if (cancelled) null else "Модель не скачана: ${error.message ?: "ошибка сети"}",
                    )
                    if (cancelled) _message.value = "Загрузка модели отменена"
                },
            )
        }
    }

    fun cancelStemModelDownload() {
        stemModelJob?.cancel()
        stemModelJob = null
    }

    fun deleteStemModel() {
        stemModelJob?.cancel()
        stemModelJob = null
        runCatching { stemModelStore.delete() }
        _stemModel.value = StemModelUiState(installed = false, sizeBytes = stemModelStore.sizeBytes())
        _message.value = "Модель HTDemucs удалена"
    }

    fun separateStems(track: TrackEntity) {
        val current = _stemSeparation.value
        if (current.busy) return
        if (track.uri.startsWith("http://") || track.uri.startsWith("https://")) {
            _stemSeparation.value = current.copy(error = "Стемы доступны для локальных треков из библиотеки", trackUri = track.uri)
            return
        }
        val key = StemKeys.forTrack(track.uri, track.sizeBytes, track.durationMs)
        if (stemSeparator.cached(key) != null) {
            _stemSeparation.value = current.copy(
                trackUri = track.uri,
                busy = false,
                progress = 1f,
                error = null,
                readyUris = current.readyUris + track.uri,
            )
            return
        }
        if (!_stemModel.value.installed) {
            _stemSeparation.value = current.copy(
                trackUri = track.uri,
                error = "Сначала скачайте модель HTDemucs в Настройках → Стемы",
            )
            return
        }
        _stemSeparation.value = current.copy(trackUri = track.uri, busy = true, progress = 0f, error = null)
        stemSeparationJob = viewModelScope.launch {
            val result = runCatching {
                stemSeparator.separate(
                    uri = Uri.parse(track.uri),
                    key = key,
                    onProgress = { p ->
                        _stemSeparation.value = _stemSeparation.value.copy(busy = true, trackUri = track.uri, progress = p)
                    },
                    isCancelled = { !isActive },
                )
            }
            result.fold(
                onSuccess = {
                    refreshStemCacheState()
                    _stemSeparation.value = _stemSeparation.value.copy(
                        trackUri = track.uri,
                        busy = false,
                        progress = 1f,
                        error = null,
                        readyUris = _stemSeparation.value.readyUris + track.uri,
                    )
                    _message.value = "Трек разделён на стемы"
                },
                onFailure = { error ->
                    val cancelled = error is kotlinx.coroutines.CancellationException
                    refreshStemCacheState()
                    _stemSeparation.value = _stemSeparation.value.copy(
                        busy = false,
                        progress = 0f,
                        error = if (cancelled) null else "Не удалось разделить: ${error.message ?: "ошибка"}",
                    )
                    if (cancelled) _message.value = "Разделение отменено"
                },
            )
        }
    }

    fun cancelStemSeparation() {
        stemSeparationJob?.cancel()
        stemSeparationJob = null
    }

    fun clearStemCache() {
        val removed = runCatching { stemSeparator.clearCache() }.getOrDefault(0)
        refreshStemCacheState()
        _stemSeparation.value = _stemSeparation.value.copy(error = null)
        _message.value = if (removed > 0) "Кэш стемов очищен" else "Кэш стемов уже пуст"
    }

    private fun styleGridFor(analysis: AnalysisEntity?): StyleGrid? {
        if (analysis == null) return null
        val meter = analysis.meter.takeIf { it in 1..12 } ?: 4
        val beats = AudioAnalysis.decodeBeatTimes(analysis.beatTimesMs)
        if (beats.size < meter * 2) return null
        val phase = ((analysis.downbeatPhase % meter) + meter) % meter
        val downbeats = beats.filterIndexed { index, _ -> index >= phase && (index - phase) % meter == 0 }
        if (downbeats.size < 2) return null
        return StyleGrid(downbeatsMs = downbeats, meter = meter)
    }

    fun clearMashupRender() {
        stopMashupPreview()
        if (!_mashupRender.value.running) _mashupRender.value = MashupRenderUiState()
    }

    fun stopMashupPreview() {
        mashupPreviewJob?.cancel()
        mashupPreviewJob = null
        val player = mashupPreviewPlayer
        mashupPreviewPlayer = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        if (_mashupPreview.value != MashupPreviewUiState()) _mashupPreview.value = MashupPreviewUiState()
    }

    /** Короткое превью (до 20 секунд с начала): рендер во временный файл и MediaPlayer. */
    fun previewMashup(a: TrackEntity, b: TrackEntity, plan: MashupPlan) {
        if (_mashupRender.value.running) {
            _message.value = "Дождитесь окончания рендера"
            return
        }
        stopMashupPreview()
        if (a.uri == b.uri) {
            _mashupPreview.value = MashupPreviewUiState(error = "Выберите другой трек")
            return
        }
        if (listOf(a.uri, b.uri).any { it.startsWith("http://") || it.startsWith("https://") }) {
            _mashupPreview.value = MashupPreviewUiState(error = "Прослушивание доступно для локальных треков")
            return
        }
        val edited = plan.takeIf {
            it.layers.size == 2 && it.layers[0].uri == a.uri && it.layers[1].uri == b.uri && it.lengthMs > 0L
        }
        if (edited == null) {
            _mashupPreview.value = MashupPreviewUiState(error = "Слишком короткий микс")
            return
        }
        _mashupPreview.value = MashupPreviewUiState(loading = true)
        mashupPreviewJob = viewModelScope.launch {
            try {
                val rendered = withContext(Dispatchers.IO) {
                    val dir = java.io.File(getApplication<Application>().filesDir, "mashup_preview")
                    dir.mkdirs()
                    dir.listFiles()?.forEach { it.delete() }
                    MashupRenderer.render(
                        context = getApplication(),
                        plan = edited,
                        outputDir = dir,
                        rangeStartMs = 0L,
                        rangeDurationMs = PREVIEW_DURATION_MS,
                        fileNamePrefix = "preview",
                    )
                }
                ensureActive()
                val player = MediaPlayer()
                player.setDataSource(rendered.file.absolutePath)
                player.setOnCompletionListener {
                    if (mashupPreviewPlayer === player) {
                        runCatching { player.release() }
                        mashupPreviewPlayer = null
                        _mashupPreview.value = MashupPreviewUiState()
                    }
                }
                player.setOnErrorListener { _, _, _ ->
                    if (mashupPreviewPlayer === player) {
                        runCatching { player.release() }
                        mashupPreviewPlayer = null
                        _mashupPreview.value = MashupPreviewUiState(error = "Не удалось воспроизвести превью")
                    }
                    true
                }
                player.prepare()
                if (playback.state.value.isPlaying) playback.pause()
                player.start()
                mashupPreviewPlayer = player
                _mashupPreview.value = MashupPreviewUiState(playing = true)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (_mashupPreview.value != MashupPreviewUiState()) {
                    _mashupPreview.value = MashupPreviewUiState(error = "Не удалось прослушать: ${error.message ?: "ошибка"}")
                }
            }
        }
    }

    fun saveMashupProject(name: String, plan: MashupPlan) {
        val defaultName = plan.layers.joinToString(" × ") { it.title }.ifBlank { "Миксап" }
        val clean = name.trim().ifBlank { defaultName }
        val project = SavedMashupProject(
            id = System.currentTimeMillis().toString(),
            name = clean,
            plan = plan,
        )
        val updated = listOf(project) + _mashupProjects.value.filterNot { it.name.equals(clean, ignoreCase = true) }
        _mashupProjects.value = updated
        prefs.edit().putString("mashup_projects", MashupProjectCodec.encodeList(updated)).apply()
        _message.value = "Проект «$clean» сохранён"
    }

    fun deleteMashupProject(id: String) {
        val updated = _mashupProjects.value.filterNot { it.id == id }
        _mashupProjects.value = updated
        prefs.edit().putString("mashup_projects", MashupProjectCodec.encodeList(updated)).apply()
    }

    /** «Миксап»: свести трек A со треком B слоями (темп по A, авто-подгонка ±16 %). */
    fun renderMashup(a: TrackEntity, b: TrackEntity, editedPlan: MashupPlan? = null) {
        if (_mashupRender.value.running) return
        stopMashupPreview()
        if (a.uri == b.uri) {
            _mashupRender.value = MashupRenderUiState(error = "Выберите другой трек")
            return
        }
        if (listOf(a.uri, b.uri).any { it.startsWith("http://") || it.startsWith("https://") }) {
            _mashupRender.value = MashupRenderUiState(error = "Миксап доступен для локальных треков из библиотеки")
            return
        }
        val plan = editedPlan?.takeIf {
            it.layers.size == 2 && it.layers[0].uri == a.uri && it.layers[1].uri == b.uri && it.lengthMs > 0L
        } ?: MashupPlanner.plan(a, analyses.value[a.uri], b, analyses.value[b.uri])
        if (plan.lengthMs <= 0L) {
            _mashupRender.value = MashupRenderUiState(error = "Слишком короткие треки для микса")
            return
        }
        _mashupRender.value = MashupRenderUiState(running = true, progress = 0f)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    MashupRenderer.render(
                        context = getApplication(),
                        plan = plan,
                        outputDir = java.io.File(getApplication<Application>().filesDir, "renders"),
                        onProgress = { p -> _mashupRender.value = _mashupRender.value.copy(progress = p) },
                    )
                }
            }
            result.fold(
                onSuccess = { rendered ->
                    val title = "${a.title} × ${b.title} (миксап)"
                    val entity = applyPodcastRule(
                        TrackEntity(
                            uri = Uri.fromFile(rendered.file).toString(),
                            title = title,
                            artist = MashupConstants.ARTIST,
                            album = MashupConstants.ALBUM,
                            durationMs = rendered.durationMs,
                            sizeBytes = rendered.file.length(),
                            filename = rendered.file.name,
                            artworkPath = a.artworkPath,
                        ),
                    )
                    repository.saveTrack(entity)
                    _mashupRender.value = MashupRenderUiState(doneTitle = title)
                    _message.value = "Готово: $title"
                },
                onFailure = { error ->
                    _mashupRender.value = MashupRenderUiState(error = "Не удалось сделать миксап: ${error.message ?: "ошибка"}")
                },
            )
        }
    }

    fun saveProviderSettings(jamendoClientId: String, soundcloudClientId: String, yandexToken: String) {
        prefs.edit()
            .putString("jamendo_client_id", jamendoClientId.trim())
            .putString("soundcloud_client_id", soundcloudClientId.trim())
            .putString("yandex_token", yandexToken.trim())
            .apply()
        _providerSettings.value = ProviderSettings(jamendoClientId.trim(), soundcloudClientId.trim(), yandexToken.trim())
        // Token may have changed: drop the cached «Мне нравится» list so the tab reloads it.
        _yandexState.value = YandexTabState()
        _message.value = "Настройки источников сохранены"
    }

    fun searchOnline(sourceId: String, query: String) {
        onlineJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _onlineState.value = OnlineSearchState(sourceId = sourceId)
            return
        }
        val source = onlineSources[sourceId] ?: return
        if (!source.isConfigured()) {
            _onlineState.value = OnlineSearchState(sourceId = sourceId, error = source.setupHint())
            return
        }
        onlineJob = viewModelScope.launch {
            _onlineState.value = OnlineSearchState(sourceId = sourceId, loading = true)
            val result = runCatching { source.search(trimmed) }
            _onlineState.value = result.fold(
                onSuccess = { items ->
                    OnlineSearchState(
                        sourceId = sourceId,
                        results = items,
                        error = if (items.isEmpty()) "${source.title}: ничего не найдено" else null,
                    )
                },
                onFailure = { error -> OnlineSearchState(sourceId = sourceId, error = "${source.title}: ${error.message ?: "ошибка сети"}") },
            )
        }
    }

    fun playOnlineTrack(track: OnlineTrack) {        val sourceId = _onlineState.value.sourceId
        val source = onlineSources[sourceId] ?: return
        if (_onlineState.value.resolvingId != null) return
        viewModelScope.launch {
            _onlineState.value = _onlineState.value.copy(resolvingId = track.id, playError = null)
            val result = runCatching { source.resolveStream(track) }
            result.onSuccess { streamUrl ->
                val entity = TrackEntity(
                    uri = streamUrl,
                    title = track.title,
                    artist = track.artist,
                    album = track.album.ifBlank { source.title },
                    durationMs = track.durationMs,
                    filename = track.title,
                )
                disableWaveSession()
                playback.playQueue(listOf(entity), 0)
                _onlineState.value = _onlineState.value.copy(resolvingId = null)
                _message.value = "Воспроизведение: ${track.title}"
            }.onFailure { error ->
                val failure = "${source.title}: ${error.message ?: "не удалось получить поток"}"
                _onlineState.value = _onlineState.value.copy(resolvingId = null, playError = failure)
                _message.value = failure
            }
        }
    }

    fun downloadOnlineTrack(track: OnlineTrack) {
        if (_downloadState.value.activeKey != null) {
            _message.value = "Дождитесь окончания текущей загрузки"
            return
        }
        val source = onlineSources[_onlineState.value.sourceId] ?: return
        val key = "online:${track.id}"
        viewModelScope.launch {
            if (TrackDedupe.findDuplicate(track.title, track.artist, track.durationMs, libraryTrackRefs()) != null) {
                _downloadState.value = DownloadUiState(completedKeys = _downloadState.value.completedKeys + key)
                _message.value = "Уже в библиотеке: ${track.title}"
                return@launch
            }
            _downloadState.value = _downloadState.value.copy(activeKey = key, progress = 0)
            val result = runCatching {
                val streamUrl = source.resolveStream(track)
                val downloaded = downloader.download(
                    url = streamUrl,
                    displayName = "${track.artist} - ${track.title}",
                ) { percent ->
                    _downloadState.value = _downloadState.value.copy(progress = percent)
                }
                repository.saveTrack(
                    applyPodcastRule(
                        TrackEntity(
                            uri = Uri.fromFile(downloaded.file).toString(),
                            title = track.title,
                            artist = track.artist,
                            album = track.album.ifBlank { source.title },
                            durationMs = track.durationMs,
                            sizeBytes = downloaded.sizeBytes,
                            filename = downloaded.file.name,
                        ),
                    ),
                )
            }
            result.fold(
                onSuccess = {
                    _downloadState.value = DownloadUiState(completedKeys = _downloadState.value.completedKeys + key)
                    _message.value = "Скачано в библиотеку: ${track.title}"
                },
                onFailure = { error ->
                    _downloadState.value = _downloadState.value.copy(activeKey = null, progress = null)
                    _message.value = "Ошибка загрузки: ${error.message ?: "неизвестная"}"
                },
            )
        }
    }

    // --- Вкладка «Яндекс Музыка»: сначала любимые треки, затем результаты поиска ---

    fun loadYandexLikes(force: Boolean = false) {
        val state = _yandexState.value
        if (!force && (state.likesLoading || state.likesLoaded)) return
        yandexLikesJob?.cancel()
        if (!yandex.isConfigured()) {
            _yandexState.value = state.copy(likesLoading = false, likesLoaded = true, likes = emptyList(), likesError = yandex.setupHint())
            return
        }
        yandexLikesJob = viewModelScope.launch {
            _yandexState.value = _yandexState.value.copy(likesLoading = true, likesError = null)
            val result = runCatching { yandex.likedTracks() }
            _yandexState.value = result.fold(
                onSuccess = { items ->
                    _yandexState.value.copy(likesLoading = false, likesLoaded = true, likes = items, likesError = null)
                },
                onFailure = { error ->
                    _yandexState.value.copy(
                        likesLoading = false,
                        likesLoaded = true,
                        likesError = "${yandex.title}: ${error.message ?: "ошибка сети"}",
                    )
                },
            )
        }
    }

    fun setYandexSearchKind(kind: YandexSearchKind) {
        if (_yandexState.value.kind == kind) return
        _yandexState.value = _yandexState.value.copy(
            kind = kind,
            searchResults = emptyList(),
            artistResults = emptyList(),
            albumResults = emptyList(),
            openedArtist = null,
            openedAlbum = null,
            artistAlbums = emptyList(),
            albumTracks = emptyList(),
            artistAlbumsLoading = false,
            albumLoading = false,
            artistAlbumsError = null,
            albumError = null,
            searchError = null,
            playError = null,
        )
        val query = _yandexState.value.query
        if (query.trim().length >= 2) searchYandex(query) else searchYandex("")
    }

    fun searchYandex(query: String) {
        yandexSearchJob?.cancel()
        val trimmed = query.trim()
        val kind = _yandexState.value.kind
        val resetView = _yandexState.value.copy(
            query = query,
            openedArtist = null,
            openedAlbum = null,
            artistAlbums = emptyList(),
            albumTracks = emptyList(),
            artistAlbumsLoading = false,
            albumLoading = false,
            artistAlbumsError = null,
            albumError = null,
        )
        if (trimmed.length < 2) {
            _yandexState.value = resetView.copy(
                searching = false,
                searchResults = emptyList(),
                artistResults = emptyList(),
                albumResults = emptyList(),
                searchError = null,
                playError = null,
            )
            return
        }
        if (!yandex.isConfigured()) {
            _yandexState.value = resetView.copy(
                searching = false,
                searchResults = emptyList(),
                artistResults = emptyList(),
                albumResults = emptyList(),
                searchError = yandex.setupHint(),
            )
            return
        }
        yandexSearchJob = viewModelScope.launch {
            val base = resetView.copy(searching = true, searchError = null, playError = null)
            _yandexState.value = base
            _yandexState.value = when (kind) {
                YandexSearchKind.TRACKS -> runCatching { yandex.search(trimmed) }.fold(
                    onSuccess = { items ->
                        base.copy(
                            searching = false,
                            searchResults = items,
                            artistResults = emptyList(),
                            albumResults = emptyList(),
                            searchError = if (items.isEmpty()) "Яндекс Музыка: ничего не найдено" else null,
                        )
                    },
                    onFailure = { error ->
                        base.copy(
                            searching = false,
                            searchResults = emptyList(),
                            artistResults = emptyList(),
                            albumResults = emptyList(),
                            searchError = "${yandex.title}: ${error.message ?: "ошибка сети"}",
                        )
                    },
                )
                YandexSearchKind.ARTISTS -> runCatching { yandex.searchArtists(trimmed) }.fold(
                    onSuccess = { items ->
                        base.copy(
                            searching = false,
                            artistResults = items,
                            searchResults = emptyList(),
                            albumResults = emptyList(),
                            searchError = if (items.isEmpty()) "Яндекс Музыка: исполнители не найдены" else null,
                        )
                    },
                    onFailure = { error ->
                        base.copy(
                            searching = false,
                            artistResults = emptyList(),
                            searchResults = emptyList(),
                            albumResults = emptyList(),
                            searchError = "${yandex.title}: ${error.message ?: "ошибка сети"}",
                        )
                    },
                )
                YandexSearchKind.ALBUMS -> runCatching { yandex.searchAlbums(trimmed) }.fold(
                    onSuccess = { items ->
                        base.copy(
                            searching = false,
                            albumResults = items,
                            searchResults = emptyList(),
                            artistResults = emptyList(),
                            searchError = if (items.isEmpty()) "Яндекс Музыка: альбомы не найдены" else null,
                        )
                    },
                    onFailure = { error ->
                        base.copy(
                            searching = false,
                            albumResults = emptyList(),
                            searchResults = emptyList(),
                            artistResults = emptyList(),
                            searchError = "${yandex.title}: ${error.message ?: "ошибка сети"}",
                        )
                    },
                )
            }
        }
    }

    /** Открыть исполнителя: подгружает его альбомы (`artists/{id}/direct-albums`). */
    fun openYandexArtist(artist: OnlineArtist) {
        yandexSearchJob?.cancel()
        _yandexState.value = _yandexState.value.copy(
            openedArtist = artist,
            openedAlbum = null,
            artistAlbums = emptyList(),
            albumTracks = emptyList(),
            artistAlbumsLoading = true,
            artistAlbumsError = null,
            albumError = null,
            playError = null,
        )
        yandexSearchJob = viewModelScope.launch {
            val result = runCatching { yandex.artistAlbums(artist.id) }
            _yandexState.value = result.fold(
                onSuccess = { albums ->
                    _yandexState.value.copy(
                        artistAlbumsLoading = false,
                        artistAlbums = albums,
                        artistAlbumsError = if (albums.isEmpty()) "У исполнителя не найдено альбомов" else null,
                    )
                },
                onFailure = { error ->
                    _yandexState.value.copy(
                        artistAlbumsLoading = false,
                        artistAlbums = emptyList(),
                        artistAlbumsError = "Не удалось загрузить альбомы: ${error.message ?: "ошибка сети"}",
                    )
                },
            )
        }
    }

    fun closeYandexArtist() {
        yandexSearchJob?.cancel()
        _yandexState.value = _yandexState.value.copy(
            openedArtist = null,
            artistAlbums = emptyList(),
            artistAlbumsLoading = false,
            artistAlbumsError = null,
        )
    }

    /** Открыть альбом: подгружает треки (`albums/{id}/with-tracks`), затем можно скачать целиком или выбранные. */
    fun openYandexAlbum(album: OnlineAlbum) {
        yandexSearchJob?.cancel()
        _yandexState.value = _yandexState.value.copy(
            openedAlbum = album,
            albumTracks = emptyList(),
            albumLoading = true,
            albumError = null,
            playError = null,
        )
        yandexSearchJob = viewModelScope.launch {
            val result = runCatching { yandex.albumTracks(album.id) }
            _yandexState.value = result.fold(
                onSuccess = { tracks ->
                    _yandexState.value.copy(
                        albumLoading = false,
                        albumTracks = tracks,
                        albumError = if (tracks.isEmpty()) "В альбоме нет доступных треков" else null,
                    )
                },
                onFailure = { error ->
                    _yandexState.value.copy(
                        albumLoading = false,
                        albumTracks = emptyList(),
                        albumError = "Не удалось загрузить альбом: ${error.message ?: "ошибка сети"}",
                    )
                },
            )
        }
    }

    fun closeYandexAlbum() {
        yandexSearchJob?.cancel()
        _yandexState.value = _yandexState.value.copy(
            openedAlbum = null,
            albumTracks = emptyList(),
            albumLoading = false,
            albumError = null,
        )
    }

    fun playYandexTrack(track: OnlineTrack) {
        if (_yandexState.value.resolvingId != null) return
        viewModelScope.launch {
            _yandexState.value = _yandexState.value.copy(resolvingId = track.id, playError = null)
            val result = runCatching { yandex.resolveStream(track) }
            result.onSuccess { streamUrl ->
                disableWaveSession()
                playback.playQueue(
                    listOf(
                        TrackEntity(
                            uri = streamUrl,
                            title = track.title,
                            artist = track.artist,
                            album = track.album.ifBlank { yandex.title },
                            durationMs = track.durationMs,
                            filename = track.title,
                        ),
                    ),
                    0,
                )
                _yandexState.value = _yandexState.value.copy(resolvingId = null)
                _message.value = "Воспроизведение: ${track.title}"
            }.onFailure { error ->
                val failure = "${yandex.title}: ${error.message ?: "не удалось получить поток"}"
                _yandexState.value = _yandexState.value.copy(resolvingId = null, playError = failure)
                _message.value = failure
            }
        }
    }

    fun downloadYandexTrack(track: OnlineTrack) {
        if (_downloadState.value.activeKey != null) {
            _message.value = "Дождитесь окончания текущей загрузки"
            return
        }
        val key = "online:${track.id}"
        viewModelScope.launch {
            if (TrackDedupe.findDuplicate(track.title, track.artist, track.durationMs, libraryTrackRefs()) != null) {
                _downloadState.value = DownloadUiState(completedKeys = _downloadState.value.completedKeys + key)
                _message.value = "Уже в библиотеке: ${track.title}"
                return@launch
            }
            _downloadState.value = _downloadState.value.copy(activeKey = key, progress = 0)
            val result = runCatching {
                val streamUrl = yandex.resolveStream(track)
                val downloaded = downloader.download(
                    url = streamUrl,
                    displayName = "${track.artist} - ${track.title}",
                ) { percent ->
                    _downloadState.value = _downloadState.value.copy(progress = percent)
                }
                repository.saveTrack(
                    applyPodcastRule(
                        TrackEntity(
                            uri = Uri.fromFile(downloaded.file).toString(),
                            title = track.title,
                            artist = track.artist,
                            album = track.album.ifBlank { yandex.title },
                            durationMs = track.durationMs,
                            sizeBytes = downloaded.sizeBytes,
                            filename = downloaded.file.name,
                        ),
                    ),
                )
            }
            result.fold(
                onSuccess = {
                    _downloadState.value = DownloadUiState(completedKeys = _downloadState.value.completedKeys + key)
                    _message.value = "Скачано в библиотеку: ${track.title}"
                },
                onFailure = { error ->
                    _downloadState.value = _downloadState.value.copy(activeKey = null, progress = null)
                    _message.value = "Ошибка загрузки: ${error.message ?: "неизвестная"}"
                },
            )
        }
    }

    /** Скачать альбом целиком (по порядку, без повторов и без уже имеющихся треков). */
    fun downloadYandexAlbum(album: OnlineAlbum, tracks: List<OnlineTrack>) {
        downloadYandexBatch(
            tracks,
            albumArtist = album.artist.takeIf { it.isNotBlank() },
            albumTitle = album.title.takeIf { it.isNotBlank() },
        )
    }

    /**
     * Скачать отмеченные треки из списка Яндекса. Если выбор сделан внутри альбома,
     * передаём его исполнителя/название, чтобы все треки альбома получили одного
     * исполнителя и не разваливались в библиотеке на разные альбомы.
     */
    fun downloadYandexSelection(tracks: List<OnlineTrack>, album: OnlineAlbum? = null) {
        downloadYandexBatch(
            tracks,
            albumArtist = album?.artist?.takeIf { it.isNotBlank() },
            albumTitle = album?.title?.takeIf { it.isNotBlank() },
        )
    }

    private fun downloadYandexBatch(
        tracks: List<OnlineTrack>,
        albumArtist: String? = null,
        albumTitle: String? = null,
    ) {
        if (tracks.isEmpty()) {
            _message.value = "Не выбрано ни одного трека"
            return
        }
        if (_downloadState.value.activeKey != null) {
            _message.value = "Дождитесь окончания текущей загрузки"
            return
        }
        val key = "yandex_batch"
        viewModelScope.launch {
            _downloadState.value = _downloadState.value.copy(activeKey = key, progress = 0)
            val known = libraryTrackRefs().toMutableList()
            var added = 0
            var skipped = 0
            var failed = 0
            tracks.forEachIndexed { index, track ->
                val overallAfter = ((index + 1) * 100 / tracks.size).coerceIn(0, 100)
                val duplicate = TrackDedupe.findDuplicate(track.title, track.artist, track.durationMs, known)
                if (duplicate != null) {
                    skipped++
                    _downloadState.value = _downloadState.value.copy(progress = overallAfter)
                    return@forEachIndexed
                }
                val result = runCatching {
                    val streamUrl = yandex.resolveStream(track)
                    val downloaded = downloader.download(
                        url = streamUrl,
                        displayName = "${track.artist} - ${track.title}",
                    ) { percent ->
                        val overall = ((index * 100 + percent) / tracks.size).coerceIn(0, 100)
                        _downloadState.value = _downloadState.value.copy(progress = overall)
                    }
                    val entity = applyPodcastRule(
                        TrackEntity(
                            uri = Uri.fromFile(downloaded.file).toString(),
                            title = track.title,
                            artist = albumArtist ?: track.artist,
                            album = track.album.ifBlank { albumTitle ?: yandex.title },
                            durationMs = track.durationMs,
                            sizeBytes = downloaded.sizeBytes,
                            filename = downloaded.file.name,
                        ),
                    )
                    repository.saveTrack(entity)
                    known += LibraryTrackRef(entity.uri, entity.title, entity.artist, entity.durationMs)
                }
                if (result.isSuccess) added++ else failed++
                _downloadState.value = _downloadState.value.copy(progress = overallAfter)
            }
            val completed = _downloadState.value.completedKeys + tracks.map { "online:${it.id}" }
            _downloadState.value = _downloadState.value.copy(activeKey = null, progress = null, completedKeys = completed)
            _message.value = when {
                added == 0 && skipped > 0 && failed == 0 -> "Уже в библиотеке: $skipped"
                added == 0 && failed == 0 -> "Нечего скачивать"
                else -> buildString {
                    append("Скачано: $added")
                    if (skipped > 0) append(" · уже в библиотеке: $skipped")
                    if (failed > 0) append(" · ошибок: $failed")
                }
            }
        }
    }

    fun downloadArchiveItem(item: ArchiveItem) {
        if (_downloadState.value.activeKey != null) {
            _message.value = "Дождитесь окончания текущей загрузки"
            return
        }
        val key = "archive:${item.identifier}"
        viewModelScope.launch {
            _downloadState.value = _downloadState.value.copy(activeKey = key, progress = 0)
            val result = runCatching {
                val remoteTracks = archive.resolveTracks(item.identifier)
                if (remoteTracks.isEmpty()) error("в объекте нет аудиофайлов")
                val known = libraryTrackRefs().toMutableList()
                var added = 0
                var skipped = 0
                remoteTracks.forEachIndexed { index, remote ->
                    if (TrackDedupe.findDuplicate(remote.title, remote.artist, remote.durationMs, known) != null) {
                        skipped++
                        return@forEachIndexed
                    }
                    val downloaded = downloader.download(
                        url = remote.uri,
                        displayName = remote.filename.ifBlank { remote.title },
                    ) { percent ->
                        val overall = ((index * 100 + percent) / remoteTracks.size).coerceIn(0, 100)
                        _downloadState.value = _downloadState.value.copy(progress = overall)
                    }
                    val entity = applyPodcastRule(
                        TrackEntity(
                            uri = Uri.fromFile(downloaded.file).toString(),
                            title = remote.title,
                            artist = remote.artist,
                            album = remote.album,
                            durationMs = remote.durationMs,
                            sizeBytes = downloaded.sizeBytes,
                            mime = remote.mime,
                            filename = downloaded.file.name,
                        ),
                    )
                    repository.saveTrack(entity)
                    added++
                    known += LibraryTrackRef(entity.uri, entity.title, entity.artist, entity.durationMs)
                }
                added to skipped
            }
            result.fold(
                onSuccess = { (added, skipped) ->
                    _downloadState.value = DownloadUiState(completedKeys = _downloadState.value.completedKeys + key)
                    _message.value = when {
                        added == 0 && skipped > 0 -> "Все треки уже в библиотеке: $skipped"
                        skipped > 0 -> "Скачано в библиотеку треков: $added · уже было: $skipped"
                        else -> "Скачано в библиотеку треков: $added"
                    }
                },
                onFailure = { error ->
                    _downloadState.value = _downloadState.value.copy(activeKey = null, progress = null)
                    _message.value = "Ошибка загрузки: ${error.message ?: "неизвестная"}"
                },
            )
        }
    }

    fun searchArchive(query: String) {
        archiveJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _archiveState.value = ArchiveSearchState(query = query)
            return
        }
        archiveJob = viewModelScope.launch {
            _archiveState.value = ArchiveSearchState(query = query, loading = true)
            val result = runCatching { archive.search(trimmed) }
            _archiveState.value = result.fold(
                onSuccess = { items ->
                    ArchiveSearchState(
                        query = query,
                        results = items,
                        error = if (items.isEmpty()) "Ничего не найдено в Internet Archive" else null,
                    )
                },
                onFailure = { error ->
                    ArchiveSearchState(query = query, error = "Internet Archive: ${error.message ?: "ошибка сети"}")
                },
            )
        }
    }

    fun playArchiveItem(item: ArchiveItem) {
        if (_archiveState.value.resolvingId != null) return
        viewModelScope.launch {
            _archiveState.value = _archiveState.value.copy(resolvingId = item.identifier, playError = null)
            val result = runCatching { archive.resolveTracks(item.identifier) }
            result.onSuccess { remoteTracks ->
                if (remoteTracks.isEmpty()) {
                    val failure = "В объекте «${item.title}» нет аудиофайлов"
                    _archiveState.value = _archiveState.value.copy(resolvingId = null, playError = failure)
                    _message.value = failure
                } else {
                    disableWaveSession()
                    playback.playQueue(remoteTracks, 0)
                    _archiveState.value = _archiveState.value.copy(resolvingId = null)
                    _message.value = "Воспроизведение: ${item.title}"
                }
            }.onFailure { error ->
                val failure = "Не удалось получить аудио: ${error.message ?: "ошибка сети"}"
                _archiveState.value = _archiveState.value.copy(resolvingId = null, playError = failure)
                _message.value = failure
            }
        }
    }

    fun fetchLyrics(forceRefresh: Boolean = false) {
        val current = playback.state.value
        if (current.title.isBlank()) {
            _message.value = "Нет активного трека"
            return
        }
        lyricsJob?.cancel()
        _lyricsState.value = LyricsUiState(loading = true, title = current.title, artist = current.artist, mediaId = current.mediaId)
        lyricsJob = viewModelScope.launch {
            val key = lyricsCache.key(current.title, current.artist, current.album, (current.durationMs / 1000).toInt())
            val cached = withContext(Dispatchers.IO) { lyricsCache.read(key) }
            fun publish(lyrics: dev.puremusic.android.source.LyricsResult, fromCache: Boolean) {
                val lines = dev.puremusic.android.domain.Lrc.parse(lyrics.synced.orEmpty())
                _lyricsState.value = LyricsUiState(
                    title = current.title, artist = current.artist, mediaId = current.mediaId,
                    text = if (lyrics.instrumental) "Инструментальная композиция" else LyricsSource.displayLyrics(lyrics),
                    lines = if (lines.any { it.text.isNotBlank() }) lines else emptyList(),
                    cached = fromCache, instrumental = lyrics.instrumental,
                )
            }
            if (cached != null && !forceRefresh) {
                publish(cached, true)
                return@launch
            }
            try {
                val result = LyricsSource.fetch(current.title, current.artist, current.album, (current.durationMs / 1000).toInt())
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (result != null) {
                    withContext(Dispatchers.IO) { runCatching { lyricsCache.write(key, result) } }
                    publish(result, false)
                } else if (cached != null) {
                    publish(cached, true)
                    _message.value = "Новый текст не найден — оставлен сохранённый"
                } else {
                    _lyricsState.value = LyricsUiState(title = current.title, artist = current.artist, mediaId = current.mediaId, error = "Текст не найден в LRCLIB")
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (cached != null) publish(cached, true)
                else _lyricsState.value = LyricsUiState(title = current.title, artist = current.artist, mediaId = current.mediaId, error = "Не удалось загрузить текст: ${error.message ?: "ошибка сети"}")
            }
        }
    }

    fun retryLyrics() = fetchLyrics(forceRefresh = true)

    fun closeLyrics() {
        lyricsJob?.cancel()
        _lyricsState.value = null
    }

    fun togglePlayPause() = playback.togglePlayPause()
    fun seekTo(positionMs: Long) = playback.seekTo(positionMs)
    fun seekBy(deltaMs: Long) = playback.seekBy(deltaMs)
    fun cycleSpeed() = playback.cyclePlaybackSpeed()
    fun skipNext() = playback.skipNext()
    fun skipPrevious() = playback.skipPrevious()
    fun playQueueAt(index: Int) = playback.playAt(index)
    fun removeQueueItem(index: Int) = playback.removeQueueItem(index)

    fun saveQueueAsPlaylist(name: String) {
        val playlistName = name.trim()
        if (playlistName.isEmpty()) return
        val localUris = tracks.value.map { it.uri }.toSet()
        val uris = localQueueUris(player.value.queue, localUris)
        if (uris.isEmpty()) {
            _message.value = "В очереди нет локальных треков для плейлиста"
            return
        }
        viewModelScope.launch {
            val id = repository.createPlaylist(playlistName)
            uris.forEach { uri -> repository.addToPlaylist(id, uri) }
            _message.value = "Плейлист «$playlistName» создан: ${uris.size} треков"
        }
    }
    fun toggleShuffle() = playback.toggleShuffle()
    fun cycleRepeatMode() = playback.cycleRepeatMode()

    fun toggleLike(uri: String) {
        viewModelScope.launch { repository.toggleLike(uri) }
    }

    fun togglePodcast(track: TrackEntity) {
        val next = !track.isPodcast
        viewModelScope.launch {
            repository.setPodcast(track.uri, next)
            _message.value = if (next) "Отмечено как подкаст: ${track.title}" else "Убрано из подкастов: ${track.title}"
        }
    }

    fun analyzeTrack(track: TrackEntity) {
        if (_analyzingUri.value != null) {
            _message.value = "Дождитесь окончания текущего анализа"
            return
        }
        viewModelScope.launch { analyzeInternal(track, announce = true) }
    }

    private suspend fun analyzeInternal(track: TrackEntity, announce: Boolean): Boolean = analysisMutex.withLock {
        _analyzingUri.value = track.uri
        _analysisProgress.value = null
        try {
            val result = runCatching {
                analyzer.analyze(Uri.parse(track.uri)) { progress ->
                    _analysisProgress.value = progress
                }
            }
            result.fold(
                onSuccess = { r ->
                    autoAnalysisFailed.remove(track.uri)
                    repository.saveAnalysis(
                        AnalysisEntity(
                            uri = track.uri,
                            bpm = r.bpm,
                            keyName = r.keyName,
                            camelot = r.camelot,
                            loudnessDb = r.loudnessDb,
                            peakDb = r.peakDb,
                            analyzedAt = System.currentTimeMillis(),
                            beatPeriodMs = r.beatPeriodMs,
                            beatOffsetMs = r.beatOffsetMs,
                            energySections = AudioAnalysis.encodeEnergySections(r.energySections),
                            lufs = r.lufs,
                            truePeakDb = r.truePeakDb,
                            beatTimesMs = AudioAnalysis.encodeBeatTimes(r.beatTimesMs),
                            downbeatPhase = r.downbeatPhase,
                            meter = r.meter,
                            downbeatConfidence = r.downbeatConfidence,
                            analyzedDurationMs = r.analyzedDurationMs,
                        ),
                    )
                    if (announce) {
                        val bpmText = r.bpm?.let { "$it BPM" } ?: "BPM —"
                        val keyText = r.keyName?.let { key -> key + (r.camelot?.let { " · Camelot $it" } ?: "") } ?: "тональность —"
                        _message.value = "Анализ: $bpmText · $keyText · ${String.format(java.util.Locale.US, "%.1f", r.loudnessDb)} дБ"
                    }
                    true
                },
                onFailure = { error ->
                    if (announce) {
                        _message.value = "Не удалось проанализировать: ${error.message ?: "неизвестная ошибка"}"
                    }
                    false
                },
            )
        } finally {
            _analyzingUri.value = null
            _analysisProgress.value = null
        }
    }

    fun deleteTrack(track: TrackEntity) {
        viewModelScope.launch {
            repository.deleteTrack(track.uri)
            _message.value = "Удалено из библиотеки: ${track.title}"
        }
    }

    fun shareTrack(track: TrackEntity) {
        runCatching { exporter.share(track) }.onFailure { error ->
            _message.value = "Не удалось поделиться: ${error.message ?: "файл недоступен"}"
        }
    }

    fun shareTrackCard(track: TrackEntity) {
        viewModelScope.launch {
            val analysis = analyses.value[track.uri]
            val result = runCatching {
                withContext(Dispatchers.IO) { shareCardGenerator.generate(track, analysis) }
            }
            result.onSuccess { file ->
                runCatching { exporter.shareImage(file, track.title) }.onFailure { error ->
                    _message.value = "Не удалось поделиться карточкой: ${error.message ?: "нет приложения для отправки"}"
                }
            }.onFailure { error ->
                _message.value = "Не удалось создать карточку: ${error.message ?: "неизвестная ошибка"}"
            }
        }
    }

    fun exportTrackTo(track: TrackEntity, destination: Uri) {
        viewModelScope.launch {
            _busy.value = true
            val result = runCatching { exporter.export(track, destination) }
            _busy.value = false
            _message.value = result.fold(
                onSuccess = { "Экспортировано: ${track.title}" },
                onFailure = { error -> "Ошибка экспорта: ${error.message ?: "неизвестная"}" },
            )
        }
    }

    fun updateMetadata(track: TrackEntity, title: String, artist: String, album: String) {
        if (title.isBlank()) return
        viewModelScope.launch { repository.updateMetadata(track.uri, title, artist.ifBlank { "Неизвестный исполнитель" }, album.ifBlank { "Локальная библиотека" }) }
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = repository.createPlaylist(name)
            _selectedPlaylistId.value = id
        }
    }

    fun createPlaylistWithTrack(name: String, track: TrackEntity) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = repository.createPlaylist(name)
            repository.addToPlaylist(id, track.uri)
            _message.value = "Плейлист «${name.trim()}» создан"
        }
    }

    fun openPlaylist(id: Long) { _selectedPlaylistId.value = id }
    fun closePlaylist() { _selectedPlaylistId.value = null }

    fun addToPlaylist(playlistId: Long, track: TrackEntity) {
        viewModelScope.launch {
            repository.addToPlaylist(playlistId, track.uri)
            _message.value = "«${track.title}» добавлен в плейлист"
        }
    }

    // --- Массовые операции над выделенными треками в библиотеке ---

    fun addTracksToQueue(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        tracks.forEach { playback.addToQueue(it) }
        _message.value = "Добавлено в очередь: ${tracks.size}"
    }

    fun addTracksToPlaylist(playlistId: Long, tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            repository.addToPlaylistMany(playlistId, tracks.map { it.uri })
            val name = playlists.value.firstOrNull { it.id == playlistId }?.name.orEmpty()
            _message.value = "В плейлист${if (name.isNotBlank()) " «$name»" else ""} добавлено: ${tracks.size}"
        }
    }

    fun setTracksLiked(tracks: List<TrackEntity>, liked: Boolean) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            repository.setLiked(tracks.map { it.uri }, liked)
            _message.value = if (liked) "Добавлено в избранное: ${tracks.size}" else "Убрано из избранного: ${tracks.size}"
        }
    }

    fun deleteTracks(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            repository.deleteTracks(tracks.map { it.uri })
            _message.value = "Удалено из библиотеки: ${tracks.size}"
        }
    }

    fun removeFromPlaylist(playlistId: Long, track: TrackEntity) {
        viewModelScope.launch { repository.removeFromPlaylist(playlistId, track.uri) }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch {
            repository.deletePlaylist(id)
            if (_selectedPlaylistId.value == id) _selectedPlaylistId.value = null
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                val json = repository.exportBackupJson()
                val target = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                    ?: error("Не удалось открыть файл для записи")
                target.bufferedWriter().use { it.write(json) }
                json
            }
            _message.value = result.fold(
                onSuccess = { "Резервная копия сохранена" },
                onFailure = { "Ошибка экспорта: ${it.message ?: "неизвестная"}" },
            )
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            val result = runCatching {
                val json = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() } ?: error("Не удалось открыть файл")
                repository.restoreBackupJson(json)
            }
            _busy.value = false
            _message.value = result.fold(
                onSuccess = { count -> "Импортировано треков из копии: $count" },
                onFailure = { "Ошибка импорта копии: ${it.message ?: "неизвестная"}" },
            )
        }
    }

    override fun onCleared() {
        stopMashupPreview()
        runCatching { saveQueueSnapshot() }
        runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
        playback.release()
        super.onCleared()
    }
}

data class ProviderSettings(
    val jamendoClientId: String = "",
    val soundcloudClientId: String = "",
    val yandexToken: String = "",
)

data class DownloadUiState(
    val activeKey: String? = null,
    val progress: Int? = null,
    val completedKeys: Set<String> = emptySet(),
)

data class ReanalysisStatus(
    val total: Int = 0,
    val remaining: Int = 0,
)

data class CoverFetchStatus(
    val total: Int = 0,
    val remaining: Int = 0,
)

data class AutoEqUiState(
    val query: String = "",
    val loading: Boolean = false,
    val entries: List<AutoEqEntry> = emptyList(),
    val downloadingName: String? = null,
    val error: String? = null,
)

data class StemModelUiState(
    val installed: Boolean = false,
    val sizeBytes: Long = 0L,
    val downloading: Boolean = false,
    val progress: Int = 0,
    val error: String? = null,
)

data class StemSeparationUiState(
    val trackUri: String? = null,
    val busy: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null,
    val readyUris: Set<String> = emptySet(),
    val cacheBytes: Long = 0L,
    val cachedCount: Int = 0,
)

data class FolderImportUiState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val currentName: String = "",
    val added: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val skippedShort: Int = 0,
    val error: String? = null,
)

data class UpdateDownloadUiState(
    val downloading: Boolean = false,
    val progress: Int = 0,
    val filePath: String? = null,
    val error: String? = null,
)
