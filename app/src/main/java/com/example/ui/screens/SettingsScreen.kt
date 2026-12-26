package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.model.AppSettings
import com.example.model.DiagnosticResult
import com.example.model.TargetLanguage
import com.example.model.TranslationProvider
import com.example.model.VoiceMode
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    apiConfigured: Boolean,
    detectedProvider: String,
    cachedCount: Int,
    diagnosticResult: DiagnosticResult?,
    isTestingKey: Boolean,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onRunDiagnostics: () -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var apiKeyDraft by remember(settings.customApiKey) { mutableStateOf(settings.customApiKey) }
    var apiKeyVisible by remember { mutableStateOf(false) }
    var folderIdDraft by remember(settings.yandexFolderId) { mutableStateOf(settings.yandexFolderId) }
    var endpointDraft by remember(settings.customApiEndpoint) { mutableStateOf(settings.customApiEndpoint) }
    var workerDraft by remember(settings.votWorkerUrl) { mutableStateOf(settings.votWorkerUrl) }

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
            item {
                Text(
                    text = "Настройки",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            // API Key status & diagnostics (read-only status; key itself is injected via Secrets panel)
            item {
                SettingsSectionCard(
                    title = "API-ключ перевода",
                    icon = Icons.Rounded.Key,
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (apiConfigured) Color(0x2210B981) else Color(0x22F59E0B),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (apiConfigured) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (apiConfigured) Color(0xFF34D399) else Color(0xFFFBBF24),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        settings.provider == TranslationProvider.MYMEMORY -> "Бесплатный переводчик MyMemory активен"
                                        apiConfigured && settings.customApiKey.isNotBlank() -> "Ключ задан в приложении"
                                        apiConfigured -> "Ключ подключён из сборки"
                                        else -> "API-ключ не задан"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = if (apiConfigured) {
                                        "Активный провайдер: $detectedProvider"
                                    } else {
                                        "Вставьте ключ перевода в поле ниже."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = {
                            apiKeyDraft = it
                            onUpdateSettings { s -> s.copy(customApiKey = it) }
                        },
                        label = { Text("Ваш API-ключ перевода (опционально)") },
                        placeholder = { Text("y0_... / AQVN... / AIza... / :fx / sk-...") },
                        singleLine = true,
                        visualTransformation = if (apiKeyVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            Row {
                                if (apiKeyDraft.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            apiKeyDraft = ""
                                            onUpdateSettings { s -> s.copy(customApiKey = "") }
                                        },
                                        modifier = Modifier.testTag("settings_clear_api_key_btn"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Очистить ключ",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { apiKeyVisible = !apiKeyVisible },
                                    modifier = Modifier.testTag("settings_toggle_api_key_visibility"),
                                ) {
                                    Icon(
                                        imageVector = if (apiKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (apiKeyVisible) "Скрыть ключ" else "Показать ключ",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                        supportingText = {
                            Text("Хранится локально на устройстве. Если пусто — используется ключ из сборки.")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_api_key_input"),
                        shape = RoundedCornerShape(14.dp),
                    )

                    Button(
                        onClick = onRunDiagnostics,
                        enabled = !isTestingKey,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_test_api_btn"),
                    ) {
                        if (isTestingKey) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Проверка соединения...")
                        } else {
                            Text("Проверить API-ключ перевода")
                        }
                    }

                    if (diagnosticResult != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (diagnosticResult.success) Color(0x1E10B981) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = if (diagnosticResult.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (diagnosticResult.success) Color(0xFF34D399) else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${diagnosticResult.providerName} · ${diagnosticResult.latencyMs} мс",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    Text(
                                        text = diagnosticResult.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Language & provider selection
            item {
                SettingsSectionCard(
                    title = "Язык и провайдер",
                    icon = Icons.Rounded.Translate,
                ) {
                    Text(
                        text = "Целевой язык перевода",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TargetLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.targetLanguage == lang,
                                onClick = { onUpdateSettings { it.copy(targetLanguage = lang) } },
                                label = { Text(lang.labelRu) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                modifier = Modifier.testTag("settings_lang_${lang.code}"),
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text(
                        text = "Провайдер перевода",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TranslationProvider.entries.forEach { provider ->
                            FilterChip(
                                selected = settings.provider == provider,
                                onClick = { onUpdateSettings { it.copy(provider = provider) } },
                                label = { Text(provider.title) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                modifier = Modifier.testTag("settings_provider_${provider.id}"),
                            )
                        }
                    }

                    OutlinedTextField(
                        value = folderIdDraft,
                        onValueChange = {
                            folderIdDraft = it
                            onUpdateSettings { s -> s.copy(yandexFolderId = it) }
                        },
                        label = { Text("Yandex Folder ID (обязателен для OAuth y0_ / IAM)") },
                        placeholder = { Text("b1g...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_folder_id_input"),
                        shape = RoundedCornerShape(14.dp),
                    )

                    OutlinedTextField(
                        value = endpointDraft,
                        onValueChange = {
                            endpointDraft = it
                            onUpdateSettings { s -> s.copy(customApiEndpoint = it) }
                        },
                        label = { Text("Свой HTTPS endpoint (LibreTranslate / OpenAI)") },
                        placeholder = { Text("https://libretranslate.com/translate") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_endpoint_input"),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
            }

            // Optional VOT Worker URL
            item {
                SettingsSectionCard(
                    title = "VOT Worker прокси (опционально)",
                    icon = Icons.Rounded.CloudSync,
                ) {
                    Text(
                        text = "Для собственного REST JSON-воркера укажите его HTTPS URL. Прокси вида vot-new.toil-dump.workers.dev используют бинарный Protobuf с подписью Vtrans-Signature (не совместимы с простым JSON) и могут быть недоступны из РФ.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = workerDraft,
                        onValueChange = {
                            workerDraft = it
                            onUpdateSettings { s -> s.copy(votWorkerUrl = it) }
                        },
                        label = { Text("URL VOT Worker") },
                        placeholder = { Text("https://vot-new.toil-dump.workers.dev") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_worker_url_input"),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
            }

            // Voice-Over & Subtitle Playback Options
            item {
                SettingsSectionCard(
                    title = "Озвучка и субтитры",
                    icon = Icons.Rounded.RecordVoiceOver,
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        VoiceMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.voiceMode == mode,
                                onClick = { onUpdateSettings { it.copy(voiceMode = mode) } },
                                label = { Text(mode.shortLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                            )
                        }
                    }

                    SettingsSwitchRow(
                        title = "Автоперевод при открытии видео",
                        checked = settings.autoTranslate,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(autoTranslate = v) } },
                    )
                    SettingsSwitchRow(
                        title = "Показывать субтитры поверх плеера",
                        checked = settings.showSubtitlesOverlay,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showSubtitlesOverlay = v) } },
                    )
                    SettingsSwitchRow(
                        title = "Двуязычные субтитры (оригинал снизу)",
                        checked = settings.showBilingualSubtitles,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showBilingualSubtitles = v) } },
                    )
                    SettingsSwitchRow(
                        title = "Тёмная тема оформления",
                        checked = settings.darkTheme,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(darkTheme = v) } },
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Громкость оригинала при озвучке", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${settings.duckingVolumePercent}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        Slider(
                            value = settings.duckingVolumePercent.toFloat(),
                            onValueChange = { v -> onUpdateSettings { it.copy(duckingVolumePercent = v.toInt()) } },
                            valueRange = 0f..100f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.secondary,
                                activeTrackColor = MaterialTheme.colorScheme.secondary,
                            ),
                        )
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Скорость речи TTS", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                String.format(Locale.US, "%.2fx", settings.speechRate),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        Slider(
                            value = settings.speechRate,
                            onValueChange = { v -> onUpdateSettings { it.copy(speechRate = v) } },
                            valueRange = 0.7f..1.8f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.secondary,
                                activeTrackColor = MaterialTheme.colorScheme.secondary,
                            ),
                        )
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Размер субтитров", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${settings.subtitleFontSizeSp} sp",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        Slider(
                            value = settings.subtitleFontSizeSp.toFloat(),
                            onValueChange = { v -> onUpdateSettings { it.copy(subtitleFontSizeSp = v.toInt()) } },
                            valueRange = 12f..24f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.secondary,
                                activeTrackColor = MaterialTheme.colorScheme.secondary,
                            ),
                        )
                    }
                }
            }

            // Cache Management
            item {
                SettingsSectionCard(
                    title = "Локальный кэш переводов",
                    icon = Icons.Rounded.DeleteSweep,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Сохранено переводов: $cachedCount",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "Повторный просмотр не тратит лимит API",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = onClearCache,
                            enabled = cachedCount > 0,
                            modifier = Modifier.testTag("settings_clear_cache_btn"),
                        ) {
                            Text("Очистить")
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
