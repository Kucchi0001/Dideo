package io.github.kucchi0001.dideo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.prefsStore: DataStore<Preferences> by preferencesDataStore(name = "dideo_prefs")

/**
 * 播放偏好。
 *
 * 只放三个真正影响行为的开关，和 Web 版设置页对齐（其余管理类设置留在 Web 端）。
 * 全部走 DataStore，不阻塞主线程。
 */
data class PlaybackPrefs(
    val mutedByDefault: Boolean = true,
    val preloadCount: Int = 2,
    val autoplay: Boolean = true,
)

class PrefsStore(private val context: Context) {

    private object Keys {
        val Muted = booleanPreferencesKey("playback.muted")
        val Preload = intPreferencesKey("playback.preload")
        val Autoplay = booleanPreferencesKey("playback.autoplay")
    }

    val prefs: Flow<PlaybackPrefs> = context.prefsStore.data.map { p ->
        PlaybackPrefs(
            mutedByDefault = p[Keys.Muted] ?: true,
            preloadCount = (p[Keys.Preload] ?: 2).coerceIn(0, 2),
            autoplay = p[Keys.Autoplay] ?: true,
        )
    }


    suspend fun setMutedByDefault(value: Boolean) {
        context.prefsStore.edit { it[Keys.Muted] = value }
    }

    suspend fun setPreloadCount(value: Int) {
        context.prefsStore.edit { it[Keys.Preload] = value.coerceIn(0, 2) }
    }

    suspend fun setAutoplay(value: Boolean) {
        context.prefsStore.edit { it[Keys.Autoplay] = value }
    }

}
