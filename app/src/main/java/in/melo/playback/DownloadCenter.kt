/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import android.util.AtomicFile
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.*
import `in`.melo.MainActivity
import `in`.melo.R
import `in`.melo.data.*
import `in`.melo.data.diagnostics.DiagnosticLog
import `in`.melo.data.addons.AddonClient
import `in`.melo.data.addons.AddonMatcher
import `in`.melo.data.addons.AddonResolver
import `in`.melo.data.addons.AddonUris
import `in`.melo.data.addons.ResolvedStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.util.concurrent.Executors

data class DownloadedTrack(
    val track: Music, val isComplete: Boolean, val percent: Float,
    val bytes: Long = 0, val totalBytes: Long = 0, val failed: Boolean = false,
    val queued: Boolean = false, val paused: Boolean = false,
)

/** Persistent user requests share track files; a foreground service owns preparation and transfer. */
@UnstableApi
object DownloadCenter {
    private var cache: SimpleCache? = null
    private var manager: DownloadManager? = null
    private var app: Context? = null
    private var records = linkedMapOf<String, DownloadCollection>()
    private val failed = hashSetOf<String>()
    private val failures = hashMapOf<String, () -> Unit>()
    /** Tracks the user removed from Downloads: the cache no longer promotes them on its own. */
    private val denied = hashSetOf<String>()
    /** Cache-listed downloads: complete only while the recent cache keeps their one copy. */
    private val synthetic = hashSetOf<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow<Map<String, DownloadedTrack>>(emptyMap())
    val downloads = mutable.asStateFlow()
    private val mutableCollections = MutableStateFlow<Map<String, CollectionProgress>>(emptyMap())
    val collections = mutableCollections.asStateFlow()
    private val samples = ArrayDeque<Pair<Long, Long>>()
    private var speed = 0.0
    private var loaded = false
    private var migrateLegacy = false
    private var preparation: Pair<String, Job>? = null
    private var sweep: Job? = null
    private val mutableBytes = MutableStateFlow(0L)
    /** Bytes actually held by explicit downloads, refreshed once removals have been swept. */
    val storedBytes = mutableBytes.asStateFlow()

    @Synchronized fun cache(context: Context): SimpleCache = cache ?: SimpleCache(
        File(context.applicationContext.noBackupFilesDir, "offline-audio"), NoOpCacheEvictor(), AudioCache.database(context),
    ).also { cache = it }

