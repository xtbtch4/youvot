package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionDisabled
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AppSettings
import com.example.model.PlayerEngine
import com.example.model.SubtitleCue
import com.example.model.SubtitleTrack
import com.example.model.TargetLanguage
import com.example.model.TranslationUiState
import com.example.ui.PlayerUiState
import com.example.ui.components.ApiKeyNoticeBanner
import com.example.ui.components.MultiEngineVideoPlayer
import com.example.util.YouTubeUrlParser

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: PlayerUiState,
    settings: AppSettings,
    apiConfigured: Boolean,
    onBack: () -> Unit,
    onPlaybackUpdate: (positionMs: Long, durationMs: Long, isPlaying: Boolean) -> Unit,
    onSeekRequest: (Long) -> Unit,
    onConsumeSeek: () -> Unit,
    onToggleVoiceOver: () -> Unit,
    onToggleSubtitles: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onSelectEngine: (PlayerEngine) -> Unit,
    onToggleSave: () -> Unit,
    onRetryTranslate: () -> Unit,
    onSelectTrack: (SubtitleTrack) -> Unit,
    onSelectTargetLang: (TargetLanguage) -> Unit,
    onTranslateCustomTranscript: (String) -> Unit,
    onPauseVoiceOver: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchToMyMemory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val listState = rememberLazyListState()
    var showLanguageMenu by remember { mutableStateOf(false) }
    var showManualSheet by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }
    var engineNotice by remember(state.videoId) { mutableStateOf<String?>(null) }

    // Manage orientation when toggling fullscreen
    DisposableEffect(state.isFullscreen) {
        if (state.isFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onPauseVoiceOver()
        }
    }

    BackHandler {
        if (state.isFullscreen) {
            onToggleFullscreen()
        } else {
            onPauseVoiceOver()
            onBack()
        }
    }

    // Auto-scroll transcript to keep active cue visible
    LaunchedEffect(state.activeCue?.index) {
        val idx = state.activeCue?.index ?: return@LaunchedEffect
        if (idx >= 0 && !state.isFullscreen) {
            val targetIdx = idx.coerceAtMost((state.cues.size - 1).coerceAtLeast(0))
            if (targetIdx > 1) {
                listState.animateScrollToItem(targetIdx - 1)
            }
        }
    }

    val targetVolume = if (state.isDucking && state.voiceOverEnabled) {
        settings.duckingVolumePercent
    } else {
        100
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(
                if (state.isFullscreen) Modifier else Modifier.statusBarsPadding().navigationBarsPadding()
            ),
    ) {
        // Video Player Container + live floating subtitle overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (state.isFullscreen) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier.aspectRatio(16f / 9f)
                    }
                )
                .background(Color.Black),
        ) {
            if (state.videoId.isNotBlank()) {
                MultiEngineVideoPlayer(
                    videoId = state.videoId,
                    directVideoUrl = state.details?.directVideoUrl,
                    preferredInvidiousHost = state.details?.invidiousHost,
                    invidiousHosts = state.invidiousHosts,
                    isLoadingDetails = state.isLoadingDetails,
                    selectedEngine = state.playerEngine,
                    volume = targetVolume,
                    seekCommandMs = state.seekCommandMs,
                    onConsumeSeek = onConsumeSeek,
                    onPlaybackUpdate = onPlaybackUpdate,
                    onEngineNotice = { engineNotice = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Minimal back button overlay
            IconButton(
                onClick = {
                    if (state.isFullscreen) onToggleFullscreen() else {
                        onPauseVoiceOver()
                        onBack()
                    }
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .testTag("player_back_button"),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0x99000000),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Назад",
                        tint = Color.White,
                        modifier = Modifier
                            .padding(6.dp)
                            .size(20.dp),
                    )
                }
            }

            // Fullscreen toggle overlay
            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .testTag("player_fullscreen_button"),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0x99000000),
                ) {
                    Icon(
                        imageVector = if (state.isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                        contentDescription = "Полноэкранный режим",
                        tint = Color.White,
                        modifier = Modifier
                            .padding(6.dp)
                            .size(20.dp),
                    )
                }
            }

            // Live translated subtitle overlay
            androidx.compose.animation.AnimatedVisibility(
                visible = state.subtitlesEnabled && state.activeCue != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = if (state.isFullscreen) 24.dp else 12.dp),
            ) {
                val cue = state.activeCue
                if (cue != null) {
                    val primaryText = cue.translatedText.ifBlank { cue.originalText }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xC80B0D12),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = primaryText,
                                color = Color.White,
                                fontSize = settings.subtitleFontSizeSp.sp,
                                lineHeight = (settings.subtitleFontSizeSp + 4).sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (
                                settings.showBilingualSubtitles &&
                                cue.translatedText.isNotBlank() &&
                                !cue.translatedText.equals(cue.originalText, ignoreCase = true)
                            ) {
                                Text(
                                    text = cue.originalText,
                                    color = Color(0xFF94A3B8),
                                    fontSize = (settings.subtitleFontSizeSp - 3).coerceAtLeast(11).sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!state.isFullscreen) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                // Metadata + actions
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val displayTitle = state.translatedTitle?.takeIf { it.isNotBlank() }
                        ?: state.details?.item?.title
                        ?: "Видео"

                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!state.translatedTitle.isNullOrBlank() && state.details?.item?.title != null) {
                        Text(
                            text = state.details.item.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = listOf(
                                state.details?.item?.channelName.orEmpty(),
                                YouTubeUrlParser.formatViews(state.details?.item?.viewCount ?: 0L),
                            ).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Row {
                            IconButton(
                                onClick = onToggleSave,
                                modifier = Modifier.testTag("player_save_button"),
                            ) {
                                Icon(
                                    imageVector = if (state.isSaved) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = "Сохранить",
                                    tint = if (state.isSaved) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = {
                                    val openIntent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse(YouTubeUrlParser.watchUrl(state.videoId)),
                                    )
                                    context.startActivity(openIntent)
                                },
                                modifier = Modifier.testTag("player_open_external_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInNew,
                                    contentDescription = "Открыть в YouTube",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, YouTubeUrlParser.watchUrl(state.videoId))
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Поделиться видео"))
                                },
                                modifier = Modifier.testTag("player_share_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = "Поделиться",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // Player engine switcher row (Авто / Поток / Embed / Web YT)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        item {
                            Text(
                                text = "Плеер:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 2.dp),
                            )
                        }
                        items(PlayerEngine.entries) { engine ->
                            val enabled = engine != PlayerEngine.DIRECT_STREAM || !state.details?.directVideoUrl.isNullOrBlank()
                            FilterChip(
                                selected = state.playerEngine == engine,
                                onClick = {
                                    engineNotice = null
                                    onSelectEngine(engine)
                                },
                                enabled = enabled,
                                label = {
                                    Text(
                                        text = engine.label,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                                modifier = Modifier.testTag("player_engine_${engine.id}"),
                            )
                        }
                    }
                    if (!engineNotice.isNullOrBlank()) {
                        Text(
                            text = engineNotice.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }

                    // VOT Translation & Voice-Over Control Row
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        item {
                            FilterChip(
                                selected = state.voiceOverEnabled,
                                onClick = onToggleVoiceOver,
                                label = {
                                    Text(
                                        if (state.isVotStreamActive) "VOT" else "TTS",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (state.voiceOverEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.secondary,
                                ),
                                modifier = Modifier.testTag("player_voice_toggle"),
                            )
                        }
                        item {
                            FilterChip(
                                selected = state.subtitlesEnabled,
                                onClick = onToggleSubtitles,
                                label = { Text("Субтитры") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (state.subtitlesEnabled) Icons.Rounded.ClosedCaption else Icons.Rounded.ClosedCaptionDisabled,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.secondary,
                                ),
                                modifier = Modifier.testTag("player_subs_toggle"),
                            )
                        }
                        item {
                            Box {
                                FilterChip(
                                    selected = false,
                                    onClick = { showLanguageMenu = true },
                                    label = { Text("→ ${settings.targetLanguage.code.uppercase()}") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Translate,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    modifier = Modifier.testTag("player_target_lang_chip"),
                                )
                                DropdownMenu(
                                    expanded = showLanguageMenu,
                                    onDismissRequest = { showLanguageMenu = false },
                                ) {
                                    TargetLanguage.entries.forEach { lang ->
                                        DropdownMenuItem(
                                            text = { Text("${lang.labelRu} (${lang.code.uppercase()})") },
                                            onClick = {
                                                showLanguageMenu = false
                                                onSelectTargetLang(lang)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { showManualSheet = true },
                                label = {
                                    Text(
                                        text = "Текст",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.EditNote,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                modifier = Modifier.testTag("player_manual_text_chip"),
                            )
                        }
                    }

                    // API key notice if not configured
                    if (!apiConfigured) {
                        ApiKeyNoticeBanner(onOpenSettings = onOpenSettings)
                    } else if (!state.titleTranslationError.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0x22F59E0B),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "API перевода: ${state.titleTranslationError}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFFBBF24),
                                )
                                if (settings.provider != com.example.model.TranslationProvider.MYMEMORY) {
                                    TextButton(
                                        onClick = onSwitchToMyMemory,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("player_switch_mymemory_btn"),
                                    ) {
                                        Text(
                                            text = "Включить бесплатный MyMemory (без ключа)",
                                            color = MaterialTheme.colorScheme.secondary,
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Translation Status Card
                    TranslationStatusCard(
                        translationState = state.translationState,
                        isDucking = state.isDucking && state.voiceOverEnabled,
                        onRetry = onRetryTranslate,
                        onPasteManual = { showManualSheet = true },
                    )

                    // Available subtitle tracks selector
                    val tracks = state.details?.subtitles.orEmpty()
                    if (tracks.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(
                                items = tracks.take(8),
                                key = { idx, it -> "${idx}_${it.code}_${it.url.hashCode()}" },
                            ) { _, track ->
                                val selected = state.selectedTrack?.url == track.url
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectTrack(track) },
                                    label = {
                                        Text(
                                            text = if (track.isAutoGenerated) "${track.name} (auto)" else track.name,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                // Interactive synchronized transcript list
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Расшифровка и перевод (${state.cues.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Нажмите на фразу для перемотки",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (state.cues.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(40.dp),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Субтитры пока не загружены",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { showManualSheet = true },
                                modifier = Modifier.testTag("player_paste_transcript_btn"),
                            ) {
                                Text("Вставить текст / SRT для озвучки")
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(
                            items = state.cues,
                            key = { idx, cue -> "${idx}_${cue.startMs}" },
                        ) { _, cue ->
                            val isActive = state.activeCue?.index == cue.index
                            TranscriptCueRow(
                                cue = cue,
                                isActive = isActive,
                                onClick = { onSeekRequest(cue.startMs) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showManualSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showManualSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Перевод и озвучка своего текста",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Вставьте текст расшифровки, SRT или WebVTT — приложение переведёт его через ваш API-ключ и запустит синхронную озвучку.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = manualText,
                    onValueChange = { manualText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .testTag("manual_transcript_input"),
                    placeholder = { Text("Вставьте текст или субтитры SRT/VTT...") },
                    shape = RoundedCornerShape(14.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = { showManualSheet = false }) {
                        Text("Отмена")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            showManualSheet = false
                            onTranslateCustomTranscript(manualText)
                        },
                        enabled = manualText.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                        modifier = Modifier.testTag("manual_transcript_submit"),
                    ) {
                        Text("Перевести и озвучить")
                    }
                }
            }
        }
    }
}

@Composable
private fun TranslationStatusCard(
    translationState: TranslationUiState,
    isDucking: Boolean,
    onRetry: () -> Unit,
    onPasteManual: () -> Unit,
) {
    when (translationState) {
        is TranslationUiState.Idle -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Готово к переводу субтитров и озвучке",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = onRetry,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                        modifier = Modifier.testTag("player_start_translate_btn"),
                    ) {
                        Text("Перевести")
                    }
                }
            }
        }

        is TranslationUiState.Loading -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = translationState.stepText,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { translationState.progress.coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
        }

        is TranslationUiState.Ready -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0x2610B981),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (isDucking) Icons.Rounded.GraphicEq else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (isDucking) MaterialTheme.colorScheme.secondary else Color(0xFF34D399),
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = buildString {
                                append(if (isDucking) "Идёт озвучка · " else "Перевод готов · ")
                                append(translationState.providerName)
                                if (translationState.fromCache) append(" (кэш)")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("player_retranslate_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Перевести заново",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        is TranslationUiState.Error -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = translationState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("player_retry_translate_btn"),
                    ) {
                        Text("Повтор")
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptCueRow(
    cue: SubtitleCue,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (isActive) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (isActive) {
        MaterialTheme.colorScheme.secondary
    } else {
        Color.Transparent
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        color = bg,
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = YouTubeUrlParser.formatTimestampMs(cue.startMs),
                style = MaterialTheme.typography.labelSmall,
                color = if (isActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = cue.translatedText.ifBlank { cue.originalText },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (cue.translatedText.isNotBlank() && !cue.translatedText.equals(cue.originalText, ignoreCase = true)) {
                    Text(
                        text = cue.originalText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

