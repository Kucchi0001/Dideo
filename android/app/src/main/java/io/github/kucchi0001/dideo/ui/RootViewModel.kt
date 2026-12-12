package io.github.kucchi0001.dideo.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kucchi0001.dideo.DideoApp
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RootViewModel(app: Application) : AndroidViewModel(app) {

    private val store = (app as DideoApp).serverStore

    /** 启动时读一次，之后跟随 DataStore 变化 */
    val savedServer: String? = run {
        var value: String? = null
        viewModelScope.launch {
            store.baseUrl.collect { value = it }
        }
        value
    }

    /** 给将来的界面订阅用 */
    val serverFlow = store.baseUrl.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null,
    )
}