    @Synchronized fun manager(context: Context): DownloadManager = manager ?: run {
        val application = context.applicationContext
        app = application
        if (!loaded) {
            val file = AtomicFile(File(application.noBackupFilesDir, "download-collections.json"))
            val stored = runCatching { file.openRead().bufferedReader().use { it.readText() } }.getOrNull()
            migrateLegacy = stored == null
            records = runCatching { decodeDownloadCollections(stored.orEmpty()) }
                .getOrDefault(emptyList()).associateByTo(linkedMapOf()) { it.item.id }
            denied += readIds(application, "download-denied.json")
            synthetic += readIds(application, "download-synthetic.json")
            loaded = true
        }
        val executor = Executors.newFixedThreadPool(2)
        // Tracks are kept as their YouTube Music file, or as an add-on's file. YouTube Music files have no length before they are opened:
        // the chain writes them whole. Earlier Spotify HLS requests only ever need removing, which a
        // progressive downloader does by key; the sweep then releases their segments.
        val youtubeWriter = CacheDataSource.Factory().setCache(cache(application)).setCacheKeyFactory(AudioCache.keys)
            .setUpstreamDataSourceFactory(CacheDataSource.Factory().setCache(AudioCache.cache(application)).setCacheKeyFactory(AudioCache.keys)
                .setCacheWriteDataSinkFactory(null).setUpstreamDataSourceFactory(YouTubeDataSource.Factory(application)))
        // An add-on's file is fetched from its host as it is, under a key of its own.
        val addonWriter = CacheDataSource.Factory().setCache(cache(application))
            .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(AddonClient.client))
        val downloaders = DownloaderFactory { request ->
            val writer = if (isAddonFileKey(request.customCacheKey)) addonWriter else youtubeWriter
            ProgressiveDownloader(MediaItem.Builder().setUri(request.uri).setCustomCacheKey(request.customCacheKey).build(), writer, executor)
        }
        DownloadManager(application, DefaultDownloadIndex(AudioCache.database(application)), downloaders).also { created ->
            manager = created
            created.maxParallelDownloads = 2
            created.addListener(object : DownloadManager.Listener {
                override fun onInitialized(downloadManager: DownloadManager) {
                    // Existing 1.1.0 downloads have no collection metadata: preserve them as singles.
                    publish()
                    if (migrateLegacy) mutable.value.values.filter { entry -> records.values.none { record -> record.tracks.any { it.id == entry.track.id } } }
                        .forEach { records[it.track.id] = DownloadCollection(it.track, listOf(it.track)) }
                    migrateLegacy = false
                    val kept = records.values.flatMap { it.tracks }.mapTo(hashSetOf()) { it.id }
                    val orphaned = mutableListOf<String>()
                    downloadManager.downloadIndex.getDownloads().use { cursor -> while (cursor.moveToNext()) {
                        val request = cursor.download.request
                        // Spotify HLS files from the native-engine builds can no longer play:
                        // drop them, and their collections queue them again from YouTube Music.
                        val known = request.uri.scheme == YouTubeUris.SCHEME || isAddonFileKey(request.customCacheKey)
                        if (request.id !in kept || !known) orphaned.add(request.id)
                    } }
                    orphaned.forEach(downloadManager::removeDownload)
                    save(); publish()
                    // Also reclaims audio left behind by removals made before this sweep existed.
                    scheduleSweep()
                }
                override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                    publish()
                    when (download.state) {
                        Download.STATE_COMPLETED -> {
                            DiagnosticLog.record("downloads", "completed")
                            scope.launch(Dispatchers.IO) {
                                // Kept now: the recent-cache copy of the same file would only hold the bytes twice.
                                AudioCache.remove(application, listOf(download.request.id))
                            }
                        }
                        Download.STATE_FAILED -> DiagnosticLog.record("downloads", "failed reason=${download.failureReason}")
                        else -> Unit
                    }
                }
                override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) { DiagnosticLog.record("downloads", "removed"); publish(); scheduleSweep() }
            })
            scope.launch { NetworkMonitor.online.collect { online ->
                if (online) created.resumeDownloads() else created.pauseDownloads()
                samples.clear(); speed = 0.0; publish()
            } }
        }
    }

    private fun scheduleSweep() {
        val context = app ?: return
        val current = manager ?: return
        sweep?.cancel()
        sweep = scope.launch(Dispatchers.IO) {
            delay(SWEEP_DELAY_MS)
            sweepOrphanedAudio(context, current)
        }
    }

    /** Removed downloads can leave audio behind (the segments of earlier Spotify HLS downloads,
     * which the progressive downloader cannot enumerate). Audio is keyed by file, so every audio
     * key no live download refers to is released. */
    private fun sweepOrphanedAudio(context: Context, current: DownloadManager) {
        val store = cache(context)
        val index = AudioIndex.get(context)
        val live = hashSetOf<String>()
        current.downloadIndex.getDownloads().use { cursor -> while (cursor.moveToNext()) {
            val download = cursor.download
            if (download.state == Download.STATE_REMOVING) continue
            // The key it was written under (a capped file has its own) and the file the index knows.
            val written = download.request.customCacheKey
            val indexed = index.record(download.request.id)?.file?.hex?.let(AudioCache::key)
            // A live download whose file is unknown could share any key: keep everything.
            if (written == null && indexed == null) { mutableBytes.value = store.cacheSpace; return }
            written?.let(live::add)
            indexed?.let(live::add)
        } }
        store.keys.filter { (AudioCache.isAudioKey(it) || isAddonFileKey(it)) && it !in live }.forEach(store::removeResource)
        mutableBytes.value = store.cacheSpace
    }

    private fun save() {
        val context = app ?: return
        val file = AtomicFile(File(context.noBackupFilesDir, "download-collections.json"))
        val stream = file.startWrite()
        try { stream.write(encodeDownloadCollections(records.values).toByteArray()); file.finishWrite(stream) }
        catch (failure: Exception) { file.failWrite(stream); throw failure }
    }

    private fun readIds(context: Context, name: String): Set<String> = runCatching {
        AtomicFile(File(context.noBackupFilesDir, name)).openRead().bufferedReader().use { it.readText() }
    }.getOrNull()?.let { stored ->
        org.json.JSONArray(stored).let { list -> (0 until list.length()).mapTo(hashSetOf()) { list.getString(it) } }
    } ?: emptySet()

    private fun saveIds(name: String, ids: Collection<String>) {
        val context = app ?: return
        val file = AtomicFile(File(context.noBackupFilesDir, name))
        val stream = file.startWrite()
        try {
            stream.write(org.json.JSONArray(ids.toList()).toString().toByteArray())
            file.finishWrite(stream)
        } catch (failure: Exception) { file.failWrite(stream) }
    }

    private fun saveDenied() = saveIds("download-denied.json", denied)
    private fun saveSynthetic() = saveIds("download-synthetic.json", synthetic)

    /** True while [trackId] may not become a download on the cache's word alone. */
    internal fun isDenied(trackId: String): Boolean = trackId in denied

    private fun deny(trackIds: Collection<String>) { if (denied.addAll(trackIds)) saveDenied() }

    internal fun publish() {
        val current = manager ?: return
        val active = current.currentDownloads.associateBy { it.request.id }
        val found = linkedMapOf<String, DownloadedTrack>()
        val wanted = records.values.flatMap { it.tracks }.associateBy { it.id }
        // Cache-listed rows stay downloads only while the cache keeps the file: evicted is removed.
        val stale = mutableListOf<String>()
        app?.let { context -> wanted.keys.filter { it in synthetic }.forEach { id ->
            val record = AudioIndex.get(context).record(id)
            val hex = record?.file?.hex
            // Never played, or the file left the cache: not a download to show.
            if (record == null || record.lastPlayedMs <= 0 || hex == null ||
                AudioCache.cachedBytesOfFile(context, hex) <= 0) stale += id
        } }
        current.downloadIndex.getDownloads().use { cursor -> while (cursor.moveToNext()) {
            val download = active[cursor.download.request.id] ?: cursor.download
            val track = decodePins(download.request.data.decodeToString()).firstOrNull() ?: continue
            if (!migrateLegacy && track.id !in wanted) continue
            if (download.state == Download.STATE_REMOVING) continue
            val complete = download.state == Download.STATE_COMPLETED
            if (complete) app?.let { context ->
                val hex = AudioIndex.get(context).record(download.request.id)?.file?.hex
                if (hex != null && AudioCache.cachedBytesOfFile(context, hex) <= 0) {
                    stale += download.request.id
                    continue
                }
            }
            val expected = download.contentLength.takeIf { it > 0 } ?: app?.let { AudioIndex.get(it).record(track.id)?.file?.expectedBytes } ?: 0
            val percent = if (complete) 100f else maxOf(download.percentDownloaded.coerceAtLeast(0f),
                if (expected > 0) (download.bytesDownloaded * 100f / expected).coerceAtMost(99.9f) else 0f)
            found[track.id] = DownloadedTrack(track, complete,
                percent, download.bytesDownloaded, expected,
                download.state == Download.STATE_FAILED, paused = !NetworkMonitor.online.value)
        } }
        stale.forEach { id ->
            records.remove(id)
            if (synthetic.remove(id)) saveSynthetic() else runCatching { current.removeDownload(id) }
        }
        if (stale.isNotEmpty()) save()
        wanted.forEach { (id, track) ->
            if (id in found || id in stale) return@forEach
            found[id] = if (id in synthetic) {
                val expected = app?.let { AudioIndex.get(it).record(id)?.file?.expectedBytes } ?: 0
                DownloadedTrack(track, true, 100f, expected, expected)
            } else DownloadedTrack(track, false, 0f, failed = id in failed,
                queued = true, paused = !NetworkMonitor.online.value)
        }
        mutable.value = found
        val now = SystemClock.elapsedRealtime()
        val bytes = found.values.sumOf { it.bytes }
        if (samples.lastOrNull()?.second?.let { bytes < it } == true) samples.clear()
        samples.addLast(now to bytes)
        while (samples.size > 2 && samples.first().first < now - 15_000) samples.removeFirst()
        val first = samples.first()
        speed = if (now - first.first >= 1_000) (bytes - first.second) * 1000.0 / (now - first.first) else 0.0
        mutableCollections.value = records.mapValues { (_, value) ->
            collectionProgress(value, found, failed, !NetworkMonitor.online.value, speed)
        }
    }

    fun start(context: Context) {
        manager(context); publish()
        if (context !is MeloDownloadService && hasWork()) ContextCompat.startForegroundService(context, Intent(context, MeloDownloadService::class.java))
    }

    fun enqueue(context: Context, item: Music, tracks: List<Music>, onFailure: () -> Unit = {}) {
        manager(context)
        val spotify = tracks.filterNot(Music::isLocalTrack)
        if (spotify.isEmpty()) return
        if (denied.removeAll(spotify.map { it.id })) saveDenied()
        records[item.id] = DownloadCollection(item, spotify)
        spotify.forEach { track ->
            failed.remove(track.id); failures[track.id] = onFailure
            if (mutable.value[track.id]?.failed == true) manager?.removeDownload(track.id)
            // A cache-listed row upgrades to a real download: rebuilt, its bytes land among the kept files.
            if (synthetic.remove(track.id)) saveSynthetic()
            val hex = AudioIndex.get(context).record(track.id)?.file?.hex
            if (mutable.value[track.id]?.isComplete == true && hex != null &&
                AudioCache.downloadedBytesOfFile(context, hex) <= 0) manager?.removeDownload(track.id)
        }
        DiagnosticLog.record("downloads", "queued ${spotify.size}")
        save(); publish()
        ContextCompat.startForegroundService(context.applicationContext, Intent(context, MeloDownloadService::class.java))
    }

    /** Compatibility for callers requesting an individual track. */
    fun add(context: Context, track: Music, onFailure: () -> Unit) = enqueue(context, track, listOf(track), onFailure)

    /**
     * Each track appears in Downloads as complete without transferring a byte: the audio stays the
     * recent cache's one copy, and the row goes away when the cache lets it go.
     */
    internal fun markAllAsDownloaded(context: Context, tracks: List<Music>) {
        if (tracks.isEmpty()) return
        scope.launch {
            manager(context)
            tracks.forEach { track ->
                records[track.id] = DownloadCollection(track, listOf(track))
                synthetic += track.id
            }
            if (denied.removeAll(tracks.map { it.id })) saveDenied()
            DiagnosticLog.record("downloads", "cache-listed ${tracks.size}")
            save(); saveSynthetic(); publish()
        }
    }

    internal suspend fun prepareNext(): Boolean = coroutineScope {
        if (!NetworkMonitor.online.value) return@coroutineScope false
        val current = manager ?: return@coroutineScope false
        if (!current.isInitialized) return@coroutineScope false
        val track = records.values.flatMap { it.tracks }.firstOrNull { mutable.value[it.id]?.queued == true && it.id !in failed } ?: return@coroutineScope false
        val operation = async(start = CoroutineStart.LAZY) { prepareTrack(track, current) }
        preparation = track.id to operation
        try { operation.start(); operation.await() }
        catch (cancelled: CancellationException) { currentCoroutineContext().ensureActive() }
        finally { if (preparation?.second === operation) preparation = null }
        publish()
        true
    }

    private suspend fun prepareTrack(track: Music, current: DownloadManager) {
        val context = checkNotNull(app)
        try {
            withContext(Dispatchers.IO) { AudioIndex.get(context).describe(track, played = false) }
            // YouTube Music tracks and Spotify tracks are both kept as their YouTube Music file, at
            // the download quality of the connection it is fetched on. A capped file has a key of
            // its own, which playback reads back from the request. At Lossless, an add-on that
            // allows downloads and holds the recording supplies the file instead.
            val settings = `in`.melo.data.preferences.SettingsStore.get(context).settings.value
            val quality = `in`.melo.data.AudioQuality.currentDownload(context, settings)
            val addonFile = addonFileFor(context, track, quality == `in`.melo.data.AudioQuality.LOSSLESS && settings.directSourceStream)
            val request = if (addonFile != null) {
                DownloadRequest.Builder(track.id, android.net.Uri.parse(addonFile.stream.url))
                    .setCustomCacheKey(addonFileKey(addonFile.addonId, track.id))
                    .setData(encodePins(listOf(track)).toByteArray()).build()
            } else {
                val ceiling = quality.ceiling
                val uri = YouTubeUris.withCeiling(checkNotNull(YouTubeUris.of(track)), ceiling)
                DownloadRequest.Builder(track.id, uri).setCustomCacheKey(YouTubeUris.cacheKey(track.id, ceiling))
                    .setData(encodePins(listOf(track)).toByteArray()).build()
            }
            // A user can cancel a collection while it is being prepared.
            if (records.values.any { record -> record.tracks.any { it.id == track.id } }) {
                current.addDownload(request)
                // Wait for the persistent index before selecting the next missing track.
                withTimeout(5_000) { while (current.downloadIndex.getDownload(track.id) == null) delay(50) }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            if (NetworkMonitor.online.value) { failed.add(track.id); failures.remove(track.id)?.invoke() }
        }
    }

    /**
     * The add-on file a download keeps, or null for the YouTube Music file. A row picked from an
     * add-on has no other source, so it fails when its add-on keeps to playback.
     */
    private suspend fun addonFileFor(context: Context, track: Music, lossless: Boolean): ResolvedStream? {
        AddonResolver.init(context)
        AddonUris.split(track.id)?.let { (addonId, rowId) ->
            return checkNotNull(withContext(Dispatchers.IO) { AddonResolver.streamRow(addonId, rowId, forDownload = true) })
        }
        if (!lossless) return null
        val target = AddonMatcher.Target(
            title = track.title,
            artist = track.subtitle,
            durationSec = (track.durationMs / 1000).takeIf { it > 0 },
            album = track.album.ifBlank { null },
        )
        return runCatching { withContext(Dispatchers.IO) { AddonResolver.directStream(track.id, target, forDownload = true) } }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
    }

    internal fun hasWork(): Boolean = records.values.any { collection -> collection.tracks.any { track ->
        val state = mutable.value[track.id]
        track.id !in failed && state?.failed != true && state?.isComplete != true
    } } || manager?.currentDownloads?.any { it.state == Download.STATE_REMOVING } == true

    fun remove(context: Context, itemId: String) {
        manager(context)
        // Removing a group or an explicit single preserves files referenced by other requests.
        val removed = records.remove(itemId) ?: return
        deny(removed.tracks.map { it.id })
        removeUnreferenced(removed.tracks.map { it.id })
    }

    fun cancel(context: Context, itemId: String) {
        manager(context)
        val removed = records[itemId] ?: return
        deny(removed.tracks.map { it.id })
        val completed = mutable.value.filterValues { it.isComplete }.keys
        records = cancelDownloadCollection(records, itemId, completed).toMap(linkedMapOf())
        removeUnreferenced(removed.tracks.map { it.id })
    }

    private fun removeUnreferenced(candidates: List<String>) {
        save()
        val kept = records.values.flatMap { it.tracks }.mapTo(hashSetOf()) { it.id }
        preparation?.takeIf { it.first !in kept }?.second?.cancel()
        var syntheticChanged = false
        candidates.filterNot { it in kept }.forEach {
            syntheticChanged = synthetic.remove(it) || syntheticChanged
            manager?.removeDownload(it); failed.remove(it); failures.remove(it)
        }
        if (syntheticChanged) saveSynthetic()
        publish()
    }
    fun removeAll(context: Context) {
        manager(context)
        deny(records.values.flatMap { it.tracks }.map { it.id })
        if (synthetic.isNotEmpty()) { synthetic.clear(); saveSynthetic() }
        records.clear(); preparation?.second?.cancel(); failed.clear(); failures.clear(); save(); manager?.removeAllDownloads(); publish()
    }
    fun sizeBytes(context: Context): Long = cache(context).cacheSpace
    private const val SWEEP_DELAY_MS = 500L

    /** Where an add-on's file is kept: by add-on and track, apart from every YouTube Music file. */
    private const val ADDON_FILE_KEY = "addonfile:"
    internal fun addonFileKey(addonId: String, trackId: String) = "$ADDON_FILE_KEY$addonId:$trackId"
    internal fun isAddonFileKey(key: String?) = key?.startsWith(ADDON_FILE_KEY) == true
}

