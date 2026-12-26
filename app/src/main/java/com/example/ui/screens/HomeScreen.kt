package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.model.AppSettings
import com.example.model.FeedState
import com.example.model.VideoItem
import com.example.ui.components.EmptyStateView
import com.example.ui.components.VideoCard
import com.example.ui.components.VotHeroBanner
import com.example.util.YouTubeUrlParser

private val TrendingRegions = listOf(
    "US" to "Мир / US",
    "RU" to "Россия",
    "GB" to "UK",
    "DE" to "Германия",
    "KZ" to "Казахстан",
)

@Composable
fun HomeScreen(
    feedState: FeedState,
    settings: AppSettings,
    apiConfigured: Boolean,
    providerName: String,
    savedIds: Set<String>,
    onOpenVideo: (String, VideoItem?) -> Unit,
    onToggleSave: (VideoItem) -> Unit,
    onSelectRegion: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var urlInput by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }

    fun submitUrl(raw: String) {
        val id = YouTubeUrlParser.extractVideoId(raw)
        if (id != null) {
            urlError = null
            urlInput = ""
            onOpenVideo(id, null)
        } else {
            urlError = "Не удалось распознать ссылку YouTube или 11-значный ID видео."
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "hero") {
                VotHeroBanner(
                    apiConfigured = apiConfigured,
                    providerName = providerName,
                    targetLangLabel = settings.targetLanguage.labelRu,
                    onSettingsClick = onOpenSettings,
                )
            }

            item(key = "url_launcher") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = {
                                urlInput = it
                                if (urlError != null) urlError = null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_url_input"),
                            placeholder = {
                                Text(
                                    text = "Вставьте ссылку YouTube или ID...",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        val clipText = clipboard.getText()?.text.orEmpty()
                                        if (clipText.isNotBlank()) {
                                            urlInput = clipText
                                            if (YouTubeUrlParser.extractVideoId(clipText) != null) {
                                                submitUrl(clipText)
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("home_paste_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentPaste,
                                        contentDescription = "Вставить из буфера",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                            singleLine = true,
                            isError = urlError != null,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.secondary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { submitUrl(urlInput) }),
                        )
                        Button(
                            onClick = { submitUrl(urlInput) },
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("home_open_url_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayCircle,
                                contentDescription = "Открыть видео",
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    if (urlError != null) {
                        Text(
                            text = urlError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }

            item(key = "region_bar") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "В тренде",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("home_refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Обновить ленту",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(TrendingRegions) { (code, label) ->
                            val selected = settings.trendingRegion.equals(code, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectRegion(code) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                modifier = Modifier.testTag("region_chip_$code"),
                            )
                        }
                    }
                }
            }

            when (feedState) {
                is FeedState.Loading -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Загрузка популярных видео...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                is FeedState.Error -> {
                    item(key = "error") {
                        EmptyStateView(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Не удалось загрузить тренды",
                            subtitle = feedState.message,
                            action = {
                                TextButton(
                                    onClick = onRefresh,
                                    modifier = Modifier.testTag("home_retry_button"),
                                ) {
                                    Text("Повторить")
                                }
                            },
                        )
                    }
                }

                is FeedState.Success -> {
                    items(feedState.items, key = { it.id }) { item ->
                        val enriched = item.copy(isSaved = savedIds.contains(item.id))
                        VideoCard(
                            item = enriched,
                            onClick = { onOpenVideo(item.id, enriched) },
                            onToggleSave = { onToggleSave(enriched) },
                        )
                    }
                    item(key = "source_footer") {
                        Text(
                            text = "Источник ленты: ${feedState.instanceName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                        )
                    }
                }
            }
        }
    }
}
