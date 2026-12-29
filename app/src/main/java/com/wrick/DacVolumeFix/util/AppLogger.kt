package com.wrick.DacVolumeFix.util

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import com.wrick.DacVolumeFix.BuildConfig
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

object AppLogger {

    private const val MAX_BUFFER_ENTRIES = 200
    private const val MAX_FILE_SIZE_BYTES = 256 * 1024L // 256 KB rotation limit
    private const val MAX_CRASH_FILES = 5

    // Lock-free deque avoids any deadlock inside Thread.UncaughtExceptionHandler
    private val ringBuffer = ConcurrentLinkedDeque<String>()
    private val ringCount = AtomicInteger(0)

    private val logExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AppLogger-Disk").apply { isDaemon = true }
    }

    private val isoFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat {
            return SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
        }
    }

    @Volatile
    private var logsDir: File? = null
    @Volatile
    private var primaryLogFile: File? = null
    @Volatile
    private var backupLogFile: File? = null

    private fun getIsoTimestamp(): String {
        return isoFormatter.get()?.format(Date()) ?: ""
    }

    fun init(filesDir: File) {
        val dir = File(filesDir, "logs")
        logsDir = dir
        primaryLogFile = File(dir, "dac_log.txt")
        backupLogFile = File(dir, "dac_log.1.txt")
        i("AppLogger", "Logger initialized. Log dir: ${dir.absolutePath}")
    }

    fun installCrashHandler(filesDir: File) {
        val dir = File(filesDir, "logs")
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                dir.mkdirs()
                val tsSafe = getIsoTimestamp().replace(":", "-")
                val crashFile = File(dir, "crash-$tsSafe.txt")
                val timestamp = getIsoTimestamp()
                val recentLogs = getLastLines(50).joinToString("\n")
                val content = buildString {
                    appendLine("CRASH REPORT - $timestamp")
                    appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) [${BuildConfig.BUILD_TYPE}]")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
                    appendLine("Fingerprint: ${Build.FINGERPRINT}")
                    appendLine("Thread: ${thread.name} (priority=${thread.priority})")
                    appendLine("Throwable: ${throwable.javaClass.name}: ${throwable.message}")
                    appendLine("--- STACK TRACE ---")
                    appendLine(throwable.stackTraceToString())
                    appendLine("--- RECENT LOGS (Last 50 lines) ---")
                    appendLine(recentLogs)
                }
                crashFile.writeText(content)

                // Prune older crash files beyond MAX_CRASH_FILES
                val crashFiles = dir.listFiles { f -> f.name.startsWith("crash-") && f.name.endsWith(".txt") }
                    ?.sortedByDescending { it.lastModified() }
                if (crashFiles != null && crashFiles.size > MAX_CRASH_FILES) {
                    crashFiles.drop(MAX_CRASH_FILES).forEach { it.delete() }
                }
            } catch (e: Exception) {
                Log.e("AppLogger", "Failed to write crash log: ${e.message}", e)
            } finally {
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun logTransition(
        state: String,
        vid: Int,
        pid: Int,
        unit: Int? = null,
        ch: Int? = null,
        wrote: String? = null,
        read: String? = null,
        strategy: String? = null,
        reason: String? = null
    ) {
        val iso = getIsoTimestamp()
        val vidHex = String.format("0x%04X", vid)
        val pidHex = String.format("0x%04X", pid)
        val unitStr = unit?.toString() ?: "-"
        val chStr = ch?.toString() ?: "-"
        val wroteStr = wrote ?: "-"
        val readStr = read ?: "-"
        val stratStr = strategy ?: "-"
        val reasonStr = reason ?: "-"

        val line = "$iso|$state|$vidHex|$pidHex|$unitStr|$chStr|$wroteStr|$readStr|$stratStr|$reasonStr"
        recordEntry(line)
        try { Log.i("DacState", line) } catch (_: Throwable) {}
    }

    fun d(tag: String, msg: String) {
        if (!BuildConfig.DEBUG) return
        try { Log.d(tag, msg) } catch (_: Throwable) {}
        recordEntry("${getIsoTimestamp()} D/$tag: $msg")
    }

    fun i(tag: String, msg: String) {
        try { Log.i(tag, msg) } catch (_: Throwable) {}
        recordEntry("${getIsoTimestamp()} I/$tag: $msg")
    }

    fun w(tag: String, msg: String) {
        try { Log.w(tag, msg) } catch (_: Throwable) {}
        recordEntry("${getIsoTimestamp()} W/$tag: $msg")
    }

    fun e(tag: String, msg: String, tr: Throwable? = null) {
        try { Log.e(tag, msg, tr) } catch (_: Throwable) {}
        val stack = tr?.let { "\n" + it.stackTraceToString() } ?: ""
        recordEntry("${getIsoTimestamp()} E/$tag: $msg$stack")
    }

    private fun recordEntry(entry: String) {
        ringBuffer.addLast(entry)
        if (ringCount.incrementAndGet() > MAX_BUFFER_ENTRIES) {
            if (ringBuffer.pollFirst() != null) {
                ringCount.decrementAndGet()
            }
        }

        val primary = primaryLogFile ?: return
        val backup = backupLogFile ?: return

        logExecutor.execute {
            try {
                primary.parentFile?.mkdirs()
                if (primary.exists() && primary.length() >= MAX_FILE_SIZE_BYTES) {
                    if (backup.exists()) {
                        backup.delete()
                    }
                    if (!primary.renameTo(backup)) {
                        primary.delete()
                    }
                }

                PrintWriter(FileWriter(primary, true)).use { out ->
                    out.println(entry)
                }
            } catch (ioe: Exception) {
                Log.e("AppLogger", "File write error: ${ioe.message}")
            }
        }
    }

    fun getLog(): String {
        return ringBuffer.joinToString("\n")
    }

    fun getLastLines(count: Int): List<String> {
        val list = ringBuffer.toList()
        return if (list.size <= count) list else list.takeLast(count)
    }

    fun clearLog() {
        ringBuffer.clear()
        ringCount.set(0)
        val dir = logsDir
        val primary = primaryLogFile
        val backup = backupLogFile
        logExecutor.execute {
            try {
                primary?.let { if (it.exists()) it.delete() }
                backup?.let { if (it.exists()) it.delete() }
                dir?.listFiles()?.filter { it.name.startsWith("crash-") }?.forEach { it.delete() }
            } catch (e: Exception) {
                Log.e("AppLogger", "Clear log error: ${e.message}")
            }
        }
    }

    fun getLogFile(): File? = primaryLogFile

    fun shareLog(context: Context) {
        val file = primaryLogFile ?: return
        logExecutor.execute {
            if (!file.exists()) {
                w("AppLogger", "No log file to share")
                return@execute
            }
            try {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(Intent.createChooser(intent, "Share DAC Log").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            } catch (e: Exception) {
                e("AppLogger", "Failed to share log file: ${e.message}", e)
            }
        }
    }
}
