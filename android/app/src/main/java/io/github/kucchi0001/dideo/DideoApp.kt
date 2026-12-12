package io.github.kucchi0001.dideo

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import io.github.kucchi0001.dideo.data.PrefsStore
import io.github.kucchi0001.dideo.data.ServerStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 手动持有依赖，不引 DI 框架。
 *
 * 这个 App 的依赖关系很浅（两个存储 + 一个网络客户端 + 几个 ViewModel），
 * Hilt 带来的编译期开销和模板代码不划算。
 */
class DideoApp : Application(), ImageLoaderFactory {

    /** 与进程同生命周期，仅用于不该随界面销毁的工作（如写入 DataStore） */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var serverStore: ServerStore
        private set

    lateinit var prefsStore: PrefsStore
        private set

    /** 由 ImageLoaderFactory 惰性创建，这里留个引用给 onTrimMemory 用 */
    private var imageLoaderRef: ImageLoader? = null

    override fun onCreate() {
        super.onCreate()
        serverStore = ServerStore(this, appScope)
        prefsStore = PrefsStore(this)
    }

    /**
     * Coil 的内存缓存策略。
     *
     * 默认是可用内存的 25%，对封面这种小图偏大 —— 仓库页一屏也就十几张
     * 3:4 的图，按 160dp 宽算单张不到 1 MB。这里压到 12%，配合磁盘缓存
     * 反而让滚回已看过的卡片更快，因为不必重新解码。
     */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.12)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            // 封面是服务端预生成的 webp，尺寸已经合适，不再额外缩放
            .respectCacheHeaders(false)
            .build()
            .also { imageLoaderRef = it }

    /**
     * 系统内存吃紧时主动放掉图片缓存。
     *
     * 不碰 ExoPlayer 的槽位 —— 那些由 preloadCount 控制，而且正在播的
     * 那一路不能被中途拿掉，否则用户手里的视频会突然黑屏。
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            imageLoaderRef?.memoryCache?.clear()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }
}
