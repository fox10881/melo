package `in`.melo

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import `in`.melo.data.NetworkMonitor
import `in`.melo.data.UsageAnalytics
import `in`.melo.data.preferences.SettingsStore
import java.io.File

class MeloApplication : Application(), ImageLoaderFactory {
    /** Runs before content providers (Firebase included), so a crash during their start is recorded too. */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        val log = `in`.melo.data.diagnostics.DiagnosticLog
        log.init(this)
        log.catchCrashes(captureLogcat = BuildConfig.DEBUG)
        log.recordNow("launch", "${BuildConfig.VERSION_NAME} ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} " +
            "sdk=${android.os.Build.VERSION.SDK_INT} abi=${android.os.Build.SUPPORTED_ABIS.joinToString(",")}")
        if (BuildConfig.DEBUG) Thread({ log.saveLogcat() }, "melo-logcat").apply { isDaemon = true }.start()
    }

    override fun onCreate() {
        super.onCreate()
        val analyticsEnabled = SettingsStore.get(this).settings.value.analyticsEnabled
        `in`.melo.data.MeloTelemetry.initialize(this)
        UsageAnalytics.setEnabled(this, analyticsEnabled)
        `in`.melo.data.diagnostics.DiagnosticLog.recordPastExits(this)
        NetworkMonitor.start(this)
        `in`.melo.data.youtube.YouTubeMusic.init(this)
        `in`.melo.data.youtube.TrackMatcher.init(this)
        `in`.melo.data.youtube.YouTubeAccount.init(this)
    }

    /** Covers stay on disk whatever the CDN's cache headers say: they never change for a given address. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .diskCache {
            DiskCache.Builder().directory(File(noBackupFilesDir, "image-cache")).maxSizeBytes(IMAGE_CACHE_BYTES).build()
        }
        .respectCacheHeaders(false)
        // Without network a cover comes from disk or not at all, at once rather than after a timeout.
        .okHttpClient {
            okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                if (!NetworkMonitor.online.value) throw java.io.IOException("No connection")
                chain.proceed(chain.request())
            }.build()
        }
        .build()

    private companion object { const val IMAGE_CACHE_BYTES = 1024L * 1024 * 1024 }
}
