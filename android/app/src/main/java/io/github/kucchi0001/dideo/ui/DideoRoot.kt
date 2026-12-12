package io.github.kucchi0001.dideo.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.kucchi0001.dideo.DideoApp
import io.github.kucchi0001.dideo.ui.connect.ConnectionScreen

/**
 * 顶层导航：只有「连接」和「主界面」两态。
 *
 * 主界面内部再分 播放 / 仓库 / 设置 三个 Tab（见 StreamShell）。
 */
@Composable
fun DideoRoot() {
    val context = LocalContext.current
    val store = remember { (context.applicationContext as DideoApp).serverStore }
    var connectedTo by rememberSaveable { mutableStateOf<String?>(null) }

    val target = connectedTo
    if (target == null) {
        ConnectionScreen(onConnected = { baseUrl -> connectedTo = baseUrl })
    } else {
        StreamShell(
            baseUrl = target,
            onDisconnect = {
                store.clear()
                connectedTo = null
            },
        )
    }
}