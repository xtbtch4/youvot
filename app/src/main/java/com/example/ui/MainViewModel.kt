package com.example.ui

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.CachedTranslationEntity
import com.example.data.local.SettingsDataStore
import com.example.data.local.SubtitleCacheSerializer
import com.example.data.local.VideoRecordEntity
import com.example.data.remote.TranslationRepository
import com.example.data.remote.YouTubeDataRepository
import com.example.model.AppSettings
import com.example.model.DiagnosticResult
import com.example.model.FeedState
import com.example.model.PlayerEngine
import com.example.model.SubtitleCue
import com.example.model.SubtitleTrack
import com.example.model.TranslationUiState
import com.example.model.VideoDetails
import com.example.model.VideoItem
import com.example.model.VoiceMode
import com.example.player.VoiceOverEngine
import com.example.util.SubtitleParser
import com.example.util.YouTubeUrlParser
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerUiState(
    val videoId: String = "",
    val details: VideoDetails? = null,
    val translatedTitle: String? = null,
    val isLoadingDetails: Boolean = false,
    val isSaved: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isDucking: Boolean = false,
    val voiceOverEnabled: Boolean = true,
    val subtitlesEnabled: Boolean = true,
    val selectedTrack: SubtitleTrack? = null,
    val cues: List<SubtitleCue> = emptyList(),
    val activeCue: SubtitleCue? = null,
    val translationState: TranslationUiState = TranslationUiState.Idle,
    val isVotStreamActive: Boolean = false,
    val isFullscreen: Boolean = false,
    val seekCommandMs: Long? = null,
    val playerEngine: PlayerEngine = PlayerEngine.AUTO,
    val invidiousHosts: List<String> = emptyList(),
    val titleTranslationError: String? = null,
    val errorBanner: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val videoDao = database.videoDao()
    private val settingsStore = SettingsDataStore(application)
    private val youtubeRepo = YouTubeDataRepository()
    private val translationRepo = TranslationRepository()
    private val mainHandler = Handler(Looper.getMainLooper())

    val voiceOverEngine = VoiceOverEngine(application) { ducking ->
        mainHandler.post {
            _playerState.update { it.copy(isDucking = ducking) }
        }
    }

    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val historyVideos: StateFlow<List<VideoItem>> = videoDao.observeHistory()
        .map { list -> list.map { it.toModel() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedVideos: StateFlow<List<VideoItem>> = videoDao.observeSaved()
        .map { list -> list.map { it.toModel() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cachedTranslationCount: StateFlow<Int> = videoDao.observeCachedTranslationCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _trendingState = MutableStateFlow<FeedState>(FeedState.Loading)
    val trendingState: StateFlow<FeedState> = _trendingState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchState = MutableStateFlow<FeedState?>(null)
    val searchState: StateFlow<FeedState?> = _searchState.asStateFlow()

    private val _playerState = MutableStateFlow(PlayerUiState())
    val playerState: StateFlow<PlayerUiState> = _playerState.asStateFlow()

    private val _diagnosticResult = MutableStateFlow<DiagnosticResult?>(null)
    val diagnosticResult: StateFlow<DiagnosticResult?> = _diagnosticResult.asStateFlow()

    private val _isTestingKey = MutableStateFlow(false)
    val isTestingKey: StateFlow<Boolean> = _isTestingKey.asStateFlow()

    private var translationJob: Job? = null
    private var openVideoJob: Job? = null

    init {
        viewModelScope.launch {
            settings.collect { s ->
                voiceOverEngine.setLanguage(s.targetLanguage)
                voiceOverEngine.setSpeechRate(s.speechRate)
            }
        }
        loadTrending()
    }

    fun isApiKeyConfigured(currentSettings: AppSettings = settings.value): Boolean =
        translationRepo.isApiKeyConfigured(currentSettings)

    fun detectedProviderName(currentSettings: AppSettings = settings.value): String =
        translationRepo.resolveProvider(currentSettings).title

    fun loadTrending(regionOverride: String? = null) {
        val region = regionOverride ?: settings.value.trendingRegion
        _trendingState.value = FeedState.Loading
        viewModelScope.launch {
            youtubeRepo.fetchTrending(region)
                .onSuccess { (items, host) ->
                    _trendingState.value = FeedState.Success(items, host)
                }
                .onFailure { err ->
                    _trendingState.value = FeedState.Error(
                        err.message ?: "Не удалось загрузить ленту. Проверьте интернет или вставьте ссылку YouTube."
                    )
                }
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun performSearch(rawQuery: String = _searchQuery.value) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return
        _searchQuery.value = query
        _searchState.value = FeedState.Loading
        viewModelScope.launch {
            youtubeRepo.searchVideos(query)
                .onSuccess { (items, host) ->
                    _searchState.value = FeedState.Success(items, host)
                }
                .onFailure { err ->
                    _searchState.value = FeedState.Error(
                        err.message ?: "Ошибка поиска. Попробуйте вставить прямую ссылку на видео."
                    )
                }
        }
    }

    fun openVideo(videoId: String, seedItem: VideoItem? = null) {
        openVideoJob?.cancel()
        translationJob?.cancel()
        voiceOverEngine.resetForNewVideo()

        val currentSettings = settings.value
        val placeholderItem = seedItem ?: VideoItem(
            id = videoId,
            title = "Загрузка видео...",
            channelName = "YouTube",
            thumbnailUrl = YouTubeUrlParser.thumbnailUrl(videoId),
        )

        _playerState.value = PlayerUiState(
            videoId = videoId,
            details = VideoDetails(item = placeholderItem),
            isLoadingDetails = true,
            voiceOverEnabled = currentSettings.voiceMode != VoiceMode.SUBTITLES_ONLY,
            subtitlesEnabled = currentSettings.showSubtitlesOverlay,
            translationState = TranslationUiState.Idle,
            invidiousHosts = youtubeRepo.getKnownInvidiousHosts(),
            titleTranslationError = null,
        )

        openVideoJob = viewModelScope.launch {
            val existingRecord = videoDao.getById(videoId)
            val saved = existingRecord?.isSaved ?: false
            _playerState.update { it.copy(isSaved = saved) }

            val details = youtubeRepo.fetchVideoDetails(videoId).getOrElse {
                VideoDetails(item = placeholderItem)
            }
            val mergedItem = details.item.copy(
                title = if (details.item.title.startsWith("Видео ") && seedItem != null) {
                    seedItem.title
                } else {
                    details.item.title
                },
                channelName = if (details.item.channelName == "YouTube" && seedItem != null) {
                    seedItem.channelName
                } else {
                    details.item.channelName
                },
                durationSec = if (details.item.durationSec > 0) details.item.durationSec else seedItem?.durationSec ?: 0L,
                viewCount = if (details.item.viewCount > 0) details.item.viewCount else seedItem?.viewCount ?: 0L,
                isSaved = saved,
                lastWatchedAt = System.currentTimeMillis(),
            )
            val mergedDetails = details.copy(item = mergedItem)

            // Persist watch history locally
            videoDao.upsert(
                VideoRecordEntity(
                    id = mergedItem.id,
                    title = mergedItem.title,
                    channelName = mergedItem.channelName,
                    thumbnailUrl = mergedItem.thumbnailUrl,
                    durationSec = mergedItem.durationSec,
                    viewCount = mergedItem.viewCount,
                    uploadedText = mergedItem.uploadedText,
                    isSaved = saved,
                    lastWatchedAt = mergedItem.lastWatchedAt,
                )
            )

            val preferredTrack = pickBestSourceTrack(mergedDetails.subtitles, currentSettings.targetLanguage.code)
            _playerState.update {
                it.copy(
                    details = mergedDetails,
                    isLoadingDetails = false,
                    durationMs = mergedItem.durationSec * 1000L,
                    selectedTrack = preferredTrack,
                    invidiousHosts = youtubeRepo.getKnownInvidiousHosts(),
                )
            }

            // Check cached translation first
            val cached = videoDao.getCachedTranslation(videoId, currentSettings.targetLanguage.code)
            if (cached != null) {
                val decodedCues = SubtitleCacheSerializer.decode(cached.cuesJson)
                if (decodedCues.isNotEmpty()) {
                    voiceOverEngine.loadVotAudio(cached.votAudioUrl)
                    _playerState.update {
                        it.copy(
                            cues = decodedCues,
                            isVotStreamActive = !cached.votAudioUrl.isNullOrBlank(),
                            translationState = TranslationUiState.Ready(
                                providerName = cached.providerName,
                                cueCount = decodedCues.size,
                                fromCache = true,
                                votAudioUrl = cached.votAudioUrl,
                            ),
                        )
                    }
                    translateTitleSilently(mergedItem.title, currentSettings)
                    return@launch
                }
            }

            if (currentSettings.autoTranslate) {
                startTranslationPipeline()
            } else {
                translateTitleSilently(mergedItem.title, currentSettings)
            }
        }
    }

    fun startTranslationPipeline(forceRefresh: Boolean = false) {
        val current = _playerState.value
        val videoId = current.videoId
        if (videoId.isBlank()) return
        val s = settings.value

        translationJob?.cancel()
        translationJob = viewModelScope.launch {
            _playerState.update {
                it.copy(
                    translationState = TranslationUiState.Loading("Поиск дорожки перевода...", 0.08f),
                    errorBanner = null,
                )
            }

            // 1. Optional VOT Worker proxy check (if configured by user)
            var votAudioUrl: String? = null
            if (s.voiceMode == VoiceMode.VOT_AND_TTS && s.votWorkerUrl.isNotBlank()) {
                _playerState.update {
                    it.copy(translationState = TranslationUiState.Loading("Запрос к VOT Worker...", 0.15f))
                }
                votAudioUrl = translationRepo.requestVotWorkerAudio(videoId, s.targetLanguage, s.votWorkerUrl)
                if (votAudioUrl != null) {
                    voiceOverEngine.loadVotAudio(votAudioUrl)
                    _playerState.update { it.copy(isVotStreamActive = true) }
                }
            }

            // 2. Translate video title in background
            current.details?.item?.title?.let { title ->
                translateTitleSilently(title, s)
            }

            // 3. Load subtitle track
            val track = current.selectedTrack
                ?: pickBestSourceTrack(current.details?.subtitles.orEmpty(), s.targetLanguage.code)

            val sourceCues = if (track != null && (!forceRefresh || current.cues.isEmpty())) {
                _playerState.update {
                    it.copy(
                        selectedTrack = track,
                        translationState = TranslationUiState.Loading("Загрузка субтитров (${track.name})...", 0.25f),
                    )
                }
                youtubeRepo.fetchSubtitles(track).getOrNull().orEmpty()
            } else if (forceRefresh && track != null) {
                youtubeRepo.fetchSubtitles(track).getOrNull().orEmpty()
            } else {
                current.cues
            }

            if (sourceCues.isEmpty()) {
                if (votAudioUrl != null) {
                    _playerState.update {
                        it.copy(
                            translationState = TranslationUiState.Ready(
                                providerName = "VOT Worker Audio",
                                cueCount = 0,
                                votAudioUrl = votAudioUrl,
                            )
                        )
                    }
                } else {
                    val isLive = current.details?.isLive == true
                    val msg = if (isLive) {
                        "Это прямой эфир (LIVE) — у него нет скачиваемых субтитров. Для проверки перевода откройте обычное видео."
                    } else {
                        "У видео нет доступных субтитров. Вставьте текст вручную или выберите другое видео."
                    }
                    _playerState.update {
                        it.copy(
                            translationState = TranslationUiState.Error(msg)
                        )
                    }
                }
                return@launch
            }

            // If subtitles are already in the target language, use them directly without wasting API quota
            val alreadyTarget = track?.code?.startsWith(s.targetLanguage.code, ignoreCase = true) == true
            if (alreadyTarget && !forceRefresh) {
                val readyCues = sourceCues.map { it.copy(translatedText = it.originalText) }
                _playerState.update {
                    it.copy(
                        cues = readyCues,
                        translationState = TranslationUiState.Ready(
                            providerName = "Оригинальные субтитры (${s.targetLanguage.code.uppercase()})",
                            cueCount = readyCues.size,
                            votAudioUrl = votAudioUrl,
                        ),
                    )
                }
                return@launch
            }

            // 4. Translate cues via configured Translation API key
            _playerState.update {
                it.copy(
                    cues = sourceCues,
                    translationState = TranslationUiState.Loading(
                        "Перевод ${sourceCues.size} фраз через ${translationRepo.resolveProvider(s).title}...",
                        0.32f,
                    ),
                )
            }

            translationRepo.translateCues(sourceCues, s) { fraction ->
                val pct = 0.32f + fraction * 0.68f
                _playerState.update {
                    it.copy(
                        translationState = TranslationUiState.Loading(
                            "Перевод субтитров: ${(fraction * 100).toInt()}%",
                            pct,
                        )
                    )
                }
            }.onSuccess { (translatedCues, providerName) ->
                videoDao.saveCachedTranslation(
                    CachedTranslationEntity(
                        videoId = videoId,
                        targetLang = s.targetLanguage.code,
                        providerName = providerName,
                        cuesJson = SubtitleCacheSerializer.encode(translatedCues),
                        votAudioUrl = votAudioUrl,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
                _playerState.update {
                    it.copy(
                        cues = translatedCues,
                        translationState = TranslationUiState.Ready(
                            providerName = providerName,
                            cueCount = translatedCues.size,
                            fromCache = false,
                            votAudioUrl = votAudioUrl,
                        ),
                    )
                }
            }.onFailure { err ->
                _playerState.update {
                    it.copy(
                        cues = sourceCues,
                        translationState = TranslationUiState.Error(
                            err.message ?: "Ошибка перевода. Проверьте ключ TRANSLATION_API_KEY."
                        ),
                    )
                }
            }
        }
    }

    fun selectSubtitleTrack(track: SubtitleTrack) {
        _playerState.update { it.copy(selectedTrack = track, cues = emptyList()) }
        startTranslationPipeline(forceRefresh = true)
    }

    fun translateCustomTranscript(rawText: String) {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return
        val durationSec = (_playerState.value.durationMs / 1000L).coerceAtLeast(30L)
        val cues = SubtitleParser.parse(cleaned).ifEmpty {
            SubtitleParser.fromPlainText(cleaned, durationSec)
        }
        _playerState.update { it.copy(cues = cues, selectedTrack = null) }
        startTranslationPipeline(forceRefresh = false)
    }

    private fun translateTitleSilently(title: String, s: AppSettings) {
        if (!translationRepo.isApiKeyConfigured(s) || title.isBlank()) return
        viewModelScope.launch {
            translationRepo.translateSingleText(title, s)
                .onSuccess { translated ->
                    _playerState.update {
                        it.copy(
                            translatedTitle = translated.takeIf { t ->
                                t.isNotBlank() && !t.equals(title, ignoreCase = true)
                            } ?: it.translatedTitle,
                            titleTranslationError = null,
                        )
                    }
                }
                .onFailure { err ->
                    _playerState.update {
                        it.copy(titleTranslationError = err.message ?: "Ошибка API перевода")
                    }
                }
        }
    }

    fun onPlaybackUpdate(positionMs: Long, durationMs: Long, isPlaying: Boolean) {
        val state = _playerState.value
        val cues = state.cues
        val active = cues.firstOrNull { positionMs in it.startMs..it.endMs }
            ?: cues.lastOrNull { positionMs >= it.startMs && positionMs - it.endMs < 700L }

        _playerState.update {
            it.copy(
                positionMs = positionMs,
                durationMs = if (durationMs > 0) durationMs else it.durationMs,
                isPlaying = isPlaying,
                activeCue = active,
            )
        }
        voiceOverEngine.syncPlayback(
            positionMs = positionMs,
            isPlaying = isPlaying,
            voiceOverEnabled = state.voiceOverEnabled,
            activeCue = active,
        )
    }

    fun requestSeek(positionMs: Long) {
        voiceOverEngine.onSeek()
        _playerState.update { it.copy(seekCommandMs = positionMs.coerceAtLeast(0L)) }
    }

    fun consumeSeekCommand() {
        _playerState.update { it.copy(seekCommandMs = null) }
    }

    fun toggleVoiceOver() {
        val next = !_playerState.value.voiceOverEnabled
        _playerState.update { it.copy(voiceOverEnabled = next) }
        if (!next) voiceOverEngine.pauseAll()
    }

    fun toggleSubtitlesOverlay() {
        _playerState.update { it.copy(subtitlesEnabled = !it.subtitlesEnabled) }
    }

    fun toggleFullscreen() {
        _playerState.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun setPlayerEngine(engine: PlayerEngine) {
        _playerState.update { it.copy(playerEngine = engine) }
    }

    fun pauseVoiceOver() {
        voiceOverEngine.pauseAll()
    }

    fun toggleSaveCurrentVideo() {
        val item = _playerState.value.details?.item ?: return
        val nextSaved = !_playerState.value.isSaved
        _playerState.update { it.copy(isSaved = nextSaved) }
        viewModelScope.launch {
            val existing = videoDao.getById(item.id)
            if (existing != null) {
                videoDao.updateSaved(item.id, nextSaved)
            } else {
                videoDao.upsert(
                    VideoRecordEntity(
                        id = item.id,
                        title = item.title,
                        channelName = item.channelName,
                        thumbnailUrl = item.thumbnailUrl,
                        durationSec = item.durationSec,
                        viewCount = item.viewCount,
                        uploadedText = item.uploadedText,
                        isSaved = nextSaved,
                        lastWatchedAt = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    fun toggleSaveVideo(item: VideoItem) {
        viewModelScope.launch {
            val existing = videoDao.getById(item.id)
            val nextSaved = !(existing?.isSaved ?: item.isSaved)
            videoDao.upsert(
                VideoRecordEntity(
                    id = item.id,
                    title = item.title,
                    channelName = item.channelName,
                    thumbnailUrl = item.thumbnailUrl,
                    durationSec = item.durationSec,
                    viewCount = item.viewCount,
                    uploadedText = item.uploadedText,
                    isSaved = nextSaved,
                    lastWatchedAt = existing?.lastWatchedAt ?: System.currentTimeMillis(),
                )
            )
            if (_playerState.value.videoId == item.id) {
                _playerState.update { it.copy(isSaved = nextSaved) }
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            videoDao.deleteUnsavedHistory()
            videoDao.clearHistoryKeepSaved()
        }
    }

    fun clearTranslationCache() {
        viewModelScope.launch {
            videoDao.clearTranslationCache()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            settingsStore.update(transform)
        }
    }

    fun switchToMyMemoryAndRetry() {
        viewModelScope.launch {
            settingsStore.update { it.copy(provider = com.example.model.TranslationProvider.MYMEMORY) }
            _playerState.update { it.copy(titleTranslationError = null) }
            val current = _playerState.value
            val updatedSettings = settings.value.copy(provider = com.example.model.TranslationProvider.MYMEMORY)
            current.details?.item?.title?.let { title ->
                translateTitleSilently(title, updatedSettings)
            }
            if (current.cues.isNotEmpty() || current.selectedTrack != null) {
                startTranslationPipeline(forceRefresh = true)
            }
        }
    }

    fun runApiDiagnostics() {
        _isTestingKey.value = true
        _diagnosticResult.value = null
        viewModelScope.launch {
            val result = translationRepo.testApiKey(settings.value)
            _diagnosticResult.value = result
            _isTestingKey.value = false
        }
    }

    private fun pickBestSourceTrack(tracks: List<SubtitleTrack>, targetCode: String): SubtitleTrack? {
        if (tracks.isEmpty()) return null
        // Prefer manual English or original non-auto track, then any English, then target lang, then first track
        return tracks.firstOrNull { !it.isAutoGenerated && it.code.startsWith("en", ignoreCase = true) }
            ?: tracks.firstOrNull { !it.isAutoGenerated && !it.code.startsWith(targetCode, ignoreCase = true) }
            ?: tracks.firstOrNull { it.code.startsWith("en", ignoreCase = true) }
            ?: tracks.firstOrNull { !it.code.startsWith(targetCode, ignoreCase = true) }
            ?: tracks.firstOrNull()
    }

    override fun onCleared() {
        super.onCleared()
        voiceOverEngine.release()
    }
}
