package com.example.data.remote

import com.example.BuildConfig
import com.example.model.AppSettings
import com.example.model.DiagnosticResult
import com.example.model.SubtitleCue
import com.example.model.TargetLanguage
import com.example.model.TranslationProvider
import com.example.util.YouTubeUrlParser
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class TranslationRepository {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedIamToken: String? = null
    @Volatile
    private var cachedIamForOauth: String? = null
    @Volatile
    private var cachedIamExpiryMs: Long = 0L

    fun getConfiguredApiKey(settings: AppSettings = AppSettings()): String {
        val local = settings.customApiKey.trim()
        if (local.isNotEmpty()) return local
        return BuildConfig.TRANSLATION_API_KEY.trim()
    }

    fun isApiKeyConfigured(settings: AppSettings = AppSettings()): Boolean {
        val key = getConfiguredApiKey(settings)
        return key.isNotEmpty() &&
            !key.equals("MY_TRANSLATION_API_KEY", ignoreCase = true) &&
            !key.startsWith("REPLACE_", ignoreCase = true)
    }

    fun resolveProvider(settings: AppSettings, apiKey: String = getConfiguredApiKey(settings)): TranslationProvider {
        if (settings.provider != TranslationProvider.AUTO) return settings.provider
        return when {
            apiKey.startsWith("AQVN") || apiKey.startsWith("t1.") || apiKey.startsWith("y0_") -> TranslationProvider.YANDEX
            apiKey.endsWith(":fx") -> TranslationProvider.DEEPL
            apiKey.startsWith("AIza") -> TranslationProvider.GOOGLE
            apiKey.startsWith("sk-") -> TranslationProvider.OPENAI
            settings.customApiEndpoint.isNotBlank() -> TranslationProvider.LIBRE
            else -> TranslationProvider.YANDEX
        }
    }

    suspend fun testApiKey(settings: AppSettings): DiagnosticResult = withContext(Dispatchers.IO) {
        val key = getConfiguredApiKey(settings)
        val provider = resolveProvider(settings, key)
        if (!isApiKeyConfigured(settings)) {
            return@withContext DiagnosticResult(
                success = false,
                providerName = provider.title,
                message = "API-ключ не задан. Вставьте его прямо в поле выше в Настройках.",
            )
        }
        val start = System.currentTimeMillis()
        try {
            val translated = translateBatch(
                texts = listOf("Hello! Voice-over translation is working properly."),
                targetLang = settings.targetLanguage,
                provider = provider,
                apiKey = key,
                settings = settings,
            ).firstOrNull().orEmpty()
            val latency = System.currentTimeMillis() - start
            DiagnosticResult(
                success = translated.isNotBlank(),
                providerName = provider.title,
                message = if (translated.isNotBlank()) "Ответ API: «$translated»" else "Пустой ответ от сервера",
                latencyMs = latency,
            )
        } catch (t: Throwable) {
            DiagnosticResult(
                success = false,
                providerName = provider.title,
                message = t.message ?: "Ошибка соединения с сервером перевода",
                latencyMs = System.currentTimeMillis() - start,
            )
        }
    }

    suspend fun translateSingleText(
        text: String,
        settings: AppSettings,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext Result.success("")
        val key = getConfiguredApiKey(settings)
        if (!isApiKeyConfigured(settings)) {
            return@withContext Result.failure(
                IllegalStateException("Укажите API-ключ перевода в Настройках приложения")
            )
        }
        val provider = resolveProvider(settings, key)
        try {
            val result = translateBatch(listOf(text), settings.targetLanguage, provider, key, settings)
            Result.success(result.firstOrNull().orEmpty())
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun translateCues(
        cues: List<SubtitleCue>,
        settings: AppSettings,
        onProgress: (Float) -> Unit = {},
    ): Result<Pair<List<SubtitleCue>, String>> = withContext(Dispatchers.IO) {
        val key = getConfiguredApiKey(settings)
        if (!isApiKeyConfigured(settings)) {
            return@withContext Result.failure(
                IllegalStateException("Укажите API-ключ перевода в Настройках приложения.")
            )
        }
        val provider = resolveProvider(settings, key)
        val batchSize = when (provider) {
            TranslationProvider.OPENAI -> 20
            TranslationProvider.LIBRE -> 10
            else -> 25
        }
        val translatedAll = mutableListOf<SubtitleCue>()
        val total = cues.size.coerceAtLeast(1)

        try {
            for (chunkStart in cues.indices step batchSize) {
                val chunkEnd = (chunkStart + batchSize).coerceAtMost(cues.size)
                val chunk = cues.subList(chunkStart, chunkEnd)
                val texts = chunk.map { it.originalText }
                val translatedTexts = translateBatch(texts, settings.targetLanguage, provider, key, settings)
                chunk.forEachIndexed { idx, cue ->
                    val tr = translatedTexts.getOrNull(idx)?.trim().orEmpty()
                    translatedAll.add(cue.copy(translatedText = tr.ifEmpty { cue.originalText }))
                }
                onProgress(chunkEnd.toFloat() / total.toFloat())
            }
            Result.success(translatedAll to provider.title)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Queries an optional user-hosted VOT Worker proxy (JSON REST convention)
     * that returns a dubbed audio URL (`url` or `audioUrl`).
     */
    suspend fun requestVotWorkerAudio(
        videoId: String,
        targetLang: TargetLanguage,
        workerBaseUrl: String,
    ): String? = withContext(Dispatchers.IO) {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isEmpty() || !base.startsWith("https://")) return@withContext null

        val endpoint = if (base.endsWith("/translate")) base else "$base/video-translation/translate"
        val payload = JSONObject().apply {
            put("url", YouTubeUrlParser.watchUrl(videoId))
            put("responseLanguage", targetLang.code)
            put("targetLang", targetLang.code)
        }.toString()

        return@withContext try {
            val req = Request.Builder()
                .url(endpoint)
                .post(payload.toRequestBody(jsonMediaType))
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val audioUrl = json.optString("url")
                    .ifBlank { json.optString("audioUrl") }
                    .ifBlank { json.optString("audio_url") }
                audioUrl.takeIf { it.startsWith("https://") }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun translateBatch(
        texts: List<String>,
        targetLang: TargetLanguage,
        provider: TranslationProvider,
        apiKey: String,
        settings: AppSettings,
    ): List<String> = when (provider) {
        TranslationProvider.YANDEX -> translateYandex(texts, targetLang.code, apiKey, settings.yandexFolderId)
        TranslationProvider.GOOGLE -> translateGoogle(texts, targetLang.code, apiKey)
        TranslationProvider.DEEPL -> translateDeepL(texts, targetLang.code, apiKey)
        TranslationProvider.OPENAI -> translateOpenAi(texts, targetLang, apiKey, settings.customApiEndpoint)
        TranslationProvider.LIBRE -> translateLibre(texts, targetLang.code, apiKey, settings.customApiEndpoint)
        TranslationProvider.AUTO -> translateYandex(texts, targetLang.code, apiKey, settings.yandexFolderId)
    }

    private fun exchangeYandexOAuthForIam(oauthToken: String, forceRefresh: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (
            !forceRefresh &&
            cachedIamForOauth == oauthToken &&
            !cachedIamToken.isNullOrBlank() &&
            now < cachedIamExpiryMs
        ) {
            return cachedIamToken!!
        }
        val bodyJson = JSONObject().apply {
            put("yandexPassportOauthToken", oauthToken)
        }
        val req = Request.Builder()
            .url("https://iam.api.cloud.yandex.net/iam/v1/tokens")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Yandex IAM HTTP ${resp.code}: ${extractErrorMessage(raw)}")
            }
            val iamToken = JSONObject(raw).optString("iamToken")
            if (iamToken.isBlank()) {
                throw IllegalStateException("Не удалось получить IAM-токен от Yandex Cloud")
            }
            cachedIamToken = iamToken
            cachedIamForOauth = oauthToken
            // IAM tokens last 12h; refresh proactively after 10h
            cachedIamExpiryMs = now + TimeUnit.HOURS.toMillis(10)
            return iamToken
        }
    }

    private fun translateYandex(
        texts: List<String>,
        targetLang: String,
        apiKey: String,
        folderId: String,
        retryOn401: Boolean = true,
    ): List<String> {
        val isOauth = apiKey.startsWith("y0_")
        val isIam = apiKey.startsWith("t1.")
        if ((isOauth || isIam) && folderId.isBlank()) {
            throw IllegalStateException(
                "Для Yandex OAuth/IAM токена укажите Folder ID (идентификатор каталога Yandex Cloud) в Настройках."
            )
        }

        val authHeader = when {
            isOauth -> "Bearer ${exchangeYandexOAuthForIam(apiKey, forceRefresh = !retryOn401)}"
            isIam -> "Bearer $apiKey"
            else -> "Api-Key $apiKey"
        }

        val bodyJson = JSONObject().apply {
            put("targetLanguageCode", targetLang)
            put("texts", JSONArray(texts))
            if (folderId.isNotBlank()) put("folderId", folderId.trim())
        }
        val req = Request.Builder()
            .url("https://translate.api.cloud.yandex.net/translate/v2/translate")
            .header("Authorization", authHeader)
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401 && isOauth && retryOn401) {
                return translateYandex(texts, targetLang, apiKey, folderId, retryOn401 = false)
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Yandex Translate HTTP ${resp.code}: ${extractErrorMessage(raw)}")
            }
            val arr = JSONObject(raw).optJSONArray("translations") ?: JSONArray()
            return List(arr.length()) { i -> arr.getJSONObject(i).optString("text", "") }
        }
    }

    private fun translateGoogle(
        texts: List<String>,
        targetLang: String,
        apiKey: String,
    ): List<String> {
        val bodyJson = JSONObject().apply {
            put("q", JSONArray(texts))
            put("target", targetLang)
            put("format", "text")
        }
        val req = Request.Builder()
            .url("https://translation.googleapis.com/language/translate/v2?key=$apiKey")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Google Translate HTTP ${resp.code}: ${extractErrorMessage(raw)}")
            }
            val data = JSONObject(raw).optJSONObject("data")
            val arr = data?.optJSONArray("translations") ?: JSONArray()
            return List(arr.length()) { i -> arr.getJSONObject(i).optString("translatedText", "") }
        }
    }

    private fun translateDeepL(
        texts: List<String>,
        targetLang: String,
        apiKey: String,
    ): List<String> {
        val host = if (apiKey.endsWith(":fx")) {
            "https://api-free.deepl.com/v2/translate"
        } else {
            "https://api.deepl.com/v2/translate"
        }
        val bodyJson = JSONObject().apply {
            put("text", JSONArray(texts))
            put("target_lang", targetLang.uppercase())
        }
        val req = Request.Builder()
            .url(host)
            .header("Authorization", "DeepL-Auth-Key $apiKey")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("DeepL HTTP ${resp.code}: ${extractErrorMessage(raw)}")
            }
            val arr = JSONObject(raw).optJSONArray("translations") ?: JSONArray()
            return List(arr.length()) { i -> arr.getJSONObject(i).optString("text", "") }
        }
    }

    private fun translateOpenAi(
        texts: List<String>,
        targetLang: TargetLanguage,
        apiKey: String,
        customEndpoint: String,
    ): List<String> {
        val endpoint = customEndpoint.trim().ifEmpty {
            "https://api.openai.com/v1/chat/completions"
        }
        val payload = JSONObject().apply {
            put("model", "gpt-4o-mini")
            put("temperature", 0.1)
            put(
                "messages",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("role", "system")
                            put(
                                "content",
                                "Translate every item in the provided JSON array into ${targetLang.labelRu} (${targetLang.code}) for natural video voice-over. Return ONLY a JSON array of translated strings with the exact same length and order."
                            )
                        }
                    )
                    put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", JSONArray(texts).toString())
                        }
                    )
                }
            )
        }
        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("OpenAI API HTTP ${resp.code}: ${extractErrorMessage(raw)}")
            }
            val content = JSONObject(raw)
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content", "")
                .orEmpty()
                .trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val arr = JSONArray(content)
            return List(texts.size) { i -> arr.optString(i, texts[i]) }
        }
    }

    private fun translateLibre(
        texts: List<String>,
        targetLang: String,
        apiKey: String,
        customEndpoint: String,
    ): List<String> {
        val endpoint = customEndpoint.trim().ifEmpty {
            "https://libretranslate.com/translate"
        }
        if (!endpoint.startsWith("https://")) {
            throw IllegalStateException("Укажите корректный HTTPS URL для LibreTranslate в настройках")
        }
        return texts.map { text ->
            val payload = JSONObject().apply {
                put("q", text)
                put("source", "auto")
                put("target", targetLang)
                put("format", "text")
                if (apiKey.isNotBlank()) put("api_key", apiKey)
            }
            val req = Request.Builder()
                .url(endpoint)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("LibreTranslate HTTP ${resp.code}: ${extractErrorMessage(raw)}")
                }
                JSONObject(raw).optString("translatedText", text)
            }
        }
    }

    private fun extractErrorMessage(raw: String): String {
        return try {
            val json = JSONObject(raw)
            json.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: json.optString("message").takeIf { it.isNotBlank() }
                ?: json.optString("error").takeIf { it.isNotBlank() }
                ?: raw.take(140)
        } catch (_: Exception) {
            raw.take(140)
        }
    }
}
