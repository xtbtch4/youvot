package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppSettings
import com.example.model.TargetLanguage
import com.example.model.TranslationProvider
import com.example.model.VoiceMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "newtube_vot_settings")

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val PROVIDER = stringPreferencesKey("provider")
        val VOICE_MODE = stringPreferencesKey("voice_mode")
        val CUSTOM_API_KEY = stringPreferencesKey("custom_api_key")
        val YANDEX_FOLDER_ID = stringPreferencesKey("yandex_folder_id")
        val CUSTOM_API_ENDPOINT = stringPreferencesKey("custom_api_endpoint")
        val VOT_WORKER_URL = stringPreferencesKey("vot_worker_url")
        val AUTO_TRANSLATE = booleanPreferencesKey("auto_translate")
        val SHOW_SUBTITLES = booleanPreferencesKey("show_subtitles")
        val SHOW_BILINGUAL = booleanPreferencesKey("show_bilingual")
        val DUCKING_VOLUME = intPreferencesKey("ducking_volume")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SUBTITLE_FONT_SIZE = intPreferencesKey("subtitle_font_size")
        val TRENDING_REGION = stringPreferencesKey("trending_region")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            targetLanguage = TargetLanguage.fromCode(prefs[Keys.TARGET_LANG] ?: "ru"),
            provider = TranslationProvider.fromId(prefs[Keys.PROVIDER] ?: "auto"),
            voiceMode = VoiceMode.fromId(prefs[Keys.VOICE_MODE] ?: "vot_tts"),
            customApiKey = prefs[Keys.CUSTOM_API_KEY].orEmpty(),
            yandexFolderId = prefs[Keys.YANDEX_FOLDER_ID].orEmpty(),
            customApiEndpoint = prefs[Keys.CUSTOM_API_ENDPOINT].orEmpty(),
            votWorkerUrl = prefs[Keys.VOT_WORKER_URL].orEmpty(),
            autoTranslate = prefs[Keys.AUTO_TRANSLATE] ?: true,
            showSubtitlesOverlay = prefs[Keys.SHOW_SUBTITLES] ?: true,
            showBilingualSubtitles = prefs[Keys.SHOW_BILINGUAL] ?: false,
            duckingVolumePercent = (prefs[Keys.DUCKING_VOLUME] ?: 20).coerceIn(0, 100),
            speechRate = (prefs[Keys.SPEECH_RATE] ?: 1.05f).coerceIn(0.7f, 1.8f),
            subtitleFontSizeSp = (prefs[Keys.SUBTITLE_FONT_SIZE] ?: 15).coerceIn(12, 24),
            trendingRegion = prefs[Keys.TRENDING_REGION] ?: "US",
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = AppSettings(
                targetLanguage = TargetLanguage.fromCode(prefs[Keys.TARGET_LANG] ?: "ru"),
                provider = TranslationProvider.fromId(prefs[Keys.PROVIDER] ?: "auto"),
                voiceMode = VoiceMode.fromId(prefs[Keys.VOICE_MODE] ?: "vot_tts"),
                customApiKey = prefs[Keys.CUSTOM_API_KEY].orEmpty(),
                yandexFolderId = prefs[Keys.YANDEX_FOLDER_ID].orEmpty(),
                customApiEndpoint = prefs[Keys.CUSTOM_API_ENDPOINT].orEmpty(),
                votWorkerUrl = prefs[Keys.VOT_WORKER_URL].orEmpty(),
                autoTranslate = prefs[Keys.AUTO_TRANSLATE] ?: true,
                showSubtitlesOverlay = prefs[Keys.SHOW_SUBTITLES] ?: true,
                showBilingualSubtitles = prefs[Keys.SHOW_BILINGUAL] ?: false,
                duckingVolumePercent = prefs[Keys.DUCKING_VOLUME] ?: 20,
                speechRate = prefs[Keys.SPEECH_RATE] ?: 1.05f,
                subtitleFontSizeSp = prefs[Keys.SUBTITLE_FONT_SIZE] ?: 15,
                trendingRegion = prefs[Keys.TRENDING_REGION] ?: "US",
                darkTheme = prefs[Keys.DARK_THEME] ?: true,
            )
            val next = transform(current)
            prefs[Keys.TARGET_LANG] = next.targetLanguage.code
            prefs[Keys.PROVIDER] = next.provider.id
            prefs[Keys.VOICE_MODE] = next.voiceMode.id
            prefs[Keys.CUSTOM_API_KEY] = next.customApiKey.trim()
            prefs[Keys.YANDEX_FOLDER_ID] = next.yandexFolderId.trim()
            prefs[Keys.CUSTOM_API_ENDPOINT] = next.customApiEndpoint.trim()
            prefs[Keys.VOT_WORKER_URL] = next.votWorkerUrl.trim()
            prefs[Keys.AUTO_TRANSLATE] = next.autoTranslate
            prefs[Keys.SHOW_SUBTITLES] = next.showSubtitlesOverlay
            prefs[Keys.SHOW_BILINGUAL] = next.showBilingualSubtitles
            prefs[Keys.DUCKING_VOLUME] = next.duckingVolumePercent.coerceIn(0, 100)
            prefs[Keys.SPEECH_RATE] = next.speechRate.coerceIn(0.7f, 1.8f)
            prefs[Keys.SUBTITLE_FONT_SIZE] = next.subtitleFontSizeSp.coerceIn(12, 24)
            prefs[Keys.TRENDING_REGION] = next.trendingRegion
            prefs[Keys.DARK_THEME] = next.darkTheme
        }
    }
}
