/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import `in`.melo.data.AudioIndex
import `in`.melo.data.ListeningHistoryStore
import `in`.melo.data.Music
import `in`.melo.data.audioFileHex
import `in`.melo.data.preferences.SettingsStore
import java.io.File
import java.util.TreeSet

/** A track of the recent audio cache, as the settings list shows it. */
data class CachedAudio(val track: Music, val sizeBytes: Long, val expectedBytes: Long, val lastPlayedMs: Long) {
    val isComplete: Boolean get() = expectedBytes > 0 && sizeBytes >= expectedBytes
}

/**
 * Keeps what was recently listened to exactly as the service delivers it: encrypted segments in the
 * app's private storage, read back through the normal native playback path.
 */
@UnstableApi
object AudioCache {
    /** A file's signature changes while its content never does. */
    val keys = CacheKeyFactory { spec: DataSpec ->
        spec.key ?: audioFileHex(spec.uri.path)?.let { "$AUDIO_KEY$it" } ?: spec.uri.toString()
    }
    private var database: DatabaseProvider? = null
    private var cache: SimpleCache? = null
    private var evictor: WholeTrackEvictor? = null

    @Synchronized internal fun database(context: Context): DatabaseProvider =
        database ?: StandaloneDatabaseProvider(context.applicationContext).also { database = it }

    @Synchronized fun cache(context: Context): SimpleCache = cache ?: run {
        val app = context.applicationContext
        val limit = SettingsStore.get(app).settings.value.audioCacheLimitMb * BYTES_PER_MB
        val created = WholeTrackEvictor(limit).also { evictor = it }
        SimpleCache(File(app.noBackupFilesDir, "recent-audio"), created, database(app)).also { cache = it }
    }

    fun setLimit(context: Context, megabytes: Int) {
        val current = cache(context)
        evictor?.limit = megabytes * BYTES_PER_MB
        synchronized(current) { evictor?.trim(current) }
    }

    fun usedBytes(context: Context): Long = cache(context).cacheSpace

    internal fun key(hex: String) = "$AUDIO_KEY$hex"
    internal fun isAudioKey(key: String) = key.startsWith(AUDIO_KEY)

    /** Bytes held for a file, in this cache and among downloads. */
    private fun cachedBytes(context: Context, hex: String, expected: Long): Long {
        val length = if (expected > 0) expected else Long.MAX_VALUE
        val recent = cache(context).getCachedBytes(key(hex), 0, length)
        val kept = DownloadCenter.cache(context).getCachedBytes(key(hex), 0, length)
        return maxOf(recent.coerceAtLeast(0), kept.coerceAtLeast(0))
    }

    internal fun cachedBytesOfFile(context: Context, hex: String): Long = cachedBytes(context, hex, 0)

    /** Bytes of a file among downloads only. */
    internal fun downloadedBytesOfFile(context: Context, hex: String): Long =
        DownloadCenter.cache(context).getCachedBytes(key(hex), 0, Long.MAX_VALUE).coerceAtLeast(0)

    /** True when the whole file can be read back without the service. */
    fun isAvailableOffline(context: Context, trackId: String): Boolean {
        // A finished download counts whatever quality it was kept at; a capped one has no index file.
        val downloaded = runCatching {
            DownloadCenter.manager(context).downloadIndex.getDownload(trackId)?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
        }.getOrDefault(false)
        if (downloaded) return true
        val file = AudioIndex.get(context).record(trackId)?.file ?: return false
        return isFileComplete(context, file.hex, file.expectedBytes)
    }

    /** Check contiguous coverage, not just an aggregate byte count that might hide a hole. */
    internal fun isFileComplete(context: Context, hex: String, expected: Long): Boolean = expected > 0 &&
        (cache(context).isCached(key(hex), 0, expected) || DownloadCenter.cache(context).isCached(key(hex), 0, expected))

    /** Every track with audio in this cache, most recently listened to first. */
    fun entries(context: Context): List<CachedAudio> {
        val current = cache(context)
        val remembered = rememberedTracks(context)
        return AudioIndex.get(context).all().mapNotNull { record ->
            val file = record.file ?: return@mapNotNull null
            val size = current.getCachedBytes(key(file.hex), 0, if (file.expectedBytes > 0) file.expectedBytes else Long.MAX_VALUE)
            if (size <= 0) return@mapNotNull null
            val track = if (record.track.title.isBlank()) remembered[record.track.id] ?: record.track else record.track
            CachedAudio(track, size, file.expectedBytes, record.lastPlayedMs)
        }.sortedByDescending(CachedAudio::lastPlayedMs)
    }

