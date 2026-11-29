package io.github.aristote94.bambumobile

import android.os.Handler
import android.os.Looper
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/** Journal partagé (mémoire + fichier). Ne jamais y écrire de mot de passe, code LAN ou numéro de série. */
object RuntimeLog {
    private const val MAX_LINES = 1500
    private const val MAX_FILE_BYTES = 2_000_000L

    private val lines = ArrayDeque<String>()
    private val listeners = CopyOnWriteArraySet<Runnable>()
    private val main = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private var writer: BufferedWriter? = null
    private var logFile: File? = null
    private var pending = false

    @Synchronized
    fun init(file: File) {
        if (logFile != null) return
        logFile = file
        file.parentFile?.mkdirs()
        if (file.length() > MAX_FILE_BYTES) file.delete()
        writer = try { BufferedWriter(FileWriter(file, true)) } catch (e: IOException) { null }
    }

    fun add(message: String) {
        val stamped = "${synchronized(timeFormat) { timeFormat.format(Date()) }} $message"
        synchronized(lines) {
            lines.addLast(stamped)
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
        synchronized(this) {
            try {
                writer?.write(stamped)
                writer?.newLine()
            } catch (_: IOException) {
            }
        }
        scheduleNotify()
    }

    fun snapshot(maxLines: Int = MAX_LINES): List<String> = synchronized(lines) {
        val all = lines.toList()
        if (all.size <= maxLines) all else all.subList(all.size - maxLines, all.size)
    }

    fun clear() {
        synchronized(lines) { lines.clear() }
        scheduleNotify()
    }

    fun file(): File? = logFile

    fun addListener(listener: Runnable) { listeners.add(listener) }
    fun removeListener(listener: Runnable) { listeners.remove(listener) }

    private fun scheduleNotify() {
        synchronized(this) {
            if (pending) return
            pending = true
        }
        main.postDelayed({
            synchronized(this) {
                pending = false
                try { writer?.flush() } catch (_: IOException) {}
            }
            for (l in listeners) l.run()
        }, 300)
    }
}
