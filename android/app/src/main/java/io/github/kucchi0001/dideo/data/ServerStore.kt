package io.github.kucchi0001.dideo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "dideo")

/**
 * 记住上次连接的服务器。
 *
 * 存的是完整 base URL（含端口），例如 `http://192.168.1.10:2400`。
 * 用 DataStore 而不是 SharedPreferences：写入是挂起函数，不会阻塞主线程，
 * 而且天然给 Flow，界面可以订阅变化。
 */
class ServerStore(
    private val context: Context,
    private val scope: CoroutineScope,
) {

    private object Keys {
        val BaseUrl = stringPreferencesKey("base_url")
        val DisplayName = stringPreferencesKey("display_name")
    }

    /** null 表示还没连过任何服务器 */
    val baseUrl: Flow<String?> = context.dataStore.data.map { it[Keys.BaseUrl] }
    val displayName: Flow<String?> = context.dataStore.data.map { it[Keys.DisplayName] }

    fun save(baseUrl: String, displayName: String?) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[Keys.BaseUrl] = baseUrl.trimEnd('/')
                if (displayName != null) prefs[Keys.DisplayName] = displayName
            }
        }
    }

    fun clear() {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs.remove(Keys.BaseUrl)
                prefs.remove(Keys.DisplayName)
            }
        }
    }
}