/** Owns even the preparation phase, so leaving the activity never abandons a batch. */
@UnstableApi
class MeloDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var worker: Job? = null
    private val notificationItems = linkedSetOf<String>()
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.downloads_channel), NotificationManager.IMPORTANCE_LOW))
        DownloadCenter.start(this)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION, notification())
        if (worker?.isActive != true) worker = scope.launch {
            val updates = launch { while (isActive) {
                DownloadCenter.publish()
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
                delay(1_000)
            } }
            try {
                do {
                    if (!DownloadCenter.prepareNext()) delay(500)
                } while (DownloadCenter.hasWork())
            } finally {
                updates.cancel()
                withContext(NonCancellable + Dispatchers.IO) { AudioIndex.get(this@MeloDownloadService).flush() }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }
    private fun notification(): Notification {
        val all = DownloadCenter.collections.value
        notificationItems.addAll(all.filterValues { !it.isComplete }.keys)
        val progress = all.filterKeys { it in notificationItems }.values.toList()
        val done = progress.sumOf { it.completed }
        val total = progress.sumOf { it.total }
        val percent = if (total == 0) 100 else progress.sumOf { it.percent * it.total } / total
        val eta = progress.mapNotNull { it.remainingSeconds }.maxOrNull()
        val text = when {
            progress.any { it.paused } -> getString(R.string.download_waiting_network)
            progress.any { it.failed } -> getString(R.string.download_retry_needed)
            else -> downloadProgressText(this, percent, done, total, eta)
        }
        val title = progress.singleOrNull()?.collection?.item?.title ?: getString(R.string.library_tab_downloads)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_melo)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, percent, total == 0).setCategory(NotificationCompat.CATEGORY_PROGRESS).build()
    }
    override fun onTimeout(startId: Int, fgsType: Int) { DownloadCenter.manager(this).pauseDownloads(); stopSelf() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    private companion object { val CHANNEL = `in`.melo.data.MeloStorageIds.downloadNotificationChannel; const val NOTIFICATION = 7301 }
}

fun downloadProgressText(context: Context, percent: Int, completed: Int, total: Int, seconds: Long?): String {
    val eta = seconds?.let { if (it < 60) context.getString(R.string.download_eta_seconds, it)
        else context.getString(R.string.download_eta_minutes, (it + 59) / 60) }
        ?: context.getString(R.string.download_eta_calculating)
    return context.getString(R.string.collection_download_progress, percent, completed, total, eta)
}
