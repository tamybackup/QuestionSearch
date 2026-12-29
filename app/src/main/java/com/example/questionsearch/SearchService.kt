package com.example.questionsearch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SearchService : Service() {
    companion object {
        const val ACTION_START = "com.example.questionsearch.action.START"
        const val ACTION_STOP = "com.example.questionsearch.action.STOP"
        const val ACTION_SEARCH_TEXT = "com.example.questionsearch.action.SEARCH_TEXT"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_TEXT = "extra_text"
        private const val NOTIFICATION_ID = 100
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private val matcher by lazy { LocalQuestionMatcher(this) }
    private val localOcr by lazy { LocalOcr(this) }
    private var overlay: OverlayController? = null
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var searchJob: Job? = null
    private var searching = false
    private var lastNormalizedText = ""
    private var destroyed = false
    // 当前模式：true=识屏搜题，false=文本搜题
    private var screenMode = true
    private var textQueryJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SEARCH_TEXT -> {
                screenMode = false
                startForegroundWithNotification()
                ensureOverlay()
                overlay?.showIcon()
                overlay?.showTextSearchPanel()
                Toast.makeText(this, "点击悬浮按钮，在输入框输入题目实时搜题", Toast.LENGTH_SHORT).show()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val resultData = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultData == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                screenMode = true
                startForegroundWithNotification()
                try {
                    startProjection(resultCode, resultData)
                    ensureOverlay()
                    overlay?.showIcon()
                    Toast.makeText(this, "点击悬浮“搜题”按钮开始识别", Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    Toast.makeText(this, "启动识屏失败：${error.message}", Toast.LENGTH_LONG).show()
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureOverlay() {
        if (overlay == null) {
            overlay = OverlayController(
                this,
                windowManager,
                onToggleSearch = { toggleSearching() },
                onClose = { stopSelf() },
                onTextQuery = { query -> onTextQuery(query) },
                onPauseResume = { togglePause() }
            )
        }
    }

    /** 菜单里的「暂停/继续」：在识屏模式下切换搜索状态。 */
    private fun togglePause() {
        if (!screenMode) return
        if (searching) pauseSearching("已暂停，点击「继续」恢复识别") else startSearching()
    }

    private fun onTextQuery(query: String) {
        Log.d("QuestionSearch", "onTextQuery 收到输入: 长度=${query.length}, 内容=$query")
        textQueryJob?.cancel()
        if (query.length < 2) {
            overlay?.update("输入题目以实时搜索", query, emptyList(), "请继续输入题干")
            return
        }
        textQueryJob = serviceScope.launch {
            overlay?.update("正在本地题库中查找…", query, emptyList())
            val results = matcher.search(query)
            Log.d("QuestionSearch", "matcher.search 返回 ${results.size} 条结果")
            overlay?.update("搜题结果 · ${results.size} 条", query, results)
        }
    }

    private fun startForegroundWithNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("local_search", getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        )
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopService = PendingIntent.getService(
            this,
            1,
            Intent(this, SearchService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, "local_search")
            .setSmallIcon(R.drawable.ic_search)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openApp)
            .addAction(0, "停止搜题", stopService)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            if (screenMode) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        releaseProjection()
        val metrics = resources.displayMetrics
        val reader = ImageReader.newInstance(metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 2)
        val manager = getSystemService(MediaProjectionManager::class.java)
        val mediaProjection = manager.getMediaProjection(resultCode, data)
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                if (!destroyed) {
                    serviceScope.launch {
                        pauseSearching("录屏已停止，请重新授权")
                        Toast.makeText(this@SearchService, "系统已停止录屏", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        mediaProjection.registerCallback(callback, null)
        imageReader = reader
        projection = mediaProjection
        projectionCallback = callback
        virtualDisplay = mediaProjection.createVirtualDisplay(
            "LocalQuestionSearch",
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            null
        )
    }

    private fun toggleSearching() {
        if (!screenMode) {
            // 文本搜题模式：点击悬浮按钮弹出/恢复带输入框的结果窗
            overlay?.showTextSearchPanel()
            return
        }
        // 识屏模式：圆形按钮只在结果窗最小化后显示，点击即恢复结果窗。
        // 若尚未开始搜索则启动；若已在搜索中则保持（避免误触发暂停清空结果）。
        overlay?.restorePanel()
        if (!searching) startSearching()
    }

    private fun startSearching() {
        if (projection == null || virtualDisplay == null) {
            Toast.makeText(this, "录屏已失效，请返回 App 重新开始", Toast.LENGTH_LONG).show()
            return
        }
        overlay?.showPanel()
        searchJob?.cancel()
        lastNormalizedText = ""
        searching = true
        overlay?.setSearching(true)
        overlay?.update("正在识别…", "", emptyList(), "正在等待第一帧屏幕内容")
        searchJob = serviceScope.launch { searchLoop() }
    }

    private fun pauseSearching(status: String) {
        searching = false
        searchJob?.cancel()
        searchJob = null
        overlay?.setSearching(false)
        overlay?.update(status, "", emptyList(), "点击“继续”或悬浮“搜题”按钮恢复识别")
    }

    private suspend fun searchLoop() {
        var emptyFrames = 0
        var hasShownResult = false
        while (serviceScope.isActive && searching) {
            try {
                val text = withContext(Dispatchers.Default) {
                    val bitmap = captureScreen()
                    if (bitmap == null) return@withContext ""
                    try {
                        localOcr.recognize(bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
                if (text.isBlank()) {
                    emptyFrames++
                    // 仅在从未识别出结果、且连续多帧空白时才提示"没有识别到文字"。
                    // 屏幕静止时 MediaProjection 可能返回空帧，不应清空已识别出的结果。
                    if (!hasShownResult && emptyFrames >= 3) {
                        overlay?.update(
                            "没有识别到文字",
                            "",
                            emptyList(),
                            "若页面为黑屏，说明该页面禁止录屏，请改用文字或本地图片搜题"
                        )
                    }
                } else {
                    emptyFrames = 0
                    val normalized = TextNormalizer.normalize(text)
                    if (normalized != lastNormalizedText) {
                        lastNormalizedText = normalized
                        // 检索期间保留旧结果，仅更新状态文字，避免列表被清空造成的闪烁。
                        overlay?.updateStatusOnly("正在本地题库中查找…")
                        val results = matcher.search(text)
                        if (normalized == lastNormalizedText) {
                            hasShownResult = true
                            overlay?.update("搜题结果 · ${results.size} 条", text, results)
                        }
                    } else {
                        // 屏幕内容没有变化时不重复检索，也不重建结果列表，避免耗电和滚动位置跳动。
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                overlay?.update("识别暂时失败", "", emptyList(), error.message ?: "请稍后重试")
            }
            delay(1500)
        }
    }

    private fun captureScreen(): Bitmap? {
        val reader = imageReader ?: return null
        val image = reader.acquireLatestImage() ?: return null
        try {
            val plane = image.planes.firstOrNull() ?: return null
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val fullBitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            fullBitmap.copyPixelsFromBuffer(plane.buffer)
            if (rowPadding == 0) return fullBitmap
            val cropped = Bitmap.createBitmap(fullBitmap, 0, 0, image.width, image.height)
            fullBitmap.recycle()
            return cropped
        } finally {
            image.close()
        }
    }

    private fun releaseProjection() {
        searchJob?.cancel()
        searchJob = null
        searching = false
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        projectionCallback?.let { callback -> projection?.unregisterCallback(callback) }
        projectionCallback = null
        projection?.stop()
        projection = null
    }

    override fun onDestroy() {
        destroyed = true
        releaseProjection()
        overlay?.removeAll()
        overlay = null
        localOcr.close()
        serviceScope.cancel()
        super.onDestroy()
    }
}
