@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.pschmitt.tagesschau

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.scheduler.Scheduler
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.time.OffsetDateTime
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Offline editions: one cache for downloads, read by playback too, so a downloaded edition plays
 * without network. Each download carries its edition (id, air time) as JSON in its request data.
 */
object Downloads {
    private const val CHANNEL = "downloads"
    private var manager: DownloadManager? = null
    private var cache: SimpleCache? = null
    private var database: StandaloneDatabaseProvider? = null

    @Synchronized
    private fun database(context: Context): StandaloneDatabaseProvider =
        database ?: StandaloneDatabaseProvider(context.applicationContext).also { database = it }

    @Synchronized
    fun cache(context: Context): SimpleCache =
        cache
            ?: SimpleCache(
                    File(context.applicationContext.filesDir, "downloads"),
                    NoOpCacheEvictor(),
                    database(context),
                )
                .also { cache = it }

    private fun http() =
        DefaultHttpDataSource.Factory()
            .setUserAgent("tagesschau-android/${BuildConfig.VERSION_NAME}")
            .setAllowCrossProtocolRedirects(true)

    /** Plays from the download cache when an edition is there, else from the network. */
    fun dataSourceFactory(context: Context): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache(context))
            // DefaultDataSource: http(s) and the saved subtitle files.
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(context, http()))
            .setCacheWriteDataSinkFactory(null)

    @Synchronized
    fun manager(context: Context): DownloadManager =
        manager
            ?: DownloadManager(
                    context.applicationContext,
                    database(context),
                    cache(context),
                    http(),
                    Executors.newFixedThreadPool(2),
                )
                .apply {
                    maxParallelDownloads = 2
                    // A new DownloadManager starts paused and only DownloadService resumes it, so
                    // downloads queued without the service (the background worker) never ran.
                    resumeDownloads()
                }
                .also {
                    manager = it
                    watchConditions(context)
                }

    /** The edition's file in the download quality setting. */
    private fun downloadUrl(context: Context, e: Edition): String =
        e.url.replace(
            Regex("""\.web[a-z]+\.h264\.mp4$"""),
            ".${Settings(context).downloadQuality}.h264.mp4",
        )

    /** [auto] downloads follow the network and charging settings, see [applyConditions]. */
    private fun request(context: Context, e: Edition, auto: Boolean): DownloadRequest {
        val url = downloadUrl(context, e)
        val data = JSONObject().put("id", e.id).put("date", e.date.toString()).put("url", url)
        if (auto) data.put("auto", true)
        return DownloadRequest.Builder(e.id, url.toUri())
            .setData(data.toString().toByteArray())
            .build()
    }

    /** Editions the user deleted, with the time: automatic downloads leave them alone. */
    private fun removedPrefs(context: Context) =
        context.getSharedPreferences("removed-downloads", Context.MODE_PRIVATE)

    private fun removed(context: Context): Set<String> {
        val prefs = removedPrefs(context)
        val all = prefs.all.mapNotNull { (id, at) -> (at as? Long)?.let { id to it } }.toMap()
        val recent = AutoDownloadRules.recentRemovals(all, System.currentTimeMillis())
        if (recent.size < all.size) prefs.edit { (all.keys - recent.keys).forEach(::remove) }
        return recent.keys
    }

    /** Starts a download the user asked for. */
    fun start(context: Context, e: Edition) {
        removedPrefs(context).edit { remove(e.id) }
        add(context, e, auto = false)
    }

    /** Starts a download through the service (with its progress notification); foreground only. */
    private fun add(context: Context, e: Edition, auto: Boolean) {
        Subtitles.save(context, e.id)
        DownloadService.sendAddDownload(
            context,
            TagesschauDownloadService::class.java,
            request(context, e, auto),
            false,
        )
    }

    /**
     * Runs queued or interrupted downloads through the service (progress notification, survives the
     * app going to the background); foreground only.
     */
    fun resumePending(context: Context) {
        val pending =
            all(context).values.any {
                it.state == Download.STATE_QUEUED ||
                    it.state == Download.STATE_DOWNLOADING ||
                    it.state == Download.STATE_RESTARTING
            }
        if (pending) DownloadService.start(context, TagesschauDownloadService::class.java)
    }

    /** The downloaded file's URI when the edition is completely downloaded. */
    fun completedUri(context: Context, id: String): String? =
        runCatching { manager(context).downloadIndex.getDownload(id) }
            .getOrNull()
            ?.takeIf { it.state == Download.STATE_COMPLETED }
            ?.request
            ?.uri
            ?.toString()

    /** Whether automatic downloads may run on the current network. */
    fun autoAllowed(context: Context): Boolean {
        if (Settings(context).autoDownload == AutoDownload.OFF) return false
        return autoMayRun(context)
    }

    private fun autoMayRun(context: Context): Boolean {
        val settings = Settings(context)
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        return AutoDownloadRules.mayRun(
            mode = settings.autoDownload,
            chargingOnly = settings.autoDownloadCharging,
            online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            unmetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true,
            charging = context.getSystemService(BatteryManager::class.java).isCharging,
        )
    }

    /**
     * Holds automatic downloads while the network or the charger does not match the settings and
     * lets them go on once it does. Downloads the user started run on any network.
     */
    fun applyConditions(context: Context) {
        val mayRun = autoMayRun(context)
        all(context).values.filter(::automatic).forEach { d ->
            val id = d.request.id
            when (d.state) {
                Download.STATE_STOPPED ->
                    if (mayRun) manager(context).setStopReason(id, Download.STOP_REASON_NONE)
                Download.STATE_QUEUED,
                Download.STATE_DOWNLOADING ->
                    if (!mayRun) manager(context).setStopReason(id, STOP_REASON_CONDITIONS)
                else -> Unit
            }
        }
    }

    private fun automatic(d: Download): Boolean =
        runCatching { JSONObject(String(d.request.data)).optBoolean("auto") }.getOrDefault(false)

    /** Checks [applyConditions] whenever the network or the charger changes, while we run. */
    private fun watchConditions(context: Context) {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                private var unmetered: Boolean? = null

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    // Also called for every change of the signal strength.
                    val now = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    if (now == unmetered) return
                    unmetered = now
                    applyConditions(app)
                }

                override fun onLost(network: Network) {
                    unmetered = null
                }
            }
        runCatching {
                app.getSystemService(ConnectivityManager::class.java)
                    .registerDefaultNetworkCallback(callback, main)
            }
            .onFailure { android.util.Log.w("Downloads", "cannot watch the network", it) }
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) = applyConditions(app)
            },
            IntentFilter().apply {
                addAction(BatteryManager.ACTION_CHARGING)
                addAction(BatteryManager.ACTION_DISCHARGING)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /**
     * Adds downloads for the editions within the retention period that are not there yet, except
     * those the user deleted; failed ones are tried again. With [viaService] (app in the
     * foreground) through the download service; otherwise directly on the download manager, which
     * needs no service start (call on the main thread).
     */
    fun autoAdd(context: Context, editions: List<Edition>, viaService: Boolean): Int {
        val cutoff = OffsetDateTime.now().minusHours(Settings(context).retentionHours.toLong())
        val have = all(context).filterValues { it.state != Download.STATE_FAILED }.keys
        val missing = AutoDownloadRules.missing(editions, cutoff, have, removed(context))
        missing.forEach { e ->
            if (viaService) add(context, e, auto = true)
            else {
                Subtitles.save(context, e.id)
                manager(context).addDownload(request(context, e, auto = true))
            }
        }
        return missing.size
    }

    fun scheduleAutoDownload(context: Context) {
        val mode = Settings(context).autoDownload
        val wm = WorkManager.getInstance(context)
        if (mode == AutoDownload.OFF) {
            wm.cancelUniqueWork("auto-download")
            return
        }
        val request =
            PeriodicWorkRequestBuilder<AutoDownloadWorker>(1, TimeUnit.HOURS)
                .setConstraints(constraints(context))
                .build()
        wm.enqueueUniquePeriodicWork("auto-download", ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Downloads new editions as soon as the settings allow, not only at the next hourly run. */
    fun autoDownloadSoon(context: Context) {
        if (Settings(context).autoDownload == AutoDownload.OFF) return
        val request =
            OneTimeWorkRequestBuilder<AutoDownloadWorker>()
                .setConstraints(constraints(context))
                .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("auto-download-soon", ExistingWorkPolicy.REPLACE, request)
    }

    private fun constraints(context: Context): Constraints {
        val settings = Settings(context)
        return Constraints.Builder()
            .setRequiredNetworkType(
                if (settings.autoDownload == AutoDownload.WIFI) NetworkType.UNMETERED
                else NetworkType.CONNECTED
            )
            .setRequiresStorageNotLow(true)
            .setRequiresCharging(settings.autoDownloadCharging)
            .build()
    }

    /** Deletes a download for the user; automatic downloads do not fetch it again. */
    fun remove(context: Context, id: String) {
        removedPrefs(context).edit { putLong(id, System.currentTimeMillis()) }
        Subtitles.delete(context, id)
        DownloadService.sendRemoveDownload(
            context,
            TagesschauDownloadService::class.java,
            id,
            false,
        )
    }

    fun edition(download: Download): Edition? =
        runCatching {
                val j = JSONObject(String(download.request.data))
                Edition(
                    j.getString("id"),
                    OffsetDateTime.parse(j.getString("date")),
                    j.getString("url"),
                )
            }
            .getOrNull()

    /** All downloads, by edition id. Reads the index, so it works from any thread. */
    fun all(context: Context): Map<String, Download> {
        val out = mutableMapOf<String, Download>()
        manager(context).downloadIndex.getDownloads().use { c ->
            while (c.moveToNext()) out[c.download.request.id] = c.download
        }
        return out
    }

    /** Completed downloads as editions, newest first, for offline use. */
    fun downloaded(context: Context): List<Edition> =
        all(context)
            .values
            .filter { it.state == Download.STATE_COMPLETED }
            .mapNotNull(::edition)
            .sortedByDescending { it.date }

    /**
     * Deletes downloads of editions older than the retention period. Talks to the download manager
     * directly (no service start, so it works in the background); call it on the main thread.
     */
    fun prune(context: Context) {
        val cutoff = OffsetDateTime.now().minusHours(Settings(context).retentionHours.toLong())
        val manager = manager(context)
        all(context).values.forEach { d ->
            val e = edition(d)
            if (e == null || e.date.isBefore(cutoff)) {
                Subtitles.delete(context, d.request.id)
                manager.removeDownload(d.request.id)
            }
        }
        // Subtitle files whose download is gone (removed, or never started).
        val kept = all(context).filterValues { edition(it)?.date?.isBefore(cutoff) == false }.keys
        Subtitles.dir(context).listFiles()?.forEach { f ->
            if (f.name.substringBefore(".vtt") !in kept) f.delete()
        }
    }

    fun scheduleRetention(context: Context) {
        val request = PeriodicWorkRequestBuilder<RetentionWorker>(6, TimeUnit.HOURS).build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork("retention", ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun notification(
        context: Context,
        downloads: List<Download>,
        notMet: Int,
    ): Notification =
        DownloadNotificationHelper(context, CHANNEL)
            .buildProgressNotification(
                context,
                R.drawable.ic_tagesschau,
                null,
                null,
                downloads,
                notMet,
            )

    const val CHANNEL_ID = CHANNEL

    /** Held until the network and the charger match the settings (any value but 0). */
    private const val STOP_REASON_CONDITIONS = 1
}

class TagesschauDownloadService :
    DownloadService(
        1,
        DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
        Downloads.CHANNEL_ID,
        R.string.downloads_channel,
        0,
    ) {
    override fun getDownloadManager(): DownloadManager = Downloads.manager(this)

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: @Requirements.RequirementFlags Int,
    ): Notification = Downloads.notification(this, downloads, notMetRequirements)
}

/**
 * Downloads new editions in the background (see [Downloads.autoAdd]) and stays alive while they
 * run, up to nine minutes; unfinished downloads continue on the next run or app start.
 */
class AutoDownloadWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (Settings(ctx).autoDownload == AutoDownload.OFF) return Result.success()
        if (!Downloads.autoAllowed(ctx)) return Result.success()
        val listing =
            runCatching { Api(Settings(ctx).serverUrl).listing() }
                .getOrElse {
                    return Result.retry()
                }
        withContext(Dispatchers.Main) {
            Downloads.prune(ctx)
            Downloads.applyConditions(ctx)
            Downloads.autoAdd(ctx, listing.editions, viaService = false)
        }
        val deadline = System.currentTimeMillis() + 9 * 60_000
        while (System.currentTimeMillis() < deadline) {
            val busy =
                withContext(Dispatchers.Main) {
                    Downloads.manager(ctx).currentDownloads.any {
                        it.state != Download.STATE_STOPPED
                    }
                }
            if (!busy) break
            delay(5_000)
        }
        return Result.success()
    }
}

/** Deletes old downloads every few hours, see [Downloads.prune]. */
class RetentionWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        withContext(Dispatchers.Main) { Downloads.prune(applicationContext) }
        return Result.success()
    }
}
