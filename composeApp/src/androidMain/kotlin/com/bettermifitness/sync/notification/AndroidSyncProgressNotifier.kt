package com.bettermifitness.sync.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.bettermifitness.sync.shared.R
import com.bettermifitness.sync.sync.SyncProgressNotifier
import io.github.d4viddf.hyperisland_kit.HyperIslandNotification
import io.github.d4viddf.hyperisland_kit.HyperPicture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AndroidSyncProgressNotifier(private val context: Context) : SyncProgressNotifier {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var dismissJob: Job? = null

    private val iconId: Int by lazy {
        @Suppress("DiscouragedApi") // The icon lives in the application, not this Android library.
        val appIcon = context.resources.getIdentifier("ic_sync_notification", "drawable", context.packageName)
        if (appIcon != 0) appIcon else android.R.drawable.ic_popup_sync
    }

    private val launchApp: PendingIntent? by lazy {
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { pendingIntent(0, it) }
    }
    private val launchPanel: PendingIntent by lazy {
        val intent = Intent(context, SyncIslandActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        pendingIntent(1, intent)
    }

    init {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.island_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.island_channel_description)
            enableVibration(false)
            setSound(null, null)
            setShowBadge(false)
        }
        manager?.createNotificationChannel(channel)
    }

    @Synchronized
    override fun onSyncStarted(total: Int) {
        dismissJob?.cancel()
        context.syncIslandPreferences().edit().remove(LAST_RESULT).apply()
        publish(IslandProgress.start(total))
    }

    @Synchronized
    override fun onProgress(done: Int, total: Int, currentMetricName: String) {
        val current = mutableProgress.value ?: return
        if (current.total != total) return
        val next = current.advance(done, currentMetricName)
        if (next != current) publish(next)
    }

    @Synchronized
    override fun onSyncFinished(success: Boolean, message: String?) {
        val current = mutableProgress.value ?: return
        if (current.result != null) return
        val finished = current.finish(success)
        context.syncIslandPreferences().edit().putBoolean(LAST_RESULT, success).apply()
        publish(finished)
        if (success) {
            dismissJob = scope.launch {
                delay(AUTO_DISMISS_DELAY_MS)
                synchronized(this@AndroidSyncProgressNotifier) {
                    if (mutableProgress.value === finished) manager?.cancel(NOTIFICATION_ID)
                }
            }
        }
    }

    private fun pendingIntent(requestCode: Int, intent: Intent): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun publish(progress: IslandProgress) {
        mutableProgress.value = progress
        if (!canPost()) return
        val text = progress.displayText(context)
        val running = progress.result == null
        val title = context.getString(R.string.island_title)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(iconId)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(launchApp)
            .setOngoing(running)
            .setAutoCancel(!running)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(if (running) NotificationCompat.CATEGORY_PROGRESS else NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        if (running) builder.setProgress(progress.total, progress.done, progress.total == 0)
        attachIsland(builder, progress, title, text)
        try {
            manager?.notify(NOTIFICATION_ID, builder.build())
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not post sync progress", e)
        }
    }

    private fun canPost(): Boolean = manager?.areNotificationsEnabled() == true && (
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )

    private fun attachIsland(builder: NotificationCompat.Builder, progress: IslandProgress, title: String, text: String) {
        try {
            // Keep the notification ID, business name and ticker fixed across the run;
            // do not request another floating presentation while publishing progress.
            val island = HyperIslandNotification.Builder(context, "sync_progress", title)
                .setEnableFloat(false)
                .setIslandFirstFloat(false)
                .setSmallWindowTarget(SyncIslandActivity::class.java.name)
                .setIslandConfig(dismissible = true, needCloseAnimation = true)
                .addPicture(HyperPicture(PIC_KEY_SYNC, Icon.createWithResource(context, iconId)))
                .setBaseInfo(title = title, content = text, pictureKey = PIC_KEY_SYNC)
                .setSmallIslandCircularProgress(PIC_KEY_SYNC, progress.percent, BRAND_ORANGE_HEX)
                .setBigIslandProgressCircle(PIC_KEY_SYNC, title, progress.percent, BRAND_ORANGE_HEX)
            val assets = island.buildResourceBundle()
            if (assets.isEmpty) return // Toolkit rejected this device or focus permission.
            builder.addExtras(assets)
            builder.extras.putString("miui.focus.param", island.buildJsonParam())
            builder.setContentIntent(launchPanel)
        } catch (e: RuntimeException) {
            Log.d(TAG, "Using standard sync notification", e)
        }
    }

    companion object {
        private const val TAG = "SyncNotification"
        const val CHANNEL_ID = "sync_progress_v5"
        const val NOTIFICATION_ID = 2001
        private const val AUTO_DISMISS_DELAY_MS = 8000L
        private const val BRAND_ORANGE_HEX = "#FF6B35"
        private const val PIC_KEY_SYNC = "sync_icon"
        private const val LAST_RESULT = "last_result"
        private val mutableProgress = MutableStateFlow<IslandProgress?>(null)
        internal val progress = mutableProgress.asStateFlow()

        internal fun lastResult(context: Context): IslandProgress? {
            val preferences = context.syncIslandPreferences()
            return if (preferences.contains(LAST_RESULT)) {
                IslandProgress.start(1).finish(preferences.getBoolean(LAST_RESULT, false))
            } else null
        }
    }
}

private fun Context.syncIslandPreferences() = getSharedPreferences("sync_island", Context.MODE_PRIVATE)

internal fun IslandProgress.displayText(context: Context): String = when (result) {
    true -> context.getString(R.string.island_succeeded)
    false -> context.getString(R.string.island_failed)
    null -> if (metric.isBlank()) {
        context.getString(R.string.island_count, done, total)
    } else {
        context.getString(R.string.island_metric_count, metric, done, total)
    }
}
