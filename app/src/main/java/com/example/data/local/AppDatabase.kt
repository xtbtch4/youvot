package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.model.SubtitleCue
import com.example.model.VideoItem
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "video_records")
data class VideoRecordEntity(
    @PrimaryKey val id: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSec: Long,
    val viewCount: Long,
    val uploadedText: String,
    val isSaved: Boolean,
    val lastWatchedAt: Long,
) {
    fun toModel(): VideoItem = VideoItem(
        id = id,
        title = title,
        channelName = channelName,
        thumbnailUrl = thumbnailUrl,
        durationSec = durationSec,
        viewCount = viewCount,
        uploadedText = uploadedText,
        isSaved = isSaved,
        lastWatchedAt = lastWatchedAt,
    )
}

@Entity(tableName = "cached_translations", primaryKeys = ["videoId", "targetLang"])
data class CachedTranslationEntity(
    val videoId: String,
    val targetLang: String,
    val providerName: String,
    val cuesJson: String,
    val votAudioUrl: String?,
    val updatedAt: Long,
)

@Dao
interface VideoDao {
    @Query("SELECT * FROM video_records WHERE lastWatchedAt > 0 ORDER BY lastWatchedAt DESC LIMIT 60")
    fun observeHistory(): Flow<List<VideoRecordEntity>>

    @Query("SELECT * FROM video_records WHERE isSaved = 1 ORDER BY lastWatchedAt DESC")
    fun observeSaved(): Flow<List<VideoRecordEntity>>

    @Query("SELECT * FROM video_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): VideoRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VideoRecordEntity)

    @Query("UPDATE video_records SET isSaved = :saved WHERE id = :id")
    suspend fun updateSaved(id: String, saved: Boolean)

    @Query("DELETE FROM video_records WHERE id = :id AND isSaved = 0")
    suspend fun removeFromHistoryIfNotSaved(id: String)

    @Query("UPDATE video_records SET lastWatchedAt = 0 WHERE isSaved = 1")
    suspend fun clearHistoryKeepSaved()

    @Query("DELETE FROM video_records WHERE isSaved = 0")
    suspend fun deleteUnsavedHistory()

    @Query("SELECT * FROM cached_translations WHERE videoId = :videoId AND targetLang = :targetLang LIMIT 1")
    suspend fun getCachedTranslation(videoId: String, targetLang: String): CachedTranslationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCachedTranslation(entity: CachedTranslationEntity)

    @Query("SELECT COUNT(*) FROM cached_translations")
    fun observeCachedTranslationCount(): Flow<Int>

    @Query("DELETE FROM cached_translations")
    suspend fun clearTranslationCache()
}

@Database(
    entities = [VideoRecordEntity::class, CachedTranslationEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "newtube_vot.db",
                ).build().also { INSTANCE = it }
            }
    }
}

object SubtitleCacheSerializer {
    fun encode(cues: List<SubtitleCue>): String {
        val arr = JSONArray()
        for (cue in cues) {
            arr.put(
                JSONObject().apply {
                    put("i", cue.index)
                    put("s", cue.startMs)
                    put("e", cue.endMs)
                    put("o", cue.originalText)
                    put("t", cue.translatedText)
                }
            )
        }
        return arr.toString()
    }

    fun decode(json: String): List<SubtitleCue> {
        return try {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                SubtitleCue(
                    index = obj.optInt("i", i),
                    startMs = obj.optLong("s", 0L),
                    endMs = obj.optLong("e", 0L),
                    originalText = obj.optString("o", ""),
                    translatedText = obj.optString("t", ""),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
