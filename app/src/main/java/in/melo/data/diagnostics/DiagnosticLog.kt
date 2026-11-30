package `in`.melo.data.diagnostics

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Recent failures and account decisions, kept on the device so a user can attach them to a bug report.
 * Entries are written by Melo itself: operation names, HTTP statuses, attribute values and audio
 * bitrates. They never contain tokens, usernames, URLs or content identifiers.
 */
object DiagnosticLog {
    private const val MAX_ENTRIES = 4000
    /** The stored log's ceiling: roughly one megabyte of lines, oldest dropped first. */
    private const val MAX_BYTES = 1_000_000L
    private val entries = ArrayDeque<String>()
    private var storedBytes = 0L
    private val writer = Executors.newSingleThreadScheduledExecutor { Thread(it, "melo-diagnostics").apply { isDaemon = true } }
    private val writeScheduled = AtomicBoolean()
    @Volatile private var file: File? = null
    @Volatile private var appContext: Context? = null
    @Volatile private var publicCopy: Uri? = null
    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    fun init(context: Context) {
        if (file != null) return
        val target = File(context.applicationContext.noBackupFilesDir, "diagnostics.log")
        synchronized(entries) {
            if (file != null) return
            appContext = context.applicationContext
            val stored = runCatching { target.readLines() }.getOrDefault(emptyList())
            val merged = stored.takeLast(MAX_ENTRIES) + entries
            entries.clear()
            merged.takeLast(MAX_ENTRIES).forEach { entries.addLast(it); storedBytes += it.length + 1 }
            trim()
            file = target
        }
        scheduleWrite()
    }

    private fun trim() {
        while (entries.size > MAX_ENTRIES || storedBytes > MAX_BYTES) {
            storedBytes -= entries.removeFirst().length + 1
        }
    }

    fun record(area: String, message: String) {
        val line = "${synchronized(format) { format.format(Date()) }} $area ${message.replace('\n', ' ').take(300)}"
        runCatching { Log.i("MeloDiagnostics", line) } // Not available in JVM unit tests.
        synchronized(entries) {
            entries.addLast(line)
            storedBytes += line.length + 1
            trim()
        }
        scheduleWrite()
    }

    /** Like [record], written to disk before returning: the process may be about to end. */
    fun recordNow(area: String, message: String, limit: Int = 300) {
        val line = "${synchronized(format) { format.format(Date()) }} $area ${message.replace('\n', ' ').take(limit)}"
        runCatching { Log.e("MeloDiagnostics", line) }
        synchronized(entries) {
            entries.addLast(line)
            storedBytes += line.length + 1
            trim()
        }
        persist()
    }

    /**
     * Uncaught exceptions go to the report with the top of their stack (class and method names only),
     * and the process exits as usual afterwards.
     */
    fun catchCrashes() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val chain = generateSequence(error) { it.cause }.take(4).joinToString(" <- ") { cause ->
                    val frames = cause.stackTrace.take(6).joinToString(" ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                    "${cause.javaClass.name} \"${scrub(cause.message.orEmpty()).take(120)}\" at $frames"
                }
                recordNow("crash", "thread=${thread.name} $chain", limit = 2000)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Native crashes and ANRs of earlier runs, as Android kept them, once each. */
    fun recordPastExits(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        runCatching {
            val manager = context.getSystemService(android.app.ActivityManager::class.java)
            val preferences = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)
            val seen = preferences.getLong("last_exit", 0L)
            val exits = manager.getHistoricalProcessExitReasons(context.packageName, 0, 5)
                .filter { it.timestamp > seen && it.reason in setOf(
                    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE, android.app.ApplicationExitInfo.REASON_ANR,
                    android.app.ApplicationExitInfo.REASON_CRASH, android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
                ) }
            exits.sortedBy { it.timestamp }.forEach { exit ->
                val kind = when (exit.reason) {
                    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "native-crash"
                    android.app.ApplicationExitInfo.REASON_ANR -> "anr"
                    android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "init-failure"
                    else -> "crash"
                }
                val at = synchronized(format) { format.format(Date(exit.timestamp)) }
                record("exit", "$kind at=$at status=${exit.status} \"${exit.description?.take(200).orEmpty()}\"")
            }
            if (exits.isNotEmpty()) persist()
            exits.maxOfOrNull { it.timestamp }?.let { latest -> preferences.edit().putLong("last_exit", latest).apply() }
        }
    }

    /** Addresses and content identifiers stay out of the report. */
    private fun scrub(text: String): String = text.replace(Regex("""https?://\S+"""), "<url>")
        .replace(Regex("""(spotify|ytm):[a-z]+:\S+"""), "<id>").replace(Regex("""[0-9a-fA-F]{32,}"""), "<hex>")

    fun lines(): List<String> = synchronized(entries) { entries.toList() }

    fun clear() {
        synchronized(entries) { entries.clear(); storedBytes = 0 }
        scheduleWrite()
    }

    private fun scheduleWrite() {
        if (file == null) return
        if (!writeScheduled.compareAndSet(false, true)) return
        writer.schedule({
            writeScheduled.set(false)
            persist()
        }, 2, TimeUnit.SECONDS)
    }

    /**
     * Writes the private log and the copies a file manager can open, so a crash at launch can still be
     * read: `Android/data/<package>/files/diagnostics.log` and `Download/Melo/melo-diagnostics.txt`.
     */
    @Synchronized
    private fun persist() {
        val target = file ?: return
        val text = lines().joinToString("\n", postfix = "\n")
        runCatching { target.writeText(text) }
        val context = appContext ?: return
        runCatching { context.getExternalFilesDir(null)?.let { File(it, "diagnostics.log").writeText(text) } }
        runCatching { writePublicCopy(context, text) }
    }

    private fun writePublicCopy(context: Context, text: String) {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val folder = "${Environment.DIRECTORY_DOWNLOADS}/Melo/"
            val uri = publicCopy ?: resolver.query(
                collection, arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?",
                arrayOf(PUBLIC_NAME, folder), null,
            )?.use { cursor -> if (cursor.moveToFirst()) android.content.ContentUris.withAppendedId(collection, cursor.getLong(0)) else null }
                ?: resolver.insert(collection, ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, PUBLIC_NAME)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, folder)
                })
                ?: return
            publicCopy = uri
            val written = runCatching { resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } }
            if (written.isFailure) publicCopy = null
        } else {
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Melo")
            if (folder.isDirectory || folder.mkdirs()) File(folder, PUBLIC_NAME).writeText(text)
        }
    }

    private const val PUBLIC_NAME = "melo-diagnostics.txt"
}