    fun remove(context: Context, trackIds: Collection<String>) {
        val index = AudioIndex.get(context)
        trackIds.forEach { id ->
            index.record(id)?.file?.let { cache(context).removeResource(key(it.hex)) }
            index.forget(id)
        }
        index.flush()
    }

    private var rememberedCache = 0L to emptyMap<String, Music>()

    /** Full metadata of tracks heard before, for file records nothing ever described. */
    @Synchronized private fun rememberedTracks(context: Context): Map<String, Music> {
        val (at, map) = rememberedCache
        if (System.currentTimeMillis() - at < 60_000L) return map
        val built = runCatching {
            ListeningHistoryStore(context).apply { load() }.entries.value
        }.getOrDefault(emptyList()).associate { it.track.id to it.track }
        rememberedCache = System.currentTimeMillis() to built
        return built
    }

    /**
     * Lists the fully cached tracks as downloads without moving a byte: each appears in Downloads
     * while this cache keeps its one copy, and disappears from it when the copy is evicted.
     */
    fun promote(context: Context, trackIds: Collection<String>, respectDenials: Boolean = true): Int {
        val index = AudioIndex.get(context)
        val current = cache(context)
        val manager = DownloadCenter.manager(context)
        val known = DownloadCenter.downloads.value
        val remembered = rememberedTracks(context)
        val eligible = trackIds.mapNotNull { id ->
            val record = index.record(id) ?: return@mapNotNull null
            val file = record.file ?: return@mapNotNull null
            // Cache-listing follows listening: a file only ever preloaded is not the user's keep.
            if (record.lastPlayedMs <= 0) return@mapNotNull null
            if (known.containsKey(id)) return@mapNotNull null
            if (respectDenials && DownloadCenter.isDenied(id)) return@mapNotNull null
            if (file.expectedBytes <= 0) return@mapNotNull null
            // The persisted index knows downloads queued or kept before this check ran.
            if (runCatching { manager.downloadIndex.getDownload(id) }.getOrNull() != null) return@mapNotNull null
            if (current.getCachedBytes(key(file.hex), 0, file.expectedBytes) < file.expectedBytes) return@mapNotNull null
            // Downloads are kept as their YouTube Music file; a track without one cannot be listed.
            if (YouTubeUris.of(record.track) == null) return@mapNotNull null
            if (record.track.title.isBlank()) remembered[id] ?: record.track else record.track
        }
        DownloadCenter.markAllAsDownloaded(context, eligible)
        return eligible.size
    }

    /** Every fully cached track not already among the downloads. */
    fun promoteComplete(context: Context): Int =
        promote(context, entries(context).filter { it.isComplete }.map { it.track.id })

    fun clear(context: Context) = remove(context, entries(context).map { it.track.id })

    private const val AUDIO_KEY = "audio:"
    private const val BYTES_PER_MB = 1024L * 1024
}

/** Chooses write-through or read-only recent-cache playback for each new source. */
@UnstableApi
internal class RecentAudioDataSourceFactory(
    context: Context,
    private val writable: DataSource.Factory,
    private val readOnly: DataSource.Factory,
) : DataSource.Factory {
    private val settings = SettingsStore.get(context.applicationContext)

    override fun createDataSource(): DataSource =
        if (settings.settings.value.cachePlayedTracks) writable.createDataSource() else readOnly.createDataSource()
}

/**
 * Least recently used first, one whole track at a time: half a track is of no use without network,
 * while the size setting can be changed at any moment.
 */
@UnstableApi
private class WholeTrackEvictor(@Volatile var limit: Long) : CacheEvictor {
    private val spans = TreeSet<CacheSpan> { first, second ->
        val byTime = first.lastTouchTimestamp.compareTo(second.lastTouchTimestamp)
        if (byTime != 0) byTime else first.compareTo(second)
    }
    private var size = 0L

    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = Unit
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != androidx.media3.common.C.LENGTH_UNSET.toLong()) evict(cache, length, key)
    }
    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        spans.add(span)
        size += span.length
        evict(cache, 0, span.key)
    }
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        spans.remove(span)
        size -= span.length
    }
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }
    fun trim(cache: Cache) = evict(cache, 0, null)
    private fun evict(cache: Cache, required: Long, writing: String?) {
        while (size + required > limit) {
            // The track being written would otherwise evict itself, however long it is.
            val oldest = spans.firstOrNull { it.key != writing } ?: return
            cache.getCachedSpans(oldest.key).toList().forEach(cache::removeSpan)
            if (oldest in spans) spans.remove(oldest)
        }
    }
}
